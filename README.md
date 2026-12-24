# Arc Loader

App de Android que instala addons, texturas, skins, mundos y plantillas en Minecraft Bedrock sin tocar carpetas.

1. Eliges el archivo dentro de la app, o lo mandas con **Compartir** o **Abrir con**.
2. Arc Loader mira qué contiene, corrige la extensión y las carpetas si vienen mal, y muestra el nombre y el icono.
3. Con **Instalar en Minecraft** abre el juego y le entrega el archivo. La importación la hace Minecraft.

No pide permisos ni usa internet.

## Descargar

En **Releases**, abre la última versión y descarga `ArcLoader-x.y.z.apk`. Necesita Android 7 o superior.

## Carpetas

| Carpeta | Qué hay |
| --- | --- |
| `app/src/main/java/.../PackInspector.java` | Reconoce qué es cada archivo |
| `app/src/main/java/.../Repacker.java` | Rehace los ZIP mal empaquetados |
| `app/src/main/java/.../Minecraft.java` | Detecta, abre y envía a Minecraft |
| `app/src/main/java/.../MainActivity.java` | La pantalla |
| `app/src/main/res/values` | Textos y colores |
| `receptor` | App de prueba que ocupa el lugar de Minecraft en el emulador |
| `pruebas/emulador.py` | Recorrido automático con capturas |

Cada cambio en `main` se compila, se prueba en un Android emulado y actualiza la descarga.
Las capturas quedan en la rama `capturas`. Para sacar una versión nueva, cambia `versionName` en `app/build.gradle`.

## Firma

`firma/pruebas.keystore` es una clave de pruebas con contraseña conocida (`android`): sirve para instalar una versión
encima de otra mientras se prueba. Antes de repartir la app, crea una clave propia y guárdala en los secretos de GitHub
(`FIRMA_ARCHIVO`, `FIRMA_CLAVE` y `FIRMA_ALIAS`), nunca en el repositorio.

## Letra

Chakra Petch, con licencia SIL Open Font License 1.1 (`app/src/main/assets/chakra_petch_OFL.txt`).
