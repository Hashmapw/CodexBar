package com.codexbar.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

// The 40 segments encode the remaining fraction. Exact values live in accessible text above the dial.
final class QuotaRing extends View {
    private final double percent;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();

    QuotaRing(Context context, double percent) {
        super(context);
        this.percent = percent;
        paint.setStyle(Paint.Style.STROKE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight());
        float inset = size * 0.065f;
        bounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
        paint.setStrokeWidth(size * 0.065f);
        for (int i = 0; i < 40; i++) {
            paint.setColor(0xff544968);
            canvas.drawArc(bounds, -90 + 9 * i, 6.7f, false, paint);
            float fill = (float) Math.max(0, Math.min(1, percent * 0.4 - i));
            if (fill > 0) {
                paint.setColor(0xffdfc5ff);
                canvas.drawArc(bounds, -90 + 9 * i, 6.7f * fill, false, paint);
            }
        }
    }
}
