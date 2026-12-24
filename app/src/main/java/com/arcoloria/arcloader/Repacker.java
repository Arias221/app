package com.arcoloria.arcloader;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Rehace un ZIP mal empaquetado dejando cada paquete donde Minecraft lo busca. */
final class Repacker {

    private Repacker() { }

    static void repack(File source, File target, PackInspector.Result info, long maxBytes) throws IOException {
        Map<String, String> moves = new HashMap<>();
        Set<String> used = PackInspector.newNameSet();
        boolean addon = info.kind == PackInspector.Kind.ADDON;
        for (String root : info.roots) {
            if (!addon) {
                moves.put(root, "");
                continue;
            }
            String folder = root.isEmpty() ? "paquete" : PackInspector.baseName(root.substring(0, root.length() - 1));
            moves.put(root, PackInspector.unique(folder, used) + "/");
        }
        Map<String, String> files = new HashMap<>();
        for (String name : info.inner) {
            files.put(name, PackInspector.unique(PackInspector.baseName(name), used));
        }

        long written = 0;
        byte[] buffer = new byte[64 * 1024];
        try (ZipFile zip = new ZipFile(source);
             ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {
            out.setLevel(Deflater.BEST_SPEED);
            Set<String> added = PackInspector.newNameSet();
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                String name = PackInspector.cleanPath(entry.getName());
                if (entry.isDirectory() || name.endsWith("/") || PackInspector.isJunk(name)) continue;
                String moved = destination(name, moves, files);
                if (moved == null || !added.add(moved)) continue;
                out.putNextEntry(new ZipEntry(moved));
                try (InputStream in = zip.getInputStream(entry)) {
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        written += n;
                        if (written > maxBytes) throw new NoSpaceException();
                        out.write(buffer, 0, n);
                    }
                }
                out.closeEntry();
            }
        }
    }

    private static String destination(String name, Map<String, String> moves, Map<String, String> files) {
        String file = files.get(name);
        if (file != null) return file;
        for (Map.Entry<String, String> move : moves.entrySet()) {
            if (name.startsWith(move.getKey())) return move.getValue() + name.substring(move.getKey().length());
        }
        return null;
    }

    /** Saca un archivo del ZIP tal cual. */
    static void extract(File source, String wanted, File target, long maxBytes) throws IOException {
        try (ZipFile zip = new ZipFile(source)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                if (!PackInspector.cleanPath(entry.getName()).equals(wanted)) continue;
                try (InputStream in = zip.getInputStream(entry); OutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[64 * 1024];
                    long written = 0;
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        written += n;
                        if (written > maxBytes) throw new NoSpaceException();
                        out.write(buffer, 0, n);
                    }
                }
                return;
            }
        }
        throw new IOException("No está en el ZIP: " + wanted);
    }

    static final class NoSpaceException extends IOException {
        NoSpaceException() {
            super("Falta espacio");
        }
    }
}
