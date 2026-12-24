package com.arcoloria.arcloader;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Copia los archivos elegidos a la caché de la app, los analiza y guarda la lista.
 * El trabajo pesado va en un hilo aparte; la lista solo se toca en el hilo principal.
 */
final class PackStore {

    interface Listener {
        void onPacksChanged();
    }

    static final String FOLDER = "paquetes";
    private static final String SENT_MARK = ".enviado";
    private static final long KEEP_MS = 60L * 60 * 1000;
    /** Espacio que se deja siempre libre en el teléfono. */
    private static final long RESERVE = 50L * 1024 * 1024;
    private static final int MAX_NESTED = 20;

    private static PackStore instance;

    static PackStore get(Context context) {
        if (instance == null) instance = new PackStore(context.getApplicationContext());
        return instance;
    }

    final List<PackItem> items = new ArrayList<>();
    /** Archivos que faltan por preparar. */
    int pending;
    /** Avance del archivo actual, de 0 a 1. */
    float progress;

    private final Context context;
    private final File root;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Listener listener;
    private long lastId;
    private boolean loaded;

    private PackStore(Context context) {
        this.context = context;
        this.root = new File(context.getCacheDir(), FOLDER);
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    /**
     * @param restore true si Android cerró la app mientras se jugaba y ahora vuelve:
     *                entonces se recupera la lista que había.
     */
    void load(boolean restore) {
        if (loaded) return;
        loaded = true;
        if (restore) pending++;
        worker.execute(() -> {
            File[] folders = root.listFiles();
            if (folders == null) folders = new File[0];
            Arrays.sort(folders, Collections.reverseOrder());
            List<PackItem> found = new ArrayList<>();
            for (File folder : folders) {
                PackItem item = restore ? reload(folder) : null;
                if (item != null) {
                    found.add(item);
                } else if (System.currentTimeMillis() - folder.lastModified() > KEEP_MS) {
                    // Los recientes se dejan un rato: Minecraft podría seguir leyéndolos.
                    delete(folder);
                }
            }
            if (restore) {
                main.post(() -> {
                    items.addAll(found);
                    pending--;
                    changed();
                });
            }
        });
    }

    void add(List<Uri> uris) {
        if (uris.isEmpty()) return;
        pending += uris.size();
        progress = 0;
        changed();
        for (Uri uri : uris) {
            worker.execute(() -> {
                report(0);
                List<PackItem> ready = prepare(uri);
                main.post(() -> {
                    // Lo más reciente va arriba, a la vista.
                    items.addAll(0, ready);
                    pending--;
                    changed();
                });
            });
        }
    }

    void remove(PackItem item) {
        items.remove(item);
        changed();
        worker.execute(() -> delete(new File(root, item.id)));
    }

    void markSent(PackItem item) {
        item.sent = true;
        changed();
        worker.execute(() -> {
            try {
                new File(new File(root, item.id), SENT_MARK).createNewFile();
            } catch (IOException e) {
                // Solo sirve para recordar el estado; no pasa nada si falla.
            }
        });
    }

    interface SaveResult {
        void onSaved(boolean ok);
    }

    /** Guarda una copia corregida donde la persona haya elegido. */
    void saveCopy(PackItem item, Uri target, SaveResult result) {
        File file = item.file;
        worker.execute(() -> {
            boolean ok;
            try (InputStream in = new FileInputStream(file);
                 OutputStream out = context.getContentResolver().openOutputStream(target)) {
                ok = out != null;
                if (ok) copy(in, out, -1, Long.MAX_VALUE);
            } catch (IOException | RuntimeException e) {
                ok = false;
            }
            boolean saved = ok;
            main.post(() -> result.onSaved(saved));
        });
    }

    // --- Hilo de trabajo ---------------------------------------------------

    private List<PackItem> prepare(Uri uri) {
        String name = displayName(uri);
        PackItem item = new PackItem(newId(), FileNames.stem(name));
        List<PackItem> out = new ArrayList<>();
        File folder = new File(root, item.id);
        File raw = new File(folder, "entrada.tmp");
        try {
            if (!folder.mkdirs()) throw new IOException("No se pudo crear la carpeta");
            ContentResolver resolver = context.getContentResolver();
            try (InputStream in = resolver.openInputStream(uri); OutputStream file = new FileOutputStream(raw)) {
                if (in == null) throw new IOException("Sin datos");
                copy(in, file, size(uri), freeSpace());
            }
            classify(item, folder, raw, name, out, true);
        } catch (Repacker.NoSpaceException e) {
            fail(item, folder, R.string.error_espacio, out);
        } catch (IOException | RuntimeException e) {
            fail(item, folder, R.string.error_leer, out);
        }
        return out;
    }

    private void classify(PackItem item, File folder, File raw, String name, List<PackItem> out,
                          boolean allowNested) throws IOException {
        PackInspector.Result info = PackInspector.inspect(raw, FileNames.minecraftExtension(name));
        if (info.problem != PackInspector.Problem.NONE) {
            fail(item, folder, errorText(info.problem), out);
            return;
        }
        if (info.kind == PackInspector.Kind.COLLECTION) {
            if (!allowNested) {
                fail(item, folder, R.string.error_sin_paquete, out);
                return;
            }
            int count = Math.min(info.inner.size(), MAX_NESTED);
            for (int i = 0; i < count; i++) {
                String inner = info.inner.get(i);
                PackItem child = new PackItem(newId(), FileNames.stem(inner));
                File childFolder = new File(root, child.id);
                File childRaw = new File(childFolder, "entrada.tmp");
                try {
                    if (!childFolder.mkdirs()) throw new IOException("No se pudo crear la carpeta");
                    Repacker.extract(raw, inner, childRaw, freeSpace());
                    classify(child, childFolder, childRaw, inner, out, false);
                } catch (Repacker.NoSpaceException e) {
                    fail(child, childFolder, R.string.error_espacio, out);
                } catch (IOException | RuntimeException e) {
                    fail(child, childFolder, R.string.error_danado, out);
                }
            }
            delete(folder);
            return;
        }

        File target = new File(folder, FileNames.safe(name, info.extension));
        if (info.repack) {
            Repacker.repack(raw, target, info, freeSpace());
            raw.delete();
        } else if (!raw.renameTo(target)) {
            throw new IOException("No se pudo renombrar");
        }
        fill(item, target, info);
        out.add(item);
    }

    private PackItem reload(File folder) {
        File[] files = folder.listFiles();
        if (files == null) return null;
        for (File file : files) {
            String extension = FileNames.extension(file.getName());
            if (!FileNames.isMinecraft(extension)) continue;
            PackInspector.Result info = PackInspector.inspect(file, extension);
            if (info.problem != PackInspector.Problem.NONE) return null;
            PackItem item = new PackItem(folder.getName(), FileNames.stem(file.getName()).replace('_', ' '));
            fill(item, file, info);
            item.sent = new File(folder, SENT_MARK).exists();
            return item;
        }
        return null;
    }

    private void fill(PackItem item, File file, PackInspector.Result info) {
        item.file = file;
        item.info = info;
        if (info.title != null) item.title = info.title;
        item.icon = decodeIcon(info.icon);
        info.icon = null;
    }

    private void fail(PackItem item, File folder, int text, List<PackItem> out) {
        delete(folder);
        item.errorText = text;
        out.add(item);
    }

    private static int errorText(PackInspector.Problem problem) {
        switch (problem) {
            case EMPTY: return R.string.error_vacio;
            case RAR: return R.string.error_rar;
            case SEVEN_ZIP: return R.string.error_7z;
            case WEB_PAGE: return R.string.error_web;
            case DAMAGED: return R.string.error_danado;
            case JAVA_EDITION: return R.string.error_java;
            case NO_PACK: return R.string.error_sin_paquete;
            default: return R.string.error_no_zip;
        }
    }

    /** Lee el icono en pequeño: algunos paquetes traen imágenes enormes. */
    private static Bitmap decodeIcon(byte[] data) {
        if (data == null) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 384) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }

    private String displayName(Uri uri) {
        String name = null;
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        } catch (RuntimeException e) {
            // Hay proveedores que no responden a esta consulta.
        }
        if (name == null || name.isEmpty()) name = uri.getLastPathSegment();
        return name == null || name.isEmpty() ? "paquete" : name;
    }

    private long size(Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getLong(0);
        } catch (RuntimeException e) {
            // Sin tamaño no hay porcentaje, pero la copia funciona igual.
        }
        return -1;
    }

    private long freeSpace() {
        return Math.max(0, context.getCacheDir().getUsableSpace() - RESERVE);
    }

    private void copy(InputStream in, OutputStream out, long total, long limit) throws IOException {
        byte[] buffer = new byte[128 * 1024];
        long done = 0;
        long lastReport = 0;
        int n;
        while ((n = in.read(buffer)) > 0) {
            done += n;
            if (done > limit) throw new Repacker.NoSpaceException();
            out.write(buffer, 0, n);
            long now = System.currentTimeMillis();
            if (total > 0 && now - lastReport > 40) {
                lastReport = now;
                report(Math.min(1f, done / (float) total));
            }
        }
    }

    private void report(float value) {
        main.post(() -> {
            progress = value;
            changed();
        });
    }

    private synchronized String newId() {
        lastId = Math.max(lastId + 1, System.currentTimeMillis());
        return Long.toHexString(lastId);
    }

    private void changed() {
        if (listener != null) listener.onPacksChanged();
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }
}
