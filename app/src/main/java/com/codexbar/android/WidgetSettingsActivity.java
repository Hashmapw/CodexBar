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
        ColorOSUi.toastOk(this, toastMessage != null ? toastMessage : "已同步至桌面卡片");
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

        expand(top, text(singleCardMode
                ? "单卡定制 · " + WidgetPolicy.sizeTitle(activeKind)
                : "桌面卡片设置", 19.5f, pal.ink, ColorOSUi.FONT_BOLD));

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
            inheritCard.addView(text("当前跟随「" + WidgetPolicy.sizeTitle(activeKind) + "」全局配置",
                    15f, pal.ink, ColorOSUi.FONT_BOLD));
            space(inheritCard, 5);
            inheritCard.addView(text("若桌面上添加了多张同尺寸卡片，可切换上方「单独定制此卡」为它配置独立的服务与窗口。",
                    13f, pal.muted, ColorOSUi.FONT_REGULAR));
            space(inheritCard, 14);
            TextView editGlobal = text("编辑「" + WidgetPolicy.sizeTitle(activeKind) + "」全局配置",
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
        sectionHeader("布局与展示策略", null, pal);
        space(content, 8);
        renderLayoutSettingsGroup(cfg, singleCardMode, pal);
        space(content, 20);

        // Per-Agent Grouped List
        sectionHeader("服务排序与窗口", "轻点服务定制窗口", pal);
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
        String target = singleCardMode ? "此桌面卡片的定制规则" : WidgetPolicy.sizeTitle(activeKind) + " 的布局与窗口配置";
        ColorOSUi.showConfirmSheet(this,
                "恢复默认设置？",
                "将重置" + target + "为初始推荐状态，并立即刷新桌面小组件。",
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
                    ColorOSUi.toastOk(this, "已恢复默认设置");
                });
    }

    // MARK: - Segmented Controls

    private void renderSizeSegmentedBar(QuotaStyle.AppPalette pal) {
        LinearLayout bar = line();
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        bar.setBackground(ColorOSUi.capsule(this, pal.surfaceAlt));
        addSegmentedTab(bar, "2×2 速览", activeKind == QuotaWidget.KIND_COMPACT, pal, () -> {
            activeKind = QuotaWidget.KIND_COMPACT;
            render();
        });
        addSegmentedTab(bar, "4×2 双栏", activeKind == QuotaWidget.KIND_MEDIUM, pal, () -> {
            activeKind = QuotaWidget.KIND_MEDIUM;
            render();
        });
        addSegmentedTab(bar, "4×3 全景", activeKind == QuotaWidget.KIND_FULL, pal, () -> {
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
        addSegmentedTab(bar, "跟随全局配置", !isCustom, pal, () -> {
            policy.saveWidgetOverride(targetWidgetId, null);
            QuotaWidget.render(this);
            render();
            ColorOSUi.toastInfo(this, "已切换为跟随全局");
        });
        addSegmentedTab(bar, "单独定制此卡", isCustom, pal, () -> {
            WidgetPolicy.ScopeConfig copy = policy.loadSize(activeKind);
            copy.enabledOverride = true;
            policy.saveWidgetOverride(targetWidgetId, copy);
            QuotaWidget.render(this);
            render();
            ColorOSUi.toastOk(this, "已开启单卡独立定制");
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
        String themeLabel = (singleCardMode && rawTheme < 0) ? "跟随全局" : QuotaStyle.themeName(resolvedTheme);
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
                    if (!ok) ColorOSUi.toastInfo(this, "请长按桌面空白处在「卡片中心」添加");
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
                slot.addView(miniBar(r != null ? r.percent : 0, wPal), -1, dp(3));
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
                col.addView(miniBar(r0 != null ? r0.percent : 0, wPal), -1, dp(3.5f));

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
        if (singleCardMode) opts.add(new Option(-1, "跟随全局外观", "继承默认卡片主题设置"));
        opts.add(new Option(QuotaStyle.THEME_AUTO, "跟随系统日夜", "浅色与深色模式自动无缝切换"));
        opts.add(new Option(QuotaStyle.THEME_LIGHT, "水生浅色", "通透雾白底板，清爽耐看"));
        opts.add(new Option(QuotaStyle.THEME_DARK, "曜石深色", "深邃暗色质感，柔和护眼"));
        opts.add(new Option(QuotaStyle.THEME_AURORA, "深海凝光", "ColorOS 凝光暗蓝水生渐变"));

        optionPickerSheet("桌面卡片外观", opts, currentRaw, pal, picked -> {
            if (singleCardMode) {
                if (picked < 0) QuotaWidget.configPrefs(this).edit().remove("theme_" + targetWidgetId).apply();
                else QuotaWidget.configPrefs(this).edit().putInt("theme_" + targetWidgetId, picked).apply();
            } else {
                QuotaWidget.setDefaultTheme(this, picked);
            }
            QuotaWidget.render(this);
            render();
            ColorOSUi.toastOk(this, "已应用卡片外观");
        });
    }

    // MARK: - Grouped Layout & Strategy Card

    private void renderLayoutSettingsGroup(WidgetPolicy.ScopeConfig cfg, boolean singleCardMode,
            QuotaStyle.AppPalette pal) {
        LinearLayout card = vertical(0);
        ColorOSUi.styleCard(card, pal, 22, 2.5f);

        if (activeKind == QuotaWidget.KIND_COMPACT) {
            int mr = cfg.maxRows >= 2 && cfg.maxRows <= 4 ? cfg.maxRows : 4;
            String rowVal = mr == 4 ? "4 行紧凑" : (mr == 3 ? "3 行适中" : "2 行宽松");
            addSettingRow(card, "同屏最多行数", rowVal, pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(4, "4 行紧凑（推荐）", "2×2 方卡同屏容纳 4 款 Agent"));
                opts.add(new Option(3, "3 行适中", "留白更充裕，字号与间距更舒展"));
                opts.add(new Option(2, "2 行宽松", "仅聚焦最核心的 2 项配额"));
                optionPickerSheet("2×2 同屏最多行数", opts, mr, pal, val -> {
                    cfg.maxRows = val;
                    commitConfig(cfg, "已更新显示行数");
                });
            });
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addSettingRow(card, "超出单屏时", cfg.paging ? "标题栏翻页 ‹1/2›" : "仅展示首屏", pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(1, "标题栏翻页 ‹1/2›", "右上角显示轻量翻页键，可翻阅全部服务"));
                opts.add(new Option(0, "仅展示首屏前几项", "隐藏翻页按钮，保持极简卡片标题栏"));
                optionPickerSheet("超出单屏显示方式", opts, cfg.paging ? 1 : 0, pal, val -> {
                    cfg.paging = val == 1;
                    commitConfig(cfg, "已更新翻页设置");
                });
            });
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addDefaultRuleRow(card, "默认选窗策略", cfg, pal);
        } else if (activeKind == QuotaWidget.KIND_MEDIUM) {
            String colVal = cfg.columns == 2 ? "固定 2 栏" : (cfg.columns == 3 ? "固定 3 栏" : "自适应 (2/3 栏)");
            addSettingRow(card, "每页并排列数", colVal, pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(0, "按宽度自适应 (2/3 栏)", "根据桌面网格宽度自动排布最佳列数"));
                opts.add(new Option(2, "固定 2 栏", "双栏宽裕排版，适合长名称窗口"));
                opts.add(new Option(3, "固定 3 栏", "同屏紧凑并排对比 3 款服务"));
                optionPickerSheet("4×2 并排列数", opts, cfg.columns, pal, val -> {
                    cfg.columns = val;
                    commitConfig(cfg, "已更新分栏列数");
                });
            });
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addSettingRow(card, "超出单屏时", cfg.paging ? "标题栏翻页 ‹1/2›" : "仅展示首屏", pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(1, "标题栏翻页 ‹1/2›", "服务较多时可在卡片右上角翻页切换"));
                opts.add(new Option(0, "仅展示首屏", "隐藏翻页键，仅呈现排序靠前的服务"));
                optionPickerSheet("超出单屏显示方式", opts, cfg.paging ? 1 : 0, pal, val -> {
                    cfg.paging = val == 1;
                    commitConfig(cfg, "已更新翻页设置");
                });
            });
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addDefaultRuleRow(card, "默认主窗口策略", cfg, pal);
        } else {
            String colVal = cfg.columns == 0 ? "自适应 (2-4 栏)" : ("固定 " + cfg.columns + " 栏");
            addSettingRow(card, "分栏列数", colVal, pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(0, "按宽度自适应 (2-4 栏)", "随卡片拉伸尺寸自动匹配最佳列数"));
                opts.add(new Option(2, "固定 2 栏", "适合 2-4 款服务宽松展示"));
                opts.add(new Option(3, "固定 3 栏", "均衡密度，推荐标准 4×3 桌面网格"));
                opts.add(new Option(4, "固定 4 栏", "高密度全景同屏总览"));
                optionPickerSheet("4×3 分栏列数", opts, cfg.columns, pal, val -> {
                    cfg.columns = val;
                    commitConfig(cfg, "已更新分栏列数");
                });
            });
            card.addView(ColorOSUi.hairline(this, pal, 16));

            addSettingRow(card, "默认浏览交互", cfg.autoFlip ? "自动翻页轮播" : "卡片内上下滑动", pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(0, "卡片内上下滑动", "直接在桌面卡片内垂直滚动浏览全部配额"));
                opts.add(new Option(1, "自动翻页轮播", "定时自动轮播分页（也可在卡片右上角随时切换）"));
                optionPickerSheet("4×3 默认浏览交互", opts, cfg.autoFlip ? 1 : 0, pal, val -> {
                    cfg.autoFlip = val == 1;
                    commitConfig(cfg, "已更新交互模式");
                });
            });

            if (cfg.autoFlip) {
                card.addView(ColorOSUi.hairline(this, pal, 16));
                String rVal = cfg.maxRows == 0 ? "按高度自动计算" : ("每页 " + cfg.maxRows + " 行");
                addSettingRow(card, "轮播每页行数", rVal, pal, () -> {
                    List<Option> opts = new ArrayList<>();
                    opts.add(new Option(0, "按卡片高度自动计算", "自动填满当前卡片可视区域"));
                    opts.add(new Option(1, "每页 1 行", "极简单行轮播"));
                    opts.add(new Option(2, "每页 2 行", "双行对照轮播"));
                    opts.add(new Option(3, "每页 3 行", "三行完整轮播"));
                    optionPickerSheet("轮播每页显示行数", opts, cfg.maxRows, pal, val -> {
                        cfg.maxRows = val;
                        commitConfig(cfg, "已更新轮播行数");
                    });
                });
            }
        }

        if (!singleCardMode) {
            card.addView(ColorOSUi.hairline(this, pal, 16));
            int hm = policy.heroMode();
            addSettingRow(card, "App 首页主视觉卡", WidgetPolicy.heroModeName(hm), pal, () -> {
                List<Option> opts = new ArrayList<>();
                opts.add(new Option(WidgetPolicy.HERO_WEEKLY, "周限重置优先", "聚焦最早重置的每周配额"));
                opts.add(new Option(WidgetPolicy.HERO_SOONEST, "最快重置优先", "聚焦距离下次重置最近的窗口"));
                opts.add(new Option(WidgetPolicy.HERO_BINDING, "剩余最少优先", "聚焦当前最紧缺的配额百分比"));
                opts.add(new Option(WidgetPolicy.HERO_HIDDEN, "隐藏顶部主视觉卡", "首页仅展示服务配额卡片列表"));
                optionPickerSheet("App 首页主视觉卡", opts, hm, pal, val -> {
                    policy.setHeroMode(val);
                    render();
                    ColorOSUi.toastOk(this, "已更新首页主视觉卡");
                });
            });
        }

        content.addView(card);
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
            String[] names = {"剩余最少（最紧缺）", "5h / 会话优先", "周限优先", "列表第 1 项"};
            String[] descs = {
                "自动挑选当前剩余百分比最低的配额窗口",
                "优先展示 5 小时或短期会话配额窗口",
                "优先展示每周配额窗口与重置倒计时",
                "固定展示服务返回的第一个配额窗口"
            };
            int curIdx = 0;
            List<Option> opts = new ArrayList<>();
            for (int i = 0; i < specs.length; i++) {
                if (specs[i].equals(cfg.defaultRule)) curIdx = i;
                opts.add(new Option(i, names[i], descs[i]));
            }
            optionPickerSheet(title, opts, curIdx, pal, idx -> {
                cfg.defaultRule = specs[idx];
                commitConfig(cfg, "已更新默认选窗策略");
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
            empty.addView(text("尚未同步服务列表", 15f, pal.ink, ColorOSUi.FONT_BOLD));
            space(empty, 4);
            empty.addView(text("返回首页连接 Mac 并同步一次快照后，即可在此调整各服务的显示顺序与专属配额窗口。",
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
                    commitConfig(cfg, "已调整 " + p.name + " 顺序");
                }), dp(28), dp(28));
                space(row, 4);
                row.addView(orderBtn(R.drawable.ic_arrow_down, "下移", index < allOrdered.size() - 1, pal, () -> {
                    cfg.providerOrder.clear();
                    cfg.providerOrder.addAll(orderIds);
                    swap(cfg.providerOrder, index, index + 1);
                    commitConfig(cfg, "已调整 " + p.name + " 顺序");
                }), dp(28), dp(28));
                space(row, 8);
            }

            ColorOSUi.SwitchView sw = new ColorOSUi.SwitchView(this, enabled, pal);
            sw.setContentDescription((enabled ? "隐藏 " : "显示 ") + p.name);
            sw.setOnClickListener(v -> {
                if (enabled && totalEnabled <= 1) {
                    ColorOSUi.toastWarn(this, "请至少保留 1 项显示的服务");
                    return;
                }
                sw.setCheckedAnimated(!enabled);
                if (enabled) cfg.disabledProviders.add(p.id);
                else cfg.disabledProviders.remove(p.id);
                sw.postDelayed(() -> commitConfig(cfg,
                        p.name + (enabled ? " 已在此卡片隐藏" : " 已开启显示")), 140);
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
        col.addView(text(WidgetPolicy.sizeTitle(activeKind) + " · 窗口显示规则", 12.5f, pal.muted, ColorOSUi.FONT_REGULAR));
        expand(head, col);

        ColorOSUi.SwitchView sw = new ColorOSUi.SwitchView(this, enabled, pal);
        sw.setOnClickListener(v -> {
            if (enabled && enabledCount <= 1) {
                ColorOSUi.toastWarn(this, "请至少保留 1 项显示的服务");
                return;
            }
            if (enabled) cfg.disabledProviders.add(p.id);
            else cfg.disabledProviders.remove(p.id);
            dialog.dismiss();
            commitConfig(cfg, p.name + (enabled ? " 已隐藏" : " 已开启显示"));
        });
        head.addView(sw);
        sheet.addView(head);

        if (!enabled) {
            space(sheet, 16);
            TextView tip = text("开启右上角开关后，可针对此尺寸卡片定制 " + p.name + " 的展示窗口。",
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
                sheet.addView(text("单服务展开模式 · 勾选要展示的窗口", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
                space(sheet, 9);
                renderWindowToggleFlow(sheet, windows, rule, cfg, dialog, p, enabledCount, now, pal);
            } else {
                sheet.addView(text("选择在 2×2 卡片展示的窗口", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
                space(sheet, 9);
                renderPrimarySpecFlow(sheet, windows, rule, cfg, dialog, pal);
            }
        } else if (activeKind == QuotaWidget.KIND_MEDIUM) {
            sheet.addView(text("第 1 行主窗口（带进度条与倒计时）", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
            space(sheet, 9);
            renderPrimarySpecFlow(sheet, windows, rule, cfg, dialog, pal);

            if (windows.size() > 1) {
                space(sheet, 16);
                sheet.addView(text("第 2 行副窗口", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
                space(sheet, 9);
                FlowRow sec = new FlowRow(this, dp(7), dp(7));
                addSheetChip(sec, "自动配对", WidgetPolicy.SEC_AUTO.equals(rule.secondarySpec), pal, () -> {
                    rule.secondarySpec = WidgetPolicy.SEC_AUTO;
                    dialog.dismiss();
                    commitConfig(cfg, "已更新 " + p.name + " 副窗口");
                });
                addSheetChip(sec, "不显示", WidgetPolicy.SEC_NONE.equals(rule.secondarySpec), pal, () -> {
                    rule.secondarySpec = WidgetPolicy.SEC_NONE;
                    dialog.dismiss();
                    commitConfig(cfg, "已隐藏 " + p.name + " 第 2 行");
                });
                addSheetChip(sec, "5h优先", WidgetPolicy.RULE_SESSION.equals(rule.secondarySpec), pal, () -> {
                    rule.secondarySpec = WidgetPolicy.RULE_SESSION;
                    dialog.dismiss();
                    commitConfig(cfg, "已更新 " + p.name + " 副窗口");
                });
                addSheetChip(sec, "周限优先", WidgetPolicy.RULE_WEEKLY.equals(rule.secondarySpec), pal, () -> {
                    rule.secondarySpec = WidgetPolicy.RULE_WEEKLY;
                    dialog.dismiss();
                    commitConfig(cfg, "已更新 " + p.name + " 副窗口");
                });
                for (String w : windows) {
                    String spec = "label:" + w;
                    addSheetChip(sec, QuotaStyle.label(w), spec.equalsIgnoreCase(rule.secondarySpec), pal, () -> {
                        rule.secondarySpec = spec;
                        dialog.dismiss();
                        commitConfig(cfg, "已更新 " + p.name + " 副窗口");
                    });
                }
                sheet.addView(sec);
            }
        } else {
            sheet.addView(text("勾选在 4×3 全景卡显示的窗口", 13f, pal.muted, ColorOSUi.FONT_MEDIUM));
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
        addSheetChip(flow, "跟随默认", WidgetPolicy.RULE_DEFAULT.equals(cur), pal, () -> {
            rule.primarySpec = WidgetPolicy.RULE_DEFAULT;
            dialog.dismiss();
            commitConfig(cfg, "已切换为跟随默认策略");
        });
        addSheetChip(flow, "剩余最少", WidgetPolicy.RULE_BINDING.equals(cur), pal, () -> {
            rule.primarySpec = WidgetPolicy.RULE_BINDING;
            dialog.dismiss();
            commitConfig(cfg, "已设为展示剩余最少窗口");
        });
        addSheetChip(flow, "5h优先", WidgetPolicy.RULE_SESSION.equals(cur), pal, () -> {
            rule.primarySpec = WidgetPolicy.RULE_SESSION;
            dialog.dismiss();
            commitConfig(cfg, "已设为 5h / 会话优先");
        });
        addSheetChip(flow, "周限优先", WidgetPolicy.RULE_WEEKLY.equals(cur), pal, () -> {
            rule.primarySpec = WidgetPolicy.RULE_WEEKLY;
            dialog.dismiss();
            commitConfig(cfg, "已设为周限优先");
        });
        for (String w : windows) {
            String spec = "label:" + w;
            addSheetChip(flow, QuotaStyle.label(w), spec.equalsIgnoreCase(cur), pal, () -> {
                rule.primarySpec = spec;
                dialog.dismiss();
                commitConfig(cfg, "已指定窗口：" + QuotaStyle.label(w));
            });
        }
        parent.addView(flow);
    }

    private void renderWindowToggleFlow(LinearLayout parent, List<String> windows,
            WidgetPolicy.AgentRule rule, WidgetPolicy.ScopeConfig cfg, Dialog dialog,
            Dashboard.Provider p, int enabledCount, long now, QuotaStyle.AppPalette pal) {
        if (windows.isEmpty()) {
            parent.addView(text("同步一次快照后即可勾选具体窗口", 13f, pal.muted, ColorOSUi.FONT_REGULAR));
            return;
        }
        FlowRow flow = new FlowRow(this, dp(7), dp(7));
        for (String w : windows) {
            boolean shown = !rule.hiddenWindows.contains(w);
            addSheetChip(flow, (shown ? "✓ " : "") + QuotaStyle.label(w), shown, pal, () -> {
                if (shown) {
                    if (windows.size() - rule.hiddenWindows.size() <= 1) {
                        ColorOSUi.toastWarn(this, "请至少保留 1 个显示的窗口");
                        return;
                    }
                    rule.hiddenWindows.add(w);
                } else {
                    rule.hiddenWindows.remove(w);
                }
                dialog.dismiss();
                commitConfig(cfg, "已更新 " + p.name + " 显示窗口");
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
        if (!enabled) return "已在此尺寸卡片中隐藏";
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
        return total > 0 ? "展示 " + Math.max(1, total - hidden) + "/" + total + " 项配额窗口" : "展示全部可用窗口";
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
            sheet.addView(text("ColorOS 后台定时同步保活", 18.5f, pal.ink, ColorOSUi.FONT_BOLD));
            space(sheet, 8);
            sheet.addView(text("为避免系统省电策略延后 15 分钟后台配额同步，建议在「应用详情 → 耗电管理」开启「允许完全后台行为」。",
                    13.5f, pal.muted, ColorOSUi.FONT_REGULAR));
            space(sheet, 18);
            TextView go = text("前往应用耗电管理", 15f, 0xffffffff, ColorOSUi.FONT_MEDIUM);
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
        expand(row, text("息屏后台同步保活", 14.5f, pal.ink, ColorOSUi.FONT_MEDIUM));
        row.addView(text(ignoring ? "已优化" : "去设置", 13f, ignoring ? pal.muted : pal.accent, ColorOSUi.FONT_MEDIUM));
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
