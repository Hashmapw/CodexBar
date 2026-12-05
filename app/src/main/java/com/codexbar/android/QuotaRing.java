package com.codexbar.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

// Smooth rounded-cap radial gauge encoding remaining quota; exact numeric text sits inside for accessibility.
final class QuotaRing extends View {
    private final double percent;
    private final boolean stale;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();

    /** {@code stale} draws the last known share in a neutral tone instead of the status colours. */
    QuotaRing(Context context, double percent, boolean stale) {
        super(context);
        this.stale = stale;
        this.percent = Math.max(0, Math.min(100, percent));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        float stroke = size * 0.082f;
        float inset = stroke * 0.85f;
        bounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
        paint.setStrokeWidth(stroke);
        paint.setColor(0x28FFFFFF);
        canvas.drawArc(bounds, 0f, 360f, false, paint);
        if (percent > 0) {
            int activeColor = stale ? 0x80FFFFFF : (percent < 10 ? 0xffFDA4AF : (percent < 25 ? 0xffFCD34D : 0xff6EE7B7));
            paint.setColor(activeColor);
            float sweep = Math.max(4f, (float) (360.0 * percent / 100.0));
            canvas.drawArc(bounds, -90f, sweep, false, paint);
        }
    }
}
