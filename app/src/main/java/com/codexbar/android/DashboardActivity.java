package com.codexbar.android;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.appwidget.AppWidgetManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class DashboardActivity extends Activity {
    private static final String PAIR_COMMAND = "codexbar pair";

    private QuotaStore store;
    private ScrollView scroll;
    private LinearLayout content;
    private boolean syncing;
    private ObjectAnimator refreshSpin;

    // Pairing form state kept alive across minute ticks and preference updates.
    private boolean pairFormShown, pairing, repairing;
    private EditText pairAddress, pairCode;
    private TextView pairButton, pairError;

    // Deduplicates automatic Fluid Cloud notices so status anomalies notify once cleanly without nagging.
    private String lastAutoNoticeKey = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable updateClock = new Runnable() {
        @Override public void run() {
            render();
            handler.postDelayed(this, 60_000);
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> render();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new QuotaStore(this);
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        Window win = getWindow();
        if (win != null && Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            win.setAttributes(lp);
        }
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(pal.bg);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        content = vertical(0);
        int basePad = dp(16);
        content.setPadding(basePad, dp(14), basePad, dp(32));
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            applySafePadding(insets, basePad);
            return insets;
        });
        scroll.addView(content);
        setContentView(scroll);
        QuotaJob.schedule(this);
        if (!store.endpoint().isEmpty() && System.currentTimeMillis() - store.prefs.getLong("attempt", 0) > 60_000) {
            sync(false);
        } else if (!store.endpoint().isEmpty()) {
            handler.postDelayed(() -> maybeEmitStateCapsule(false), 260);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        store.prefs.registerOnSharedPreferenceChangeListener(listener);
        updateClock.run();
    }

    @Override protected void onStop() {
        handler.removeCallbacks(updateClock);
        stopRefreshSpin();
        store.prefs.unregisterOnSharedPreferenceChangeListener(listener);
        super.onStop();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (repairing) {
            repairing = false;
            pairFormShown = false;
            render();
            return;
        }
        super.onBackPressed();
    }

    @SuppressWarnings("deprecation")
    private void applySafePadding(WindowInsets insets, int basePad) {
        int top, bottom, left, right;
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets sys = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            top = sys.top;
            bottom = sys.bottom;
            left = sys.left;
            right = sys.right;
        } else {
            top = insets.getSystemWindowInsetTop();
            bottom = insets.getSystemWindowInsetBottom();
            left = insets.getSystemWindowInsetLeft();
            right = insets.getSystemWindowInsetRight();
        }
        content.setPadding(basePad + left, Math.max(dp(12), top + dp(8)), basePad + right, dp(32) + bottom);
    }

    // MARK: - View helpers

    private int dp(float n) { return ColorOSUi.dp(this, n); }

    private LinearLayout vertical(int paddingDp) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        if (paddingDp > 0) {
            int p = dp(paddingDp);
            layout.setPadding(p, p, p, p);
        }
        return layout;
    }

    private LinearLayout line() {
        LinearLayout v = new LinearLayout(this);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private void space(LinearLayout parent, float amountDp) {
        Space gap = new Space(this);
        if (parent.getOrientation() == LinearLayout.VERTICAL) parent.addView(gap, 1, dp(amountDp));
        else parent.addView(gap, dp(amountDp), 1);
    }

    private void expand(LinearLayout parent, View view) {
        parent.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private TextView text(String value, float sizeSp, int color, Typeface font) {
        return ColorOSUi.label(this, value, sizeSp, color, font);
    }

    private static void strike(TextView view, boolean on) {
        int flags = view.getPaintFlags();
        view.setPaintFlags(on ? flags | Paint.STRIKE_THRU_TEXT_FLAG : flags & ~Paint.STRIKE_THRU_TEXT_FLAG);
    }

    private ImageView icon(int asset, int tint) {
        return ColorOSUi.iconView(this, asset, tint);
    }

    private ImageView circleActionButton(int asset, String desc, QuotaStyle.AppPalette pal, Runnable action) {
        ImageView v = icon(asset, pal.ink);
        int pad = dp(9.5f);
        v.setPadding(pad, pad, pad, pad);
        v.setContentDescription(desc);
        GradientDrawable bg = ColorOSUi.borderedCapsule(this, pal.surface, pal.dark ? pal.cardStroke : 0);
        ColorOSUi.tappable(v, bg, pal.ripple, action);
        if (!pal.dark) {
            v.setElevation(dp(2));
            if (Build.VERSION.SDK_INT >= 28) {
                v.setOutlineAmbientShadowColor(0x100F172A);
                v.setOutlineSpotShadowColor(0x180F172A);
            }
        }
        return v;
    }

    private TextView primaryCapsuleButton(LinearLayout box, String label, QuotaStyle.AppPalette pal, Runnable action) {
        TextView b = text(label, 15.5f, 0xffffffff, ColorOSUi.FONT_MEDIUM);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        ColorOSUi.tappable(b, ColorOSUi.capsule(this, pal.accent), 0x33ffffff, action);
        box.addView(b, -1, -2);
        return b;
    }

    private TextView secondaryCapsuleButton(LinearLayout box, String label, QuotaStyle.AppPalette pal, Runnable action) {
        TextView b = text(label, 14.5f, pal.ink, ColorOSUi.FONT_MEDIUM);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(46));
        ColorOSUi.tappable(b, ColorOSUi.capsule(this, pal.surfaceAlt), pal.ripple, action);
        box.addView(b, -1, -2);
        return b;
    }

    private void stopRefreshSpin() {
        if (refreshSpin != null) {
            refreshSpin.cancel();
            refreshSpin = null;
        }
    }

    // MARK: - Screen

    private void render() {
        if (content == null || isDestroyed()) return;
        boolean connected = !store.endpoint().isEmpty();
        boolean showPairing = !connected || repairing;
        if (showPairing && pairFormShown) return;
        pairFormShown = false;
        stopRefreshSpin();

        final int prevScroll = scroll != null ? scroll.getScrollY() : 0;
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        scroll.setBackgroundColor(pal.bg);
        content.removeAllViews();

        if (showPairing) {
            pairingScreen(pal);
            return;
        }

        Dashboard data = store.dashboard();
        WidgetPolicy policy = new WidgetPolicy(this);
        policy.recordKnownWindows(data);
        List<Dashboard.Provider> visibleProviders = store.visibleProviders(data, null);
        long now = System.currentTimeMillis();
        long serverNow = data.serverNow();

        // Top Navigation Bar: calm brand header + compact interactive status pill + circular actions
        LinearLayout top = line();
        top.setPadding(dp(2), dp(2), dp(2), dp(2));
        top.addView(icon(R.drawable.ic_quota, 0), dp(32), dp(32));
        space(top, 9);
        TextView brand = text("CodexBar", 20.5f, pal.ink, ColorOSUi.FONT_BOLD);
        expand(top, brand);

        top.addView(statusPill(data, visibleProviders, serverNow, pal));
        space(top, 7);

        ImageView refresh = circleActionButton(R.drawable.ic_refresh, "刷新配额", pal, () -> sync(true));
        refresh.setEnabled(!syncing);
        if (syncing) {
            refreshSpin = ObjectAnimator.ofFloat(refresh, View.ROTATION, 0f, 360f);
            refreshSpin.setDuration(900);
            refreshSpin.setRepeatCount(ValueAnimator.INFINITE);
            refreshSpin.setInterpolator(new LinearInterpolator());
            refreshSpin.start();
        }
        top.addView(refresh, dp(38), dp(38));
        space(top, 7);
        top.addView(circleActionButton(R.drawable.ic_settings, "连接与同步状态", pal, this::statusAndConnectionSheet),
                dp(38), dp(38));
        content.addView(top);
        space(content, 16);

        // Aquamorphic Luminous Hero Card
        int heroMode = policy.heroMode();
        Dashboard.FeaturedReset featured = Dashboard.pickFeaturedReset(visibleProviders, now, heroMode);
        if (featured != null) {
            resetHeroCard(data, featured, heroMode, policy, visibleProviders, now, serverNow, pal);
            space(content, 20);
        }

        // Section Header + Desktop Card Studio Capsule
        LinearLayout section = line();
        section.setPadding(dp(2), 0, dp(2), 0);
        expand(section, text("服务配额", 18f, pal.ink, ColorOSUi.FONT_BOLD));

        LinearLayout cardBtn = line();
        cardBtn.setPadding(dp(12), dp(6.5f), dp(13), dp(6.5f));
        cardBtn.addView(icon(R.drawable.ic_widget, pal.accent), dp(15), dp(15));
        space(cardBtn, 5);
        cardBtn.addView(text("桌面卡片", 12.5f, pal.accent, ColorOSUi.FONT_MEDIUM));
        ColorOSUi.tappable(cardBtn, ColorOSUi.capsule(this, pal.accentSoft), pal.ripple, this::widgetStudio);
        section.addView(cardBtn);
        content.addView(section);

        if (data.providers.size() > 1) {
            space(content, 11);
            filterStrip(data, pal);
        }

        space(content, 12);
        if (visibleProviders.isEmpty() && !syncing) {
            emptyStateCard(data.providers.isEmpty(), pal);
        } else {
            for (Dashboard.Provider provider : visibleProviders) {
                providerCard(data, provider, visibleProviders.size(), now, serverNow, pal);
                space(content, 11);
            }
        }

        if (prevScroll > 0) {
            scroll.post(() -> scroll.scrollTo(0, prevScroll));
        }
    }

    /**
     * Compact ColorOS status capsule in the header bar. Keeps transient/detailed states off the main canvas
     * while remaining one tap away for full diagnostics or re-pairing.
     */
    private View statusPill(Dashboard data, List<Dashboard.Provider> visible, long serverNow, QuotaStyle.AppPalette pal) {
        int freshness = data.freshness(visible, serverNow);
        boolean unpaired = store.unpaired();
        String err = store.lastError();

        String labelText;
        int dotColor, textColor, pillBg;
        if (syncing) {
            labelText = "同步中";
            dotColor = pal.accent;
            textColor = pal.accent;
            pillBg = pal.accentSoft;
        } else if (unpaired) {
            labelText = "配对失效";
            dotColor = pal.crit;
            textColor = pal.crit;
            pillBg = pal.critSoft;
        } else if (!err.isEmpty() && data.generatedAt <= 0) {
            labelText = "连接异常";
            dotColor = pal.crit;
            textColor = pal.crit;
            pillBg = pal.critSoft;
        } else if (!err.isEmpty()) {
            labelText = "未连接";
            dotColor = pal.warn;
            textColor = pal.warn;
            pillBg = pal.warnSoft;
        } else if (freshness == Dashboard.MAC_OFFLINE) {
            labelText = "Mac 离线";
            dotColor = pal.warn;
            textColor = pal.warn;
            pillBg = pal.warnSoft;
        } else if (freshness == Dashboard.NOT_SYNCED) {
            labelText = "待同步";
            dotColor = pal.warn;
            textColor = pal.warn;
            pillBg = pal.warnSoft;
        } else if (freshness == Dashboard.PARTIAL) {
            labelText = "部分缓存";
            dotColor = pal.warn;
            textColor = pal.warn;
            pillBg = pal.warnSoft;
        } else if (data.generatedAt > 0) {
            labelText = Dashboard.when(data.generatedAt);
            dotColor = pal.ok;
            textColor = pal.subInk;
            pillBg = pal.surface;
        } else {
            labelText = "等待数据";
            dotColor = pal.muted;
            textColor = pal.muted;
            pillBg = pal.surface;
        }

        LinearLayout pill = line();
        pill.setPadding(dp(10), dp(6.5f), dp(11), dp(6.5f));
        View dot = new View(this);
        dot.setBackground(ColorOSUi.capsule(this, dotColor));
        pill.addView(dot, dp(6.5f), dp(6.5f));
        space(pill, 5.5f);
        TextView tv = text(labelText, 12f, textColor, ColorOSUi.FONT_MEDIUM);
        tv.setFontFeatureSettings("tnum");
        tv.setSingleLine(true);
        pill.addView(tv);

        GradientDrawable bg = ColorOSUi.borderedCapsule(this, pillBg,
                (pillBg == pal.surface && pal.dark) ? pal.cardStroke : 0);
        ColorOSUi.tappable(pill, bg, pal.ripple, this::statusAndConnectionSheet);
        if (pillBg == pal.surface && !pal.dark) {
            pill.setElevation(dp(1.5f));
            if (Build.VERSION.SDK_INT >= 28) {
                pill.setOutlineAmbientShadowColor(0x100F172A);
                pill.setOutlineSpotShadowColor(0x160F172A);
            }
        }
        return pill;
    }

    /**
     * Surfaces state changes via OPPO Fluid Cloud auto-dismissing floating capsule instead of stacking permanent banners.
     */
    private void maybeEmitStateCapsule(boolean manualTrigger) {
        if (isDestroyed() || store.endpoint().isEmpty() || repairing) return;
        Dashboard data = store.dashboard();
        List<Dashboard.Provider> visible = store.visibleProviders(data, null);
        long serverNow = data.serverNow();
        int freshness = data.freshness(visible, serverNow);
        String err = store.lastError();

        if (store.unpaired()) {
            String key = "unpaired";
            if (manualTrigger || !key.equals(lastAutoNoticeKey)) {
                lastAutoNoticeKey = key;
                ColorOSUi.showStatusCapsule(this, ColorOSUi.TONE_CRIT, R.drawable.ic_warning,
                        "手机配对已失效", "当前展示上次缓存，重新配对后恢复同步",
                        "重新配对", this::startRepair);
            }
            return;
        }

        if (!err.isEmpty()) {
            String key = "err:" + err;
            if (manualTrigger || !key.equals(lastAutoNoticeKey)) {
                lastAutoNoticeKey = key;
                String sub = data.generatedAt > 0 ? "当前保留 " + Dashboard.when(data.generatedAt) + " 缓存数据" : null;
                ColorOSUi.showStatusCapsule(this, ColorOSUi.TONE_WARN, R.drawable.ic_warning,
                        err, sub, "详情", this::statusAndConnectionSheet);
            }
            return;
        }

        if (freshness == Dashboard.MAC_OFFLINE) {
            String key = "offline:" + data.generatedAt;
            if (manualTrigger || !key.equals(lastAutoNoticeKey)) {
                lastAutoNoticeKey = key;
                ColorOSUi.showStatusCapsule(this, ColorOSUi.TONE_WARN, R.drawable.ic_clock,
                        "Mac 当前离线", "展示 " + Dashboard.when(data.generatedAt) + " 缓存（带删除线）",
                        "详情", this::statusAndConnectionSheet);
            }
            return;
        }

        if (freshness == Dashboard.NOT_SYNCED) {
            String key = "aged:" + data.generatedAt;
            if (manualTrigger || !key.equals(lastAutoNoticeKey)) {
                lastAutoNoticeKey = key;
                ColorOSUi.showStatusCapsule(this, ColorOSUi.TONE_WARN, R.drawable.ic_clock,
                        "配额暂未同步", "数据截至 " + Dashboard.when(data.generatedAt),
                        "查看", this::statusAndConnectionSheet);
            }
            return;
        }

        if (freshness == Dashboard.PARTIAL) {
            List<String> names = new ArrayList<>();
            for (Dashboard.Provider p : visible) if (data.isStale(p, serverNow)) names.add(p.name);
            String joined = TextUtils.join("、", names);
            String key = "partial:" + joined + ":" + data.generatedAt;
            if (manualTrigger || !key.equals(lastAutoNoticeKey)) {
                lastAutoNoticeKey = key;
                ColorOSUi.showStatusCapsule(this, ColorOSUi.TONE_WARN, R.drawable.ic_info,
                        joined + " 暂未刷新", "其余服务已同步最新配额",
                        "详情", this::statusAndConnectionSheet);
            }
            return;
        }

        lastAutoNoticeKey = "fresh";
        if (manualTrigger) {
            ColorOSUi.toastOk(this, data.generatedAt > 0
                    ? "配额已同步 · " + Dashboard.when(data.generatedAt)
                    : "已连接，等待 Mac 首份快照");
        }
    }

    // MARK: - Hero Card

    private void resetHeroCard(Dashboard data, Dashboard.FeaturedReset featured, int heroMode, WidgetPolicy policy,
            List<Dashboard.Provider> visible, long now, long serverNow, QuotaStyle.AppPalette pal) {
        boolean stale = data.isStale(featured.provider, serverNow);
        ColorOSUi.LuminousHeroLayout hero = new ColorOSUi.LuminousHeroLayout(this, pal);
        hero.setPadding(dp(20), dp(18), dp(18), dp(18));

        LinearLayout mainRow = line();
        LinearLayout info = vertical(0);

        LinearLayout badge = line();
        badge.setPadding(dp(10), dp(4.5f), dp(11), dp(4.5f));
        badge.addView(icon(R.drawable.ic_clock, 0xff6EE7B7), dp(13.5f), dp(13.5f));
        space(badge, 5);
        badge.addView(text(featured.title() + " ▾", 12f, 0xffF0FDF4, ColorOSUi.FONT_MEDIUM));
        ColorOSUi.tappable(badge, ColorOSUi.capsule(this, 0x24FFFFFF), 0x33FFFFFF,
                () -> heroModePickerSheet(heroMode, policy, pal));

        LinearLayout badgeWrap = line();
        badgeWrap.addView(badge);
        if (stale) {
            space(badgeWrap, 6);
            TextView old = text("缓存", 11f, 0xffFDE68A, ColorOSUi.FONT_MEDIUM);
            old.setPadding(dp(8), dp(3.5f), dp(8), dp(3.5f));
            old.setBackground(ColorOSUi.capsule(this, 0x2EFBBF24));
            badgeWrap.addView(old);
        }
        info.addView(badgeWrap);

        space(info, 12);
        TextView duration = text(Dashboard.resetCountdown(featured.row, now), 27.5f, 0xffffffff, ColorOSUi.FONT_BOLD);
        duration.setFontFeatureSettings("tnum");
        info.addView(duration);

        space(info, 4);
        String meta = featured.provider.name + " · " + QuotaStyle.label(featured.row.label)
                + " · " + Dashboard.when(featured.row.reset) + " 重置";
        TextView metaTv = text(meta, 12.5f, 0xCCECF4FF, ColorOSUi.FONT_REGULAR);
        metaTv.setMaxLines(1);
        metaTv.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(metaTv);
        expand(mainRow, info);

        space(mainRow, 12);
        FrameLayout gauge = new FrameLayout(this);
        gauge.addView(new QuotaRing(this, featured.row.percent, stale), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout center = vertical(0);
        center.setGravity(Gravity.CENTER);
        TextView pct = text(featured.row.value, 17.5f, stale ? 0xCCFFFFFF : 0xffffffff, ColorOSUi.FONT_BOLD);
        pct.setFontFeatureSettings("tnum");
        pct.setGravity(Gravity.CENTER);
        pct.setSingleLine(true);
        pct.setAutoSizeTextTypeUniformWithConfiguration(11, 18, 1, TypedValue.COMPLEX_UNIT_SP);
        strike(pct, stale);
        center.addView(pct);
        TextView cap = text(stale ? "缓存" : "剩余", 10.5f, 0xB3ECF4FF, ColorOSUi.FONT_REGULAR);
        cap.setGravity(Gravity.CENTER);
        center.addView(cap);
        gauge.addView(center, new FrameLayout.LayoutParams(-1, -1));
        gauge.setOnClickListener(v -> providerDetailSheet(data, featured.provider, visible.size(), now, serverNow, pal));
        mainRow.addView(gauge, dp(90), dp(90));
        hero.addView(mainRow);

        Dashboard.Provider lowP = null, soonP = null;
        Dashboard.Row lowR = null, soonR = null;
        for (Dashboard.Provider p : visible) {
            for (Dashboard.Row r : p.rows) {
                if (!Double.isFinite(r.percent)) continue;
                if (lowR == null || r.percent < lowR.percent) { lowR = r; lowP = p; }
                if (r.reset > now && (soonR == null || r.reset < soonR.reset)) { soonR = r; soonP = p; }
            }
        }
        if (lowR != null || soonR != null) {
            space(hero, 14);
            LinearLayout kpis = line();
            kpis.setBaselineAligned(false);
            final Dashboard.Provider targetLow = lowP, targetSoon = soonP;
            addHeroMetricTile(kpis, "最低余量", lowR != null ? lowR.value : "—",
                    lowR != null ? lowP.name + " · " + QuotaStyle.label(lowR.label) : "",
                    lowP != null && data.isStale(lowP, serverNow), true,
                    targetLow != null ? () -> providerDetailSheet(data, targetLow, visible.size(), now, serverNow, pal) : null);
            addHeroMetricTile(kpis, "最快重置", soonR != null ? Dashboard.resetCountdown(soonR, now) : "—",
                    soonR != null ? soonP.name + " · " + QuotaStyle.label(soonR.label) : "",
                    false, false,
                    targetSoon != null ? () -> providerDetailSheet(data, targetSoon, visible.size(), now, serverNow, pal) : null);
            hero.addView(kpis);
        }
        content.addView(hero);
    }

    private void addHeroMetricTile(LinearLayout row, String title, String value, String caption,
            boolean stale, boolean rightGap, Runnable onClick) {
        LinearLayout tile = vertical(0);
        tile.setPadding(dp(12), dp(9), dp(12), dp(9));
        GradientDrawable bg = ColorOSUi.shape(this, 0x16FFFFFF, 15);
        if (onClick != null) {
            ColorOSUi.tappable(tile, bg, 0x26FFFFFF, onClick);
        } else {
            tile.setBackground(bg);
        }
        LinearLayout head = line();
        expand(head, text(title, 11f, 0xB3ECF4FF, ColorOSUi.FONT_REGULAR));
        TextView val = text(value, 14f, 0xffffffff, ColorOSUi.FONT_BOLD);
        val.setFontFeatureSettings("tnum");
        strike(val, stale);
        head.addView(val);
        tile.addView(head);

        if (!caption.isEmpty()) {
            space(tile, 2.5f);
            TextView cap = text(caption, 11f, 0xCCECF4FF, ColorOSUi.FONT_REGULAR);
            cap.setMaxLines(1);
            cap.setEllipsize(TextUtils.TruncateAt.END);
            tile.addView(cap);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (rightGap) lp.setMarginEnd(dp(8));
        row.addView(tile, lp);
    }

    private void heroModePickerSheet(int currentMode, WidgetPolicy policy, QuotaStyle.AppPalette pal) {
        LinearLayout sheet = vertical(0);
        Dialog dialog = ColorOSUi.createBottomSheet(this, sheet, pal);
        space(sheet, 14);
        sheet.addView(text("首页主视觉卡展示策略", 18.5f, pal.ink, ColorOSUi.FONT_BOLD));
        space(sheet, 4);
        sheet.addView(text("选择首页顶部凝光大卡优先聚焦的配额指标", 13f, pal.muted, ColorOSUi.FONT_REGULAR));
        space(sheet, 14);

        LinearLayout group = vertical(0);
        group.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, 18));
        int[] modes = {WidgetPolicy.HERO_WEEKLY, WidgetPolicy.HERO_SOONEST, WidgetPolicy.HERO_BINDING, WidgetPolicy.HERO_HIDDEN};
        String[] titles = {"周限重置优先", "最快重置优先", "剩余最少优先", "隐藏顶部主视觉卡"};
        String[] subs = {
            "默认突出显示最早重置的每周配额窗口",
            "聚焦任意周期中距离下次重置最近的服务",
            "聚焦当前剩余百分比最低的最紧缺窗口",
            "首页直接从服务配额列表开始展示（可在桌面卡片设置中恢复）"
        };
        for (int i = 0; i < modes.length; i++) {
            final int m = modes[i];
            final String labelName = titles[i];
            boolean selected = currentMode == m;
            LinearLayout item = line();
            item.setPadding(dp(15), dp(13), dp(15), dp(13));
            LinearLayout col = vertical(0);
            col.addView(text(labelName, 15f, selected ? pal.accent : pal.ink, ColorOSUi.FONT_MEDIUM));
            space(col, 2);
            col.addView(text(subs[i], 12f, pal.muted, ColorOSUi.FONT_REGULAR));
            expand(item, col);
            if (selected) {
                space(item, 8);
                item.addView(icon(R.drawable.ic_check, pal.accent), dp(18), dp(18));
            }
            ColorOSUi.tappable(item, ColorOSUi.shape(this, 0x00000000, 18), pal.ripple, () -> {
                policy.setHeroMode(m);
                dialog.dismiss();
                render();
                ColorOSUi.toastOk(this, "已切换为：" + labelName);
            });
            group.addView(item);
            if (i < modes.length - 1) group.addView(ColorOSUi.hairline(this, pal, 15));
        }
        sheet.addView(group);
        dialog.show();
    }

    // MARK: - Capsule Filter Strip & Provider Cards

    private void filterStrip(Dashboard data, QuotaStyle.AppPalette pal) {
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setClipToPadding(false);
        LinearLayout row = line();
        row.setPadding(dp(2), dp(2), dp(2), dp(2));
        Set<String> hidden = new HashSet<>(store.hidden());
        boolean allVisible = hidden.isEmpty();

        TextView allChip = filterCapsule("全部 " + data.providers.size(), allVisible, pal, () -> {
            store.prefs.edit().putStringSet("hidden", new HashSet<>()).apply();
            QuotaWidget.render(this);
        });
        row.addView(allChip);

        for (Dashboard.Provider p : data.providers) {
            space(row, 7);
            boolean shown = !hidden.contains(p.id);
            TextView chip = filterCapsule(p.name, shown, pal, () -> {
                Set<String> next = new HashSet<>(store.hidden());
                if (shown && data.providers.size() - next.size() <= 1) {
                    ColorOSUi.toastWarn(this, "请至少保留一项显示的服务");
                    return;
                }
                if (shown) next.add(p.id);
                else next.remove(p.id);
                store.prefs.edit().putStringSet("hidden", next).apply();
                QuotaWidget.render(this);
            });
            row.addView(chip);
        }
        strip.addView(row);
        content.addView(strip);
    }

    private TextView filterCapsule(String title, boolean active, QuotaStyle.AppPalette pal, Runnable action) {
        TextView t = text(title, 12.5f, active ? pal.accent : pal.muted,
                active ? ColorOSUi.FONT_MEDIUM : ColorOSUi.FONT_REGULAR);
        t.setPadding(dp(13), dp(7), dp(13), dp(7));
        GradientDrawable bg = active
                ? ColorOSUi.capsule(this, pal.accentSoft)
                : ColorOSUi.borderedCapsule(this, pal.surface, pal.dark ? pal.cardStroke : 0);
        ColorOSUi.tappable(t, bg, pal.ripple, action);
        if (!active && !pal.dark) {
            t.setElevation(dp(1));
            if (Build.VERSION.SDK_INT >= 28) {
                t.setOutlineAmbientShadowColor(0x0D0F172A);
                t.setOutlineSpotShadowColor(0x140F172A);
            }
        }
        return t;
    }

    private View providerAvatar(Dashboard.Provider p, float sizeDp, float iconDp, QuotaStyle.AppPalette pal) {
        int res = QuotaStyle.brandDrawable(p.id);
        int accent = QuotaStyle.ink(p.id, pal.dark);
        if (res != 0) {
            FrameLayout wrap = new FrameLayout(this);
            wrap.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, sizeDp * 0.31f));
            ImageView img = icon(res, 0);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER);
            wrap.addView(img, lp);
            return wrap;
        }
        TextView mono = text(p.name.isEmpty() ? "A" : p.name.substring(0, 1).toUpperCase(Locale.ROOT),
                iconDp * 0.68f, 0xffffffff, ColorOSUi.FONT_BOLD);
        mono.setGravity(Gravity.CENTER);
        mono.setBackground(ColorOSUi.shape(this, accent, sizeDp * 0.31f));
        return mono;
    }

    private TextView subtleTag(String label, int fg, int bg) {
        TextView pill = text(label, 11f, fg, ColorOSUi.FONT_MEDIUM);
        pill.setPadding(dp(8.5f), dp(3f), dp(8.5f), dp(3f));
        pill.setBackground(ColorOSUi.capsule(this, bg));
        return pill;
    }

    /**
     * Clean OPPO ColorOS Provider Card:
     * - Zero "正常" clutter badges and zero repeated multi-line stale warnings
     * - Only concise anomaly pill ("余量告急" / "余量偏低" / "缓存") when relevant
     * - Tap anywhere on the card to open a rich Provider Detail Sheet
     */
    private void providerCard(Dashboard data, Dashboard.Provider p, int visibleCount,
            long now, long serverNow, QuotaStyle.AppPalette pal) {
        boolean stale = data.isStale(p, serverNow);
        LinearLayout box = vertical(0);
        box.setPadding(dp(16), dp(15), dp(16), dp(16));
        ColorOSUi.tappableCard(box, pal, 22, 2.5f,
                () -> providerDetailSheet(data, p, visibleCount, now, serverNow, pal));

        LinearLayout head = line();
        head.addView(providerAvatar(p, 34, 21, pal), dp(34), dp(34));
        space(head, 11);
        expand(head, text(p.name, 16.5f, pal.ink, ColorOSUi.FONT_BOLD));

        double lowest = p.lowestPercent();
        if (stale) {
            head.addView(subtleTag("缓存", pal.warn, pal.warnSoft));
            space(head, 6);
        } else if (!Double.isNaN(lowest) && lowest < 25) {
            boolean crit = lowest < 10;
            head.addView(subtleTag(crit ? "余量告急" : "余量偏低",
                    crit ? pal.crit : pal.warn, crit ? pal.critSoft : pal.warnSoft));
            space(head, 6);
        }
        head.addView(icon(R.drawable.ic_chevron_right, pal.muted), dp(15), dp(15));
        box.addView(head);

        for (Dashboard.Row row : p.rows) {
            space(box, 13);
            boolean messageOnly = row.value.isEmpty() && !Double.isFinite(row.percent);
            LinearLayout rowHead = line();
            TextView lbl = text(QuotaStyle.label(row.label), 14f,
                    messageOnly ? pal.muted : pal.subInk, ColorOSUi.FONT_MEDIUM);
            lbl.setMaxLines(1);
            lbl.setEllipsize(TextUtils.TruncateAt.END);
            expand(rowHead, lbl);

            if (row.reset > 0) {
                space(rowHead, 8);
                boolean passed = row.reset <= now;
                TextView cd = text(passed ? "待刷新" : "↻ " + Dashboard.compactCountdown(row, now),
                        12f, pal.muted, ColorOSUi.FONT_REGULAR);
                cd.setFontFeatureSettings("tnum");
                cd.setMaxLines(1);
                rowHead.addView(cd);
            }
            if (!row.value.isEmpty()) {
                space(rowHead, 10);
                int valColor = stale ? pal.muted : (Double.isFinite(row.percent) && row.percent < 10 ? pal.crit
                        : (Double.isFinite(row.percent) && row.percent < 25 ? pal.warn : pal.ink));
                TextView value = text(row.value, 16.5f, valColor, ColorOSUi.FONT_BOLD);
                value.setFontFeatureSettings("tnum");
                strike(value, stale);
                rowHead.addView(value);
            }
            box.addView(rowHead);

            if (Double.isFinite(row.percent)) {
                space(box, 6.5f);
                int fill = stale ? ((pal.muted & 0x00FFFFFF) | 0x55000000) : QuotaStyle.barColor(p.id, row.percent, pal);
                box.addView(new QuotaBar(this, row.percent, pal.surfaceAlt, fill), -1, dp(6));
            }
        }
        content.addView(box);
    }

    /**
     * Provider Detail Popover Sheet: surfaces timestamps, stale context, exact wall-clock reset times,
     * and quick actions on demand instead of cluttering the main list.
     */
    private void providerDetailSheet(Dashboard data, Dashboard.Provider p, int visibleCount,
            long now, long serverNow, QuotaStyle.AppPalette pal) {
        boolean stale = data.isStale(p, serverNow);
        LinearLayout sheet = vertical(0);
        Dialog dialog = ColorOSUi.createBottomSheet(this, sheet, pal);
        space(sheet, 14);

        LinearLayout head = line();
        head.addView(providerAvatar(p, 42, 26, pal), dp(42), dp(42));
        space(head, 12);
        LinearLayout titleCol = vertical(0);
        titleCol.addView(text(p.name, 19.5f, pal.ink, ColorOSUi.FONT_BOLD));
        long stamp = data.dataTime(p);
        String sub = stamp > 0 ? "数据采样于 " + Dashboard.when(stamp) : "等待首次同步";
        titleCol.addView(text(sub, 12.5f, pal.muted, ColorOSUi.FONT_REGULAR));
        expand(head, titleCol);
        if (stale) {
            head.addView(subtleTag("过时缓存", pal.warn, pal.warnSoft));
        }
        sheet.addView(head);

        if (stale) {
            space(sheet, 12);
            LinearLayout notice = line();
            notice.setGravity(Gravity.TOP);
            notice.setPadding(dp(13), dp(11), dp(13), dp(11));
            notice.setBackground(ColorOSUi.shape(this, pal.warnSoft, 15));
            ImageView wi = icon(R.drawable.ic_warning, pal.warn);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(dp(17), dp(17));
            wlp.topMargin = dp(1.5f);
            notice.addView(wi, wlp);
            space(notice, 9);
            String reason = data.offlineAtFetch
                    ? "Mac 当前离线，以下数值为上次成功上报的数据（带删除线），Mac 联网后自动恢复。"
                    : ((!p.note.isEmpty() ? p.note : "该服务暂未刷新") + "，当前保留上次成功读取的数据。");
            expand(notice, text(reason, 12.5f, pal.ink, ColorOSUi.FONT_REGULAR));
            sheet.addView(notice);
        }

        space(sheet, 14);
        LinearLayout rowsCard = vertical(0);
        rowsCard.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, 18));
        for (int i = 0; i < p.rows.size(); i++) {
            Dashboard.Row r = p.rows.get(i);
            LinearLayout item = vertical(0);
            item.setPadding(dp(15), dp(13), dp(15), dp(13));

            LinearLayout rTop = line();
            expand(rTop, text(QuotaStyle.label(r.label), 14.5f, pal.ink, ColorOSUi.FONT_MEDIUM));
            if (!r.value.isEmpty()) {
                int vc = stale ? pal.muted : (Double.isFinite(r.percent) && r.percent < 10 ? pal.crit
                        : (Double.isFinite(r.percent) && r.percent < 25 ? pal.warn : pal.ink));
                TextView v = text(r.value, 17.5f, vc, ColorOSUi.FONT_BOLD);
                v.setFontFeatureSettings("tnum");
                strike(v, stale);
                rTop.addView(v);
            }
            item.addView(rTop);

            if (Double.isFinite(r.percent)) {
                space(item, 7);
                int fill = stale ? ((pal.muted & 0x00FFFFFF) | 0x55000000) : QuotaStyle.barColor(p.id, r.percent, pal);
                item.addView(new QuotaBar(this, r.percent, pal.dark ? 0x22FFFFFF : 0x140F172A, fill), -1, dp(6));
            }

            if (r.reset > 0) {
                space(item, 6);
                LinearLayout metaRow = line();
                expand(metaRow, text(Dashboard.resetLabel(r, now), 12f, pal.muted, ColorOSUi.FONT_REGULAR));
                TextView exact = text(Dashboard.when(r.reset) + " 重置", 12f, pal.subInk, ColorOSUi.FONT_MEDIUM);
                exact.setFontFeatureSettings("tnum");
                metaRow.addView(exact);
                item.addView(metaRow);
            }
            rowsCard.addView(item);
            if (i < p.rows.size() - 1) rowsCard.addView(ColorOSUi.hairline(this, pal, 15));
        }
        sheet.addView(rowsCard);

        space(sheet, 16);
        primaryCapsuleButton(sheet, "配置桌面卡片显示行为", pal, () -> {
            dialog.dismiss();
            openWidgetSettings();
        });
        if (visibleCount > 1) {
            space(sheet, 9);
            secondaryCapsuleButton(sheet, "在首页暂时隐藏 " + p.name, pal, () -> {
                Set<String> next = new HashSet<>(store.hidden());
                next.add(p.id);
                store.prefs.edit().putStringSet("hidden", next).apply();
                QuotaWidget.render(this);
                dialog.dismiss();
                ColorOSUi.toastInfo(this, "已隐藏 " + p.name + "，可在筛选栏随时恢复");
            });
        }
        dialog.show();
    }

    private void emptyStateCard(boolean noSnapshotYet, QuotaStyle.AppPalette pal) {
        LinearLayout card = vertical(24);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        ColorOSUi.styleCard(card, pal, 22, 2);
        FrameLayout halo = new FrameLayout(this);
        halo.setBackground(ColorOSUi.capsule(this, pal.accentSoft));
        halo.addView(icon(R.drawable.ic_clock, pal.accent),
                new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        card.addView(halo, new LinearLayout.LayoutParams(dp(48), dp(48)));
        space(card, 12);
        card.addView(text(noSnapshotYet ? "正在等待首份配额快照" : "已隐藏全部服务", 16f, pal.ink, ColorOSUi.FONT_BOLD));
        space(card, 5);
        TextView desc = text(noSnapshotYet
                ? "请确认 Mac 端上报服务正在运行，随后轻点右上角刷新"
                : "轻点上方筛选胶囊即可恢复需要展示的服务", 13f, pal.muted, ColorOSUi.FONT_REGULAR);
        desc.setGravity(Gravity.CENTER);
        card.addView(desc);
        content.addView(card);
    }

    private void openWidgetSettings() {
        startActivity(new Intent(this, WidgetSettingsActivity.class));
    }

    // MARK: - Pairing Screen & Help Sheet

    private void stepLabel(String number, String title, QuotaStyle.AppPalette pal, LinearLayout parent) {
        LinearLayout row = line();
        TextView n = text(number, 11.5f, pal.accent, ColorOSUi.FONT_BOLD);
        n.setGravity(Gravity.CENTER);
        n.setBackground(ColorOSUi.capsule(this, pal.accentSoft));
        row.addView(n, dp(22), dp(22));
        space(row, 8);
        expand(row, text(title, 14.5f, pal.ink, ColorOSUi.FONT_MEDIUM));
        parent.addView(row);
    }

    private EditText styledInput(String value, String hint, int inputType, QuotaStyle.AppPalette pal) {
        EditText edit = new EditText(this);
        edit.setText(value);
        edit.setHint(hint);
        edit.setHintTextColor(pal.muted);
        edit.setTextColor(pal.ink);
        edit.setTextSize(15.5f);
        edit.setTypeface(ColorOSUi.FONT_REGULAR);
        edit.setInputType(inputType);
        edit.setSingleLine(true);
        edit.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, 15));
        edit.setPadding(dp(15), dp(13), dp(15), dp(13));
        return edit;
    }

    private void pairingScreen(QuotaStyle.AppPalette pal) {
        pairFormShown = true;

        // Top bar with optional back button (when re-pairing) and Help Modal trigger
        LinearLayout nav = line();
        if (repairing) {
            ImageView back = circleActionButton(R.drawable.ic_chevron_left, "返回", pal, () -> {
                repairing = false;
                pairFormShown = false;
                render();
            });
            nav.addView(back, dp(38), dp(38));
            space(nav, 10);
        }
        expand(nav, new Space(this));
        LinearLayout helpBtn = line();
        helpBtn.setPadding(dp(11), dp(6.5f), dp(12), dp(6.5f));
        helpBtn.addView(icon(R.drawable.ic_info, pal.subInk), dp(15), dp(15));
        space(helpBtn, 5);
        helpBtn.addView(text("配对说明", 12.5f, pal.subInk, ColorOSUi.FONT_MEDIUM));
        ColorOSUi.tappable(helpBtn, ColorOSUi.borderedCapsule(this, pal.surface, pal.dark ? pal.cardStroke : 0),
                pal.ripple, () -> pairingHelpSheet(pal));
        nav.addView(helpBtn);
        content.addView(nav);

        space(content, 16);
        LinearLayout hero = vertical(0);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.addView(icon(R.drawable.ic_quota, 0), dp(54), dp(54));
        space(hero, 12);
        TextView hTitle = text(repairing ? "重新连接服务器" : "连接你的 Mac", 25f, pal.ink, ColorOSUi.FONT_BOLD);
        hTitle.setGravity(Gravity.CENTER);
        hero.addView(hTitle);
        space(hero, 5);
        TextView hSub = text("输入中转地址与 8 位一次性配对码，即刻同步配额", 13.5f, pal.muted, ColorOSUi.FONT_REGULAR);
        hSub.setGravity(Gravity.CENTER);
        hero.addView(hSub);
        content.addView(hero);

        space(content, 22);
        LinearLayout card = vertical(0);
        card.setPadding(dp(18), dp(18), dp(18), dp(20));
        ColorOSUi.styleCard(card, pal, 24, 3.5f);

        stepLabel("1", "中转服务器地址", pal, card);
        space(card, 8);
        String saved = store.pairOrigin();
        if (saved.isEmpty() && !store.endpoint().isEmpty()) {
            try { saved = QuotaStore.origin(store.endpoint()); } catch (IllegalArgumentException ignored) { saved = ""; }
        }
        pairAddress = styledInput(saved.replaceFirst("^https://", ""), "quota.example.com",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, pal);
        pairAddress.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        card.addView(pairAddress, -1, -2);

        space(card, 18);
        stepLabel("2", "在服务器终端获取配对码", pal, card);
        space(card, 8);
        LinearLayout cmdBox = line();
        cmdBox.setPadding(dp(15), dp(9), dp(9), dp(9));
        cmdBox.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, 15));
        TextView cmd = text(PAIR_COMMAND, 14.5f, pal.ink, Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        cmd.setTextIsSelectable(true);
        expand(cmdBox, cmd);

        LinearLayout copyBtn = line();
        copyBtn.setPadding(dp(11), dp(6.5f), dp(12), dp(6.5f));
        copyBtn.addView(icon(R.drawable.ic_copy, pal.accent), dp(14), dp(14));
        space(copyBtn, 4);
        copyBtn.addView(text("复制", 12f, pal.accent, ColorOSUi.FONT_MEDIUM));
        ColorOSUi.tappable(copyBtn, ColorOSUi.capsule(this, pal.accentSoft), pal.ripple, () -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("CodexBar", PAIR_COMMAND));
                ColorOSUi.toastOk(this, "已复制终端命令");
            }
        });
        cmdBox.addView(copyBtn);
        card.addView(cmdBox, -1, -2);

        space(card, 18);
        stepLabel("3", "输入 8 位配对码", pal, card);
        space(card, 8);
        pairCode = styledInput("", "K7QF2MXD", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, pal);
        pairCode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pairCode.setTextSize(23f);
        pairCode.setLetterSpacing(0.30f);
        pairCode.setGravity(Gravity.CENTER);
        pairCode.setImeOptions(EditorInfo.IME_ACTION_DONE);
        pairCode.setFilters(new InputFilter[]{(source, start, end, dest, dstart, dend) -> {
            StringBuilder out = new StringBuilder();
            for (int i = start; i < end; i++) {
                char c = Character.toUpperCase(source.charAt(i));
                if (c == 'O') c = '0';
                else if (c == 'I' || c == 'L') c = '1';
                if ((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z')) out.append(c);
            }
            return out.toString().contentEquals(source.subSequence(start, end)) ? null : out.toString();
        }, new InputFilter.LengthFilter(8)});
        pairCode.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (pairError != null) pairError.setVisibility(View.GONE);
                if (s.length() == 8 && !pairing && pairAddress.getText().toString().trim().length() > 0) {
                    submitPairing();
                }
            }
        });
        pairCode.setOnEditorActionListener((v, actionId, event) -> {
            submitPairing();
            return true;
        });
        card.addView(pairCode, -1, -2);

        pairError = text("", 12.5f, pal.crit, ColorOSUi.FONT_MEDIUM);
        pairError.setVisibility(View.GONE);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-1, -2);
        elp.topMargin = dp(10);
        card.addView(pairError, elp);

        space(card, 18);
        pairButton = primaryCapsuleButton(card, "连接并同步", pal, this::submitPairing);
        if (repairing) {
            space(card, 10);
            secondaryCapsuleButton(card, "取消", pal, () -> {
                repairing = false;
                pairFormShown = false;
                render();
            });
        }
        content.addView(card);

        if (saved.isEmpty()) pairAddress.requestFocus();
        else pairCode.requestFocus();
    }

    private void pairingHelpSheet(QuotaStyle.AppPalette pal) {
        LinearLayout sheet = vertical(0);
        Dialog dialog = ColorOSUi.createBottomSheet(this, sheet, pal);
        space(sheet, 14);
        sheet.addView(text("配对与安全说明", 19f, pal.ink, ColorOSUi.FONT_BOLD));
        space(sheet, 12);

        LinearLayout box = vertical(15);
        box.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, 18));
        box.addView(text("终端命令说明", 14f, pal.ink, ColorOSUi.FONT_MEDIUM));
        space(box, 3);
        box.addView(text("在中转服务器运行 codexbar pair（若已安装桌面版 CodexBar CLI 则运行 codexbar-mobile pair）。生成的 8 位配对码 10 分钟内有效，仅限单次使用。",
                12.5f, pal.muted, ColorOSUi.FONT_REGULAR));
        space(box, 12);
        box.addView(ColorOSUi.hairline(this, pal, 0));
        space(box, 12);
        box.addView(text("密钥与权限隔离", 14f, pal.ink, ColorOSUi.FONT_MEDIUM));
        space(box, 3);
        box.addView(text("配对完成后，手机仅持有独立的只读访问令牌（由 Android Keystore 硬件级加密存储）。可随时在服务器通过 codexbar devices 查看已连接手机，或通过 codexbar revoke 撤销权限。",
                12.5f, pal.muted, ColorOSUi.FONT_REGULAR));
        sheet.addView(box);

        space(sheet, 16);
        secondaryCapsuleButton(sheet, "知道了", pal, dialog::dismiss);
        dialog.show();
    }

    private String deviceName() {
        String name = Build.VERSION.SDK_INT >= 25
                ? Settings.Global.getString(getContentResolver(), Settings.Global.DEVICE_NAME) : null;
        if (name != null && !name.trim().isEmpty()) return name.trim();
        String maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER;
        String model = Build.MODEL == null ? "Android" : Build.MODEL;
        if (!maker.isEmpty() && !model.toLowerCase(Locale.ROOT).startsWith(maker.toLowerCase(Locale.ROOT))) {
            model = maker.substring(0, 1).toUpperCase(Locale.ROOT) + maker.substring(1) + " " + model;
        }
        return model;
    }

    private void submitPairing() {
        if (pairing || pairAddress == null || pairCode == null) return;
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        String address = pairAddress.getText().toString();
        String code = pairCode.getText().toString();
        pairing = true;
        pairButton.setText("正在验证配对…");
        pairButton.setAlpha(0.65f);
        pairError.setVisibility(View.GONE);
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(pairCode.getWindowToken(), 0);
        String name = deviceName();
        new Thread(() -> {
            String failure = null;
            try { store.pair(address, code, name); }
            catch (QuotaStore.PairingException e) { failure = e.getMessage(); }
            String message = failure;
            handler.post(() -> {
                pairing = false;
                if (isDestroyed()) return;
                if (message == null) {
                    repairing = false;
                    pairFormShown = false;
                    lastAutoNoticeKey = "";
                    QuotaJob.schedule(this);
                    QuotaWidget.render(this);
                    ColorOSUi.toastOk(this, "配对成功，正在同步配额");
                    sync(false);
                } else {
                    pairButton.setText("连接并同步");
                    pairButton.setAlpha(1f);
                    pairError.setText(message);
                    pairError.setTextColor(pal.crit);
                    pairError.setVisibility(View.VISIBLE);
                    ColorOSUi.toastWarn(this, message);
                    pairCode.requestFocus();
                    pairCode.selectAll();
                }
            });
        }, "codexbar-pair").start();
    }

    private void startRepair() {
        repairing = true;
        pairFormShown = false;
        render();
    }

    // MARK: - Connection & Sync Status Popover Sheet

    private void sheetKvRow(LinearLayout parent, String label, String value, int valueColor, QuotaStyle.AppPalette pal) {
        LinearLayout row = line();
        row.setPadding(dp(15), dp(12.5f), dp(15), dp(12.5f));
        TextView l = text(label, 13.5f, pal.muted, ColorOSUi.FONT_REGULAR);
        row.addView(l, dp(72), -2);
        TextView v = text(value, 13.5f, valueColor, ColorOSUi.FONT_MEDIUM);
        v.setGravity(Gravity.END);
        v.setTextIsSelectable(true);
        expand(row, v);
        parent.addView(row);
    }

    private void statusAndConnectionSheet() {
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        Dashboard data = store.dashboard();
        List<Dashboard.Provider> visible = store.visibleProviders(data, null);
        long serverNow = data.serverNow();
        int freshness = data.freshness(visible, serverNow);
        boolean unpaired = store.unpaired();
        String err = store.lastError();

        LinearLayout sheet = vertical(0);
        Dialog dialog = ColorOSUi.createBottomSheet(this, sheet, pal);
        space(sheet, 14);
        sheet.addView(text("连接与同步状态", 19.5f, pal.ink, ColorOSUi.FONT_BOLD));
        space(sheet, 12);

        // Diagnostic summary banner inside the modal (kept completely off the home screen)
        int toneBg, toneFg, toneIcon;
        String summaryTitle, summaryDetail;
        if (unpaired) {
            toneBg = pal.critSoft; toneFg = pal.crit; toneIcon = R.drawable.ic_warning;
            summaryTitle = "配对令牌已失效";
            summaryDetail = "服务器已撤销或重置此手机令牌，重新配对即可恢复自动同步。";
        } else if (!err.isEmpty()) {
            toneBg = pal.warnSoft; toneFg = pal.warn; toneIcon = R.drawable.ic_warning;
            summaryTitle = err;
            summaryDetail = data.generatedAt > 0
                    ? "手机暂时无法拉取新快照，首页保留 " + Dashboard.when(data.generatedAt) + " 的数据。"
                    : "请检查手机网络或服务器运行状态。";
        } else if (freshness == Dashboard.MAC_OFFLINE) {
            toneBg = pal.warnSoft; toneFg = pal.warn; toneIcon = R.drawable.ic_clock;
            summaryTitle = "Mac 已离线";
            summaryDetail = "当前展示 " + Dashboard.when(data.generatedAt) + " 的快照（数值带删除线），Mac 恢复上报后将自动刷新。";
        } else if (freshness == Dashboard.NOT_SYNCED) {
            toneBg = pal.warnSoft; toneFg = pal.warn; toneIcon = R.drawable.ic_clock;
            summaryTitle = "后台同步延迟";
            summaryDetail = "上次数据更新于 " + Dashboard.when(data.generatedAt) + "。可轻点下方立即同步，或开启后台保活。";
        } else if (freshness == Dashboard.PARTIAL) {
            List<String> staleNames = new ArrayList<>();
            for (Dashboard.Provider p : visible) if (data.isStale(p, serverNow)) staleNames.add(p.name);
            toneBg = pal.warnSoft; toneFg = pal.warn; toneIcon = R.drawable.ic_info;
            summaryTitle = "部分服务读取受限";
            summaryDetail = TextUtils.join("、", staleNames) + " 展示上次缓存（带删除线），其余服务已正常同步。";
        } else {
            toneBg = pal.okSoft; toneFg = pal.ok; toneIcon = R.drawable.ic_check;
            summaryTitle = data.generatedAt > 0 ? "同步状态正常" : "已连接服务器";
            summaryDetail = data.generatedAt > 0
                    ? "全部可见服务数据均为最新（截至 " + Dashboard.when(data.generatedAt) + "）。"
                    : "正在等待 Mac 上传第一份配额快照。";
        }

        LinearLayout stateCard = line();
        stateCard.setGravity(Gravity.TOP);
        stateCard.setPadding(dp(14), dp(13), dp(14), dp(13));
        stateCard.setBackground(ColorOSUi.shape(this, toneBg, 18));
        FrameLayout iconHalo = new FrameLayout(this);
        iconHalo.setBackground(ColorOSUi.capsule(this, pal.dark ? 0x22FFFFFF : 0x66FFFFFF));
        iconHalo.addView(icon(toneIcon, toneFg), new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        stateCard.addView(iconHalo, new LinearLayout.LayoutParams(dp(30), dp(30)));
        space(stateCard, 11);
        LinearLayout sCol = vertical(0);
        sCol.addView(text(summaryTitle, 14.5f, pal.ink, ColorOSUi.FONT_BOLD));
        space(sCol, 2.5f);
        sCol.addView(text(summaryDetail, 12.5f, pal.subInk, ColorOSUi.FONT_REGULAR));
        expand(stateCard, sCol);
        sheet.addView(stateCard);

        space(sheet, 12);
        LinearLayout infoGroup = vertical(0);
        infoGroup.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, 18));
        String server;
        try { server = QuotaStore.origin(store.endpoint()); }
        catch (IllegalArgumentException e) { server = store.endpoint(); }
        sheetKvRow(infoGroup, "中转地址", server.replaceFirst("^https://", ""), pal.ink, pal);
        infoGroup.addView(ColorOSUi.hairline(this, pal, 15));
        sheetKvRow(infoGroup, "当前设备", deviceName(), pal.ink, pal);
        if (data.generatedAt > 0) {
            infoGroup.addView(ColorOSUi.hairline(this, pal, 15));
            sheetKvRow(infoGroup, "快照时间", Dashboard.when(data.generatedAt), pal.ink, pal);
        }

        PowerManager pm = getSystemService(PowerManager.class);
        boolean ignoringBattery = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        if (QuotaStyle.isColorOS() || !ignoringBattery) {
            infoGroup.addView(ColorOSUi.hairline(this, pal, 15));
            LinearLayout keepRow = line();
            keepRow.setPadding(dp(15), dp(12.5f), dp(15), dp(12.5f));
            keepRow.addView(icon(R.drawable.ic_battery_bolt, ignoringBattery ? pal.ok : pal.warn), dp(16), dp(16));
            space(keepRow, 8);
            expand(keepRow, text("息屏后台同步保活", 13.5f, pal.ink, ColorOSUi.FONT_MEDIUM));
            keepRow.addView(text(ignoringBattery ? "已优化" : "去设置", 12.5f,
                    ignoringBattery ? pal.muted : pal.accent, ColorOSUi.FONT_MEDIUM));
            space(keepRow, 4);
            keepRow.addView(icon(R.drawable.ic_chevron_right, pal.muted), dp(14), dp(14));
            ColorOSUi.tappable(keepRow, ColorOSUi.shape(this, 0x00000000, 18), pal.ripple, () -> {
                dialog.dismiss();
                batteryKeepAliveSheet(pal);
            });
            infoGroup.addView(keepRow);
        }
        sheet.addView(infoGroup);

        space(sheet, 16);
        if (unpaired) {
            primaryCapsuleButton(sheet, "立即重新配对", pal, () -> {
                dialog.dismiss();
                startRepair();
            });
        } else {
            primaryCapsuleButton(sheet, "立即同步配额", pal, () -> {
                dialog.dismiss();
                sync(true);
            });
            space(sheet, 9);
            secondaryCapsuleButton(sheet, "更换服务器 / 重新配对", pal, () -> {
                dialog.dismiss();
                startRepair();
            });
        }
        space(sheet, 9);
        TextView disconnect = text("断开这台手机", 14.5f, pal.crit, ColorOSUi.FONT_MEDIUM);
        disconnect.setGravity(Gravity.CENTER);
        disconnect.setMinHeight(dp(44));
        ColorOSUi.tappable(disconnect, ColorOSUi.capsule(this, pal.critSoft), 0x22FF4D6A, () -> {
            dialog.dismiss();
            confirmDisconnect(pal);
        });
        sheet.addView(disconnect, -1, -2);
        dialog.show();
    }

    private void batteryKeepAliveSheet(QuotaStyle.AppPalette pal) {
        LinearLayout sheet = vertical(0);
        Dialog dialog = ColorOSUi.createBottomSheet(this, sheet, pal);
        space(sheet, 14);
        sheet.addView(text("ColorOS 后台同步保活", 19f, pal.ink, ColorOSUi.FONT_BOLD));
        space(sheet, 8);
        sheet.addView(text("桌面卡片默认每 15 分钟自动更新一次配额。若系统省电策略限制后台网络，息屏后卡片刷新可能延后。",
                13.5f, pal.muted, ColorOSUi.FONT_REGULAR));
        space(sheet, 12);
        LinearLayout stepBox = vertical(14);
        stepBox.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, 16));
        stepBox.addView(text("推荐设置路径", 13.5f, pal.ink, ColorOSUi.FONT_MEDIUM));
        space(stepBox, 4);
        stepBox.addView(text("应用详情 → 耗电管理 → 开启「允许完全后台行为」", 13f, pal.accent, ColorOSUi.FONT_MEDIUM));
        sheet.addView(stepBox);
        space(sheet, 18);
        primaryCapsuleButton(sheet, "前往应用耗电管理", pal, () -> {
            dialog.dismiss();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        });
        space(sheet, 9);
        secondaryCapsuleButton(sheet, "稍后再说", pal, dialog::dismiss);
        dialog.show();
    }

    private void confirmDisconnect(QuotaStyle.AppPalette pal) {
        ColorOSUi.showConfirmSheet(this,
                "断开这台手机？",
                "将清除本机加密令牌与缓存配额，并同步向服务器撤销访问权限。之后可随时重新配对。",
                "断开连接", true, pal,
                () -> new Thread(() -> {
                    store.disconnect();
                    handler.post(() -> {
                        if (isDestroyed()) return;
                        QuotaWidget.render(this);
                        pairFormShown = false;
                        lastAutoNoticeKey = "";
                        render();
                    });
                }, "codexbar-disconnect").start());
    }

    // MARK: - Quick Widget Studio Sheet

    private void widgetStudio() {
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        LinearLayout sheet = vertical(0);
        Dialog dialog = ColorOSUi.createBottomSheet(this, sheet, pal);
        space(sheet, 14);
        sheet.addView(text("桌面卡片中心", 19.5f, pal.ink, ColorOSUi.FONT_BOLD));
        space(sheet, 4);
        sheet.addView(text("适配 ColorOS 水生圆角与卡片叠放，支持按尺寸定制窗口", 12.5f, pal.muted, ColorOSUi.FONT_REGULAR));

        space(sheet, 14);
        primaryCapsuleButton(sheet, "定制各尺寸布局与 Agent 窗口", pal, () -> {
            dialog.dismiss();
            openWidgetSettings();
        });

        WidgetPolicy policy = new WidgetPolicy(this);
        space(sheet, 12);
        LinearLayout heroRow = line();
        heroRow.setPadding(dp(15), dp(12.5f), dp(14), dp(12.5f));
        expand(heroRow, text("首页主视觉卡", 14.5f, pal.ink, ColorOSUi.FONT_MEDIUM));
        heroRow.addView(text(WidgetPolicy.heroModeName(policy.heroMode()), 13f, pal.muted, ColorOSUi.FONT_REGULAR));
        space(heroRow, 4);
        heroRow.addView(icon(R.drawable.ic_chevron_right, pal.muted), dp(15), dp(15));
        ColorOSUi.tappable(heroRow, ColorOSUi.shape(this, pal.surfaceAlt, 16), pal.ripple, () -> {
            dialog.dismiss();
            heroModePickerSheet(policy.heroMode(), policy, pal);
        });
        sheet.addView(heroRow);

        space(sheet, 16);
        sheet.addView(text("默认卡片外观", 12.5f, pal.muted, ColorOSUi.FONT_MEDIUM));
        space(sheet, 8);
        LinearLayout row1 = line(), row2 = line();
        int curTheme = QuotaWidget.defaultTheme(this);
        addDefaultThemeBtn(row1, QuotaStyle.THEME_AUTO, "跟随系统", curTheme, pal, dialog, true);
        addDefaultThemeBtn(row1, QuotaStyle.THEME_LIGHT, "水生浅色", curTheme, pal, dialog, false);
        addDefaultThemeBtn(row2, QuotaStyle.THEME_DARK, "曜石深色", curTheme, pal, dialog, true);
        addDefaultThemeBtn(row2, QuotaStyle.THEME_AURORA, "深海凝光", curTheme, pal, dialog, false);
        sheet.addView(row1);
        space(sheet, 7);
        sheet.addView(row2);

        AppWidgetManager manager = getSystemService(AppWidgetManager.class);
        if (manager != null && manager.isRequestPinAppWidgetSupported()) {
            space(sheet, 16);
            sheet.addView(text("快速添加到桌面", 12.5f, pal.muted, ColorOSUi.FONT_MEDIUM));
            space(sheet, 8);
            LinearLayout pinGroup = vertical(0);
            pinGroup.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, 18));
            addPinCardRow(pinGroup, "2×2 速览方卡", "同屏展示 4 款 Agent 最紧缺窗口 · 支持叠放",
                    QuotaCompactWidget.class, manager, dialog, pal);
            pinGroup.addView(ColorOSUi.hairline(this, pal, 15));
            addPinCardRow(pinGroup, "4×2 横向双栏卡", "并排对比主副窗口与倒计时 · 支持叠放",
                    QuotaMediumWidget.class, manager, dialog, pal);
            pinGroup.addView(ColorOSUi.hairline(this, pal, 15));
            addPinCardRow(pinGroup, "4×3 全景配额卡", "多栏完整窗口列表 · 支持滑动与自动轮播",
                    QuotaWidget.class, manager, dialog, pal);
            sheet.addView(pinGroup);
        }

        space(sheet, 14);
        secondaryCapsuleButton(sheet, "完成", pal, dialog::dismiss);
        dialog.show();
    }

    private void addDefaultThemeBtn(LinearLayout row, int mode, String label, int current,
            QuotaStyle.AppPalette pal, Dialog parentDialog, boolean rightGap) {
        boolean active = current == mode;
        TextView btn = text(label, 13f, active ? pal.accent : pal.ink,
                active ? ColorOSUi.FONT_MEDIUM : ColorOSUi.FONT_REGULAR);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(40));
        GradientDrawable bg = active
                ? ColorOSUi.borderedCapsule(this, pal.accentSoft, pal.accent)
                : ColorOSUi.capsule(this, pal.surfaceAlt);
        ColorOSUi.tappable(btn, bg, pal.ripple, () -> {
            QuotaWidget.setDefaultTheme(this, mode);
            QuotaWidget.render(this);
            parentDialog.dismiss();
            ColorOSUi.toastOk(this, "卡片外观已切换为：" + label);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (rightGap) lp.setMarginEnd(dp(8));
        row.addView(btn, lp);
    }

    private void addPinCardRow(LinearLayout parent, String title, String subtitle, Class<?> providerCls,
            AppWidgetManager manager, Dialog dialog, QuotaStyle.AppPalette pal) {
        LinearLayout item = line();
        item.setPadding(dp(15), dp(12.5f), dp(13), dp(12.5f));
        LinearLayout textCol = vertical(0);
        textCol.addView(text(title, 14.5f, pal.ink, ColorOSUi.FONT_MEDIUM));
        space(textCol, 2);
        textCol.addView(text(subtitle, 11.5f, pal.muted, ColorOSUi.FONT_REGULAR));
        expand(item, textCol);
        space(item, 10);
        TextView add = text("添加", 12f, pal.accent, ColorOSUi.FONT_MEDIUM);
        add.setPadding(dp(12), dp(6), dp(12), dp(6));
        add.setBackground(ColorOSUi.capsule(this, pal.accentSoft));
        item.addView(add);
        ColorOSUi.tappable(item, ColorOSUi.shape(this, 0x00000000, 18), pal.ripple, () -> {
            boolean ok = manager.requestPinAppWidget(new ComponentName(this, providerCls), null, null);
            dialog.dismiss();
            if (!ok) {
                ColorOSUi.toastInfo(this, "请长按桌面空白处在「卡片中心」添加");
            }
        });
        parent.addView(item);
    }

    private void sync(boolean manual) {
        if (syncing) return;
        syncing = true;
        render();
        QuotaJob.fetch(this, () -> {
            syncing = false;
            if (!isDestroyed()) {
                render();
                maybeEmitStateCapsule(manual);
            }
        });
    }

    // Smooth Aquamorphic pill-capped horizontal quota bar with subtle luminous gradient.
    private static final class QuotaBar extends View {
        private final double percent;
        private final int trackColor, fillColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private LinearGradient shader;
        private float lastFillW = -1f;

        QuotaBar(Context ctx, double percent, int trackColor, int fillColor) {
            super(ctx);
            this.percent = Math.max(0, Math.min(100, percent));
            this.trackColor = trackColor;
            this.fillColor = fillColor;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            if (w <= 0 || h <= 0) return;
            rect.set(0, 0, w, h);
            paint.setShader(null);
            paint.setColor(trackColor);
            canvas.drawRoundRect(rect, r, r, paint);
            if (percent > 0) {
                float fw = Math.min(w, Math.max(h, (float) (w * (percent / 100.0))));
                if (Math.abs(fw - lastFillW) > 1f) {
                    lastFillW = fw;
                    shader = new LinearGradient(0, 0, fw, 0, fillColor, brighten(fillColor), Shader.TileMode.CLAMP);
                }
                rect.set(0, 0, fw, h);
                paint.setShader(shader);
                canvas.drawRoundRect(rect, r, r, paint);
            }
        }

        private static int brighten(int c) {
            int a = (c >>> 24) & 0xff;
            int r = Math.min(255, ((c >>> 16) & 0xff) + 26);
            int g = Math.min(255, ((c >>> 8) & 0xff) + 26);
            int b = Math.min(255, (c & 0xff) + 26);
            return (a << 24) | (r << 16) | (g << 8) | b;
        }
    }
}
