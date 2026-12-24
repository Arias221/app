package com.arcoloria.receptor;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;

import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Lee el archivo recibido y escribe en el registro lo que encontró. */
public final class ReceptorActivity extends Activity {

    private TextView text;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        text = new TextView(this);
        text.setTextSize(20);
        text.setPadding(60, 200, 60, 60);
        setContentView(text);
        read(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        read(intent);
    }

    private void read(Intent intent) {
        Uri uri = intent.getData();
        if (uri == null) {
            text.setText("Abierto sin archivo");
            Log.i("ARCPRUEBA", "ABIERTO");
            return;
        }
        StringBuilder names = new StringBuilder();
        try (InputStream in = getContentResolver().openInputStream(uri); ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) names.append(entry.getName()).append(';');
        } catch (Exception e) {
            names.append("ERROR ").append(e);
        }
        String line = "RECIBIDO " + uri.getLastPathSegment() + " " + names;
        text.setText(line);
        Log.i("ARCPRUEBA", line);
    }
}
