package com.arcoloria.arcloader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/** La geoda en arco. Sus cristales se encienden de izquierda a derecha según el avance. */
public final class ArcView extends View {

    private static final float RIM = 1.12f;
    private static final float MAX_WIDTH_DP = 440;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path rim = new Path();
    private final RectF outerBand = new RectF();
    private final RectF innerBand = new RectF();
    private final RectF cavity = new RectF();
    private List<ArcGeometry.Crystal> crystals = new ArrayList<>();
    private Path[] faces = new Path[0];
    private float radius;
    private float light = 1f;
    private float target = 1f;
    private ValueAnimator animator;

    public ArcView(Context context, AttributeSet attrs) {
        super(context, attrs);
        band.setStyle(Paint.Style.STROKE);
        fill.setStyle(Paint.Style.FILL_AND_STROKE);
        fill.setStrokeJoin(Paint.Join.ROUND);
        fill.setStrokeWidth(1f);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** @param value 0 todo apagado, 1 todo encendido */
    void setLight(float value, long duration) {
        if (value == target) return;
        target = value;
        if (animator != null) animator.cancel();
        if (duration == 0 || !motionAllowed()) {
            light = value;
            invalidate();
            return;
        }
        animator = ValueAnimator.ofFloat(light, value);
        animator.setDuration(duration);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> {
            light = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    /** Recorre el arco una vez, como respuesta a "Instalar". */
    void sweep() {
        if (!motionAllowed()) return;
        target = -1f;
        light = 0f;
        setLight(1f, 900);
    }

    private boolean motionAllowed() {
        return Settings.Global.getFloat(getContext().getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int max = Math.round(MAX_WIDTH_DP * getResources().getDisplayMetrics().density);
        int width = Math.min(MeasureSpec.getSize(widthSpec), max);
        setMeasuredDimension(width, Math.round(width / 2f));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float cx = w / 2f;
        float cy = h;
        radius = w / 2f / RIM;
        crystals = ArcGeometry.build(cx, cy, radius, 15, 11);
        faces = new Path[crystals.size() * 6];
        for (int i = 0; i < faces.length; i++) {
            faces[i] = path(new Path(), crystals.get(i / 6).faces[i % 6]);
        }
        path(rim, ArcGeometry.rim(cx, cy, radius * 0.985f, radius * RIM, 38, 5));
        float a = radius * 1.055f;
        float b = radius * 1.022f;
        outerBand.set(cx - a, cy - a, cx + a, cy + a);
        innerBand.set(cx - b, cy - b, cx + b, cy + b);
        cavity.set(cx - radius, cy - radius, cx + radius, cy + radius);
        // Sombra violeta en la raíz de los cristales, para que salgan de la roca.
        shade.setShader(new RadialGradient(cx, cy, radius,
                new int[]{0x00211143, 0x00211143, 0xB0211143}, new float[]{0f, 0.80f, 1f}, Shader.TileMode.CLAMP));
    }

    private static Path path(Path out, float[] points) {
        out.reset();
        out.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) out.lineTo(points[i], points[i + 1]);
        out.close();
        return out;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        for (int i = 0; i < crystals.size(); i++) {
            ArcGeometry.Crystal crystal = crystals.get(i);
            float on = (light * 1.12f - crystal.order) / 0.12f;
            for (int f = 0; f < 6; f++) {
                fill.setColor(ArcGeometry.color(crystal, f, on));
                canvas.drawPath(faces[i * 6 + f], fill);
            }
        }
        canvas.drawArc(cavity, 180, 180, true, shade);
        fill.setColor(getContext().getResources().getColor(R.color.roca));
        canvas.drawPath(rim, fill);
        band.setStrokeWidth(radius * 0.022f);
        band.setColor(getContext().getResources().getColor(R.color.veta_oscura));
        canvas.drawArc(outerBand, 180, 180, false, band);
        band.setStrokeWidth(radius * 0.010f);
        band.setColor(getContext().getResources().getColor(R.color.veta_clara));
        canvas.drawArc(innerBand, 180, 180, false, band);
    }
}
