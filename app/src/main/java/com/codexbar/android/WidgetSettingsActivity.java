package com.codexbar.android;

import android.app.Activity;
import android.app.Dialog;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * OPPO ColorOS-styled desktop card customization center:
 * features a live miniature card preview stage, grouped borderless settings rows with bottom-sheet pickers,
 * animated capsule switches, and per-Agent modal window selectors.
 */
public final class WidgetSettingsActivity extends Activity {
    static final String EXTRA_KIND = "initial_kind";

    private QuotaStore store;
    private WidgetPolicy policy;
    private ScrollView scroll;
    private LinearLayout content;
    private int activeKind = QuotaWidget.KIND_COMPACT;
    private int targetWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    /** A provider switch is animating toward a commit; further taps wait for the re-render. */
    private boolean commitPending;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new QuotaStore(this);
        policy = new WidgetPolicy(this);
        policy.recordKnownWindows(store.dashboard());

        Intent intent = getIntent();
        if (intent != null) {
            targetWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
            activeKind = intent.getIntExtra(EXTRA_KIND, QuotaWidget.KIND_COMPACT);
        }
        if (targetWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            AppWidgetManager mgr = AppWidgetManager.getInstance(this);
            activeKind = QuotaWidget.detectKind(this, mgr, targetWidgetId);
        }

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
        int pad = dp(16);
        content.setPadding(pad, dp(14), pad, dp(34));
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            applySafePadding(insets, pad);
            return insets;
        });
        scroll.addView(content);
        setContentView(scroll);
        render();
    }

    @SuppressWarnings("deprecation")
    private void applySafePadding(WindowInsets insets, int basePad) {
        int top, bottom, left, right;
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets sys = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            top = sys.top; bottom = sys.bottom; left = sys.left; right = sys.right;
        } else {
            top = insets.getSystemWindowInsetTop();
            bottom = insets.getSystemWindowInsetBottom();
            left = insets.getSystemWindowInsetLeft();
            right = insets.getSystemWindowInsetRight();
        }
        content.setPadding(basePad + left, Math.max(dp(12), top + dp(8)), basePad + right, dp(34) + bottom);
    }

    private int dp(float n) { return ColorOSUi.dp(this, n); }

    private LinearLayout vertical(int padDp) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        if (padDp > 0) { int p = dp(padDp); l.setPadding(p, p, p, p); }
        return l;
    }

    private LinearLayout line() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private void space(LinearLayout parent, float dpVal) {
        Space s = new Space(this);
        if (parent.getOrientation() == LinearLayout.VERTICAL) parent.addView(s, 1, dp(dpVal));
        else parent.addView(s, dp(dpVal), 1);
    }

    private void expand(LinearLayout parent, View child) {
        parent.addView(child, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private TextView text(String val, float sp, int color, Typeface font) {
        return ColorOSUi.label(this, val, sp, color, font);
    }

    private ImageView icon(int res, int tint) {
        return ColorOSUi.iconView(this, res, tint);
    }

    private WidgetPolicy.ScopeConfig currentConfig() {
        if (targetWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            WidgetPolicy.ScopeConfig over = policy.loadWidgetOverride(targetWidgetId);
            if (over != null) return over;
            WidgetPolicy.ScopeConfig base = policy.loadSize(activeKind);
            base.enabledOverride = false;
            return base;
        }
        return policy.loadSize(activeKind);
    }

    private void commitConfig(WidgetPolicy.ScopeConfig cfg, String toastMessage) {
        if (targetWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            cfg.enabledOverride = true;
            policy.saveWidgetOverride(targetWidgetId, cfg);
        } else {
            policy.saveSize(activeKind, cfg);
        }
        QuotaWidget.configPrefs(this).edit().remove("page_" + targetWidgetId).apply();
        QuotaWidget.render(this);
        render();
        ColorOSUi.toastOk(this, toastMessage != null ? toastMessage : "已更新桌面卡片");
    }

    private void render() {
        if (content == null || isDestroyed()) return;
        final int prevScroll = scroll.getScrollY();
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        scroll.setBackgroundColor(pal.bg);
        content.removeAllViews();

        boolean singleCardMode = targetWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID;
        Dashboard data = store.dashboard();
        long now = System.currentTimeMillis();

        // Top Navigation Bar
        LinearLayout top = line();
        top.setPadding(dp(2), dp(2), dp(2), dp(2));
        ImageView back = icon(R.drawable.ic_chevron_left, pal.ink);
        int bp = dp(9.5f);
        back.setPadding(bp, bp, bp, bp);
        back.setContentDescription("返回");
        GradientDrawable backBg = ColorOSUi.borderedCapsule(this, pal.surface, pal.dark ? pal.cardStroke : 0);
        ColorOSUi.tappable(back, backBg, pal.ripple, this::finish);
        if (!pal.dark) back.setElevation(dp(2));
        top.addView(back, dp(38), dp(38));
        space(top, 11);

        expand(top, text(singleCardMode ? "编辑此卡片" : "桌面卡片设置", 19.5f, pal.ink, ColorOSUi.FONT_BOLD));

        TextView resetBtn = text("恢复默认", 12.5f, pal.subInk, ColorOSUi.FONT_MEDIUM);
        resetBtn.setPadding(dp(12), dp(6.5f), dp(12), dp(6.5f));
        ColorOSUi.tappable(resetBtn,
                ColorOSUi.borderedCapsule(this, pal.surface, pal.dark ? pal.cardStroke : 0),
                pal.ripple, () -> confirmReset(singleCardMode, pal));
        if (!pal.dark) resetBtn.setElevation(dp(1.5f));
        top.addView(resetBtn);
        content.addView(top);
        space(content, 16);

        if (singleCardMode) {
            renderSingleCardScopeToggle(pal);
            space(content, 14);
        } else {
            renderSizeSegmentedBar(pal);
            space(content, 14);
        }

        WidgetPolicy.ScopeConfig cfg = currentConfig();

        // Live Miniature Card Preview Stage
        renderLivePreviewStage(data, cfg, singleCardMode, now, pal);
        space(content, 18);

        if (singleCardMode && !cfg.enabledOverride) {
            LinearLayout inheritCard = vertical(18);
            ColorOSUi.styleCard(inheritCard, pal, 22, 2.5f);
            inheritCard.addView(text("正在使用「" + WidgetPolicy.sizeTitle(activeKind) + "」通用设置",
                    15f, pal.ink, ColorOSUi.FONT_BOLD));
            space(inheritCard, 5);
            inheritCard.addView(text("桌面上有多张同尺寸卡片时，选择上方「单独设置」可让这张卡片显示不同的服务和配额。",
                    13f, pal.muted, ColorOSUi.FONT_REGULAR));
            space(inheritCard, 14);
            TextView editGlobal = text("编辑「" + WidgetPolicy.sizeTitle(activeKind) + "」通用设置",
                    14f, pal.accent, ColorOSUi.FONT_MEDIUM);
            editGlobal.setGravity(Gravity.CENTER);
            editGlobal.setMinHeight(dp(44));
            ColorOSUi.tappable(editGlobal, ColorOSUi.capsule(this, pal.accentSoft), pal.ripple, () -> {
                targetWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
                render();
            });
            inheritCard.addView(editGlobal);
            content.addView(inheritCard);
            restoreScroll(prevScroll);
            return;
        }

        // Grouped Layout & Strategy Card
        sectionHeader("布局与显示", null, pal);
        space(content, 8);
        renderLayoutSettingsGroup(cfg, singleCardMode, pal);
        space(content, 20);

        // Per-Agent Grouped List
        sectionHeader("服务", "轻点服务可选择配额", pal);
        space(content, 8);
        renderAgentsGroup(data, cfg, now, pal);

        if (!singleCardMode) {
            renderCompactBatteryRowIfNeeded(pal);
        }

        restoreScroll(prevScroll);
    }

    private void restoreScroll(int prevY) {
        if (prevY > 0) scroll.post(() -> scroll.scrollTo(0, prevY));
    }

    private void sectionHeader(String title, String trailingHint, QuotaStyle.AppPalette pal) {
        LinearLayout row = line();
        row.setPadding(dp(4), 0, dp(4), 0);
        expand(row, text(title, 14f, pal.muted, ColorOSUi.FONT_MEDIUM));
        if (trailingHint != null) {
            row.addView(text(trailingHint, 12f, pal.muted, ColorOSUi.FONT_REGULAR));
        }
        content.addView(row);
    }

    private void confirmReset(boolean singleCardMode, QuotaStyle.AppPalette pal) {
        String target = singleCardMode ? "这张卡片的单独设置" : "「" + WidgetPolicy.sizeTitle(activeKind) + "」的设置";
        ColorOSUi.showConfirmSheet(this,
                "恢复默认设置？",
                target + "将恢复为默认。",
                "恢复默认", true, pal, () -> {
                    if (singleCardMode) {
                        WidgetPolicy.ScopeConfig fresh = new WidgetPolicy.ScopeConfig();
                        fresh.enabledOverride = true;
                        policy.saveWidgetOverride(targetWidgetId, fresh);
                    } else {
                        policy.resetSize(activeKind);
                    }
                    QuotaWidget.render(this);
                    render();
                    ColorOSUi.toastOk(this, "已恢复默认");
                });
    }

    // MARK: - Segmented Controls

    private void renderSizeSegmentedBar(QuotaStyle.AppPalette pal) {
        LinearLayout bar = line();
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        bar.setBackground(ColorOSUi.capsule(this, pal.surfaceAlt));
        addSegmentedTab(bar, WidgetPolicy.sizeTitle(QuotaWidget.KIND_COMPACT), activeKind == QuotaWidget.KIND_COMPACT, pal, () -> {
            activeKind = QuotaWidget.KIND_COMPACT;
            render();
        });
        addSegmentedTab(bar, WidgetPolicy.sizeTitle(QuotaWidget.KIND_MEDIUM), activeKind == QuotaWidget.KIND_MEDIUM, pal, () -> {
            activeKind = QuotaWidget.KIND_MEDIUM;
            render();
        });
        addSegmentedTab(bar, WidgetPolicy.sizeTitle(QuotaWidget.KIND_FULL), activeKind == QuotaWidget.KIND_FULL, pal, () -> {
            activeKind = QuotaWidget.KIND_FULL;
            render();
        });
        content.addView(bar);
    }

    private void renderSingleCardScopeToggle(QuotaStyle.AppPalette pal) {
        WidgetPolicy.ScopeConfig over = policy.loadWidgetOverride(targetWidgetId);
        boolean isCustom = over != null && over.enabledOverride;
        LinearLayout bar = line();
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        bar.setBackground(ColorOSUi.capsule(this, pal.surfaceAlt));
        addSegmentedTab(bar, "通用设置", !isCustom, pal, () -> {
            policy.saveWidgetOverride(targetWidgetId, null);
            QuotaWidget.render(this);
            render();
            ColorOSUi.toastInfo(this, "已改用通用设置");
        });
        addSegmentedTab(bar, "单独设置", isCustom, pal, () -> {
            WidgetPolicy.ScopeConfig copy = policy.loadSize(activeKind);
            copy.enabledOverride = true;
            policy.saveWidgetOverride(targetWidgetId, copy);
            QuotaWidget.render(this);
            render();
            ColorOSUi.toastOk(this, "已开启单独设置");
        });
        content.addView(bar);
    }

    private void addSegmentedTab(LinearLayout bar, String title, boolean active,
            QuotaStyle.AppPalette pal, Runnable action) {
        TextView t = text(title, 13.5f, active ? pal.ink : pal.muted,
                active ? ColorOSUi.FONT_BOLD : ColorOSUi.FONT_MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(38));
        GradientDrawable bg = active
                ? ColorOSUi.capsule(this, pal.elevatedTab)
                : ColorOSUi.capsule(this, 0x00000000);
        ColorOSUi.tappable(t, bg, pal.ripple, action);
        if (active && !pal.dark) {
            t.setElevation(dp(2));
            if (Build.VERSION.SDK_INT >= 28) {
                t.setOutlineAmbientShadowColor(0x140F172A);
                t.setOutlineSpotShadowColor(0x1E0F172A);
            }
        }
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
    }

    // MARK: - Live Miniature Widget Preview Stage

    private void renderLivePreviewStage(Dashboard data, WidgetPolicy.ScopeConfig cfg,
            boolean singleCardMode, long now, QuotaStyle.AppPalette pal) {
        LinearLayout stage = vertical(0);
        stage.setPadding(dp(16), dp(16), dp(16), dp(14));
        ColorOSUi.styleCard(stage, pal, 24, 3);

        int rawTheme = singleCardMode
                ? QuotaWidget.configPrefs(this).getInt("theme_" + targetWidgetId, -1)
                : QuotaWidget.defaultTheme(this);
        int resolvedTheme = rawTheme < 0 ? QuotaWidget.defaultTheme(this) : rawTheme;
        QuotaStyle.WidgetPalette wPal = QuotaStyle.widgetPalette(this, resolvedTheme);

        // Wallpaper-tinted backdrop well
        FrameLayout well = new FrameLayout(this);
        int[] stageGrad = wPal.dark
                ? new int[]{0xff182235, 0xff101624}
                : new int[]{0xffDCE7F7, 0xffE9EFFA};
        GradientDrawable wellBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, stageGrad);
        wellBg.setCornerRadius(dp(18));
        well.setBackground(wellBg);
        well.setPadding(dp(16), dp(16), dp(16), dp(16));

        View mock = buildMiniatureWidgetPreview(data, cfg, wPal, now);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                activeKind == QuotaWidget.KIND_COMPACT ? dp(172) : -1, -2, Gravity.CENTER);
        well.addView(mock, mlp);
        stage.addView(well);

        space(stage, 13);
        LinearLayout footer = line();
        String themeLabel = (singleCardMode && rawTheme < 0) ? "跟随默认" : QuotaStyle.themeName(resolvedTheme);
        LinearLayout themeBtn = line();
        themeBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
        themeBtn.addView(text("外观：" + themeLabel + " ▾", 12.5f, pal.subInk, ColorOSUi.FONT_MEDIUM));
        ColorOSUi.tappable(themeBtn, ColorOSUi.capsule(this, pal.surfaceAlt), pal.ripple,
                () -> themePickerSheet(singleCardMode, rawTheme, pal));
        footer.addView(themeBtn);

        expand(footer, new Space(this));

        if (!singleCardMode) {
            AppWidgetManager mgr = getSystemService(AppWidgetManager.class);
            if (mgr != null && mgr.isRequestPinAppWidgetSupported()) {
                TextView pinBtn = text("+ 添加到桌面", 12.5f, 0xffffffff, ColorOSUi.FONT_MEDIUM);
                pinBtn.setPadding(dp(14), dp(7.5f), dp(14), dp(7.5f));
                Class<?> cls = activeKind == QuotaWidget.KIND_COMPACT ? QuotaCompactWidget.class
                        : (activeKind == QuotaWidget.KIND_MEDIUM ? QuotaMediumWidget.class : QuotaWidget.class);
                ColorOSUi.tappable(pinBtn, ColorOSUi.capsule(this, pal.accent), 0x33ffffff, () -> {
                    boolean ok = mgr.requestPinAppWidget(new ComponentName(this, cls), null, null);
                    if (!ok) ColorOSUi.toastInfo(this, "请长按桌面空白处，在「卡片」中添加");
                });
                footer.addView(pinBtn);
            }
        }
        stage.addView(footer);
        content.addView(stage);
    }

    private View buildMiniatureWidgetPreview(Dashboard data, WidgetPolicy.ScopeConfig cfg,
            QuotaStyle.WidgetPalette wPal, long now) {
        List<Dashboard.Provider> list = WidgetPolicy.orderedProviders(data, cfg, store.hidden(), true);
        if (list.isEmpty()) list = sampleProviders(now);

        int cardBg = wPal.mode == QuotaStyle.THEME_AURORA ? 0xff1C223B : (wPal.dark ? 0xff181C26 : 0xffFCFDFF);
        int cellBg = wPal.mode == QuotaStyle.THEME_AURORA ? 0x26FFFFFF : (wPal.dark ? 0xff232836 : 0xffEEF3FA);
        int stroke = wPal.dark ? 0x20FFFFFF : 0x120F172A;

        LinearLayout card = vertical(0);
        card.setPadding(dp(11), dp(10), dp(11), dp(10));
        card.setBackground(ColorOSUi.borderedShape(this, cardBg, stroke, 18));
        card.setElevation(dp(4));

        LinearLayout head = line();
        head.addView(icon(R.drawable.ic_quota, 0), dp(16), dp(16));
        space(head, 5);
        expand(head, text("AI 配额", 11.5f, wPal.ink, ColorOSUi.FONT_BOLD));
        if (activeKind != QuotaWidget.KIND_COMPACT) {
            TextView st = text("刚刚", 9.5f, wPal.muted, ColorOSUi.FONT_REGULAR);
            head.addView(st);
        }
        card.addView(head);
        space(card, 7);

        if (activeKind == QuotaWidget.KIND_COMPACT) {
            int maxRows = cfg.maxRows >= 2 && cfg.maxRows <= 4 ? cfg.maxRows : 4;
            int count = Math.min(maxRows, list.size());
            for (int i = 0; i < count; i++) {
                if (i > 0) space(card, 4);
                Dashboard.Provider p = list.get(i);
                Dashboard.Row r = WidgetPolicy.resolvePrimary(p, cfg, now);
                LinearLayout slot = vertical(0);
                slot.setPadding(dp(7), dp(4.5f), dp(7), dp(5));
                slot.setBackground(ColorOSUi.shape(this, cellBg, 10));
                LinearLayout top = line();
                TextView nm = text(QuotaWidget.compactSlotTitle(p, r), 9.5f, wPal.ink, ColorOSUi.FONT_MEDIUM);
                nm.setMaxLines(1);
                nm.setEllipsize(TextUtils.TruncateAt.END);
                expand(top, nm);
                TextView val = text(r != null && !r.value.isEmpty() ? r.value : "—", 10f,
                        QuotaStyle.widgetValueColor(r != null ? r.percent : Double.NaN, wPal), ColorOSUi.FONT_BOLD);
                val.setFontFeatureSettings("tnum");
                top.addView(val);
                slot.addView(top);
                space(slot, 3);
                slot.addView(miniBar(r != null ? r.percent : Double.NaN, wPal), -1, dp(3));
                card.addView(slot);
            }
        } else {
            int cols = activeKind == QuotaWidget.KIND_MEDIUM
                    ? (cfg.columns >= 2 && cfg.columns <= 3 ? cfg.columns : Math.min(3, Math.max(2, list.size())))
                    : (cfg.columns >= 2 && cfg.columns <= 4 ? cfg.columns : Math.min(3, Math.max(2, list.size())));
            int shown = Math.min(cols, list.size());
            LinearLayout colsRow = line();
            colsRow.setBaselineAligned(false);
            for (int c = 0; c < shown; c++) {
                Dashboard.Provider p = list.get(c);
                Dashboard.Row r0 = activeKind == QuotaWidget.KIND_MEDIUM
                        ? WidgetPolicy.resolvePrimary(p, cfg, now)
                        : (p.rows.isEmpty() ? null : p.rows.get(0));
                Dashboard.Row r1 = activeKind == QuotaWidget.KIND_MEDIUM
                        ? WidgetPolicy.resolveSecondary(p, r0, cfg, now)
                        : (p.rows.size() > 1 ? p.rows.get(1) : null);

                LinearLayout col = vertical(0);
                col.setPadding(dp(8.5f), dp(7), dp(8.5f), dp(7));
                col.setBackground(ColorOSUi.shape(this, cellBg, 12));

                TextView pName = text(p.name, 10.5f, wPal.ink, ColorOSUi.FONT_BOLD);
                pName.setMaxLines(1);
                pName.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(pName);
                space(col, 4);

                LinearLayout l0 = line();
                TextView k0 = text(r0 != null ? QuotaStyle.label(r0.label) : "配额", 9f, wPal.muted, ColorOSUi.FONT_REGULAR);
                k0.setMaxLines(1);
                k0.setEllipsize(TextUtils.TruncateAt.END);
                expand(l0, k0);
                TextView v0 = text(r0 != null ? r0.value : "—", 11f,
                        QuotaStyle.widgetValueColor(r0 != null ? r0.percent : Double.NaN, wPal), ColorOSUi.FONT_BOLD);
                v0.setFontFeatureSettings("tnum");
                l0.addView(v0);
                col.addView(l0);
                space(col, 3);
                col.addView(miniBar(r0 != null ? r0.percent : Double.NaN, wPal), -1, dp(3.5f));

                if (r1 != null) {
                    space(col, 4.5f);
                    LinearLayout l1 = line();
                    TextView k1 = text(QuotaStyle.label(r1.label), 8.5f, wPal.muted, ColorOSUi.FONT_REGULAR);
                    k1.setMaxLines(1);
                    k1.setEllipsize(TextUtils.TruncateAt.END);
                    expand(l1, k1);
                    TextView v1 = text(r1.value, 9.5f, wPal.ink, ColorOSUi.FONT_MEDIUM);
                    v1.setFontFeatureSettings("tnum");
                    l1.addView(v1);
                    col.addView(l1);
                }

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (c < shown - 1) clp.setMarginEnd(dp(6));
                colsRow.addView(col, clp);
            }
            card.addView(colsRow);
        }
        return card;
    }

    private View miniBar(double pct, QuotaStyle.WidgetPalette wPal) {
        FrameLayout track = new FrameLayout(this);
        track.setBackground(ColorOSUi.capsule(this, wPal.dark ? 0x26FFFFFF : 0x1E64748B));
        double clamped = Double.isFinite(pct) ? Math.max(4, Math.min(100, pct)) : 0;
        if (clamped > 0) {
            LinearLayout row = line();
            View fill = new View(this);
            int color = pct < 10 ? 0xffF43F5E : (pct < 25 ? 0xffF59E0B : 0xff00B87A);
            fill.setBackground(ColorOSUi.capsule(this, color));
            row.addView(fill, new LinearLayout.LayoutParams(0, -1, (float) clamped));
            if (clamped < 100) {
                row.addView(new Space(this), new LinearLayout.LayoutParams(0, -1, (float) (100 - clamped)));
            }
            track.addView(row, new FrameLayout.LayoutParams(-1, -1));
        }
        return track;
    }

    private static List<Dashboard.Provider> sampleProviders(long now) {
        List<Dashboard.Provider> list = new ArrayList<>();
        Dashboard.Provider codex = new Dashboard.Provider("codex", "Codex");
        codex.rows.add(new Dashboard.Row("5-hour", "86%", 86, now + 10_800_000L, Double.NaN));
        codex.rows.add(new Dashboard.Row("Weekly", "72%", 72, now + 259_200_000L, Double.NaN));
        list.add(codex);

        Dashboard.Provider claude = new Dashboard.Provider("claude", "Claude");
        claude.rows.add(new Dashboard.Row("Session", "58%", 58, now + 7_200_000L, Double.NaN));
        claude.rows.add(new Dashboard.Row("Weekly", "64%", 64, now + 172_800_000L, Double.NaN));
        list.add(claude);

        Dashboard.Provider agy = new Dashboard.Provider("antigravity", "Antigravity");
        agy.rows.add(new Dashboard.Row("Gemini 5-hour", "91%", 91, now + 14_400_000L, Double.NaN));
        agy.rows.add(new Dashboard.Row("Claude/GPT 5-hour", "44%", 44, now + 14_400_000L, Double.NaN));
        list.add(agy);
        return list;
    }

    private void themePickerSheet(boolean singleCardMode, int currentRaw, QuotaStyle.AppPalette pal) {
        List<Option> opts = new ArrayList<>();
        if (singleCardMode) opts.add(new Option(-1, "跟随默认", "与其他卡片使用相同外观"));
        opts.add(new Option(QuotaStyle.THEME_AUTO, QuotaStyle.themeName(QuotaStyle.THEME_AUTO), "随系统深色模式切换"));
        opts.add(new Option(QuotaStyle.THEME_LIGHT, QuotaStyle.themeName(QuotaStyle.THEME_LIGHT), "白色背景"));
        opts.add(new Option(QuotaStyle.THEME_DARK, QuotaStyle.themeName(QuotaStyle.THEME_DARK), "深灰背景"));
        opts.add(new Option(QuotaStyle.THEME_AURORA, QuotaStyle.themeName(QuotaStyle.THEME_AURORA), "深蓝渐变背景"));

        optionPickerSheet("卡片外观", opts, currentRaw, pal, picked -> {
            if (singleCardMode) {
                if (picked < 0) QuotaWidget.configPrefs(this).edit().remove("theme_" + targetWidgetId).apply();
                else QuotaWidget.configPrefs(this).edit().putInt("theme_" + targetWidgetId, picked).apply();
            } else {
                QuotaWidget.setDefaultTheme(this, picked);
            }
            QuotaWidget.render(this);
            render();
            ColorOSUi.toastOk(this, "已更新卡片外观");
        });
    }

    // MARK: - Grouped Layout & Strategy Card

    private void renderLayoutSettingsGroup(WidgetPolicy.ScopeConfig cfg, boolean singleCardMode,
            QuotaStyle.AppPalette pal) {
        LinearLayout card = vertical(0);
        ColorOSUi.styleCard(card, pal, 22, 2.5f);

        if (activeKind == QuotaWidget.KIND_COMPACT) {
            int mr = cfg.maxRows >= 2 && cfg.maxRows <= 4 ? cfg.maxRows : 4;
            addSettingRow(card, "每页行数", mr + " 行", pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(4, "4 行（推荐）", "一页最多显示 4 项"));
                opts.add(new Option(3, "3 行", "间距更宽松"));
                opts.add(new Option(2, "2 行", "间距最宽松"));
                optionPickerSheet("每页行数", opts, mr, pal, val -> {
                    cfg.maxRows = val;
                    commitConfig(cfg, "已更新每页行数");
                });
            });
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addPagingRow(card, cfg, pal);
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addDefaultRuleRow(card, "每个服务显示", cfg, pal);
        } else if (activeKind == QuotaWidget.KIND_MEDIUM) {
            String colVal = cfg.columns == 2 || cfg.columns == 3 ? cfg.columns + " 列" : "自动";
            addSettingRow(card, "列数", colVal, pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(0, "自动", "根据卡片宽度显示 2 或 3 列"));
                opts.add(new Option(2, "2 列", "适合名称较长的配额"));
                opts.add(new Option(3, "3 列", "每页显示 3 个服务"));
                optionPickerSheet("列数", opts, cfg.columns, pal, val -> {
                    cfg.columns = val;
                    commitConfig(cfg, "已更新列数");
                });
            });
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addPagingRow(card, cfg, pal);
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addDefaultRuleRow(card, "主配额", cfg, pal);
        } else {
            String colVal = cfg.columns == 0 ? "自动" : (cfg.columns + " 列");
            addSettingRow(card, "列数", colVal, pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(0, "自动", "根据卡片宽度显示 2–4 列"));
                opts.add(new Option(2, "2 列", "适合服务较少时"));
                opts.add(new Option(3, "3 列", "适合常见的 4×3 尺寸"));
                opts.add(new Option(4, "4 列", "一页显示最多内容"));
                optionPickerSheet("列数", opts, cfg.columns, pal, val -> {
                    cfg.columns = val;
                    commitConfig(cfg, "已更新列数");
                });
            });
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addSettingRow(card, "浏览方式", cfg.autoFlip ? "自动轮播" : "上下滑动", pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(0, "上下滑动", "在卡片内滚动查看全部配额"));
                opts.add(new Option(1, "自动轮播", "定时自动翻页，也可轻点卡片右上角切换"));
                optionPickerSheet("浏览方式", opts, cfg.autoFlip ? 1 : 0, pal, val -> {
                    cfg.autoFlip = val == 1;
                    commitConfig(cfg, "已更新浏览方式");
                });
            });

            if (cfg.autoFlip) {
                card.addView(ColorOSUi.hairline(this, pal, 16));
                String rVal = cfg.maxRows == 0 ? "自动" : (cfg.maxRows + " 行");
                addSettingRow(card, "每页行数", rVal, pal, () -> {
                    List<Option> opts = new ArrayList<>();
                    opts.add(new Option(0, "自动", "根据卡片高度填满"));
                    opts.add(new Option(1, "1 行", null));
                    opts.add(new Option(2, "2 行", null));
                    opts.add(new Option(3, "3 行", null));
                    optionPickerSheet("每页行数", opts, cfg.maxRows, pal, val -> {
                        cfg.maxRows = val;
                        commitConfig(cfg, "已更新每页行数");
                    });
                });
            }
        }

        if (!singleCardMode) {
            card.addView(ColorOSUi.hairline(this, pal, 16));
            int hm = policy.heroMode();
            addSettingRow(card, "首页概览卡", WidgetPolicy.heroModeName(hm), pal, () -> {
                List<Option> opts = new ArrayList<>();
                for (int mode : new int[]{WidgetPolicy.HERO_WEEKLY, WidgetPolicy.HERO_SOONEST,
                        WidgetPolicy.HERO_BINDING, WidgetPolicy.HERO_HIDDEN}) {
                    opts.add(new Option(mode, WidgetPolicy.heroModeName(mode), WidgetPolicy.heroModeHint(mode)));
                }
                optionPickerSheet("首页概览卡", opts, hm, pal, val -> {
                    policy.setHeroMode(val);
                    render();
                    ColorOSUi.toastOk(this, "已更新首页概览卡");
                });
            });
        }

        content.addView(card);
    }

    private void addPagingRow(LinearLayout card, WidgetPolicy.ScopeConfig cfg, QuotaStyle.AppPalette pal) {
        addSettingRow(card, "服务较多时", cfg.paging ? "翻页查看" : "仅显示第一页", pal, () -> {
            List<Option> opts = new ArrayList<>();
            opts.add(new Option(1, "翻页查看", "在卡片右上角翻页"));
            opts.add(new Option(0, "仅显示第一页", "只显示排在前面的服务"));
            optionPickerSheet("服务较多时", opts, cfg.paging ? 1 : 0, pal, val -> {
                cfg.paging = val == 1;
                commitConfig(cfg, "已更新翻页设置");
            });
        });
    }

    private void addDefaultRuleRow(LinearLayout card, String title, WidgetPolicy.ScopeConfig cfg,
            QuotaStyle.AppPalette pal) {
        addSettingRow(card, title, WidgetPolicy.ruleLabel(cfg.defaultRule), pal, () -> {
            String[] specs = {
                WidgetPolicy.RULE_BINDING,
                WidgetPolicy.RULE_SESSION,
                WidgetPolicy.RULE_WEEKLY,
                WidgetPolicy.RULE_FIRST
            };
            String[] descs = {
                "自动选择剩余比例最低的配额",
                "优先显示 5 小时或会话配额",
                "优先显示每周配额",
                "始终显示服务的第一项配额"
            };
            int curIdx = 0;
            List<Option> opts = new ArrayList<>();
            for (int i = 0; i < specs.length; i++) {
                if (specs[i].equals(cfg.defaultRule)) curIdx = i;
                opts.add(new Option(i, WidgetPolicy.ruleLabel(specs[i]), descs[i]));
            }
            optionPickerSheet(title, opts, curIdx, pal, idx -> {
                cfg.defaultRule = specs[idx];
                commitConfig(cfg, "已更新显示规则");
            });
        });
    }

    private void addSettingRow(LinearLayout parent, String title, String value,
            QuotaStyle.AppPalette pal, Runnable onClick) {
        LinearLayout row = line();
        row.setPadding(dp(16), dp(14.5f), dp(14), dp(14.5f));
        expand(row, text(title, 15f, pal.ink, ColorOSUi.FONT_MEDIUM));
        space(row, 10);
        TextView val = text(value, 13.5f, pal.muted, ColorOSUi.FONT_REGULAR);
        val.setMaxLines(1);
        val.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(val);
        space(row, 4);
        row.addView(icon(R.drawable.ic_chevron_right, pal.muted), dp(15), dp(15));
        ColorOSUi.tappable(row, ColorOSUi.shape(this, 0x00000000, 22), pal.ripple, onClick);
        parent.addView(row);
    }

    // MARK: - Grouped Per-Agent List & Agent Window Customization Sheet

    private View providerBadge(Dashboard.Provider p, float sizeDp, float iconDp, QuotaStyle.AppPalette pal) {
        int res = QuotaStyle.brandDrawable(p.id);
        if (res != 0) {
            FrameLayout wrap = new FrameLayout(this);
            wrap.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, sizeDp * 0.31f));
            ImageView img = icon(res, 0);
            wrap.addView(img, new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER));
            return wrap;
        }
        TextView mono = text(p.name.isEmpty() ? "A" : p.name.substring(0, 1).toUpperCase(Locale.ROOT),
                iconDp * 0.68f, 0xffffffff, ColorOSUi.FONT_BOLD);
        mono.setGravity(Gravity.CENTER);
        mono.setBackground(ColorOSUi.shape(this, QuotaStyle.ink(p.id, pal.dark), sizeDp * 0.31f));
        return mono;
    }

    private void renderAgentsGroup(Dashboard data, WidgetPolicy.ScopeConfig cfg, long now, QuotaStyle.AppPalette pal) {
        List<Dashboard.Provider> allOrdered = WidgetPolicy.orderedProviders(data, cfg, null, false);
        if (allOrdered.isEmpty()) {
            LinearLayout empty = vertical(20);
            ColorOSUi.styleCard(empty, pal, 22, 2);
            empty.addView(text("还没有服务数据", 15f, pal.ink, ColorOSUi.FONT_BOLD));
            space(empty, 4);
            empty.addView(text("连接 Mac 并完成首次同步后，可以在这里调整服务顺序和显示的配额。",
                    13f, pal.muted, ColorOSUi.FONT_REGULAR));
            content.addView(empty);
            return;
        }

        List<String> orderIds = new ArrayList<>();
        int enabledCount = 0;
        for (Dashboard.Provider p : allOrdered) {
            orderIds.add(p.id);
            if (!cfg.disabledProviders.contains(p.id)) enabledCount++;
        }

        LinearLayout group = vertical(0);
        ColorOSUi.styleCard(group, pal, 22, 2.5f);

        for (int i = 0; i < allOrdered.size(); i++) {
            final int index = i;
            final Dashboard.Provider p = allOrdered.get(i);
            final boolean enabled = !cfg.disabledProviders.contains(p.id);
            final int totalEnabled = enabledCount;
            WidgetPolicy.AgentRule rule = cfg.agent(p.id);

            LinearLayout row = line();
            row.setPadding(dp(15), dp(13), dp(14), dp(13));
            row.setAlpha(enabled ? 1f : 0.60f);

            row.addView(providerBadge(p, 36, 21, pal), dp(36), dp(36));
            space(row, 11);

            LinearLayout col = vertical(0);
            col.addView(text(p.name, 15.5f, pal.ink, ColorOSUi.FONT_MEDIUM));
            space(col, 2);
            TextView summary = text(agentPreviewSummary(p, cfg, rule, enabled, now),
                    12f, pal.muted, ColorOSUi.FONT_REGULAR);
            summary.setMaxLines(1);
            summary.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(summary);
            expand(row, col);

            if (allOrdered.size() > 1) {
                row.addView(orderBtn(R.drawable.ic_arrow_up, "上移", index > 0, pal, () -> {
                    cfg.providerOrder.clear();
                    cfg.providerOrder.addAll(orderIds);
                    swap(cfg.providerOrder, index, index - 1);
                    commitConfig(cfg, "已调整 " + p.name + " 的顺序");
                }), dp(28), dp(28));
                space(row, 4);
                row.addView(orderBtn(R.drawable.ic_arrow_down, "下移", index < allOrdered.size() - 1, pal, () -> {
                    cfg.providerOrder.clear();
                    cfg.providerOrder.addAll(orderIds);
                    swap(cfg.providerOrder, index, index + 1);
                    commitConfig(cfg, "已调整 " + p.name + " 的顺序");
                }), dp(28), dp(28));
                space(row, 8);
            }

            ColorOSUi.SwitchView sw = new ColorOSUi.SwitchView(this, enabled, pal);
            sw.setContentDescription((enabled ? "隐藏 " : "显示 ") + p.name);
            sw.setOnClickListener(v -> {
                // The commit is delayed for the switch animation, so read the live state rather than the values
                // captured at render time; a second quick tap could otherwise hide every service.
                if (commitPending) return;
                boolean nowEnabled = !cfg.disabledProviders.contains(p.id);
                int liveEnabled = 0;
                for (Dashboard.Provider q : allOrdered) if (!cfg.disabledProviders.contains(q.id)) liveEnabled++;
                if (nowEnabled && liveEnabled <= 1) {
                    ColorOSUi.toastWarn(this, "至少保留一个服务");
                    return;
                }
                commitPending = true;
                sw.setCheckedAnimated(!nowEnabled);
                if (nowEnabled) cfg.disabledProviders.add(p.id);
                else cfg.disabledProviders.remove(p.id);
                sw.postDelayed(() -> {
                    commitPending = false;
                    commitConfig(cfg, (nowEnabled ? "已隐藏 " : "已显示 ") + p.name);
                }, 140);
            });
            row.addView(sw);

            ColorOSUi.tappable(row, ColorOSUi.shape(this, 0x00000000, 22), pal.ripple,
                    () -> agentWindowSheet(p, totalEnabled, cfg, now, pal));

            group.addView(row);
            if (i < allOrdered.size() - 1) {
                group.addView(ColorOSUi.hairline(this, pal, 62));
            }
        }
        content.addView(group);
    }

    private ImageView orderBtn(int iconRes, String desc, boolean active, QuotaStyle.AppPalette pal, Runnable action) {
        ImageView btn = icon(iconRes, active ? pal.subInk : pal.muted);
        int p = dp(6);
        btn.setPadding(p, p, p, p);
        btn.setContentDescription(desc);
        btn.setAlpha(active ? 1f : 0.30f);
        if (active) {
            ColorOSUi.tappable(btn, ColorOSUi.capsule(this, pal.surfaceAlt), pal.ripple, action);
        } else {
            btn.setBackground(ColorOSUi.capsule(this, pal.surfaceAlt));
        }
        return btn;
    }

    private void agentWindowSheet(Dashboard.Provider p, int enabledCount,
            WidgetPolicy.ScopeConfig cfg, long now, QuotaStyle.AppPalette pal) {
        boolean enabled = !cfg.disabledProviders.contains(p.id);
        WidgetPolicy.AgentRule rule = cfg.agent(p.id);
        List<String> windows = policy.knownWindowsFor(p);

        LinearLayout sheet = vertical(0);
        Dialog dialog = ColorOSUi.createBottomSheet(this, sheet, pal);
        space(sheet, 14);

        LinearLayout head = line();
        head.addView(providerBadge(p, 40, 24, pal), dp(40), dp(40));
        space(head, 12);
        LinearLayout col = vertical(0);
        col.addView(text(p.name, 18.5f, pal.ink, ColorOSUi.FONT_BOLD));
        col.addView(text(WidgetPolicy.sizeTitle(activeKind) + " · 显示设置", 12.5f, pal.muted, ColorOSUi.FONT_REGULAR));
        expand(head, col);

        ColorOSUi.SwitchView sw = new ColorOSUi.SwitchView(this, enabled, pal);
        sw.setContentDescription((enabled ? "隐藏 " : "显示 ") + p.name);
        sw.setOnClickListener(v -> {
            if (enabled && enabledCount <= 1) {
                ColorOSUi.warnIn(dialog, this, "至少保留一个服务");
                return;
            }
            if (enabled) cfg.disabledProviders.add(p.id);
            else cfg.disabledProviders.remove(p.id);
            dialog.dismiss();
            commitConfig(cfg, (enabled ? "已隐藏 " : "已显示 ") + p.name);
        });
        head.addView(sw);
        sheet.addView(head);

        if (!enabled) {
            space(sheet, 16);
            TextView tip = text("打开右上角的开关后，可以选择 " + p.name + " 显示哪些配额。",
                    13.5f, pal.muted, ColorOSUi.FONT_REGULAR);
            sheet.addView(tip);
            space(sheet, 16);
            secondaryCapsuleSheetButton(sheet, "完成", pal, dialog::dismiss);
            dialog.show();
            return;
        }

        space(sheet, 16);
        if (activeKind == QuotaWidget.KIND_COMPACT) {
            if (enabledCount == 1 && windows.size() > 1) {
                sheet.addView(text("选择要显示的配额", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
                space(sheet, 9);
                renderWindowToggleFlow(sheet, windows, rule, cfg, dialog, p, enabledCount, now, pal);
            } else {
                sheet.addView(text("显示哪项配额", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
                space(sheet, 9);
                renderPrimarySpecFlow(sheet, windows, rule, cfg, dialog, pal);
            }
        } else if (activeKind == QuotaWidget.KIND_MEDIUM) {
            sheet.addView(text("主配额（含进度条和倒计时）", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
            space(sheet, 9);
            renderPrimarySpecFlow(sheet, windows, rule, cfg, dialog, pal);

            if (windows.size() > 1) {
                space(sheet, 16);
                sheet.addView(text("副配额", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
                space(sheet, 9);
                FlowRow sec = new FlowRow(this, dp(7), dp(7));
                String secondUpdated = "已更新 " + p.name + " 的副配额";
                addSheetChip(sec, WidgetPolicy.ruleLabel(WidgetPolicy.SEC_AUTO),
                        WidgetPolicy.SEC_AUTO.equals(rule.secondarySpec), pal, () -> {
                    rule.secondarySpec = WidgetPolicy.SEC_AUTO;
                    dialog.dismiss();
                    commitConfig(cfg, secondUpdated);
                });
                addSheetChip(sec, WidgetPolicy.ruleLabel(WidgetPolicy.SEC_NONE),
                        WidgetPolicy.SEC_NONE.equals(rule.secondarySpec), pal, () -> {
                    rule.secondarySpec = WidgetPolicy.SEC_NONE;
                    dialog.dismiss();
                    commitConfig(cfg, "已隐藏 " + p.name + " 的副配额");
                });
                addSheetChip(sec, WidgetPolicy.ruleLabel(WidgetPolicy.RULE_SESSION),
                        WidgetPolicy.RULE_SESSION.equals(rule.secondarySpec), pal, () -> {
                    rule.secondarySpec = WidgetPolicy.RULE_SESSION;
                    dialog.dismiss();
                    commitConfig(cfg, secondUpdated);
                });
                addSheetChip(sec, WidgetPolicy.ruleLabel(WidgetPolicy.RULE_WEEKLY),
                        WidgetPolicy.RULE_WEEKLY.equals(rule.secondarySpec), pal, () -> {
                    rule.secondarySpec = WidgetPolicy.RULE_WEEKLY;
                    dialog.dismiss();
                    commitConfig(cfg, secondUpdated);
                });
                for (String w : windows) {
                    String spec = "label:" + w;
                    addSheetChip(sec, QuotaStyle.label(w), spec.equalsIgnoreCase(rule.secondarySpec), pal, () -> {
                        rule.secondarySpec = spec;
                        dialog.dismiss();
                        commitConfig(cfg, secondUpdated);
                    });
                }
                sheet.addView(sec);
            }
        } else {
            sheet.addView(text("选择要显示的配额", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
            space(sheet, 9);
            renderWindowToggleFlow(sheet, windows, rule, cfg, dialog, p, enabledCount, now, pal);
        }

        space(sheet, 18);
        secondaryCapsuleSheetButton(sheet, "完成", pal, dialog::dismiss);
        dialog.show();
    }

    private void renderPrimarySpecFlow(LinearLayout parent, List<String> windows,
            WidgetPolicy.AgentRule rule, WidgetPolicy.ScopeConfig cfg, Dialog dialog, QuotaStyle.AppPalette pal) {
        FlowRow flow = new FlowRow(this, dp(7), dp(7));
        String cur = rule.primarySpec == null ? WidgetPolicy.RULE_DEFAULT : rule.primarySpec;
        String[] rules = {WidgetPolicy.RULE_DEFAULT, WidgetPolicy.RULE_BINDING, WidgetPolicy.RULE_SESSION,
            WidgetPolicy.RULE_WEEKLY};
        for (String spec : rules) {
            String name = WidgetPolicy.ruleLabel(spec);
            addSheetChip(flow, name, spec.equals(cur), pal, () -> {
                rule.primarySpec = spec;
                dialog.dismiss();
                commitConfig(cfg, "已改为「" + name + "」");
            });
        }
        for (String w : windows) {
            String spec = "label:" + w;
            addSheetChip(flow, QuotaStyle.label(w), spec.equalsIgnoreCase(cur), pal, () -> {
                rule.primarySpec = spec;
                dialog.dismiss();
                commitConfig(cfg, "已改为显示「" + QuotaStyle.label(w) + "」");
            });
        }
        parent.addView(flow);
    }

    private void renderWindowToggleFlow(LinearLayout parent, List<String> windows,
            WidgetPolicy.AgentRule rule, WidgetPolicy.ScopeConfig cfg, Dialog dialog,
            Dashboard.Provider p, int enabledCount, long now, QuotaStyle.AppPalette pal) {
        if (windows.isEmpty()) {
            parent.addView(text("完成首次同步后即可选择", 13f, pal.muted, ColorOSUi.FONT_REGULAR));
            return;
        }
        FlowRow flow = new FlowRow(this, dp(7), dp(7));
        for (String w : windows) {
            boolean shown = !rule.hiddenWindows.contains(w);
            addSheetChip(flow, (shown ? "✓ " : "") + QuotaStyle.label(w), shown, pal, () -> {
                if (shown) {
                    if (windows.size() - rule.hiddenWindows.size() <= 1) {
                        ColorOSUi.warnIn(dialog, this, "至少保留一项配额");
                        return;
                    }
                    rule.hiddenWindows.add(w);
                } else {
                    rule.hiddenWindows.remove(w);
                }
                dialog.dismiss();
                commitConfig(cfg, "已更新 " + p.name + " 显示的配额");
                agentWindowSheet(p, enabledCount, cfg, now, pal);
            });
        }
        parent.addView(flow);
    }

    private void addSheetChip(FlowRow parent, String label, boolean active,
            QuotaStyle.AppPalette pal, Runnable click) {
        TextView t = text(label, 13f, active ? pal.accent : pal.ink,
                active ? ColorOSUi.FONT_MEDIUM : ColorOSUi.FONT_REGULAR);
        t.setPadding(dp(13), dp(7.5f), dp(13), dp(7.5f));
        GradientDrawable bg = active
                ? ColorOSUi.borderedCapsule(this, pal.accentSoft, pal.accent)
                : ColorOSUi.capsule(this, pal.surfaceAlt);
        ColorOSUi.tappable(t, bg, pal.ripple, click);
        parent.addView(t);
    }

    private void secondaryCapsuleSheetButton(LinearLayout sheet, String title,
            QuotaStyle.AppPalette pal, Runnable click) {
        TextView b = text(title, 15f, pal.ink, ColorOSUi.FONT_MEDIUM);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(46));
        ColorOSUi.tappable(b, ColorOSUi.capsule(this, pal.surfaceAlt), pal.ripple, click);
        sheet.addView(b, -1, -2);
    }

    private String agentPreviewSummary(Dashboard.Provider p, WidgetPolicy.ScopeConfig cfg,
            WidgetPolicy.AgentRule rule, boolean enabled, long now) {
        if (!enabled) return "已隐藏";
        if (activeKind == QuotaWidget.KIND_COMPACT) {
            Dashboard.Row r = WidgetPolicy.resolvePrimary(p, cfg, now);
            String win = r != null ? QuotaStyle.label(r.label) + (r.value.isEmpty() ? "" : " " + r.value) : "等待数据";
            return WidgetPolicy.ruleLabel(rule.primarySpec) + " · " + win;
        }
        if (activeKind == QuotaWidget.KIND_MEDIUM) {
            Dashboard.Row r0 = WidgetPolicy.resolvePrimary(p, cfg, now);
            Dashboard.Row r1 = WidgetPolicy.resolveSecondary(p, r0, cfg, now);
            String s0 = r0 != null ? QuotaStyle.label(r0.label) : "—";
            String s1 = r1 != null ? QuotaStyle.label(r1.label) : "不显示";
            return "主：" + s0 + " · 副：" + s1;
        }
        int total = p.rows.size();
        int hidden = 0;
        for (Dashboard.Row r : p.rows) if (rule.hiddenWindows.contains(r.label)) hidden++;
        return total > 0 ? "显示 " + Math.max(1, total - hidden) + "/" + total + " 项配额" : "显示全部配额";
    }

    // MARK: - Generic ColorOS Bottom Option Picker Sheet

    private static final class Option {
        final int value;
        final String title, subtitle;
        Option(int value, String title, String subtitle) {
            this.value = value;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    private interface IntConsumer {
        void accept(int value);
    }

    private void optionPickerSheet(String sheetTitle, List<Option> options, int currentValue,
            QuotaStyle.AppPalette pal, IntConsumer onSelect) {
        LinearLayout sheet = vertical(0);
        Dialog dialog = ColorOSUi.createBottomSheet(this, sheet, pal);
        space(sheet, 14);
        sheet.addView(text(sheetTitle, 18.5f, pal.ink, ColorOSUi.FONT_BOLD));
        space(sheet, 12);

        LinearLayout group = vertical(0);
        group.setBackground(ColorOSUi.shape(this, pal.surfaceAlt, 18));
        for (int i = 0; i < options.size(); i++) {
            final Option opt = options.get(i);
            boolean selected = opt.value == currentValue;
            LinearLayout row = line();
            row.setPadding(dp(15), dp(13), dp(15), dp(13));
            LinearLayout col = vertical(0);
            col.addView(text(opt.title, 15f, selected ? pal.accent : pal.ink, ColorOSUi.FONT_MEDIUM));
            if (opt.subtitle != null && !opt.subtitle.isEmpty()) {
                space(col, 2);
                col.addView(text(opt.subtitle, 12f, pal.muted, ColorOSUi.FONT_REGULAR));
            }
            expand(row, col);
            if (selected) {
                space(row, 8);
                row.addView(icon(R.drawable.ic_check, pal.accent), dp(18), dp(18));
            }
            ColorOSUi.tappable(row, ColorOSUi.shape(this, 0x00000000, 18), pal.ripple, () -> {
                dialog.dismiss();
                onSelect.accept(opt.value);
            });
            group.addView(row);
            if (i < options.size() - 1) group.addView(ColorOSUi.hairline(this, pal, 15));
        }
        sheet.addView(group);
        dialog.show();
    }

    // MARK: - Subtle Single-Row Battery Keep-Alive Entry

    private void renderCompactBatteryRowIfNeeded(QuotaStyle.AppPalette pal) {
        PowerManager pm = getSystemService(PowerManager.class);
        boolean ignoring = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        if (!QuotaStyle.isColorOS() && ignoring) return;

        space(content, 18);
        LinearLayout row = line();
        row.setPadding(dp(16), dp(14), dp(14), dp(14));
        ColorOSUi.tappableCard(row, pal, 20, 2f, () -> {
            LinearLayout sheet = vertical(0);
            Dialog dialog = ColorOSUi.createBottomSheet(this, sheet, pal);
            space(sheet, 14);
            sheet.addView(text("允许后台同步", 18.5f, pal.ink, ColorOSUi.FONT_BOLD));
            space(sheet, 8);
            sheet.addView(text("桌面卡片每 15 分钟更新一次。为避免省电策略延迟更新，建议在「应用详情 → 耗电管理」中开启「允许完全后台行为」。",
                    13.5f, pal.muted, ColorOSUi.FONT_REGULAR));
            space(sheet, 18);
            TextView go = text("前往设置", 15f, 0xffffffff, ColorOSUi.FONT_MEDIUM);
            go.setGravity(Gravity.CENTER);
            go.setMinHeight(dp(48));
            ColorOSUi.tappable(go, ColorOSUi.capsule(this, pal.accent), 0x33ffffff, () -> {
                dialog.dismiss();
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            });
            sheet.addView(go, -1, -2);
            space(sheet, 9);
            secondaryCapsuleSheetButton(sheet, "稍后", pal, dialog::dismiss);
            dialog.show();
        });
        row.addView(icon(R.drawable.ic_battery_bolt, ignoring ? pal.ok : pal.warn), dp(18), dp(18));
        space(row, 10);
        expand(row, text("后台同步", 14.5f, pal.ink, ColorOSUi.FONT_MEDIUM));
        row.addView(text(ignoring ? "已允许" : "去设置", 13f, ignoring ? pal.muted : pal.accent, ColorOSUi.FONT_MEDIUM));
        space(row, 4);
        row.addView(icon(R.drawable.ic_chevron_right, pal.muted), dp(15), dp(15));
        content.addView(row);
    }

    private static <T> void swap(List<T> list, int i, int j) {
        T tmp = list.get(i);
        list.set(i, list.get(j));
        list.set(j, tmp);
    }

    // Auto-wrapping capsule chip container used inside modal sheets.
    private static final class FlowRow extends ViewGroup {
        private final int hGap, vGap;

        FlowRow(Context ctx, int hGap, int vGap) {
            super(ctx);
            this.hGap = hGap;
            this.vGap = vGap;
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int maxWidth = MeasureSpec.getSize(widthMeasureSpec);
            int mode = MeasureSpec.getMode(widthMeasureSpec);
            if (mode == MeasureSpec.UNSPECIFIED) maxWidth = Integer.MAX_VALUE;
            int x = 0, y = 0, lineHeight = 0, usedWidth = 0;
            int childSpecW = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.AT_MOST);
            int childSpecH = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                c.measure(childSpecW, childSpecH);
                int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
                if (x > 0 && x + cw > maxWidth) {
                    x = 0;
                    y += lineHeight + vGap;
                    lineHeight = 0;
                }
                x += cw + hGap;
                usedWidth = Math.max(usedWidth, x - hGap);
                lineHeight = Math.max(lineHeight, ch);
            }
            int totalH = y + lineHeight;
            setMeasuredDimension(mode == MeasureSpec.EXACTLY ? maxWidth : usedWidth,
                    resolveSize(totalH, heightMeasureSpec));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int maxWidth = r - l;
            int x = 0, y = 0, lineHeight = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
                if (x > 0 && x + cw > maxWidth) {
                    x = 0;
                    y += lineHeight + vGap;
                    lineHeight = 0;
                }
                c.layout(x, y, x + cw, y + ch);
                x += cw + hGap;
                lineHeight = Math.max(lineHeight, ch);
            }
        }
    }
}
