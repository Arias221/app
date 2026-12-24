package com.arcoloria.arcloader;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Mira el contenido real del archivo para saber qué es, sin fiarse del nombre.
 * No depende de Android, así que se prueba en el ordenador.
 */
final class PackInspector {

    enum Kind { PACK, ADDON, WORLD, TEMPLATE, COLLECTION }

    enum Problem { NONE, EMPTY, RAR, SEVEN_ZIP, WEB_PAGE, NOT_ZIP, DAMAGED, JAVA_EDITION, NO_PACK }

    static final class Result {
        Problem problem = Problem.NONE;
        Kind kind;
        /** Extensión que Minecraft espera, sin punto. */
        String extension;
        String title;
        String version;
        boolean behavior;
        boolean resources;
        boolean skins;
        int packCount;
        byte[] icon;
        /** Hay que rehacer el ZIP porque las carpetas no están donde Minecraft las busca. */
        boolean repack;
        /** Carpetas con paquetes dentro del ZIP ("" es la raíz). */
        final List<String> roots = new ArrayList<>();
        /** Archivos .mcpack, .mcaddon, etc. guardados dentro del ZIP. */
        final List<String> inner = new ArrayList<>();

        static Result fail(Problem problem) {
            Result result = new Result();
            result.problem = problem;
            return result;
        }
    }

    private static final int MAX_TEXT = 1024 * 1024;
    private static final int MAX_ICON = 4 * 1024 * 1024;
    private static final long MAX_INNER_SCAN = 96L * 1024 * 1024;
    private static final String[] LANGS = {"es_ES", "es_MX", "en_US", "en_GB"};
    private static final Pattern TRAILING_COMMA = Pattern.compile(",(\\s*[}\\]])");
    private static final Pattern FORMAT_CODE = Pattern.compile("§.");

    private PackInspector() { }

    static Result inspect(File file, String originalExtension) {
        Problem problem = checkHeader(file);
        if (problem != Problem.NONE) {
            return Result.fail(problem);
        }
        try (ZipFile zip = new ZipFile(file)) {
            return inspectZip(zip, originalExtension);
        } catch (IOException | IllegalArgumentException e) {
            return Result.fail(Problem.DAMAGED);
        }
    }

    private static Problem checkHeader(File file) {
        byte[] head = new byte[64];
        int read = 0;
        try (InputStream in = new FileInputStream(file)) {
            int n;
            while (read < head.length && (n = in.read(head, read, head.length - read)) > 0) {
                read += n;
            }
        } catch (IOException e) {
            return Problem.DAMAGED;
        }
        if (read == 0) return Problem.EMPTY;
        if (read >= 4 && head[0] == 'P' && head[1] == 'K') return Problem.NONE;
        if (read >= 4 && head[0] == 'R' && head[1] == 'a' && head[2] == 'r' && head[3] == '!') return Problem.RAR;
        if (read >= 4 && head[0] == '7' && head[1] == 'z' && (head[2] & 255) == 0xBC) return Problem.SEVEN_ZIP;
        String text = new String(head, 0, read, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
        if (text.startsWith("<!doctype") || text.startsWith("<html") || text.startsWith("<head")) {
            return Problem.WEB_PAGE;
        }
        return Problem.NOT_ZIP;
    }

    private static Result inspectZip(ZipFile zip, String originalExtension) {
        Map<String, ZipEntry> entries = new HashMap<>();
        boolean backslashes = false;
        for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
            ZipEntry entry = e.nextElement();
            String name = entry.getName();
            if (name.indexOf('\\') >= 0) backslashes = true;
            name = cleanPath(name);
            if (!entry.isDirectory() && !name.endsWith("/") && !isJunk(name)) {
                entries.put(name, entry);
            }
        }

        List<String> names = new ArrayList<>(entries.keySet());
        Collections.sort(names, (a, b) -> {
            int byDepth = Integer.compare(depth(a), depth(b));
            return byDepth != 0 ? byDepth : a.compareTo(b);
        });

        Result result = new Result();
        String worldRoot = null;
        boolean javaEdition = false;
        List<String> zips = new ArrayList<>();
        for (String name : names) {
            String base = baseName(name);
            String root = parent(name);
            if (base.equalsIgnoreCase("manifest.json")) {
                if (!insideAny(root, result.roots)) result.roots.add(root);
            } else if (base.equals("level.dat") && worldRoot == null) {
                if (hasChild(names, root, "db/")) worldRoot = root;
                else if (hasChild(names, root, "region/")) javaEdition = true;
            } else if (base.equals("pack.mcmeta") || base.equals("fabric.mod.json")
                    || base.equals("mods.toml") || base.equals("neoforge.mods.toml")) {
                javaEdition = true;
            } else {
                String ext = FileNames.extension(name);
                if (FileNames.isMinecraft(ext)) result.inner.add(name);
                else if (ext.equals("zip")) zips.add(name);
            }
        }

        if (worldRoot != null) {
            return world(zip, entries, worldRoot, backslashes, result);
        }
        if (!result.roots.isEmpty()) {
            return packs(zip, entries, originalExtension, backslashes, result);
        }
        if (result.inner.isEmpty()) {
            result.inner.addAll(zips);
        }
        if (!result.inner.isEmpty()) {
            return nested(zip, entries, backslashes, result);
        }
        return Result.fail(javaEdition ? Problem.JAVA_EDITION : Problem.NO_PACK);
    }

    private static Result world(ZipFile zip, Map<String, ZipEntry> entries, String root,
                                boolean backslashes, Result result) {
        result.roots.clear();
        result.roots.add(root);
        result.inner.clear();
        ZipEntry manifest = entries.get(root + "manifest.json");
        boolean template = false;
        if (manifest != null) {
            Manifest data = readManifest(zip, entries, root, manifest);
            template = data.template;
            result.title = data.name;
            result.version = data.version;
        }
        result.kind = template ? Kind.TEMPLATE : Kind.WORLD;
        result.extension = template ? "mctemplate" : "mcworld";
        String levelName = clean(text(zip, entries.get(root + "levelname.txt")));
        if (!template || result.title == null) result.title = levelName;
        result.icon = bytes(zip, first(entries, root + "world_icon.jpeg", root + "world_icon.jpg",
                root + "world_icon.png"), MAX_ICON);
        result.packCount = 1;
        result.repack = !root.isEmpty() || backslashes;
        return result;
    }

    private static Result packs(ZipFile zip, Map<String, ZipEntry> entries, String originalExtension,
                                boolean backslashes, Result result) {
        String fallback = null;
        String behaviorName = null;
        for (String root : result.roots) {
            ZipEntry entry = first(entries, root + "manifest.json");
            if (entry == null) entry = ignoreCase(entries, root + "manifest.json");
            Manifest data = readManifest(zip, entries, root, entry);
            merge(result, data);
            if (fallback == null) fallback = data.name;
            if (behaviorName == null && data.behavior) behaviorName = data.name;
            if (result.version == null) result.version = data.version;
            if (result.icon == null || data.behavior) {
                byte[] icon = bytes(zip, entries.get(root + "pack_icon.png"), MAX_ICON);
                if (icon != null) result.icon = icon;
            }
        }
        result.title = behaviorName != null ? behaviorName : fallback;

        // Los .mcpack que acompañan a carpetas sueltas también cuentan como paquetes.
        for (int i = result.inner.size() - 1; i >= 0; i--) {
            if (insideAny(parent(result.inner.get(i)), result.roots)
                    || !FileNames.extension(result.inner.get(i)).equals("mcpack")) {
                result.inner.remove(i);
            }
        }
        result.packCount = result.roots.size() + result.inner.size();

        if (result.packCount == 1) {
            String root = result.roots.get(0);
            boolean asAddon = "mcaddon".equals(originalExtension) && depth(root) == 1;
            result.kind = asAddon ? Kind.ADDON : Kind.PACK;
            result.extension = asAddon ? "mcaddon" : "mcpack";
            result.repack = backslashes || (!asAddon && !root.isEmpty());
        } else {
            result.kind = Kind.ADDON;
            result.extension = "mcaddon";
            result.repack = backslashes;
            for (String root : result.roots) if (depth(root) != 1) result.repack = true;
            for (String name : result.inner) if (depth(name) != 0) result.repack = true;
        }
        return result;
    }

    private static Result nested(ZipFile zip, Map<String, ZipEntry> entries,
                                 boolean backslashes, Result result) {
        boolean onlyPacks = true;
        for (String name : result.inner) {
            if (!FileNames.extension(name).equals("mcpack")) onlyPacks = false;
        }
        result.packCount = result.inner.size();
        if (!onlyPacks || result.inner.size() == 1) {
            result.kind = Kind.COLLECTION;
            return result;
        }
        result.kind = Kind.ADDON;
        result.extension = "mcaddon";
        result.repack = backslashes;
        String fallback = null;
        String behaviorName = null;
        for (String name : result.inner) {
            if (depth(name) != 0) result.repack = true;
            Manifest data = scanInner(zip, entries.get(name));
            if (data == null) continue;
            merge(result, data);
            if (fallback == null) fallback = data.name;
            if (behaviorName == null && data.behavior) behaviorName = data.name;
            if (result.version == null) result.version = data.version;
            if (data.icon != null && (result.icon == null || data.behavior)) result.icon = data.icon;
        }
        result.title = behaviorName != null ? behaviorName : fallback;
        return result;
    }

    // --- Manifiestos -------------------------------------------------------

    private static final class Manifest {
        String name;
        String version;
        boolean behavior;
        boolean resources;
        boolean skins;
        boolean template;
        byte[] icon;
    }

    private static void merge(Result result, Manifest data) {
        result.behavior |= data.behavior;
        result.resources |= data.resources;
        result.skins |= data.skins;
    }

    private static Manifest readManifest(ZipFile zip, Map<String, ZipEntry> entries, String root, ZipEntry entry) {
        Map<String, String> langs = new HashMap<>();
        for (String lang : LANGS) {
            ZipEntry file = entries.get(root + "texts/" + lang + ".lang");
            if (file != null) langs.put(lang, text(zip, file));
        }
        return parseManifest(text(zip, entry), langs);
    }

    /** Lee el manifiesto de un .mcpack que está dentro de otro archivo, sin extraerlo. */
    private static Manifest scanInner(ZipFile zip, ZipEntry entry) {
        if (entry == null || entry.getSize() > MAX_INNER_SCAN) return null;
        String json = null;
        int jsonDepth = Integer.MAX_VALUE;
        byte[] icon = null;
        Map<String, String> langs = new HashMap<>();
        try (ZipInputStream in = new ZipInputStream(zip.getInputStream(entry))) {
            ZipEntry item;
            while ((item = in.getNextEntry()) != null) {
                String name = cleanPath(item.getName());
                String base = baseName(name);
                if (base.equals("manifest.json") && depth(name) < jsonDepth) {
                    jsonDepth = depth(name);
                    byte[] data = readLimited(in, MAX_TEXT);
                    json = data == null ? null : new String(data, StandardCharsets.UTF_8);
                } else if (base.equals("pack_icon.png") && icon == null) {
                    icon = readLimited(in, MAX_ICON);
                } else if (base.endsWith(".lang")) {
                    for (String lang : LANGS) {
                        if (base.equals(lang + ".lang")) {
                            byte[] data = readLimited(in, MAX_TEXT);
                            if (data != null) langs.put(lang, new String(data, StandardCharsets.UTF_8));
                        }
                    }
                }
            }
        } catch (IOException | IllegalArgumentException e) {
            // Con lo leído hasta aquí basta: solo sirve para mostrar el nombre.
        }
        Manifest data = parseManifest(json, langs);
        data.icon = icon;
        return data;
    }

    private static Manifest parseManifest(String json, Map<String, String> langs) {
        Manifest out = new Manifest();
        if (json == null) return out;
        try {
            JSONObject root = new JSONObject(TRAILING_COMMA.matcher(stripBom(json)).replaceAll("$1"));
            JSONObject header = root.optJSONObject("header");
            if (header != null) {
                out.name = clean(translate(header.optString("name", ""), langs));
                out.version = version(header.opt("version"));
            }
            JSONArray modules = root.optJSONArray("modules");
            for (int i = 0; modules != null && i < modules.length(); i++) {
                JSONObject module = modules.optJSONObject(i);
                String type = module == null ? "" : module.optString("type", "");
                switch (type) {
                    case "data":
                    case "script":
                    case "javascript":
                        out.behavior = true;
                        break;
                    case "resources":
                    case "client_data":
                        out.resources = true;
                        break;
                    case "skin_pack":
                        out.skins = true;
                        break;
                    case "world_template":
                        out.template = true;
                        break;
                    default:
                        break;
                }
            }
        } catch (JSONException e) {
            // Un manifiesto raro no impide enviarlo: Minecraft dirá si lo acepta.
        }
        return out;
    }

    private static String translate(String name, Map<String, String> langs) {
        if (name.isEmpty() || name.indexOf(' ') >= 0) return name;
        for (String lang : LANGS) {
            String file = langs.get(lang);
            if (file == null) continue;
            Matcher matcher = Pattern.compile("(?m)^\\uFEFF?" + Pattern.quote(name) + "=(.*)$").matcher(file);
            if (matcher.find()) {
                String value = matcher.group(1);
                int comment = value.indexOf("##");
                return comment > 0 ? value.substring(0, comment) : value;
            }
        }
        return name;
    }

    private static String version(Object value) {
        if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < array.length() && i < 4; i++) {
                if (i > 0) out.append('.');
                out.append(array.opt(i));
            }
            return out.length() == 0 ? null : out.toString();
        }
        return value instanceof String && !((String) value).isEmpty() ? (String) value : null;
    }

    /** Quita los códigos de color (§a, §l...) y los espacios sobrantes. */
    private static String clean(String text) {
        if (text == null) return null;
        String out = FORMAT_CODE.matcher(stripBom(text)).replaceAll("").replaceAll("\\s+", " ").trim();
        if (out.length() > 120) out = out.substring(0, 120).trim();
        return out.isEmpty() ? null : out;
    }

    private static String stripBom(String text) {
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    // --- Rutas dentro del ZIP ----------------------------------------------

    static String cleanPath(String name) {
        String out = name.replace('\\', '/');
        while (out.startsWith("./")) out = out.substring(2);
        while (out.startsWith("/")) out = out.substring(1);
        return out;
    }

    static boolean isJunk(String name) {
        return name.startsWith("__MACOSX/") || name.contains("/__MACOSX/") || baseName(name).startsWith("._")
                || ("/" + name + "/").contains("/../");
    }

    static String baseName(String name) {
        return name.substring(name.lastIndexOf('/') + 1);
    }

    /** Carpeta que contiene la entrada, con la barra final; "" si está en la raíz. */
    static String parent(String name) {
        return name.substring(0, name.lastIndexOf('/') + 1);
    }

    static int depth(String name) {
        int out = 0;
        for (int i = 0; i < name.length(); i++) if (name.charAt(i) == '/') out++;
        return out;
    }

    private static boolean insideAny(String folder, List<String> roots) {
        for (String root : roots) if (folder.startsWith(root)) return true;
        return false;
    }

    private static boolean hasChild(List<String> names, String root, String child) {
        for (String name : names) if (name.startsWith(root + child)) return true;
        return false;
    }

    private static ZipEntry first(Map<String, ZipEntry> entries, String... names) {
        for (String name : names) {
            ZipEntry entry = entries.get(name);
            if (entry != null) return entry;
        }
        return null;
    }

    private static ZipEntry ignoreCase(Map<String, ZipEntry> entries, String wanted) {
        for (Map.Entry<String, ZipEntry> entry : entries.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(wanted)) return entry.getValue();
        }
        return null;
    }

    // --- Lectura -----------------------------------------------------------

    private static String text(ZipFile zip, ZipEntry entry) {
        byte[] data = bytes(zip, entry, MAX_TEXT);
        return data == null ? null : new String(data, StandardCharsets.UTF_8);
    }

    private static byte[] bytes(ZipFile zip, ZipEntry entry, int limit) {
        if (entry == null) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            return readLimited(in, limit);
        } catch (IOException e) {
            return null;
        }
    }

    /** Devuelve null si pasa del límite, para no llenar la memoria con un archivo trampa. */
    private static byte[] readLimited(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int n;
        while ((n = in.read(buffer)) > 0) {
            if (out.size() + n > limit) return null;
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    /** Nombre que aún no se haya usado en el primer nivel del ZIP; conserva la extensión. */
    static String unique(String name, Set<String> used) {
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        String out = name;
        int i = 2;
        while (!used.add(out.toLowerCase(Locale.ROOT))) out = stem + "_" + i++ + extension;
        return out;
    }

    static Set<String> newNameSet() {
        return new LinkedHashSet<>();
    }
}
