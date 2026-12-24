package com.arcoloria.arcloader;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Nombres de archivo que Minecraft y Android entienden sin problemas. */
final class FileNames {

    private static final List<String> MINECRAFT = Arrays.asList("mcpack", "mcaddon", "mcworld", "mctemplate");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    /** "(1)" o " - copia" que añaden los navegadores y gestores de archivos al repetir descargas. */
    private static final Pattern COPY_SUFFIX = Pattern.compile("\\s*\\(\\d{1,3}\\)$");

    private FileNames() { }

    static boolean isMinecraft(String extension) {
        return MINECRAFT.contains(extension);
    }

    static String extension(String name) {
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        int dot = name.lastIndexOf('.');
        return dot <= slash ? "" : COPY_SUFFIX.matcher(name.substring(dot + 1)).replaceAll("").toLowerCase(Locale.ROOT);
    }

    /** Extensión de Minecraft más cercana al final: "x.mcaddon.zip" da "mcaddon". */
    static String minecraftExtension(String name) {
        String rest = name;
        for (int i = 0; i < 3; i++) {
            String ext = extension(rest);
            if (isMinecraft(ext)) return ext;
            int dot = rest.lastIndexOf('.');
            if (dot <= 0) break;
            rest = rest.substring(0, dot);
        }
        return "";
    }

    /** Nombre sin las extensiones conocidas ni los "(1)" del final, para mostrarlo. */
    static String stem(String name) {
        String out = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        while (true) {
            String next = COPY_SUFFIX.matcher(out).replaceAll("").trim();
            String ext = extension(next);
            if (isMinecraft(ext) || ext.equals("zip") || ext.equals("bin")) {
                next = next.substring(0, next.lastIndexOf('.'));
            }
            if (next.equals(out) || next.isEmpty()) return out;
            out = next;
        }
    }

    /**
     * Nombre seguro. Lleva un solo punto: los filtros de Android fallan
     * con nombres como "Addon v1.2.3.mcpack".
     */
    static String safe(String name, String extension) {
        String base = MARKS.matcher(Normalizer.normalize(stem(name), Normalizer.Form.NFD)).replaceAll("");
        base = base.replaceAll("[^A-Za-z0-9-]+", "_").replaceAll("^[_-]+|[_-]+$", "");
        if (base.length() > 60) base = base.substring(0, 60);
        if (base.isEmpty()) base = "paquete";
        return base + "." + extension;
    }
}
