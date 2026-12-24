package com.arcoloria.arcloader;

import android.graphics.Bitmap;

import java.io.File;

/** Un archivo elegido por la persona, ya copiado y analizado. */
final class PackItem {
    final String id;
    /** Copia lista para Minecraft; null si el archivo no sirve. */
    File file;
    String title;
    PackInspector.Result info;
    /** Mensaje para la persona cuando el archivo no se puede instalar. */
    int errorText;
    Bitmap icon;
    boolean sent;

    PackItem(String id, String title) {
        this.id = id;
        this.title = title;
    }

    boolean isReady() {
        return file != null;
    }
}
