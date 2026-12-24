package com.arcoloria.arcloader;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;

/** Fondo con dos esquinas opuestas cortadas, como la talla de un cristal. */
final class CutDrawable extends Drawable {

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint facet = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final Path edge = new Path();
    private final float cut;
    private final float strokeWidth;
    private final int focusColor;
    private final int strokeColor;
    private boolean focused;

    CutDrawable(int fillColor, int facetColor, int strokeColor, int focusColor, float cut, float strokeWidth) {
        this.cut = cut;
        this.strokeWidth = strokeWidth;
        this.strokeColor = strokeColor;
        this.focusColor = focusColor;
        fill.setColor(fillColor);
        facet.setColor(facetColor);
        stroke.setStyle(Paint.Style.STROKE);
    }

    static Drawable pressable(CutDrawable content, int rippleColor) {
        CutDrawable mask = new CutDrawable(0xFFFFFFFF, 0, 0, 0, content.cut, content.strokeWidth);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    @Override
    protected void onBoundsChange(Rect b) {
        outline(shape, b.left, b.top, b.right, b.bottom, cut);
        float half = strokeWidth / 2;
        outline(edge, b.left + half, b.top + half, b.right - half, b.bottom - half, cut);
    }

    private static void outline(Path path, float l, float t, float r, float b, float cut) {
        path.reset();
        path.moveTo(l + cut, t);
        path.lineTo(r, t);
        path.lineTo(r, b - cut);
        path.lineTo(r - cut, b);
        path.lineTo(l, b);
        path.lineTo(l, t + cut);
        path.close();
    }

    @Override
    public void draw(Canvas canvas) {
        canvas.drawPath(shape, fill);
        if (facet.getColor() != 0) {
            // Cara iluminada: la luz entra por la esquina cortada.
            Rect b = getBounds();
            Path light = new Path();
            light.moveTo(b.left + cut, b.top);
            light.lineTo(b.left + cut * 1.9f, b.top);
            light.lineTo(b.left, b.top + cut * 1.9f);
            light.lineTo(b.left, b.top + cut);
            light.close();
            canvas.drawPath(light, facet);
        }
        int color = focused ? focusColor : strokeColor;
        if (color != 0) {
            stroke.setColor(color);
            stroke.setStrokeWidth(focused ? strokeWidth * 2 : strokeWidth);
            canvas.drawPath(edge, stroke);
        }
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean now = false;
        for (int value : state) if (value == android.R.attr.state_focused) now = true;
        if (now == focused) return false;
        focused = now;
        invalidateSelf();
        return true;
    }

    @Override
    public void getOutline(Outline outline) {
        outline.setEmpty();
    }

    @Override
    public void setAlpha(int alpha) {
        fill.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        fill.setColorFilter(filter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
