package com.codexbar.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Aquamorphic luminous radial gauge encoding remaining quota with smooth gradient arc and glowing tip.
 */
final class QuotaRing extends View {
    private final double percent;
    private final boolean stale;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private int cachedW, cachedH;

    QuotaRing(Context context, double percent, boolean stale) {
        super(context);
        this.stale = stale;
        this.percent = Math.max(0, Math.min(100, percent));
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float size = Math.min(w, h);
        float stroke = size * 0.088f;
        float inset = stroke * 0.95f;
        bounds.set(inset, inset, w - inset, h - inset);

        trackPaint.setStrokeWidth(stroke);
        trackPaint.setColor(0x22FFFFFF);
        canvas.drawArc(bounds, 0f, 360f, false, trackPaint);

        if (percent <= 0) return;
        arcPaint.setStrokeWidth(stroke);
        if (w != cachedW || h != cachedH) {
            cachedW = w;
            cachedH = h;
            if (stale) {
                arcPaint.setShader(null);
                arcPaint.setColor(0x78FFFFFF);
            } else {
                int c0, c1;
                if (percent < 10) {
                    c0 = 0xffFF5C77;
                    c1 = 0xffFDA4AF;
                } else if (percent < 25) {
                    c0 = 0xffF59E0B;
                    c1 = 0xffFDE047;
                } else {
                    c0 = 0xff2EE59D;
                    c1 = 0xff60C5FF;
                }
                arcPaint.setShader(new LinearGradient(0, 0, w, h, c0, c1, Shader.TileMode.CLAMP));
            }
        }
        float sweep = Math.max(5f, (float) (360.0 * percent / 100.0));
        canvas.drawArc(bounds, -90f, sweep, false, arcPaint);

        if (!stale && percent > 3 && percent < 98) {
            double rad = Math.toRadians(-90.0 + sweep);
            float cx = bounds.centerX() + (bounds.width() / 2f) * (float) Math.cos(rad);
            float cy = bounds.centerY() + (bounds.height() / 2f) * (float) Math.sin(rad);
            dotPaint.setColor(0x55FFFFFF);
            canvas.drawCircle(cx, cy, stroke * 0.62f, dotPaint);
            dotPaint.setColor(0xFFFFFFFF);
            canvas.drawCircle(cx, cy, stroke * 0.28f, dotPaint);
        }
    }
}
