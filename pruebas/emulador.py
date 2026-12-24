"""Recorre Arc Loader en un emulador: elige archivos, los envía y comprueba lo que recibe la otra app.

Uso (con el emulador encendido): python3 pruebas/emulador.py ArcLoader.apk receptor.apk
Deja una captura de cada paso en la carpeta capturas/.
"""
import io
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zipfile

APP = 'com.arcoloria.arcloader'
RECEPTOR = 'com.mojang.prueba'
SALIDA = 'capturas'


def adb(*args, check=True, binary=False):
    done = subprocess.run(['adb', *args], capture_output=True, timeout=120)
    if check and done.returncode:
        raise RuntimeError(f'adb {args}: {done.stderr.decode()} {done.stdout.decode()[:500]}')
    return done.stdout if binary else done.stdout.decode(errors='replace')


def shell(command, check=True):
    return adb('shell', command, check=check)


def capture(name):
    time.sleep(1.2)
    with open(f'{SALIDA}/{name}.png', 'wb') as out:
        out.write(adb('exec-out', 'screencap', '-p', binary=True))
    print('captura', name, flush=True)


def screen():
    for _ in range(6):
        shell('rm -f /sdcard/ui.xml', check=False)
        shell('uiautomator dump /sdcard/ui.xml', check=False)
        text = shell('cat /sdcard/ui.xml', check=False)
        if '<hierarchy' in text:
            return ET.fromstring(text[text.index('<?xml'):] if '<?xml' in text else text)
        time.sleep(1)
    raise RuntimeError('No se pudo leer la pantalla')


def find(text, wait=20):
    """Centro del primer elemento cuyo texto contiene `text`."""
    end = time.time() + wait
    while time.time() < end:
        for node in screen().iter('node'):
            if text.lower() in (node.get('text') or '').lower():
                x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds')))
                if x2 > x1 and y2 > y1:
                    return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(1)
    seen = [n.get('text') for n in screen().iter('node') if n.get('text')]
    raise AssertionError(f'No aparece "{text}". En pantalla: {seen}')


def tap(text, wait=20):
    x, y = find(text, wait)
    shell(f'input tap {x} {y}')
    time.sleep(1)


def launch():
    # Si el emulador va lento, la pantalla de inicio puede ponerse delante: se vuelve a abrir.
    for _ in range(5):
        shell(f'am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {APP}/.MainActivity')
        time.sleep(3)
        if any(node.get('package') == APP for node in screen().iter('node')):
            return
    raise AssertionError('Arc Loader no queda al frente')


def received(clear=False):
    text = shell('logcat -d -s ARCPRUEBA:I')
    if clear:
        shell('logcat -c', check=False)
    return [line.split('ARCPRUEBA:', 1)[1].strip() for line in text.splitlines() if 'ARCPRUEBA:' in line]


def pack(files):
    data = io.BytesIO()
    with zipfile.ZipFile(data, 'w', zipfile.ZIP_DEFLATED) as out:
        for name, content in files.items():
            out.writestr(name, content)
    return data.getvalue()


def manifest(name, kind, version=(1, 2, 0)):
    return json.dumps({'format_version': 2, 'header': {'name': name, 'version': list(version)},
                       'modules': [{'type': kind}]})


def push(name, data, folder='/sdcard/Download'):
    with open('/tmp/arc.bin', 'wb') as out:
        out.write(data)
    # Recién encendido, el emulador tarda un poco en permitir escribir en Descargas.
    for attempt in range(30):
        try:
            adb('push', '/tmp/arc.bin', f'{folder}/{name}')
            return
        except RuntimeError:
            if attempt == 29:
                raise
            time.sleep(3)


def main(app_apk, receptor_apk):
    os.makedirs(SALIDA, exist_ok=True)
    shell('settings put system accelerometer_rotation 0')
    push('Espadas de amatista v1.2.zip', pack({
        'espadas-main/README.md': 'hola',
        'espadas-main/BP/manifest.json': manifest('Espadas de amatista', 'data'),
        'espadas-main/BP/scripts/main.js': '// ' + 'x' * 2000,
        'espadas-main/RP/manifest.json': manifest('Espadas de amatista texturas', 'resources'),
    }))
    push('Biomas suaves.mcpack', pack({'manifest.json': manifest('§lBiomas suaves', 'resources', (3, 0, 1))}))
    push('descarga.mcaddon', b'<!DOCTYPE html><html><body>Espera 5 segundos</body></html>', '/data/local/tmp')
    push('Isla.mcworld', pack({'level.dat': 'x', 'db/CURRENT': 'x', 'levelname.txt': 'Isla del cielo'}),
         '/data/local/tmp')
    shell('chmod 644 /data/local/tmp/descarga.mcaddon /data/local/tmp/Isla.mcworld')

    print('1. Sin Minecraft instalado')
    adb('install', '-r', app_apk)
    launch()
    find('no está instalado')
    capture('1-sin-minecraft')

    print('2. Con Minecraft (receptor de prueba)')
    adb('install', '-r', receptor_apk)
    shell('input keyevent KEYCODE_HOME')
    time.sleep(3)
    launch()
    find('detectado')
    find('Hecha por Arias')
    find('Alias DEEP')
    capture('2-inicio')

    print('3. Elegir un .zip mal empaquetado')
    tap('Elegir archivo')
    find('Espadas de amatista')
    capture('3-selector')
    tap('Espadas de amatista')
    find('Instalar en Minecraft')
    find('Addon con comportamiento y texturas', 3)
    capture('4-listo')

    print('4. Instalar')
    received(clear=True)
    tap('Instalar en Minecraft')
    time.sleep(3)
    capture('5-recibido')
    got = received(clear=True)
    print(got)
    assert len(got) == 1 and got[0].startswith('RECIBIDO Espadas_de_amatista_v1_2.mcaddon '), got
    assert 'BP/manifest.json;' in got[0] and 'RP/manifest.json;' in got[0], got
    assert 'espadas-main' not in got[0] and 'ERROR' not in got[0], got

    print('5. Android cierra Arc Loader mientras se juega')
    before = shell(f'pidof {APP}').strip()
    adb('root')
    time.sleep(3)
    adb('wait-for-device')
    shell(f'kill -9 {before}')
    time.sleep(2)
    after = shell(f'pidof {APP}', check=False).strip()
    print('proceso antes:', before, 'después:', after or 'cerrado')
    assert after != before
    launch()
    find('Enviado a Minecraft')
    capture('6-enviado')

    print('6. Otro archivo y volver a instalar')
    tap('Elegir otro archivo')
    tap('Biomas suaves')
    find('Paquete de texturas')
    capture('7-dos-archivos')
    shell('input swipe 500 1500 500 500 300')
    tap('Instalar otra vez')
    time.sleep(2)
    got = received(clear=True)
    assert got and got[-1].startswith('RECIBIDO Espadas_de_amatista_v1_2.mcaddon '), got

    print('7. Abrir desde otra app: una web guardada como .mcaddon y un mundo')
    for name in ('descarga.mcaddon', 'Isla.mcworld'):
        shell(f'am start -a android.intent.action.VIEW -t application/octet-stream '
              f'-d file:///data/local/tmp/{name} -n {APP}/.MainActivity')
        time.sleep(3)
    find('Isla del cielo')
    find('Se guardó una página web')
    capture('8-error-y-mundo')

    print('8. Compartir un archivo con Arc Loader')
    push('Compartido.mcpack', pack({'manifest.json': manifest('Llegó por Compartir', 'data')}), '/data/local/tmp')
    shell('chmod 644 /data/local/tmp/Compartido.mcpack')
    shell('am start -a android.intent.action.SEND -t application/octet-stream '
          f'--eu android.intent.extra.STREAM file:///data/local/tmp/Compartido.mcpack -p {APP}')
    find('Llegó por Compartir')
    find('Paquete de comportamiento')

    print('9. Elegir otra app de destino')
    for _ in range(5):
        shell('input swipe 500 1500 500 300 200')
    tap('Usar otra versión')
    find('A qué app se envían')
    capture('9-destino')
    shell('input keyevent KEYCODE_BACK')

    print('10. Letra grande y pantalla horizontal')
    shell('settings put system font_scale 1.5')
    shell(f'am force-stop {APP}')
    launch()
    capture('10-letra-grande')
    shell('settings put system font_scale 1.0')
    shell('wm user-rotation lock 1')
    time.sleep(4)
    capture('11-horizontal')
    find('Elegir archivo')
    shell('wm user-rotation lock 0')

    crashes = shell('logcat -d -b crash', check=False)
    assert APP not in crashes, crashes
    print('TODO BIEN')


if __name__ == '__main__':
    try:
        main(*sys.argv[1:3])
    except Exception:
        capture('fallo')
        print(shell('logcat -d -t 200 *:W', check=False)[-6000:])
        raise
