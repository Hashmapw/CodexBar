package com.codexbar.android;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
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
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Full-screen settings for OPPO/ColorOS desktop cards:
 * configures layout, overflow/carousel behavior, and per-Agent window selection
 * independently for 2x2, 4x2, and 4x3 widget sizes (or a single widget instance).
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
        int pad = dp(18);
        content.setPadding(pad, dp(16), pad, dp(32));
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
        content.setPadding(basePad + left, Math.max(dp(14), top + dp(10)), basePad + right, dp(32) + bottom);
    }

    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }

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

    private TextView text(String val, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(val);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private GradientDrawable shape(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable borderedShape(int color, int stroke, float radiusDp) {
        GradientDrawable d = shape(color, radiusDp);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private ImageView icon(int res, int tint) {
        ImageView v = new ImageView(this);
        v.setImageResource(res);
        if (tint != 0) v.setImageTintList(ColorStateList.valueOf(tint));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    private void tappable(View view, GradientDrawable bg, int ripple, Runnable action) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), bg, null));
        view.setOnClickListener(v -> action.run());
        view.setFocusable(true);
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

    private void commitConfig(WidgetPolicy.ScopeConfig cfg) {
        if (targetWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            cfg.enabledOverride = true;
            policy.saveWidgetOverride(targetWidgetId, cfg);
        } else {
            policy.saveSize(activeKind, cfg);
        }
        // Reset page index so layout changes never point past last page
        QuotaWidget.configPrefs(this).edit().remove("page_" + targetWidgetId).apply();
        QuotaWidget.render(this);
        render();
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

        // Top Header Bar
        LinearLayout top = line();
        ImageView back = icon(R.drawable.ic_chevron_left, pal.ink);
        back.setPadding(dp(9), dp(9), dp(9), dp(9));
        back.setContentDescription("返回");
        tappable(back, borderedShape(pal.surface, pal.line, 13), pal.ripple, this::finish);
        top.addView(back, dp(40), dp(40));
        space(top, 10);

        LinearLayout titleCol = vertical(0);
        titleCol.addView(text(singleCardMode
                ? "单卡定制 · " + WidgetPolicy.sizeTitle(activeKind)
                : "OPPO 桌面卡片与显示设置", 18.5f, pal.ink, true));
        titleCol.addView(text("修改后自动同步刷新桌面卡片，无需重装应用", 11.5f, pal.muted, false));
        expand(top, titleCol);

        TextView livePill = text("实时生效", 11f, pal.ok, true);
        livePill.setPadding(dp(8), dp(4), dp(8), dp(4));
        livePill.setBackground(shape(pal.okSoft, 8));
        top.addView(livePill);
        content.addView(top);
        space(content, 16);

        if (singleCardMode) {
            renderSingleCardBanner(pal);
            space(content, 14);
        } else {
            renderGlobalAppearanceAndHero(pal);
            space(content, 16);
            renderSizeTabs(pal);
            space(content, 14);
        }

        WidgetPolicy.ScopeConfig cfg = currentConfig();
        if (singleCardMode && !cfg.enabledOverride) {
            LinearLayout inheritCard = vertical(16);
            inheritCard.setBackground(borderedShape(pal.surface, pal.line, 18));
            inheritCard.addView(text("当前卡片正在跟随「" + WidgetPolicy.sizeTitle(activeKind) + "」全局设置", 14.5f, pal.ink, true));
            space(inheritCard, 5);
            inheritCard.addView(text("若桌面上放了多张同尺寸卡片，可开启上方「单独定制此卡片」为它指定独立的服务与窗口。", 12.5f, pal.muted, false));
            space(inheritCard, 12);
            TextView editGlobal = text("前往编辑「" + WidgetPolicy.sizeTitle(activeKind) + "」全局设置", 13.5f, pal.accent, true);
            editGlobal.setGravity(Gravity.CENTER);
            editGlobal.setMinHeight(dp(42));
            tappable(editGlobal, shape(pal.accentSoft, 12), pal.ripple, () -> {
                targetWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
                render();
            });
            inheritCard.addView(editGlobal);
            content.addView(inheritCard);
            restoreScroll(prevScroll);
            return;
        }

        // Size-specific Layout & Overflow Behavior Card
        renderSizeLayoutCard(cfg, singleCardMode, pal);
        space(content, 16);

        // Per-Agent Configuration Section
        LinearLayout agentHead = line();
        expand(agentHead, text("各 Agent 显示行为（" + WidgetPolicy.sizeTitle(activeKind) + "）", 16.5f, pal.ink, true));
        TextView resetBtn = text("恢复默认", 12f, pal.muted, true);
        resetBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        tappable(resetBtn, borderedShape(pal.surface, pal.line, 10), pal.ripple, () -> {
            if (singleCardMode) {
                WidgetPolicy.ScopeConfig fresh = new WidgetPolicy.ScopeConfig();
                fresh.enabledOverride = true;
                policy.saveWidgetOverride(targetWidgetId, fresh);
            } else {
                policy.resetSize(activeKind);
            }
            QuotaWidget.render(this);
            render();
            Toast.makeText(this, "已恢复 " + WidgetPolicy.sizeTitle(activeKind) + " 默认设置", Toast.LENGTH_SHORT).show();
        });
        agentHead.addView(resetBtn);
        content.addView(agentHead);
        space(content, 4);
        content.addView(text(sizeAgentSubtitle(), 12f, pal.muted, false));
        space(content, 10);

        List<Dashboard.Provider> allOrdered = WidgetPolicy.orderedProviders(data, cfg, null, false);
        if (allOrdered.isEmpty()) {
            LinearLayout empty = vertical(18);
            empty.setBackground(borderedShape(pal.surface, pal.line, 18));
            empty.addView(text("暂未读取到服务列表", 15, pal.ink, true));
            space(empty, 5);
            empty.addView(text("返回首页连接 Mac 并同步一次快照后，即可在此针对每个 Agent 单独指定配额窗口与排序。", 12.5f, pal.muted, false));
            content.addView(empty);
        } else {
            List<String> orderIds = new ArrayList<>();
            int enabledCount = 0;
            for (Dashboard.Provider p : allOrdered) {
                orderIds.add(p.id);
                if (!cfg.disabledProviders.contains(p.id)) enabledCount++;
            }
            for (int i = 0; i < allOrdered.size(); i++) {
                renderAgentCard(allOrdered.get(i), i, allOrdered.size(), orderIds, enabledCount, cfg, now, pal);
                space(content, 10);
            }
        }

        if (!singleCardMode) {
            renderBatteryTipIfNeeded(pal);
        }

        restoreScroll(prevScroll);
    }

    private void restoreScroll(int prevY) {
        if (prevY > 0) scroll.post(() -> scroll.scrollTo(0, prevY));
    }

    private String sizeAgentSubtitle() {
        if (activeKind == QuotaWidget.KIND_COMPACT) {
            return "2×2 卡片无法上下滚动：可排序、开关服务，并指定每个 Agent 展示的具体窗口。";
        }
        if (activeKind == QuotaWidget.KIND_MEDIUM) {
            return "4×2 卡片每个 Agent 最多展示 2 行：可分别指定主进度条窗口与第 2 行副窗口（或隐藏第 2 行）。";
        }
        return "4×3 大卡支持滑动与轮播：可调整列顺序，或取消勾选次要窗口以精简卡片高度免滚动显示。";
    }

    private void renderSingleCardBanner(QuotaStyle.AppPalette pal) {
        LinearLayout box = vertical(15);
        box.setBackground(borderedShape(pal.surface, pal.line, 18));
        box.addView(text("这张桌面卡片的外观", 12.5f, pal.muted, true));
        space(box, 8);
        int curTheme = QuotaWidget.configPrefs(this).getInt("theme_" + targetWidgetId, -1);
        FlowRow themes = new FlowRow(this, dp(7), dp(7));
        addChip(themes, "跟随全局", curTheme == -1, pal, () -> setCardTheme(-1));
        addChip(themes, "跟随系统日夜", curTheme == QuotaStyle.THEME_AUTO, pal, () -> setCardTheme(QuotaStyle.THEME_AUTO));
        addChip(themes, "水生浅色", curTheme == QuotaStyle.THEME_LIGHT, pal, () -> setCardTheme(QuotaStyle.THEME_LIGHT));
        addChip(themes, "曜石深色", curTheme == QuotaStyle.THEME_DARK, pal, () -> setCardTheme(QuotaStyle.THEME_DARK));
        addChip(themes, "极光暗紫", curTheme == QuotaStyle.THEME_AURORA, pal, () -> setCardTheme(QuotaStyle.THEME_AURORA));
        box.addView(themes);

        space(box, 12);
        box.addView(text("显示规则来源", 12.5f, pal.muted, true));
        space(box, 8);
        WidgetPolicy.ScopeConfig over = policy.loadWidgetOverride(targetWidgetId);
        boolean isCustom = over != null && over.enabledOverride;
        LinearLayout modeRow = line();
        addEqualTab(modeRow, "跟随尺寸全局设置", !isCustom, pal, true, () -> {
            policy.saveWidgetOverride(targetWidgetId, null);
            QuotaWidget.render(this);
            render();
        });
        addEqualTab(modeRow, "单独定制此卡片", isCustom, pal, false, () -> {
            WidgetPolicy.ScopeConfig copy = policy.loadSize(activeKind);
            copy.enabledOverride = true;
            policy.saveWidgetOverride(targetWidgetId, copy);
            QuotaWidget.render(this);
            render();
        });
        box.addView(modeRow);
        content.addView(box);
    }

    private void setCardTheme(int mode) {
        if (mode < 0) QuotaWidget.configPrefs(this).edit().remove("theme_" + targetWidgetId).apply();
        else QuotaWidget.configPrefs(this).edit().putInt("theme_" + targetWidgetId, mode).apply();
        QuotaWidget.render(this);
        render();
    }

    private void renderGlobalAppearanceAndHero(QuotaStyle.AppPalette pal) {
        LinearLayout card = vertical(15);
        card.setBackground(borderedShape(pal.surface, pal.line, 20));

        card.addView(text("默认卡片外观（OPPO 水生设计）", 12.5f, pal.muted, true));
        space(card, 8);
        int curTheme = QuotaWidget.defaultTheme(this);
        FlowRow themes = new FlowRow(this, dp(7), dp(7));
        addChip(themes, "跟随系统日夜", curTheme == QuotaStyle.THEME_AUTO, pal, () -> updateDefaultTheme(QuotaStyle.THEME_AUTO));
        addChip(themes, "水生浅色", curTheme == QuotaStyle.THEME_LIGHT, pal, () -> updateDefaultTheme(QuotaStyle.THEME_LIGHT));
        addChip(themes, "曜石深色", curTheme == QuotaStyle.THEME_DARK, pal, () -> updateDefaultTheme(QuotaStyle.THEME_DARK));
        addChip(themes, "极光暗紫", curTheme == QuotaStyle.THEME_AURORA, pal, () -> updateDefaultTheme(QuotaStyle.THEME_AURORA));
        card.addView(themes);

        space(card, 13);
        card.addView(text("App 首页顶部大卡片", 12.5f, pal.muted, true));
        space(card, 8);
        int hm = policy.heroMode();
        FlowRow heroRow = new FlowRow(this, dp(7), dp(7));
        addChip(heroRow, "周限重置优先", hm == WidgetPolicy.HERO_WEEKLY, pal, () -> { policy.setHeroMode(WidgetPolicy.HERO_WEEKLY); render(); });
        addChip(heroRow, "最快重置优先", hm == WidgetPolicy.HERO_SOONEST, pal, () -> { policy.setHeroMode(WidgetPolicy.HERO_SOONEST); render(); });
        addChip(heroRow, "剩余最少优先", hm == WidgetPolicy.HERO_BINDING, pal, () -> { policy.setHeroMode(WidgetPolicy.HERO_BINDING); render(); });
        addChip(heroRow, "隐藏大卡", hm == WidgetPolicy.HERO_HIDDEN, pal, () -> { policy.setHeroMode(WidgetPolicy.HERO_HIDDEN); render(); });
        card.addView(heroRow);

        content.addView(card);
    }

    private void updateDefaultTheme(int mode) {
        QuotaWidget.setDefaultTheme(this, mode);
        QuotaWidget.render(this);
        render();
    }

    private void renderSizeTabs(QuotaStyle.AppPalette pal) {
        LinearLayout bar = line();
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));
        bar.setBackground(borderedShape(pal.surface, pal.line, 16));
        addSizeTab(bar, QuotaWidget.KIND_COMPACT, "2×2 紧凑卡", pal);
        addSizeTab(bar, QuotaWidget.KIND_MEDIUM, "4×2 横向卡", pal);
        addSizeTab(bar, QuotaWidget.KIND_FULL, "4×3 全景卡", pal);
        content.addView(bar);
    }

    private void addSizeTab(LinearLayout bar, int kind, String title, QuotaStyle.AppPalette pal) {
        boolean active = activeKind == kind;
        TextView t = text(title, 13.5f, active ? 0xffffffff : pal.ink, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(40));
        tappable(t, shape(active ? pal.accent : 0x00000000, 12), pal.ripple, () -> {
            activeKind = kind;
            render();
        });
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void addEqualTab(LinearLayout row, String title, boolean active, QuotaStyle.AppPalette pal,
            boolean rightGap, Runnable click) {
        TextView t = text(title, 13f, active ? pal.accent : pal.muted, active);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(38));
        tappable(t, borderedShape(active ? pal.accentSoft : pal.surfaceAlt, active ? pal.accent : 0, 11), pal.ripple, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (rightGap) lp.rightMargin = dp(8);
        row.addView(t, lp);
    }

    private void renderSizeLayoutCard(WidgetPolicy.ScopeConfig cfg, boolean singleCardMode, QuotaStyle.AppPalette pal) {
        LinearLayout box = vertical(15);
        box.setBackground(borderedShape(pal.surface, pal.line, 20));

        if (!singleCardMode) {
            AppWidgetManager mgr = getSystemService(AppWidgetManager.class);
            if (mgr != null && mgr.isRequestPinAppWidgetSupported()) {
                LinearLayout pinRow = line();
                LinearLayout info = vertical(0);
                info.addView(text("添加「" + WidgetPolicy.sizeTitle(activeKind) + "」到桌面", 14.5f, pal.ink, true));
                info.addView(text("支持 OPPO 桌面网格对齐与叠放卡片", 11.5f, pal.muted, false));
                expand(pinRow, info);
                TextView pinBtn = text("+ 添加到桌面", 12.5f, 0xffffffff, true);
                pinBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
                Class<?> cls = activeKind == QuotaWidget.KIND_COMPACT ? QuotaCompactWidget.class
                        : (activeKind == QuotaWidget.KIND_MEDIUM ? QuotaMediumWidget.class : QuotaWidget.class);
                tappable(pinBtn, shape(pal.accent, 10), 0x33ffffff, () -> {
                    boolean ok = mgr.requestPinAppWidget(new ComponentName(this, cls), null, null);
                    if (!ok) Toast.makeText(this, "请长按 OPPO 桌面空白处在「卡片/插件」中添加", Toast.LENGTH_LONG).show();
                });
                pinRow.addView(pinBtn);
                box.addView(pinRow);
                space(box, 12);
                View sep = new View(this);
                sep.setBackgroundColor(pal.line);
                box.addView(sep, -1, dp(1));
                space(box, 12);
            }
        }

        if (activeKind == QuotaWidget.KIND_COMPACT) {
            box.addView(text("同屏最多显示行数", 12.5f, pal.muted, true));
            space(box, 7);
            FlowRow rows = new FlowRow(this, dp(7), dp(7));
            int mr = cfg.maxRows;
            addChip(rows, "4 行（紧凑显示 4 Agent）", mr == 0 || mr == 4, pal, () -> { cfg.maxRows = 4; commitConfig(cfg); });
            addChip(rows, "3 行（适中）", mr == 3, pal, () -> { cfg.maxRows = 3; commitConfig(cfg); });
            addChip(rows, "2 行（大字宽松）", mr == 2, pal, () -> { cfg.maxRows = 2; commitConfig(cfg); });
            box.addView(rows);

            space(box, 12);
            box.addView(text("服务数超出单屏行数时", 12.5f, pal.muted, true));
            space(box, 7);
            FlowRow pg = new FlowRow(this, dp(7), dp(7));
            addChip(pg, "标题栏显示翻页 ‹ 1/2 ›", cfg.paging, pal, () -> { cfg.paging = true; commitConfig(cfg); });
            addChip(pg, "仅显示前几项（隐藏翻页键）", !cfg.paging, pal, () -> { cfg.paging = false; commitConfig(cfg); });
            box.addView(pg);

            space(box, 12);
            renderDefaultRuleRow(box, "各 Agent 默认选窗策略（未单独指定时）", cfg, pal);
        } else if (activeKind == QuotaWidget.KIND_MEDIUM) {
            box.addView(text("每页并排列数", 12.5f, pal.muted, true));
            space(box, 7);
            FlowRow cols = new FlowRow(this, dp(7), dp(7));
            addChip(cols, "按宽度自适应 (2/3 栏)", cfg.columns == 0, pal, () -> { cfg.columns = 0; commitConfig(cfg); });
            addChip(cols, "固定 2 栏（宽松）", cfg.columns == 2, pal, () -> { cfg.columns = 2; commitConfig(cfg); });
            addChip(cols, "固定 3 栏（紧凑）", cfg.columns == 3, pal, () -> { cfg.columns = 3; commitConfig(cfg); });
            box.addView(cols);

            space(box, 12);
            box.addView(text("服务数超出单屏列数时", 12.5f, pal.muted, true));
            space(box, 7);
            FlowRow pg = new FlowRow(this, dp(7), dp(7));
            addChip(pg, "标题栏显示翻页 ‹ 1/2 ›", cfg.paging, pal, () -> { cfg.paging = true; commitConfig(cfg); });
            addChip(pg, "仅显示首屏（隐藏翻页键）", !cfg.paging, pal, () -> { cfg.paging = false; commitConfig(cfg); });
            box.addView(pg);

            space(box, 12);
            renderDefaultRuleRow(box, "第 1 行默认主窗口策略（未单独指定时）", cfg, pal);
        } else {
            box.addView(text("分栏列数", 12.5f, pal.muted, true));
            space(box, 7);
            FlowRow cols = new FlowRow(this, dp(7), dp(7));
            addChip(cols, "自适应 (2/3/4 栏)", cfg.columns == 0, pal, () -> { cfg.columns = 0; commitConfig(cfg); });
            addChip(cols, "固定 2 栏", cfg.columns == 2, pal, () -> { cfg.columns = 2; commitConfig(cfg); });
            addChip(cols, "固定 3 栏", cfg.columns == 3, pal, () -> { cfg.columns = 3; commitConfig(cfg); });
            addChip(cols, "固定 4 栏", cfg.columns == 4, pal, () -> { cfg.columns = 4; commitConfig(cfg); });
            box.addView(cols);

            space(box, 12);
            box.addView(text("默认展示交互（遇到桌面不便滑动时可选自动轮播）", 12.5f, pal.muted, true));
            space(box, 7);
            FlowRow mode = new FlowRow(this, dp(7), dp(7));
            addChip(mode, "卡片内上下滑动", !cfg.autoFlip, pal, () -> { cfg.autoFlip = false; commitConfig(cfg); });
            addChip(mode, "自动翻页轮播", cfg.autoFlip, pal, () -> { cfg.autoFlip = true; commitConfig(cfg); });
            box.addView(mode);

            if (cfg.autoFlip) {
                space(box, 12);
                box.addView(text("自动轮播每页显示窗口行数", 12.5f, pal.muted, true));
                space(box, 7);
                FlowRow ps = new FlowRow(this, dp(7), dp(7));
                addChip(ps, "按高度自动计算", cfg.maxRows == 0, pal, () -> { cfg.maxRows = 0; commitConfig(cfg); });
                addChip(ps, "每页 1 行", cfg.maxRows == 1, pal, () -> { cfg.maxRows = 1; commitConfig(cfg); });
                addChip(ps, "每页 2 行", cfg.maxRows == 2, pal, () -> { cfg.maxRows = 2; commitConfig(cfg); });
                addChip(ps, "每页 3 行", cfg.maxRows == 3, pal, () -> { cfg.maxRows = 3; commitConfig(cfg); });
                box.addView(ps);
            }
        }
        content.addView(box);
    }

    private void renderDefaultRuleRow(LinearLayout box, String heading, WidgetPolicy.ScopeConfig cfg,
            QuotaStyle.AppPalette pal) {
        box.addView(text(heading, 12.5f, pal.muted, true));
        space(box, 7);
        FlowRow rules = new FlowRow(this, dp(7), dp(7));
        addChip(rules, "剩余最少（最紧缺）", WidgetPolicy.RULE_BINDING.equals(cfg.defaultRule), pal,
                () -> { cfg.defaultRule = WidgetPolicy.RULE_BINDING; commitConfig(cfg); });
        addChip(rules, "5h / 会话优先", WidgetPolicy.RULE_SESSION.equals(cfg.defaultRule), pal,
                () -> { cfg.defaultRule = WidgetPolicy.RULE_SESSION; commitConfig(cfg); });
        addChip(rules, "周限优先", WidgetPolicy.RULE_WEEKLY.equals(cfg.defaultRule), pal,
                () -> { cfg.defaultRule = WidgetPolicy.RULE_WEEKLY; commitConfig(cfg); });
        addChip(rules, "列表第 1 项", WidgetPolicy.RULE_FIRST.equals(cfg.defaultRule), pal,
                () -> { cfg.defaultRule = WidgetPolicy.RULE_FIRST; commitConfig(cfg); });
        box.addView(rules);
    }

    private View providerBadge(Dashboard.Provider p, QuotaStyle.AppPalette pal) {
        int res = QuotaStyle.brandDrawable(p.id);
        if (res != 0) {
            FrameLayout wrap = new FrameLayout(this);
            wrap.setBackground(borderedShape(pal.surfaceAlt, pal.line, 10));
            ImageView img = icon(res, 0);
            wrap.addView(img, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
            return wrap;
        }
        TextView mono = text(p.name.isEmpty() ? "A" : p.name.substring(0, 1).toUpperCase(Locale.ROOT),
                14, 0xffffffff, true);
        mono.setGravity(Gravity.CENTER);
        mono.setBackground(shape(QuotaStyle.ink(p.id, pal.dark), 10));
        return mono;
    }

    private void renderAgentCard(Dashboard.Provider p, int index, int total, List<String> orderIds,
            int enabledCount, WidgetPolicy.ScopeConfig cfg, long now, QuotaStyle.AppPalette pal) {
        boolean enabled = !cfg.disabledProviders.contains(p.id);
        WidgetPolicy.AgentRule rule = cfg.agent(p.id);
        List<String> windows = policy.knownWindowsFor(p);

        LinearLayout card = vertical(14);
        card.setBackground(borderedShape(pal.surface, pal.line, 18));
        card.setAlpha(enabled ? 1f : 0.65f);

        LinearLayout head = line();
        head.addView(providerBadge(p, pal), dp(32), dp(32));
        space(head, 9);

        LinearLayout titleCol = vertical(0);
        titleCol.addView(text((index + 1) + ". " + p.name, 15.5f, pal.ink, true));
        titleCol.addView(text(agentPreviewSummary(p, cfg, rule, enabled, now), 11.5f, pal.muted, false));
        expand(head, titleCol);

        // Move Up / Down buttons
        if (total > 1) {
            TextView up = text("↑", 13.5f, index > 0 ? pal.ink : pal.muted, true);
            up.setGravity(Gravity.CENTER);
            up.setAlpha(index > 0 ? 1f : 0.35f);
            if (index > 0) {
                tappable(up, borderedShape(pal.surfaceAlt, pal.line, 9), pal.ripple, () -> {
                    cfg.providerOrder.clear();
                    cfg.providerOrder.addAll(orderIds);
                    Collections.swap(cfg.providerOrder, index, index - 1);
                    commitConfig(cfg);
                });
            } else {
                up.setBackground(borderedShape(pal.surfaceAlt, pal.line, 9));
            }
            head.addView(up, dp(30), dp(30));
            space(head, 5);

            TextView down = text("↓", 13.5f, index < total - 1 ? pal.ink : pal.muted, true);
            down.setGravity(Gravity.CENTER);
            down.setAlpha(index < total - 1 ? 1f : 0.35f);
            if (index < total - 1) {
                tappable(down, borderedShape(pal.surfaceAlt, pal.line, 9), pal.ripple, () -> {
                    cfg.providerOrder.clear();
                    cfg.providerOrder.addAll(orderIds);
                    Collections.swap(cfg.providerOrder, index, index + 1);
                    commitConfig(cfg);
                });
            } else {
                down.setBackground(borderedShape(pal.surfaceAlt, pal.line, 9));
            }
            head.addView(down, dp(30), dp(30));
            space(head, 6);
        }

        // Show / Hide toggle pill for this size
        TextView visBtn = text(enabled ? "显示" : "隐藏", 12f, enabled ? pal.ok : pal.muted, true);
        visBtn.setPadding(dp(10), dp(5.5f), dp(10), dp(5.5f));
        tappable(visBtn, borderedShape(enabled ? pal.okSoft : pal.surfaceAlt, enabled ? pal.ok : pal.line, 10), pal.ripple, () -> {
            if (enabled && enabledCount <= 1) {
                Toast.makeText(this, "至少保留 1 个在此卡片显示的服务", Toast.LENGTH_SHORT).show();
                return;
            }
            if (enabled) cfg.disabledProviders.add(p.id);
            else cfg.disabledProviders.remove(p.id);
            commitConfig(cfg);
        });
        head.addView(visBtn);
        card.addView(head);

        if (!enabled) {
            content.addView(card);
            return;
        }

        space(card, 11);
        View sep = new View(this);
        sep.setBackgroundColor(pal.line);
        card.addView(sep, -1, dp(0.75f));
        space(card, 10);

        if (activeKind == QuotaWidget.KIND_COMPACT) {
            if (enabledCount == 1 && windows.size() > 1) {
                card.addView(text("单服务展开模式：勾选要在此 2×2 卡片显示的窗口", 12f, pal.muted, true));
                space(card, 7);
                renderWindowToggleFlow(card, windows, rule, cfg, pal);
            } else {
                card.addView(text("在此 2×2 卡片显示的配额窗口", 12f, pal.muted, true));
                space(card, 7);
                renderPrimarySpecFlow(card, windows, rule, cfg, pal);
            }
        } else if (activeKind == QuotaWidget.KIND_MEDIUM) {
            card.addView(text("第 1 行（主进度条 + 倒计时）", 12f, pal.muted, true));
            space(card, 7);
            renderPrimarySpecFlow(card, windows, rule, cfg, pal);

            if (windows.size() > 1) {
                space(card, 10);
                card.addView(text("第 2 行（副窗口）", 12f, pal.muted, true));
                space(card, 7);
                FlowRow sec = new FlowRow(this, dp(6), dp(6));
                addChip(sec, "自动配对", WidgetPolicy.SEC_AUTO.equals(rule.secondarySpec), pal,
                        () -> { rule.secondarySpec = WidgetPolicy.SEC_AUTO; commitConfig(cfg); });
                addChip(sec, "不显示第 2 行", WidgetPolicy.SEC_NONE.equals(rule.secondarySpec), pal,
                        () -> { rule.secondarySpec = WidgetPolicy.SEC_NONE; commitConfig(cfg); });
                addChip(sec, "5h优先", WidgetPolicy.RULE_SESSION.equals(rule.secondarySpec), pal,
                        () -> { rule.secondarySpec = WidgetPolicy.RULE_SESSION; commitConfig(cfg); });
                addChip(sec, "周限优先", WidgetPolicy.RULE_WEEKLY.equals(rule.secondarySpec), pal,
                        () -> { rule.secondarySpec = WidgetPolicy.RULE_WEEKLY; commitConfig(cfg); });
                for (String w : windows) {
                    String spec = "label:" + w;
                    addChip(sec, QuotaStyle.label(w), spec.equalsIgnoreCase(rule.secondarySpec), pal,
                            () -> { rule.secondarySpec = spec; commitConfig(cfg); });
                }
                card.addView(sec);
            }
        } else {
            card.addView(text("勾选要显示的窗口（取消次要窗口可免滚动完整展示）", 12f, pal.muted, true));
            space(card, 7);
            renderWindowToggleFlow(card, windows, rule, cfg, pal);
        }

        content.addView(card);
    }

    private void renderPrimarySpecFlow(LinearLayout card, List<String> windows,
            WidgetPolicy.AgentRule rule, WidgetPolicy.ScopeConfig cfg, QuotaStyle.AppPalette pal) {
        FlowRow flow = new FlowRow(this, dp(6), dp(6));
        String cur = rule.primarySpec == null ? WidgetPolicy.RULE_DEFAULT : rule.primarySpec;
        addChip(flow, "跟随默认", WidgetPolicy.RULE_DEFAULT.equals(cur), pal,
                () -> { rule.primarySpec = WidgetPolicy.RULE_DEFAULT; commitConfig(cfg); });
        addChip(flow, "剩余最少", WidgetPolicy.RULE_BINDING.equals(cur), pal,
                () -> { rule.primarySpec = WidgetPolicy.RULE_BINDING; commitConfig(cfg); });
        addChip(flow, "5h优先", WidgetPolicy.RULE_SESSION.equals(cur), pal,
                () -> { rule.primarySpec = WidgetPolicy.RULE_SESSION; commitConfig(cfg); });
        addChip(flow, "周限优先", WidgetPolicy.RULE_WEEKLY.equals(cur), pal,
                () -> { rule.primarySpec = WidgetPolicy.RULE_WEEKLY; commitConfig(cfg); });
        for (String w : windows) {
            String spec = "label:" + w;
            addChip(flow, QuotaStyle.label(w), spec.equalsIgnoreCase(cur), pal,
                    () -> { rule.primarySpec = spec; commitConfig(cfg); });
        }
        card.addView(flow);
    }

    private void renderWindowToggleFlow(LinearLayout card, List<String> windows,
            WidgetPolicy.AgentRule rule, WidgetPolicy.ScopeConfig cfg, QuotaStyle.AppPalette pal) {
        FlowRow flow = new FlowRow(this, dp(6), dp(6));
        if (windows.isEmpty()) {
            card.addView(text("同步快照后可勾选具体窗口", 12f, pal.muted, false));
            return;
        }
        for (String w : windows) {
            boolean shown = !rule.hiddenWindows.contains(w);
            addChip(flow, (shown ? "✓ " : "") + QuotaStyle.label(w), shown, pal, () -> {
                if (shown) {
                    if (windows.size() - rule.hiddenWindows.size() <= 1) {
                        Toast.makeText(this, "至少保留 1 个显示的窗口", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    rule.hiddenWindows.add(w);
                } else {
                    rule.hiddenWindows.remove(w);
                }
                commitConfig(cfg);
            });
        }
        card.addView(flow);
    }

    private String agentPreviewSummary(Dashboard.Provider p, WidgetPolicy.ScopeConfig cfg,
            WidgetPolicy.AgentRule rule, boolean enabled, long now) {
        if (!enabled) return "已在此尺寸卡片中隐藏";
        if (activeKind == QuotaWidget.KIND_COMPACT) {
            Dashboard.Row r = WidgetPolicy.resolvePrimary(p, cfg, now);
            String win = r != null ? QuotaStyle.label(r.label) + (r.value.isEmpty() ? "" : " " + r.value) : "无数据";
            return "策略: " + WidgetPolicy.ruleLabel(rule.primarySpec) + "  ·  当前: " + win;
        }
        if (activeKind == QuotaWidget.KIND_MEDIUM) {
            Dashboard.Row r0 = WidgetPolicy.resolvePrimary(p, cfg, now);
            Dashboard.Row r1 = WidgetPolicy.resolveSecondary(p, r0, cfg, now);
            String s0 = r0 != null ? QuotaStyle.label(r0.label) : "—";
            String s1 = r1 != null ? QuotaStyle.label(r1.label) : "不显示";
            return "主: " + s0 + "  ·  副: " + s1;
        }
        int total = p.rows.size();
        int hidden = 0;
        for (Dashboard.Row r : p.rows) if (rule.hiddenWindows.contains(r.label)) hidden++;
        return "显示 " + Math.max(1, total - hidden) + " / " + total + " 项配额窗口";
    }

    private void addChip(FlowRow parent, String label, boolean active, QuotaStyle.AppPalette pal, Runnable click) {
        TextView t = text(label, 12.5f, active ? pal.accent : pal.ink, active);
        t.setPadding(dp(11), dp(6.5f), dp(11), dp(6.5f));
        tappable(t, borderedShape(active ? pal.accentSoft : pal.surfaceAlt,
                active ? pal.accent : pal.line, 10), pal.ripple, click);
        parent.addView(t);
    }

    private void renderBatteryTipIfNeeded(QuotaStyle.AppPalette pal) {
        PowerManager pm = getSystemService(PowerManager.class);
        boolean ignoring = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        if (!QuotaStyle.isColorOS() && ignoring) return;
        space(content, 8);
        LinearLayout tip = vertical(14);
        tip.setBackground(borderedShape(pal.surface, pal.line, 18));
        LinearLayout head = line();
        head.addView(icon(R.drawable.ic_battery_bolt, pal.warn), dp(16), dp(16));
        space(head, 6);
        head.addView(text("ColorOS 息屏后台同步保活", 13.5f, pal.ink, true));
        tip.addView(head);
        space(tip, 4);
        tip.addView(text("为避免省电策略延后 15 分钟定时刷新，建议在「应用详情 → 耗电管理」开启「允许完全后台行为」。",
                12f, pal.muted, false));
        space(tip, 10);
        TextView btn = text("打开应用耗电管理设置", 12.5f, pal.accent, true);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(38));
        tappable(btn, borderedShape(pal.accentSoft, pal.accent, 11), pal.ripple, () -> {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        });
        tip.addView(btn);
        content.addView(tip);
    }

    private static final class Collections {
        static <T> void swap(List<T> list, int i, int j) {
            T tmp = list.get(i);
            list.set(i, list.get(j));
            list.set(j, tmp);
        }
    }

    // Lightweight auto-wrapping chip container so every window option is visible without horizontal scrolling.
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
