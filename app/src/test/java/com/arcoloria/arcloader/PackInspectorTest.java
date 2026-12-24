package com.arcoloria.arcloader;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class PackInspectorTest {

    @Rule public TemporaryFolder folder = new TemporaryFolder();

    private static final String BP = manifest("Espadas", "data", "[1,2,0]");
    private static final String RP = manifest("Espadas texturas", "resources", "[1,2,0]");

    private static String manifest(String name, String type, String version) {
        return "{\"format_version\":2,\"header\":{\"name\":\"" + name + "\",\"version\":" + version
                + "},\"modules\":[{\"type\":\"" + type + "\"}]}";
    }

    private static byte[] zip(Object... pairs) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            for (int i = 0; i < pairs.length; i += 2) {
                out.putNextEntry(new ZipEntry((String) pairs[i]));
                Object data = pairs[i + 1];
                out.write(data instanceof byte[] ? (byte[]) data : ((String) data).getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private File file(byte[] data) throws IOException {
        File file = folder.newFile();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(data);
        }
        return file;
    }

    private PackInspector.Result inspect(String extension, Object... pairs) throws IOException {
        return PackInspector.inspect(file(zip(pairs)), extension);
    }

    private PackInspector.Result repacked(String extension, Object... pairs) throws IOException {
        File source = file(zip(pairs));
        PackInspector.Result info = PackInspector.inspect(source, extension);
        assertTrue(info.repack);
        File target = folder.newFile();
        Repacker.repack(source, target, info, Long.MAX_VALUE);
        return PackInspector.inspect(target, info.extension);
    }

    @Test public void zipConUnPaqueteEsMcpack() throws IOException {
        PackInspector.Result r = inspect("", "manifest.json", BP, "pack_icon.png", new byte[]{1, 2, 3});
        assertEquals(PackInspector.Kind.PACK, r.kind);
        assertEquals("mcpack", r.extension);
        assertEquals("Espadas", r.title);
        assertEquals("1.2.0", r.version);
        assertTrue(r.behavior);
        assertFalse(r.resources);
        assertFalse(r.repack);
        assertArrayEquals(new byte[]{1, 2, 3}, r.icon);
    }

    @Test public void zipConDosCarpetasEsMcaddon() throws IOException {
        PackInspector.Result r = inspect("", "RP/manifest.json", RP, "BP/manifest.json", BP);
        assertEquals("mcaddon", r.extension);
        assertEquals(2, r.packCount);
        assertEquals("Espadas", r.title);
        assertTrue(r.behavior && r.resources);
        assertFalse(r.repack);
    }

    @Test public void mcpackConDosPaquetesPasaAMcaddon() throws IOException {
        assertEquals("mcaddon", inspect("mcpack", "a/manifest.json", BP, "b/manifest.json", RP).extension);
    }

    @Test public void mcaddonConUnaCarpetaSeQuedaIgual() throws IOException {
        PackInspector.Result r = inspect("mcaddon", "BP/manifest.json", BP);
        assertEquals("mcaddon", r.extension);
        assertFalse(r.repack);
    }

    @Test public void paqueteDentroDeCarpetaSeRehace() throws IOException {
        PackInspector.Result r = repacked("", "Mi addon/manifest.json", BP, "Mi addon/scripts/main.js", "1", "leeme.txt", "x");
        assertEquals("mcpack", r.extension);
        assertEquals("", r.roots.get(0));
        assertFalse(r.repack);
    }

    @Test public void descargaDeGithubSeRehace() throws IOException {
        PackInspector.Result r = repacked("", "repo-main/BP/manifest.json", BP, "repo-main/RP/manifest.json", RP,
                "repo-main/README.md", "x");
        assertEquals("mcaddon", r.extension);
        assertEquals(2, r.packCount);
        assertFalse(r.repack);
    }

    @Test public void barrasDeWindowsSeCorrigen() throws IOException {
        PackInspector.Result r = repacked("mcaddon", "BP\\manifest.json", BP, "RP\\manifest.json", RP);
        assertEquals(2, r.packCount);
        assertFalse(r.repack);
    }

    @Test public void mcpacksDentroDeZipSonMcaddon() throws IOException {
        byte[] bp = zip("manifest.json", BP);
        byte[] rp = zip("manifest.json", RP, "pack_icon.png", new byte[]{9});
        PackInspector.Result r = inspect("", "a.mcpack", rp, "b.mcpack", bp);
        assertEquals("mcaddon", r.extension);
        assertEquals("Espadas", r.title);
        assertTrue(r.behavior && r.resources);
        assertArrayEquals(new byte[]{9}, r.icon);
        assertFalse(r.repack);

        PackInspector.Result deep = repacked("", "x/a.mcpack", rp, "y/a.mcpack", bp);
        assertEquals(2, deep.packCount);
    }

    @Test public void zipConVariosAddonsEsColeccion() throws IOException {
        byte[] addon = zip("BP/manifest.json", BP);
        File source = file(zip("uno.mcaddon", addon, "dos.mcaddon", addon));
        PackInspector.Result r = PackInspector.inspect(source, "");
        assertEquals(PackInspector.Kind.COLLECTION, r.kind);
        assertEquals(2, r.inner.size());
        File out = folder.newFile();
        Repacker.extract(source, r.inner.get(0), out, Long.MAX_VALUE);
        assertEquals("mcaddon", PackInspector.inspect(out, "mcaddon").extension);
    }

    @Test public void mundoConPaquetesSigueSiendoMundo() throws IOException {
        PackInspector.Result r = inspect("", "level.dat", "x", "db/CURRENT", "x", "levelname.txt", "§aIsla\n",
                "behavior_packs/a/manifest.json", BP);
        assertEquals("mcworld", r.extension);
        assertEquals("Isla", r.title);
    }

    @Test public void mundoDentroDeCarpetaSeRehace() throws IOException {
        assertFalse(repacked("mcworld", "Isla/level.dat", "x", "Isla/db/CURRENT", "x").repack);
    }

    @Test public void plantillaDeMundo() throws IOException {
        PackInspector.Result r = inspect("", "level.dat", "x", "db/CURRENT", "x",
                "manifest.json", manifest("pack.name", "world_template", "[1,0,0]"),
                "texts/en_US.lang", "pack.name=Island\n", "texts/es_ES.lang", "pack.name=Isla del cielo\r\n");
        assertEquals("mctemplate", r.extension);
        assertEquals("Isla del cielo", r.title);
    }

    @Test public void nombreTraducidoYManifiestoConComentarios() throws IOException {
        String json = "\uFEFF{ // comentario\n \"header\": {\"name\":\"pack.name\",\"version\":\"2.1.0\",},\n"
                + "/* otro */ \"modules\":[{\"type\":\"script\"},],}";
        PackInspector.Result r = inspect("mcpack", "manifest.json", json,
                "texts/es_ES.lang", "\uFEFFpack.name=§l§dArc Essentials ## nota\n");
        assertEquals("Arc Essentials", r.title);
        assertEquals("2.1.0", r.version);
        assertTrue(r.behavior);
    }

    @Test public void manifiestoRotoNoLoBloquea() throws IOException {
        PackInspector.Result r = inspect("mcpack", "manifest.json", "{esto no es json");
        assertEquals(PackInspector.Problem.NONE, r.problem);
        assertNull(r.title);
    }

    @Test public void problemasReconocibles() throws IOException {
        assertEquals(PackInspector.Problem.EMPTY, PackInspector.inspect(file(new byte[0]), "mcpack").problem);
        assertEquals(PackInspector.Problem.RAR, PackInspector.inspect(file("Rar!\u001a\u0007".getBytes("ISO-8859-1")), "").problem);
        assertEquals(PackInspector.Problem.WEB_PAGE, PackInspector.inspect(file("<!DOCTYPE html><html>".getBytes("UTF-8")), "mcaddon").problem);
        assertEquals(PackInspector.Problem.NOT_ZIP, PackInspector.inspect(file("hola mundo".getBytes("UTF-8")), "").problem);
        byte[] whole = zip("manifest.json", BP);
        assertEquals(PackInspector.Problem.DAMAGED,
                PackInspector.inspect(file(java.util.Arrays.copyOf(whole, whole.length / 2)), "mcpack").problem);
        assertEquals(PackInspector.Problem.NO_PACK, inspect("", "foto.png", "x").problem);
        assertEquals(PackInspector.Problem.JAVA_EDITION, inspect("", "pack.mcmeta", "{}", "assets/a.png", "x").problem);
        assertEquals(PackInspector.Problem.JAVA_EDITION, inspect("", "m/level.dat", "x", "m/region/r.0.0.mca", "x").problem);
    }

    @Test public void rutasPeligrosasSeIgnoran() throws IOException {
        assertEquals(PackInspector.Problem.NO_PACK, inspect("", "../../manifest.json", BP).problem);
    }

    @Test(expected = Repacker.NoSpaceException.class) public void respetaElLimiteDeEspacio() throws IOException {
        File source = file(zip("a/manifest.json", BP));
        Repacker.repack(source, folder.newFile(), PackInspector.inspect(source, ""), 10);
    }

    @Test public void nombres() {
        assertEquals("Espadas_v1_2_3.mcpack", FileNames.safe("Espadas v1.2.3 (1).mcpack", "mcpack"));
        assertEquals("Anadido_magico.mcaddon", FileNames.safe("Añadido mágico.mcaddon.zip", "mcaddon"));
        assertEquals("paquete.mcworld", FileNames.safe("世界.zip", "mcworld"));
        assertEquals("mcaddon", FileNames.minecraftExtension("algo.mcaddon.zip"));
        assertEquals("mcpack", FileNames.minecraftExtension("algo.mcpack (2).zip"));
        assertEquals("", FileNames.minecraftExtension("foto.v2.png"));
        assertEquals("mcpack", FileNames.extension("X.MCPACK"));
        assertEquals("a_b.mcpack", FileNames.safe("../../a&b.mcpack", "mcpack").replace("&", "?"));
    }
}
