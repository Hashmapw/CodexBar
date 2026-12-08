package com.codexbar.android;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;

/**
 * Shared OPPO ColorOS Aquamorphic UI components:
 * - Fluid Cloud (流体云) auto-dismissing floating status/feedback capsule
 * - ColorOS Floating Bottom Card Sheets & Modal Confirmations
 * - Borderless diffused-elevation cards, capsule controls, and animated toggle switch
 */
final class ColorOSUi {
    static final int TONE_INFO = 0;
    static final int TONE_OK = 1;
    static final int TONE_WARN = 2;
    static final int TONE_CRIT = 3;

    static final Typeface FONT_REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    static final Typeface FONT_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    static final Typeface FONT_BOLD = Typeface.create("sans-serif", Typeface.BOLD);

    private static final String TAG_CAPSULE = "coloros_fluid_capsule";

    static int dp(Context ctx, float n) {
        return Math.round(n * ctx.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable shape(Context ctx, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    static GradientDrawable borderedShape(Context ctx, int color, int strokeColor, float radiusDp) {
        GradientDrawable d = shape(ctx, color, radiusDp);
        if (strokeColor != 0) d.setStroke(Math.max(1, dp(ctx, 0.85f)), strokeColor);
        return d;
    }

    static GradientDrawable capsule(Context ctx, int color) {
        return shape(ctx, color, 999);
    }

    static GradientDrawable borderedCapsule(Context ctx, int color, int strokeColor) {
        return borderedShape(ctx, color, strokeColor, 999);
    }

    /**
     * Applies OPPO ColorOS card styling:
     * - Light mode: pure white surface with soft diffused elevation shadow, zero harsh border
     * - Dark mode: elevated slate surface with subtle 8% luminous edge
     */
    static void styleCard(View view, QuotaStyle.AppPalette pal, float radiusDp, float elevationDp) {
        Context ctx = view.getContext();
        GradientDrawable bg = borderedShape(ctx, pal.surface, pal.dark ? pal.cardStroke : 0, radiusDp);
        view.setBackground(bg);
        if (!pal.dark && elevationDp > 0) {
            view.setElevation(dp(ctx, elevationDp));
            if (Build.VERSION.SDK_INT >= 28) {
                view.setOutlineAmbientShadowColor(0x120F172A);
                view.setOutlineSpotShadowColor(0x1A0F172A);
            }
        } else {
            view.setElevation(0);
        }
    }

    static void tappable(View view, GradientDrawable background, int rippleColor, Runnable action) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), background, null));
        view.setOnClickListener(v -> action.run());
        view.setFocusable(true);
    }

    static void tappableCard(View view, QuotaStyle.AppPalette pal, float radiusDp, float elevationDp, Runnable action) {
        Context ctx = view.getContext();
        GradientDrawable bg = borderedShape(ctx, pal.surface, pal.dark ? pal.cardStroke : 0, radiusDp);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(pal.ripple), bg, shape(ctx, 0xffffffff, radiusDp)));
        if (!pal.dark && elevationDp > 0) {
            view.setElevation(dp(ctx, elevationDp));
            if (Build.VERSION.SDK_INT >= 28) {
                view.setOutlineAmbientShadowColor(0x120F172A);
                view.setOutlineSpotShadowColor(0x1A0F172A);
            }
        }
        view.setOnClickListener(v -> action.run());
        view.setFocusable(true);
    }

    static TextView label(Context ctx, String value, float sp, int color, Typeface font) {
        TextView tv = new TextView(ctx);
        tv.setText(value);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        tv.setTypeface(font);
        return tv;
    }

    static ImageView iconView(Context ctx, int resId, int tint) {
        ImageView iv = new ImageView(ctx);
        iv.setImageResource(resId);
        if (tint != 0) iv.setImageTintList(ColorStateList.valueOf(tint));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    static View hairline(Context ctx, QuotaStyle.AppPalette pal, float startMarginDp) {
        View v = new View(ctx);
        v.setBackgroundColor(pal.line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(ctx, 0.75f)));
        if (startMarginDp > 0) lp.setMarginStart(dp(ctx, startMarginDp));
        v.setLayoutParams(lp);
        return v;
    }

    // MARK: - OPPO Fluid Cloud Capsule (流体云自动消失浮窗)

    static void toastOk(Activity activity, String title) {
        showCapsule(activity, TONE_OK, R.drawable.ic_check, title, null, null, null, 2300);
    }

    static void toastInfo(Activity activity, String title) {
        showCapsule(activity, TONE_INFO, R.drawable.ic_info, title, null, null, null, 2400);
    }

    static void toastWarn(Activity activity, String title) {
        showCapsule(activity, TONE_WARN, R.drawable.ic_warning, title, null, null, null, 2800);
    }

    static void showStatusCapsule(Activity activity, int tone, int iconRes, String title, String subtitle,
            String actionLabel, Runnable action) {
        showCapsule(activity, tone, iconRes, title, subtitle, actionLabel, action,
                action != null ? 4000 : 3000);
    }

    /**
     * Warning raised from inside a bottom sheet. Sheets are separate dialog windows above the activity, so a capsule on
     * the activity would sit under the sheet's dim and look like nothing happened.
     */
    static void warnIn(Dialog dialog, Activity activity, String title) {
        View sheetRoot = dialog != null && dialog.isShowing() ? dialog.findViewById(android.R.id.content) : null;
        if (sheetRoot instanceof FrameLayout) {
            showCapsuleIn((FrameLayout) sheetRoot, activity, TONE_WARN, R.drawable.ic_warning, title, null, null, null, 2800);
        } else {
            toastWarn(activity, title);
        }
    }

    static void showCapsule(Activity activity, int tone, int iconRes, String title, String subtitle,
            String actionLabel, Runnable action, long durationMs) {
        if (activity == null || activity.isDestroyed() || activity.isFinishing()) return;
        View contentRoot = activity.findViewById(android.R.id.content);
        if (!(contentRoot instanceof FrameLayout)) return;
        showCapsuleIn((FrameLayout) contentRoot, activity, tone, iconRes, title, subtitle, actionLabel, action, durationMs);
    }

    private static void showCapsuleIn(FrameLayout root, Activity activity, int tone, int iconRes, String title,
            String subtitle, String actionLabel, Runnable action, long durationMs) {
        if (activity == null || activity.isDestroyed() || activity.isFinishing()) return;

        // Dismiss any existing capsule cleanly without stacking
        View existing = root.findViewWithTag(TAG_CAPSULE);
        if (existing != null) {
            Object pending = existing.getTag(R.id.open);
            if (pending instanceof Runnable) existing.removeCallbacks((Runnable) pending);
            existing.animate().cancel();
            root.removeView(existing);
        }

        int accentColor;
        int haloColor;
        switch (tone) {
            case TONE_OK:
                accentColor = 0xff34D399;
                haloColor = 0x2E34D399;
                break;
            case TONE_WARN:
                accentColor = 0xffFBBF24;
                haloColor = 0x2EFBBF24;
                break;
            case TONE_CRIT:
                accentColor = 0xffFB7185;
                haloColor = 0x2EFB7185;
                break;
            default:
                accentColor = 0xff60A5FA;
                haloColor = 0x2E60A5FA;
                break;
        }

        LinearLayout pill = new LinearLayout(activity);
        pill.setTag(TAG_CAPSULE);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        int hPad = dp(activity, 12);
        int vPad = dp(activity, subtitle != null && !subtitle.isEmpty() ? 9.5f : 8.5f);
        pill.setPadding(hPad, vPad, actionLabel != null ? dp(activity, 9) : dp(activity, 15), vPad);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2171B26);
        bg.setCornerRadius(dp(activity, 999));
        bg.setStroke(Math.max(1, dp(activity, 0.9f)), 0x28FFFFFF);
        pill.setBackground(bg);
        pill.setElevation(dp(activity, 14));
        if (Build.VERSION.SDK_INT >= 28) {
            pill.setOutlineAmbientShadowColor(0x38000000);
            pill.setOutlineSpotShadowColor(0x48000000);
        }

        // Leading luminous icon halo
        FrameLayout badge = new FrameLayout(activity);
        badge.setBackground(capsule(activity, haloColor));
        ImageView icon = iconView(activity, iconRes != 0 ? iconRes : R.drawable.ic_info, accentColor);
        badge.addView(icon, new FrameLayout.LayoutParams(dp(activity, 15), dp(activity, 15), Gravity.CENTER));
        pill.addView(badge, new LinearLayout.LayoutParams(dp(activity, 26), dp(activity, 26)));

        Space g1 = new Space(activity);
        pill.addView(g1, dp(activity, 9.5f), 1);

        LinearLayout textCol = new LinearLayout(activity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = label(activity, title, 13.5f, 0xffF8FAFC, FONT_MEDIUM);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(titleView);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView subView = label(activity, subtitle, 11.5f, 0xffA6B1C4, FONT_REGULAR);
            subView.setMaxLines(1);
            subView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
            slp.topMargin = dp(activity, 1.5f);
            textCol.addView(subView, slp);
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        pill.addView(textCol, tlp);

        Runnable dismissAnim = () -> dismissCapsule(root, pill);
        pill.setTag(R.id.open, dismissAnim);

        if (actionLabel != null && !actionLabel.isEmpty() && action != null) {
            Space g2 = new Space(activity);
            pill.addView(g2, dp(activity, 9), 1);
            TextView act = label(activity, actionLabel, 12f, 0xffffffff, FONT_MEDIUM);
            act.setPadding(dp(activity, 11), dp(activity, 5.5f), dp(activity, 11), dp(activity, 5.5f));
            tappable(act, capsule(activity, 0x26FFFFFF), 0x33FFFFFF, () -> {
                pill.removeCallbacks(dismissAnim);
                dismissCapsule(root, pill);
                action.run();
            });
            pill.addView(act);
        }

        // Swipe up or tap body to dismiss immediately
        pill.setOnTouchListener(new View.OnTouchListener() {
            float downY;
            @Override public boolean onTouch(View v, MotionEvent ev) {
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downY = ev.getRawY();
                    return true;
                }
                if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                    float dy = ev.getRawY() - downY;
                    pill.removeCallbacks(dismissAnim);
                    dismissCapsule(root, pill);
                    if (dy >= -dp(activity, 14) && action != null && (actionLabel == null || actionLabel.isEmpty())) {
                        action.run();
                    }
                    return true;
                }
                if (ev.getActionMasked() == MotionEvent.ACTION_MOVE && ev.getRawY() - downY < -dp(activity, 18)) {
                    pill.removeCallbacks(dismissAnim);
                    dismissCapsule(root, pill);
                    return true;
                }
                return false;
            }
        });

        int topInset = resolveTopInset(root, activity);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = topInset + dp(activity, 8);
        lp.leftMargin = dp(activity, 16);
        lp.rightMargin = dp(activity, 16);
        pill.setMinimumWidth(dp(activity, 180));
        root.addView(pill, lp);
        // Toasts are spoken by TalkBack; keep that for the capsules that replaced them.
        pill.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        pill.announceForAccessibility(subtitle != null && !subtitle.isEmpty() ? title + "，" + subtitle : title);

        pill.setAlpha(0f);
        pill.setTranslationY(-dp(activity, 26));
        pill.setScaleX(0.90f);
        pill.setScaleY(0.90f);
        pill.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(280)
                .setInterpolator(new OvershootInterpolator(0.85f))
                .start();

        if (durationMs > 0) {
            pill.postDelayed(dismissAnim, durationMs);
        }
    }

    private static void dismissCapsule(FrameLayout root, View pill) {
        if (pill.getParent() == null) return;
        pill.animate().cancel();
        pill.animate()
                .alpha(0f)
                .translationY(-dp(pill.getContext(), 20))
                .scaleX(0.93f)
                .scaleY(0.93f)
                .setDuration(190)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    if (pill.getParent() == root) root.removeView(pill);
                })
                .start();
    }

    @SuppressWarnings("deprecation")
    private static int resolveTopInset(View root, Context ctx) {
        WindowInsets insets = root.getRootWindowInsets();
        if (insets != null) {
            if (Build.VERSION.SDK_INT >= 30) {
                return insets.getInsets(WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top;
            }
            return insets.getSystemWindowInsetTop();
        }
        return dp(ctx, 24);
    }

    // MARK: - OPPO ColorOS Floating Bottom Card Sheet & Modal Confirmation

    static Dialog createBottomSheet(Activity activity, LinearLayout body, QuotaStyle.AppPalette pal) {
        Dialog dialog = new Dialog(activity, R.style.SheetTheme);
        ScrollView wrap = new ScrollView(activity);
        wrap.setVerticalScrollBarEnabled(false);
        wrap.setClipToPadding(false);

        LinearLayout outer = new LinearLayout(activity);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(activity, 12), dp(activity, 16), dp(activity, 12), dp(activity, 14));
        outer.setOnClickListener(v -> dialog.dismiss());

        body.setClickable(true);
        styleCard(body, pal, 28, 12);
        body.setPadding(dp(activity, 20), dp(activity, 12), dp(activity, 20), dp(activity, 20));

        View handle = new View(activity);
        handle.setBackground(capsule(activity, pal.dark ? 0x33FFFFFF : 0x220F172A));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(handle, 0, hp);

        outer.addView(body, new LinearLayout.LayoutParams(-1, -2));
        wrap.addView(outer, new FrameLayout.LayoutParams(-1, -2));
        dialog.setContentView(wrap);
        dialog.setCanceledOnTouchOutside(true);

        Window win = dialog.getWindow();
        if (win != null) {
            win.setGravity(Gravity.BOTTOM);
            win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    static void showConfirmSheet(Activity activity, String title, String message, String confirmText,
            boolean destructive, QuotaStyle.AppPalette pal, Runnable onConfirm) {
        LinearLayout sheet = new LinearLayout(activity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        Dialog dialog = createBottomSheet(activity, sheet, pal);

        Space s1 = new Space(activity);
        sheet.addView(s1, 1, dp(activity, 14));

        TextView t = label(activity, title, 18.5f, pal.ink, FONT_BOLD);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        sheet.addView(t, new LinearLayout.LayoutParams(-1, -2));

        Space s2 = new Space(activity);
        sheet.addView(s2, 1, dp(activity, 8));

        TextView msg = label(activity, message, 14f, pal.muted, FONT_REGULAR);
        msg.setGravity(Gravity.CENTER_HORIZONTAL);
        msg.setLineSpacing(dp(activity, 3), 1f);
        sheet.addView(msg, new LinearLayout.LayoutParams(-1, -2));

        Space s3 = new Space(activity);
        sheet.addView(s3, 1, dp(activity, 20));

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);

        TextView cancel = label(activity, "取消", 15f, pal.ink, FONT_MEDIUM);
        cancel.setGravity(Gravity.CENTER);
        cancel.setMinHeight(dp(activity, 46));
        tappable(cancel, capsule(activity, pal.surfaceAlt), pal.ripple, dialog::dismiss);
        LinearLayout.LayoutParams lpCancel = new LinearLayout.LayoutParams(0, -2, 1f);
        lpCancel.setMarginEnd(dp(activity, 10));
        actions.addView(cancel, lpCancel);

        int actionBg = destructive ? (pal.dark ? pal.critSoft : pal.critSoft) : pal.accent;
        int actionFg = destructive ? pal.crit : 0xffffffff;
        TextView confirm = label(activity, confirmText, 15f, actionFg, FONT_MEDIUM);
        confirm.setGravity(Gravity.CENTER);
        confirm.setMinHeight(dp(activity, 46));
        tappable(confirm, capsule(activity, actionBg), destructive ? 0x22FF4D6A : 0x33FFFFFF, () -> {
            dialog.dismiss();
            onConfirm.run();
        });
        actions.addView(confirm, new LinearLayout.LayoutParams(0, -2, 1f));

        sheet.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        dialog.show();
    }

    // MARK: - ColorOS Animated Capsule Switch (胶囊开关)

    static final class SwitchView extends View {
        private boolean checked;
        private float progress;
        private final int onColor, offColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();
        private ValueAnimator anim;

        SwitchView(Context ctx, boolean checked, QuotaStyle.AppPalette pal) {
            super(ctx);
            this.checked = checked;
            this.progress = checked ? 1f : 0f;
            this.onColor = pal.accent;
            this.offColor = pal.dark ? 0xff363E52 : 0xffD5DCE8;
            setClickable(true);
            setFocusable(true);
        }

        void setCheckedAnimated(boolean next) {
            if (this.checked == next) return;
            this.checked = next;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(progress, next ? 1f : 0f);
            anim.setDuration(180);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(a -> {
                progress = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        boolean isChecked() { return checked; }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            setMeasuredDimension(dp(getContext(), 46), dp(getContext(), 26));
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            track.set(0, 0, w, h);
            paint.setColor(blend(offColor, onColor, progress));
            canvas.drawRoundRect(track, h / 2f, h / 2f, paint);

            float pad = dp(getContext(), 3f);
            float r = (h - pad * 2f) / 2f;
            float cx = pad + r + (w - pad * 2f - r * 2f) * progress;
            float cy = h / 2f;

            paint.setColor(0x22000000);
            canvas.drawCircle(cx, cy + dp(getContext(), 0.8f), r, paint);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(cx, cy, r, paint);
        }

        private static int blend(int c0, int c1, float t) {
            int a = Math.round(((c0 >>> 24) & 0xff) * (1 - t) + ((c1 >>> 24) & 0xff) * t);
            int r = Math.round(((c0 >>> 16) & 0xff) * (1 - t) + ((c1 >>> 16) & 0xff) * t);
            int g = Math.round(((c0 >>> 8) & 0xff) * (1 - t) + ((c1 >>> 8) & 0xff) * t);
            int b = Math.round((c0 & 0xff) * (1 - t) + (c1 & 0xff) * t);
            return (a << 24) | (r << 16) | (g << 8) | b;
        }
    }

    // MARK: - Aquamorphic Luminous Hero Card Container (水生凝光主视觉容器)

    static final class LuminousHeroLayout extends LinearLayout {
        private final int[] gradientColors;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint2 = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float radiusPx;
        private int cachedW, cachedH;

        LuminousHeroLayout(Context ctx, QuotaStyle.AppPalette pal) {
            super(ctx);
            setOrientation(VERTICAL);
            setWillNotDraw(false);
            this.gradientColors = pal.heroGradient;
            this.radiusPx = dp(ctx, 26);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, dp(ctx, 0.9f)));
            rimPaint.setColor(0x24FFFFFF);
            if (!pal.dark) {
                setElevation(dp(ctx, 6));
                if (Build.VERSION.SDK_INT >= 28) {
                    setOutlineAmbientShadowColor(0x1E0E2238);
                    setOutlineSpotShadowColor(0x2E0E2238);
                }
            }
            setBackground(shape(ctx, 0x00000000, 26));
        }

        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (w != cachedW || h != cachedH) {
                cachedW = w;
                cachedH = h;
                bgPaint.setShader(new LinearGradient(0, 0, w, h, gradientColors, null, Shader.TileMode.CLAMP));
                glowPaint.setShader(new RadialGradient(
                        w * 0.84f, h * 0.28f, Math.max(w, h) * 0.55f,
                        new int[]{0x3838BDF8, 0x162EE59D, 0x00000000},
                        new float[]{0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
                glowPaint2.setShader(new RadialGradient(
                        w * 0.12f, h * 0.92f, Math.max(w, h) * 0.45f,
                        new int[]{0x226366F1, 0x00000000},
                        null, Shader.TileMode.CLAMP));
            }
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, bgPaint);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, glowPaint);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, glowPaint2);
            float inset = rimPaint.getStrokeWidth() / 2f;
            rect.set(inset, inset, w - inset, h - inset);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, rimPaint);
            super.onDraw(canvas);
        }
    }

    private ColorOSUi() {}
}
