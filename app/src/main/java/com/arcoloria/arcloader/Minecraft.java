package com.arcoloria.arcloader;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Encuentra Minecraft en el teléfono, lo abre y le entrega los archivos. */
final class Minecraft {

    static final String OFFICIAL = "com.mojang.minecraftpe";
    private static final String PREFIX = "com.mojang.";
    private static final String KEY = "app_destino";

    /** Tipos con los que se prueba, del más habitual al más general. */
    private static final String[] TYPES = {"application/octet-stream", "application/zip",
            "application/x-zip-compressed", "application/x-zip", "*/*"};

    static final class App {
        final String packageName;
        final String label;

        App(String packageName, String label) {
            this.packageName = packageName;
            this.label = label;
        }
    }

    private final Context context;
    private final PackageManager packages;
    private final SharedPreferences prefs;

    Minecraft(Context context) {
        this.context = context;
        this.packages = context.getPackageManager();
        this.prefs = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE);
    }

    /** App que recibirá los archivos, o null si no hay ningún Minecraft. */
    App target() {
        String chosen = prefs.getString(KEY, null);
        if (chosen != null) {
            App app = find(chosen);
            if (app != null) return app;
        }
        App official = find(OFFICIAL);
        if (official != null) return official;
        for (App app : launchable()) {
            if (app.packageName.startsWith(PREFIX)) return app;
        }
        return null;
    }

    void choose(App app) {
        prefs.edit().putString(KEY, app.packageName).apply();
    }

    String version(App app) {
        try {
            return packages.getPackageInfo(app.packageName, 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private App find(String packageName) {
        Intent launch = packages.getLaunchIntentForPackage(packageName);
        if (launch == null) return null;
        try {
            CharSequence label = packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0));
            return new App(packageName, label.toString());
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** Apps que se pueden abrir, con las de Minecraft primero. */
    List<App> launchable() {
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<App> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        for (ResolveInfo info : packages.queryIntentActivities(intent, 0)) {
            String name = info.activityInfo.packageName;
            if (name.equals(context.getPackageName()) || seen.contains(name)) continue;
            seen.add(name);
            out.add(new App(name, info.activityInfo.applicationInfo.loadLabel(packages).toString()));
        }
        Collections.sort(out, (a, b) -> {
            int byGame = Integer.compare(rank(a), rank(b));
            return byGame != 0 ? byGame : a.label.compareToIgnoreCase(b.label);
        });
        return out;
    }

    private static int rank(App app) {
        if (app.packageName.startsWith(PREFIX)) return 0;
        String text = (app.label + " " + app.packageName).toLowerCase();
        return text.contains("minecraft") || text.contains("mcpe") ? 1 : 2;
    }

    boolean open(Activity activity, App app) {
        Intent launch = packages.getLaunchIntentForPackage(app.packageName);
        if (launch == null) return false;
        try {
            activity.startActivity(launch);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    /** Abre Minecraft con el archivo. Devuelve false si esa app no acepta el envío. */
    boolean send(Activity activity, App app, PackItem item) {
        Uri uri = PackFileProvider.uriFor(context.getPackageName(), item);
        for (String type : TYPES) {
            Intent intent = view(uri, type).setPackage(app.packageName);
            List<ResolveInfo> found = packages.queryIntentActivities(intent, 0);
            for (ResolveInfo info : found) {
                intent.setComponent(new ComponentName(info.activityInfo.packageName, info.activityInfo.name));
                if (start(activity, app, uri, intent)) return true;
            }
        }
        // Algunas versiones no anuncian que abren estos archivos, pero su pantalla principal los acepta.
        Intent launch = packages.getLaunchIntentForPackage(app.packageName);
        if (launch == null || launch.getComponent() == null) return false;
        return start(activity, app, uri, view(uri, TYPES[0]).setComponent(launch.getComponent()));
    }

    private static Intent view(Uri uri, String type) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, type);
        intent.setClipData(ClipData.newRawUri(null, uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    private boolean start(Activity activity, App app, Uri uri, Intent intent) {
        try {
            // Permiso extra: Minecraft puede leer el archivo más tarde, cuando termina de cargar.
            context.grantUriPermission(app.packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }
}
