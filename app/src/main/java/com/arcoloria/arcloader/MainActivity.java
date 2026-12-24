package com.arcoloria.arcloader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MainActivity extends Activity implements PackStore.Listener {

    private static final int PICK = 1;
    private static final int SAVE = 2;
    private static final int MAX_CONTENT_DP = 560;
    private static final String KEY_SAVING = "guardando";
    /** Abre el selector directamente en Descargas (Android 8 o superior). */
    private static final String INITIAL_URI = "android.provider.extra.INITIAL_URI";
    private static final Uri DOWNLOADS =
            Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload");

    private PackStore store;
    private Minecraft minecraft;
    private Minecraft.App target;
    private Typeface display;
    private String savingId;

    private ArcView arc;
    private TextView status;
    private View storeButton;
    private View empty;
    private LinearLayout list;
    private TextView choose;
    private TextView open;
    private LinearLayout bar;
    private ScrollView scroll;
    private View content;
    /** Lo que muestra la lista ahora; evita rehacerla en cada avance de la barra. */
    private String shownList = "";
    private boolean mainInList;
    private String newestShown;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = PackStore.get(this);
        minecraft = new Minecraft(this);
        display = Typeface.createFromAsset(getAssets(), "chakra_petch_600.ttf");
        setContentView(R.layout.pantalla);
        bindViews();
        fitSystemBars();
        adaptToWidth(getResources().getConfiguration());

        if (state != null) savingId = state.getString(KEY_SAVING);
        store.load(state != null);
        if (state == null) receive(getIntent());
    }

    private void bindViews() {
        arc = findViewByIdAs(R.id.arco);
        status = findViewByIdAs(R.id.estado);
        storeButton = findViewById(R.id.tienda);
        empty = findViewById(R.id.vacio);
        list = findViewByIdAs(R.id.lista);
        choose = findViewByIdAs(R.id.elegir);
        open = findViewByIdAs(R.id.abrir);
        bar = findViewByIdAs(R.id.barra);
        scroll = findViewByIdAs(R.id.desplazable);
        content = findViewById(R.id.contenido);
        TextView cambiar = findViewByIdAs(R.id.cambiar);
        for (TextView view : new TextView[]{findViewByIdAs(R.id.marca), findViewByIdAs(R.id.vacio_titulo),
                choose, open, cambiar, (TextView) storeButton}) {
            view.setTypeface(display);
        }

        choose.setOnClickListener(v -> pick());
        open.setOnClickListener(v -> openMinecraft());
        storeButton.setOnClickListener(v -> openStore());
        cambiar.setOnClickListener(v -> chooseTarget());
    }

    @SuppressWarnings("unchecked")
    private <T extends View> T findViewByIdAs(int id) {
        return (T) findViewById(id);
    }

    @SuppressWarnings("deprecation")
    private void fitSystemBars() {
        View root = findViewById(R.id.raiz);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
    }

    /** En pantallas anchas centra el contenido y pone los dos botones en una fila. */
    private void adaptToWidth(Configuration config) {
        boolean wide = config.screenWidthDp >= 600;
        int side = Math.max(0, dp(config.screenWidthDp - MAX_CONTENT_DP) / 2);
        content.setPadding(side, content.getPaddingTop(), side, content.getPaddingBottom());
        bar.setPadding(side + dp(16), bar.getPaddingTop(), side + dp(16), bar.getPaddingBottom());
        bar.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        for (View button : new View[]{choose, open}) {
            button.setLayoutParams(wide
                    ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1)
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        adaptToWidth(config);
    }

    @Override
    protected void onStart() {
        super.onStart();
        store.setListener(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Se busca cada vez: Minecraft pudo instalarse o actualizarse mientras tanto.
        target = minecraft.target();
        render();
    }

    @Override
    protected void onStop() {
        store.setListener(null);
        super.onStop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        receive(intent);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(KEY_SAVING, savingId);
    }

    // --- Entrada de archivos -----------------------------------------------

    /** Archivos que llegan con "Abrir con" o "Compartir". */
    @SuppressWarnings("deprecation")
    private void receive(Intent intent) {
        if (intent == null || intent.getAction() == null
                || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return;
        List<Uri> uris = new ArrayList<>();
        switch (intent.getAction()) {
            case Intent.ACTION_VIEW:
                if (intent.getData() != null) uris.add(intent.getData());
                break;
            case Intent.ACTION_SEND:
                Uri one = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if (one != null) uris.add(one);
                break;
            case Intent.ACTION_SEND_MULTIPLE:
                List<Uri> many = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (many != null) uris.addAll(many);
                break;
            default:
                break;
        }
        uris.removeAll(Collections.singleton(null));
        store.add(uris);
    }

    private void pick() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).putExtra(INITIAL_URI, DOWNLOADS);
        try {
            startActivityForResult(intent, PICK);
        } catch (ActivityNotFoundException first) {
            try {
                intent.setAction(Intent.ACTION_GET_CONTENT);
                startActivityForResult(intent, PICK);
            } catch (ActivityNotFoundException second) {
                toast(R.string.sin_selector);
            }
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request == SAVE) {
            PackItem item = byId(savingId);
            savingId = null;
            if (result == RESULT_OK && data != null && data.getData() != null && item != null) {
                store.saveCopy(item, data.getData(),
                        ok -> toast(ok ? R.string.copia_guardada : R.string.copia_error));
            }
            return;
        }
        if (request != PICK || result != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null) uris.add(uri);
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        store.add(uris);
    }

    private PackItem byId(String id) {
        for (PackItem item : store.items) if (item.id.equals(id)) return item;
        return null;
    }

    // --- Acciones ----------------------------------------------------------

    private void install(PackItem item) {
        target = minecraft.target();
        if (target == null) {
            render();
            scroll.smoothScrollTo(0, 0);
            return;
        }
        if (minecraft.send(this, target, item)) {
            arc.sweep();
            store.markSent(item);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.rechazado_titulo, target.label))
                .setMessage(R.string.rechazado_detalle)
                .setPositiveButton(R.string.guardar_copia, (d, w) -> save(item))
                .setNeutralButton(R.string.cambiar_destino, (d, w) -> chooseTarget())
                .setNegativeButton(R.string.cerrar, null)
                .show();
    }

    private void save(PackItem item) {
        savingId = item.id;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, item.file.getName())
                .putExtra(INITIAL_URI, DOWNLOADS);
        try {
            startActivityForResult(intent, SAVE);
        } catch (ActivityNotFoundException e) {
            toast(R.string.sin_selector);
        }
    }

    private void openMinecraft() {
        target = minecraft.target();
        if (target == null) {
            openStore();
        } else if (!minecraft.open(this, target)) {
            toast(R.string.no_abre);
        }
    }

    private void openStore() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + Minecraft.OFFICIAL)));
        } catch (ActivityNotFoundException e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=" + Minecraft.OFFICIAL)));
            } catch (ActivityNotFoundException none) {
                toast(R.string.no_abre);
            }
        }
    }

    private void chooseTarget() {
        List<Minecraft.App> apps = minecraft.launchable();
        String[] labels = new String[apps.size()];
        int current = -1;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = apps.get(i).label;
            if (target != null && target.packageName.equals(apps.get(i).packageName)) current = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.cambiar_titulo)
                .setSingleChoiceItems(labels, current, (dialog, which) -> {
                    minecraft.choose(apps.get(which));
                    target = minecraft.target();
                    dialog.dismiss();
                    render();
                })
                .setNegativeButton(R.string.cerrar, null)
                .show();
    }

    // --- Pantalla ----------------------------------------------------------

    @Override
    public void onPacksChanged() {
        render();
    }

    private void render() {
        boolean busy = store.pending > 0;
        boolean hasItems = !store.items.isEmpty();

        if (busy) {
            setStatus(store.pending == 1 ? getString(R.string.estado_preparando)
                    : getString(R.string.estado_preparando_varios, store.pending), R.color.texto);
        } else if (target == null) {
            setStatus(getString(R.string.estado_falta), R.color.aviso);
        } else {
            String version = minecraft.version(target);
            setStatus(version == null ? getString(R.string.estado_listo, target.label)
                    : getString(R.string.estado_listo_version, target.label, version), R.color.bien);
        }
        arc.setLight(busy ? store.progress : 1f, busy ? 120 : 600);

        show(storeButton, target == null && !busy);
        show(empty, !hasItems && !busy);
        open.setVisibility(target == null ? View.GONE : View.VISIBLE);
        choose.setText(hasItems ? R.string.elegir_otro : R.string.elegir);

        boolean mainUsed = renderList();
        // Solo un botón va relleno: el siguiente paso.
        style(choose, !mainUsed);
        style(open, false);
    }

    /** Solo cambia el texto si es distinto, para que el lector de pantalla no lo repita. */
    private void setStatus(String text, int color) {
        if (text.contentEquals(status.getText())) return;
        status.setText(text);
        status.setTextColor(color(color));
    }

    /** @return true si la lista ya contiene el botón principal */
    private boolean renderList() {
        StringBuilder key = new StringBuilder().append(target != null);
        for (PackItem item : store.items) key.append('|').append(item.id).append(item.sent);
        if (key.toString().equals(shownList)) return mainInList;
        shownList = key.toString();
        String newest = store.items.isEmpty() ? null : store.items.get(0).id;
        if (newest != null && !newest.equals(newestShown)) scroll.smoothScrollTo(0, 0);
        newestShown = newest;

        list.removeAllViews();
        boolean mainUsed = false;
        for (PackItem item : store.items) {
            View view = LayoutInflater.from(this).inflate(R.layout.paquete, list, false);
            view.setBackground(new CutDrawable(color(R.color.superficie), color(R.color.veta_oscura),
                    color(R.color.roca), 0, dp(16), dp(1)));
            boolean main = item.isReady() && !item.sent && !mainUsed && target != null;
            mainUsed |= main;
            fillItem(view, item, main);
            list.addView(view);
        }
        mainInList = mainUsed;
        return mainUsed;
    }

    private void fillItem(View view, PackItem item, boolean main) {
        ImageView icon = (ImageView) view.findViewById(R.id.icono);
        TextView title = (TextView) view.findViewById(R.id.titulo);
        TextView type = (TextView) view.findViewById(R.id.tipo);
        TextView detail = (TextView) view.findViewById(R.id.detalle);
        TextView notice = (TextView) view.findViewById(R.id.aviso);
        TextView install = (TextView) view.findViewById(R.id.instalar);
        TextView save = (TextView) view.findViewById(R.id.guardar);
        TextView remove = (TextView) view.findViewById(R.id.quitar);

        title.setTypeface(display);
        install.setTypeface(display);
        save.setTypeface(display);
        remove.setTypeface(display);
        title.setText(item.title);
        remove.setContentDescription(getString(R.string.quitar_descripcion, item.title));
        remove.setOnClickListener(v -> store.remove(item));

        boolean ready = item.isReady();
        show(icon, ready);
        show(type, ready);
        show(detail, ready);
        show(install, ready);
        show(save, ready && item.sent);
        show(notice, !ready || item.sent);
        show(view.findViewById(R.id.ayuda), ready && item.sent);

        if (!ready) {
            notice.setText(item.errorText);
            notice.setTypeface(Typeface.DEFAULT);
            notice.setTextColor(color(R.color.error));
            return;
        }
        if (item.icon != null) {
            icon.setImageBitmap(item.icon);
        } else {
            icon.setImageResource(R.drawable.cristal);
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setBackgroundColor(color(R.color.roca));
        }
        type.setText(typeText(item.info));
        String size = Formatter.formatShortFileSize(this, item.file.length());
        detail.setText(item.info.version == null ? size
                : getString(R.string.detalle_version, item.info.version, size));
        notice.setText(R.string.enviado);
        notice.setTextColor(color(R.color.bien));
        install.setText(item.sent ? R.string.instalar_otra_vez : R.string.instalar);
        install.setOnClickListener(v -> install(item));
        style(install, main);
        save.setOnClickListener(v -> save(item));
    }

    private String typeText(PackInspector.Result info) {
        switch (info.kind) {
            case WORLD: return getString(R.string.tipo_mundo);
            case TEMPLATE: return getString(R.string.tipo_plantilla);
            default: break;
        }
        if (info.packCount > 2) return getString(R.string.tipo_varios, info.packCount);
        if (info.behavior && info.resources) return getString(R.string.tipo_addon);
        if (info.behavior) return getString(R.string.tipo_comportamiento);
        if (info.resources) return getString(R.string.tipo_texturas);
        if (info.skins) return getString(R.string.tipo_skins);
        return getString(R.string.tipo_paquete);
    }

    private void style(TextView button, boolean main) {
        // Rehacer el fondo en cada avance cortaría el efecto al tocar.
        if (Boolean.valueOf(main).equals(button.getTag())) return;
        button.setTag(main);
        CutDrawable shape = main
                ? new CutDrawable(color(R.color.amatista), color(R.color.amatista_luz), 0,
                        color(R.color.texto), dp(14), dp(2))
                : new CutDrawable(0x00000000, 0, color(R.color.veta_clara), color(R.color.texto), dp(14), dp(1.5f));
        button.setBackground(CutDrawable.pressable(shape, main ? 0x40181029 : 0x40B794FF));
        button.setTextColor(color(main ? R.color.sobre_amatista : R.color.texto));
    }

    @SuppressWarnings("deprecation")
    private int color(int id) {
        return Build.VERSION.SDK_INT >= 23 ? getColor(id) : getResources().getColor(id);
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static void show(View view, boolean visible) {
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void toast(int text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
