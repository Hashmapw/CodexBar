package com.codexbar.android;

import android.app.Activity;
import android.app.Dialog;
import android.appwidget.AppWidgetManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class DashboardActivity extends Activity {
    private QuotaStore store;
    private ScrollView scroll;
    private LinearLayout content;
    private boolean syncing;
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
        int basePad = dp(18);
        content.setPadding(basePad, dp(16), basePad, dp(28));
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            applySafePadding(insets, basePad);
            return insets;
        });
        scroll.addView(content);
        setContentView(scroll);
        QuotaJob.schedule(this);
        if (!store.endpoint().isEmpty() && System.currentTimeMillis() - store.prefs.getLong("attempt", 0) > 60_000) {
            sync();
        }
    }

    @Override protected void onStart() {
        super.onStart();
        store.prefs.registerOnSharedPreferenceChangeListener(listener);
        updateClock.run();
    }

    @Override protected void onStop() {
        handler.removeCallbacks(updateClock);
        store.prefs.unregisterOnSharedPreferenceChangeListener(listener);
        super.onStop();
    }

    @SuppressWarnings("deprecation")
    private void applySafePadding(WindowInsets insets, int basePad) {
        int top, bottom, left, right;
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets sys = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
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
        content.setPadding(basePad + left, Math.max(dp(14), top + dp(10)), basePad + right, dp(28) + bottom);
    }

    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }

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

    private TextView text(String value, float sizeSp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(sizeSp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }

    private GradientDrawable shape(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private GradientDrawable borderedShape(int color, int strokeColor, float radiusDp) {
        GradientDrawable d = shape(color, radiusDp);
        if (strokeColor != 0) d.setStroke(dp(1), strokeColor);
        return d;
    }

    private ImageView icon(int asset, int tint) {
        ImageView v = new ImageView(this);
        v.setImageResource(asset);
        if (tint != 0) v.setImageTintList(ColorStateList.valueOf(tint));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    private void tappable(View view, GradientDrawable background, int rippleColor, Runnable action) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), background, null));
        view.setOnClickListener(v -> action.run());
        view.setFocusable(true);
    }

    private ImageView iconButton(int asset, String label, QuotaStyle.AppPalette pal, Runnable action) {
        ImageView v = icon(asset, pal.ink);
        int pad = dp(11);
        v.setPadding(pad, pad, pad, pad);
        v.setContentDescription(label);
        tappable(v, borderedShape(pal.surface, pal.line, 14), pal.ripple, action);
        return v;
    }

    private void primaryButton(LinearLayout box, String label, QuotaStyle.AppPalette pal, Runnable action) {
        TextView b = text(label, 15.5f, 0xffffffff, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(50));
        tappable(b, shape(pal.accent, 16), 0x33ffffff, action);
        box.addView(b, -1, -2);
    }

    private void secondaryButton(LinearLayout box, String label, QuotaStyle.AppPalette pal, Runnable action) {
        TextView b = text(label, 14.5f, pal.ink, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(46));
        tappable(b, borderedShape(pal.surface, pal.line, 16), pal.ripple, action);
        box.addView(b, -1, -2);
    }

    private GradientDrawable heroBackground(QuotaStyle.AppPalette pal) {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, pal.heroGradient);
        bg.setCornerRadius(dp(24));
        return bg;
    }

    private void render() {
        if (content == null || isDestroyed()) return;
        final int prevScroll = scroll != null ? scroll.getScrollY() : 0;
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        scroll.setBackgroundColor(pal.bg);
        content.removeAllViews();

        // Top Navigation Bar
        LinearLayout top = line();
        top.addView(icon(R.drawable.ic_quota, 0), dp(34), dp(34));
        space(top, 10);
        LinearLayout brandCol = vertical(0);
        brandCol.addView(text("CodexBar", 19, pal.ink, true));
        boolean connected = !store.endpoint().isEmpty();
        if (connected) {
            Dashboard snapshot = store.dashboard();
            String statusText = syncing ? "正在同步最新快照…" : store.status(snapshot);
            int dotColor = syncing ? pal.accent
                    : (!store.lastError().isEmpty() ? pal.crit : (store.isStale(snapshot) ? pal.warn : pal.ok));
            LinearLayout sub = line();
            View dot = new View(this);
            dot.setBackground(shape(dotColor, 4));
            sub.addView(dot, dp(6.5f), dp(6.5f));
            space(sub, 5);
            TextView st = text(statusText, 11.5f, pal.muted, false);
            st.setMaxLines(1);
            sub.addView(st);
            brandCol.addView(sub);
        } else {
            brandCol.addView(text("移动配额看板与桌面卡片", 11.5f, pal.muted, false));
        }
        expand(top, brandCol);

        if (connected) {
            ImageView refresh = iconButton(R.drawable.ic_refresh, "刷新配额", pal, this::sync);
            refresh.setEnabled(!syncing);
            refresh.setAlpha(syncing ? 0.45f : 1f);
            top.addView(refresh, dp(42), dp(42));
            space(top, 7);
            top.addView(iconButton(R.drawable.ic_widget, "卡片显示设置", pal, this::openWidgetSettings), dp(42), dp(42));
            space(top, 7);
        }
        top.addView(iconButton(R.drawable.ic_settings, "连接设置", pal, this::connection), dp(42), dp(42));
        content.addView(top);
        space(content, 18);

        if (!connected) {
            onboarding(pal);
            return;
        }

        Dashboard data = store.dashboard();
        WidgetPolicy policy = new WidgetPolicy(this);
        policy.recordKnownWindows(data);
        List<Dashboard.Provider> visibleProviders = store.visibleProviders(data, null);
        long now = System.currentTimeMillis();

        // Hero Reset Card (respects configurable heroMode: weekly / soonest / binding / hidden)
        int heroMode = policy.heroMode();
        Dashboard.FeaturedReset featured = Dashboard.pickFeaturedReset(visibleProviders, now, heroMode);
        if (featured != null) {
            resetHeroCard(featured, heroMode, policy, data, visibleProviders, now, pal);
            space(content, 16);
        } else if (!data.providers.isEmpty() && heroMode != WidgetPolicy.HERO_HIDDEN) {
            summaryBanner(data, visibleProviders, pal);
            space(content, 16);
        }

        // Section Header + Quick Filter Chips
        LinearLayout section = line();
        expand(section, text("服务配额", 18, pal.ink, true));
        LinearLayout cardBtn = line();
        cardBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        cardBtn.addView(icon(R.drawable.ic_widget, pal.accent), dp(15), dp(15));
        space(cardBtn, 5);
        cardBtn.addView(text("卡片与显示设置", 12.5f, pal.accent, true));
        tappable(cardBtn, shape(pal.accentSoft, 12), pal.ripple, this::widgetStudio);
        section.addView(cardBtn);
        content.addView(section);

        if (data.providers.size() > 1) {
            space(content, 10);
            filterStrip(data, pal);
        }

        space(content, 12);
        if (visibleProviders.isEmpty() && !syncing) {
            emptyStateCard(data.providers.isEmpty(), pal);
        } else {
            for (Dashboard.Provider provider : visibleProviders) {
                providerCard(provider, now, pal);
                space(content, 12);
            }
        }

        if (prevScroll > 0) {
            scroll.post(() -> scroll.scrollTo(0, prevScroll));
        }
    }

    private void openWidgetSettings() {
        startActivity(new Intent(this, WidgetSettingsActivity.class));
    }

    private void resetHeroCard(Dashboard.FeaturedReset featured, int heroMode, WidgetPolicy policy,
            Dashboard allData, List<Dashboard.Provider> visible, long now, QuotaStyle.AppPalette pal) {
        LinearLayout hero = vertical(0);
        hero.setBackground(heroBackground(pal));
        hero.setPadding(dp(20), dp(18), dp(18), dp(16));

        LinearLayout mainRow = line();
        LinearLayout info = vertical(0);

        LinearLayout badge = line();
        badge.setPadding(dp(9), dp(4), dp(10), dp(4));
        badge.addView(icon(R.drawable.ic_clock, 0xffA7F3D0), dp(13.5f), dp(13.5f));
        space(badge, 5);
        badge.addView(text(featured.title() + " ▾", 12f, 0xffECFDF5, true));
        tappable(badge, shape(0x28FFFFFF, 10), 0x33ffffff, () -> {
            int next = (heroMode + 1) % 3;
            policy.setHeroMode(next);
            Toast.makeText(this, "顶部大卡切换为：" + WidgetPolicy.heroModeName(next), Toast.LENGTH_SHORT).show();
            render();
        });
        LinearLayout badgeWrap = line();
        badgeWrap.addView(badge);
        info.addView(badgeWrap);

        space(info, 10);
        TextView duration = text(Dashboard.resetCountdown(featured.row, now), 26, 0xffffffff, true);
        duration.setFontFeatureSettings("tnum");
        info.addView(duration);

        space(info, 5);
        String meta = featured.provider.name + " · " + QuotaStyle.label(featured.row.label)
                + " · " + Dashboard.time(featured.row.reset);
        TextView subtitle = text(meta, 12.5f, 0xffD8D4EA, false);
        info.addView(subtitle);
        expand(mainRow, info);

        space(mainRow, 10);
        FrameLayout gauge = new FrameLayout(this);
        gauge.addView(new QuotaRing(this, featured.row.percent), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout center = vertical(0);
        center.setGravity(Gravity.CENTER);
        TextView pct = text(featured.row.value, 17, 0xffffffff, true);
        pct.setFontFeatureSettings("tnum");
        pct.setGravity(Gravity.CENTER);
        pct.setSingleLine(true);
        pct.setAutoSizeTextTypeUniformWithConfiguration(11, 17, 1, TypedValue.COMPLEX_UNIT_SP);
        center.addView(pct);
        TextView cap = text("剩余", 10.5f, 0xffD8D4EA, false);
        cap.setGravity(Gravity.CENTER);
        center.addView(cap);
        gauge.addView(center, new FrameLayout.LayoutParams(-1, -1));
        mainRow.addView(gauge, dp(88), dp(88));
        hero.addView(mainRow);

        // Bottom KPI Strip
        double minPct = Double.NaN;
        for (Dashboard.Provider p : visible) {
            double low = p.lowestPercent();
            if (!Double.isNaN(low)) minPct = Double.isNaN(minPct) ? low : Math.min(minPct, low);
        }
        space(hero, 14);
        View divider = new View(this);
        divider.setBackgroundColor(0x22FFFFFF);
        hero.addView(divider, -1, dp(1));
        space(hero, 10);

        LinearLayout kpis = line();
        addHeroMetric(kpis, "显示服务", visible.size() + " / " + allData.providers.size());
        addHeroMetric(kpis, "最低余量", Double.isNaN(minPct) ? "—" : Dashboard.number(minPct) + "%");
        addHeroMetric(kpis, "卡片主题", QuotaStyle.themeName(QuotaWidget.defaultTheme(this)));
        hero.addView(kpis);
        content.addView(hero);
    }

    private void addHeroMetric(LinearLayout row, String title, String value) {
        LinearLayout col = vertical(0);
        col.addView(text(title, 10.5f, 0xffBEB8D6, false));
        TextView val = text(value, 13f, 0xffffffff, true);
        val.setFontFeatureSettings("tnum");
        col.addView(val);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void summaryBanner(Dashboard allData, List<Dashboard.Provider> visible, QuotaStyle.AppPalette pal) {
        LinearLayout bar = line();
        bar.setPadding(dp(16), dp(14), dp(16), dp(14));
        bar.setBackground(borderedShape(pal.surface, pal.line, 18));
        expand(bar, text("已启用 " + visible.size() + " 项 AI 服务（共 " + allData.providers.size() + " 项）", 14, pal.ink, true));
        bar.addView(text("15 分钟后台同步", 12, pal.muted, false));
        content.addView(bar);
    }

    private void filterStrip(Dashboard data, QuotaStyle.AppPalette pal) {
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout row = line();
        Set<String> hidden = new HashSet<>(store.hidden());
        boolean allVisible = hidden.isEmpty();

        TextView allChip = chipView("全部 (" + data.providers.size() + ")", allVisible, pal);
        tappable(allChip, borderedShape(allVisible ? pal.accentSoft : pal.surface,
                allVisible ? pal.accent : pal.line, 12), pal.ripple, () -> {
            store.prefs.edit().putStringSet("hidden", new HashSet<>()).apply();
            QuotaWidget.render(this);
        });
        row.addView(allChip);

        for (Dashboard.Provider p : data.providers) {
            space(row, 7);
            boolean shown = !hidden.contains(p.id);
            TextView chip = chipView(p.name, shown, pal);
            tappable(chip, borderedShape(shown ? pal.accentSoft : pal.surface,
                    shown ? pal.accent : pal.line, 12), pal.ripple, () -> {
                Set<String> next = new HashSet<>(store.hidden());
                if (shown && data.providers.size() - next.size() <= 1) {
                    Toast.makeText(this, "至少保留一项显示的服务", Toast.LENGTH_SHORT).show();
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

    private TextView chipView(String title, boolean active, QuotaStyle.AppPalette pal) {
        TextView t = text(title, 12.5f, active ? pal.accent : pal.muted, active);
        t.setPadding(dp(12), dp(7), dp(12), dp(7));
        return t;
    }

    private View providerAvatar(Dashboard.Provider p, QuotaStyle.AppPalette pal) {
        int res = QuotaStyle.brandDrawable(p.id);
        int accent = QuotaStyle.ink(p.id, pal.dark);
        if (res != 0) {
            FrameLayout wrap = new FrameLayout(this);
            wrap.setBackground(borderedShape(pal.surfaceAlt, pal.line, 11));
            ImageView img = icon(res, 0);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER);
            wrap.addView(img, lp);
            return wrap;
        }
        TextView mono = text(p.name.isEmpty() ? "A" : p.name.substring(0, 1).toUpperCase(Locale.ROOT),
                15, 0xffffffff, true);
        mono.setGravity(Gravity.CENTER);
        mono.setBackground(shape(accent, 11));
        return mono;
    }

    private void providerCard(Dashboard.Provider p, long now, QuotaStyle.AppPalette pal) {
        LinearLayout box = vertical(0);
        box.setPadding(dp(16), dp(15), dp(16), dp(15));
        box.setBackground(borderedShape(pal.surface, pal.line, 20));

        LinearLayout head = line();
        head.addView(providerAvatar(p, pal), dp(34), dp(34));
        space(head, 10);
        expand(head, text(p.name, 17, pal.ink, true));

        double lowest = p.lowestPercent();
        if (!Double.isNaN(lowest)) {
            String badgeText = lowest < 10 ? "即将耗尽" : (lowest < 25 ? "余量偏低" : "配额正常");
            int badgeFg = lowest < 10 ? pal.crit : (lowest < 25 ? pal.warn : pal.ok);
            int badgeBg = lowest < 10 ? pal.critSoft : (lowest < 25 ? pal.warnSoft : pal.okSoft);
            TextView pill = text(badgeText, 11f, badgeFg, true);
            pill.setPadding(dp(8.5f), dp(3.5f), dp(8.5f), dp(3.5f));
            pill.setBackground(shape(badgeBg, 9));
            head.addView(pill);
        }
        box.addView(head);

        for (int i = 0; i < p.rows.size(); i++) {
            Dashboard.Row row = p.rows.get(i);
            space(box, i == 0 ? 13 : 11);
            if (i > 0) {
                View sep = new View(this);
                sep.setBackgroundColor(pal.line);
                box.addView(sep, -1, dp(0.75f));
                space(box, 10);
            }
            LinearLayout rowHead = line();
            TextView lbl = text(QuotaStyle.label(row.label), 14, pal.ink, Dashboard.isWeekly(row.label));
            rowHead.addView(lbl);
            if (Dashboard.isWeekly(row.label)) {
                space(rowHead, 6);
                TextView tag = text("周限", 10f, pal.accent, true);
                tag.setPadding(dp(6), dp(1.5f), dp(6), dp(1.5f));
                tag.setBackground(shape(pal.accentSoft, 6));
                rowHead.addView(tag);
            }
            View spacer = new View(this);
            rowHead.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
            if (!row.value.isEmpty()) {
                int valColor = Double.isFinite(row.percent) && row.percent < 10 ? pal.crit
                        : (Double.isFinite(row.percent) && row.percent < 25 ? pal.warn : pal.ink);
                TextView value = text(row.value, 17.5f, valColor, true);
                value.setFontFeatureSettings("tnum");
                rowHead.addView(value);
            }
            box.addView(rowHead);

            if (Double.isFinite(row.percent)) {
                space(box, 6);
                int fill = QuotaStyle.barColor(p.id, row.percent, pal);
                box.addView(new QuotaBar(this, row.percent, pal.surfaceAlt, fill), -1, dp(7));
            }
            String reset = Dashboard.resetLabel(row, now);
            if (!reset.isEmpty()) {
                space(box, 5);
                if (row.reset > 0) reset += "  ·  " + Dashboard.time(row.reset);
                TextView sub = text(reset, 11.5f, pal.muted, false);
                sub.setFontFeatureSettings("tnum");
                box.addView(sub);
            }
        }
        content.addView(box);
    }

    private void emptyStateCard(boolean noSnapshotYet, QuotaStyle.AppPalette pal) {
        LinearLayout card = vertical(20);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(borderedShape(pal.surface, pal.line, 20));
        card.addView(text(noSnapshotYet ? "正在等待第一份配额快照" : "已隐藏全部服务", 16, pal.ink, true));
        space(card, 6);
        TextView desc = text(noSnapshotYet
                ? "请确认 Mac 已运行上报任务，或点击右上角刷新按钮同步。"
                : "点上方筛选标签重新开启需要显示的服务。", 13, pal.muted, false);
        desc.setGravity(Gravity.CENTER);
        card.addView(desc);
        content.addView(card);
    }

    private void onboarding(QuotaStyle.AppPalette pal) {
        content.addView(text("连接你的 Mac", 29, pal.ink, true));
        space(content, 6);
        content.addView(text("实时同步 AI 编程配额至手机与 OPPO ColorOS 桌面卡片。", 14.5f, pal.muted, false));
        space(content, 20);

        LinearLayout hero = vertical(20);
        hero.setBackground(heroBackground(pal));
        hero.addView(icon(R.drawable.ic_file, 0xffA7F3D0), dp(32), dp(32));
        space(hero, 14);
        hero.addView(text("pairing.json", 24, 0xffffffff, true));
        space(hero, 6);
        hero.addView(text("包含中转 HTTPS 地址与只读访问令牌。导入后使用 Android Keystore 硬件级加密保存，原文件可随时删除。",
                13.5f, 0xffDDD8EE, false));
        content.addView(hero);

        space(content, 16);
        LinearLayout stepCard = vertical(16);
        stepCard.setBackground(borderedShape(pal.surface, pal.line, 20));
        stepCard.addView(text("在 Mac 上获取配对文件", 15.5f, pal.ink, true));
        space(stepCard, 5);
        stepCard.addView(text("打开访达按下 ⇧⌘G，粘贴下方路径并将文件发送至手机：", 13, pal.muted, false));
        space(stepCard, 10);

        LinearLayout pathBox = line();
        pathBox.setPadding(dp(12), dp(10), dp(10), dp(10));
        pathBox.setBackground(shape(pal.surfaceAlt, 12));
        TextView path = text(QuotaStyle.PAIRING_PATH, 12f, pal.accent, false);
        path.setTypeface(Typeface.MONOSPACE);
        path.setTextIsSelectable(true);
        expand(pathBox, path);
        space(pathBox, 8);
        LinearLayout copyBtn = line();
        copyBtn.setPadding(dp(9), dp(6), dp(9), dp(6));
        copyBtn.addView(icon(R.drawable.ic_copy, pal.accent), dp(14), dp(14));
        space(copyBtn, 4);
        copyBtn.addView(text("复制", 12f, pal.accent, true));
        tappable(copyBtn, shape(pal.accentSoft, 9), pal.ripple, () -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("CodexBar Pairing Path", QuotaStyle.PAIRING_PATH));
                Toast.makeText(this, "已复制路径", Toast.LENGTH_SHORT).show();
            }
        });
        pathBox.addView(copyBtn);
        stepCard.addView(pathBox);
        content.addView(stepCard);

        space(content, 20);
        primaryButton(content, "导入 pairing.json 配对文件", pal, this::importFile);
        space(content, 10);
        secondaryButton(content, "手动输入连接地址与令牌", pal, this::connection);
    }

    private Dialog createSheet(LinearLayout body, QuotaStyle.AppPalette pal) {
        Dialog dialog = new Dialog(this, R.style.SheetTheme);
        ScrollView wrap = new ScrollView(this);
        wrap.setVerticalScrollBarEnabled(false);
        LinearLayout outer = vertical(0);
        outer.setPadding(dp(14), dp(14), dp(14), dp(18));
        body.setBackground(borderedShape(pal.surface, pal.line, 26));
        body.setPadding(dp(20), dp(16), dp(20), dp(20));

        View handle = new View(this);
        handle.setBackground(shape(pal.line, 3));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        body.addView(handle, 0, hp);

        outer.addView(body);
        wrap.addView(outer);
        dialog.setContentView(wrap);
        Window win = dialog.getWindow();
        if (win != null) {
            win.setGravity(Gravity.BOTTOM);
            win.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    private void widgetStudio() {
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        LinearLayout sheet = vertical(0);
        Dialog dialog = createSheet(sheet, pal);
        space(sheet, 14);
        sheet.addView(text("OPPO / ColorOS 桌面卡片", 20, pal.ink, true));
        space(sheet, 4);
        sheet.addView(text("可为 2×2、4×2、4×3 每个尺寸分别配置各 Agent 的显示窗口、排序与翻页/轮播策略，实时生效无需重装。", 12.5f, pal.muted, false));

        space(sheet, 14);
        primaryButton(sheet, "自定义各尺寸卡片与各 Agent 显示行为", pal, () -> {
            dialog.dismiss();
            openWidgetSettings();
        });

        space(sheet, 16);
        sheet.addView(text("默认卡片外观", 12.5f, pal.muted, true));
        space(sheet, 8);
        LinearLayout row1 = line(), row2 = line();
        int curTheme = QuotaWidget.defaultTheme(this);
        addDefaultThemeBtn(row1, QuotaStyle.THEME_AUTO, "跟随系统日夜", curTheme, pal, dialog, true);
        addDefaultThemeBtn(row1, QuotaStyle.THEME_LIGHT, "水生浅色", curTheme, pal, dialog, false);
        addDefaultThemeBtn(row2, QuotaStyle.THEME_DARK, "曜石深色", curTheme, pal, dialog, true);
        addDefaultThemeBtn(row2, QuotaStyle.THEME_AURORA, "极光暗紫", curTheme, pal, dialog, false);
        sheet.addView(row1);
        space(sheet, 7);
        sheet.addView(row2);

        AppWidgetManager manager = getSystemService(AppWidgetManager.class);
        if (manager != null && manager.isRequestPinAppWidgetSupported()) {
            space(sheet, 18);
            sheet.addView(text("一键添加到桌面", 12.5f, pal.muted, true));
            space(sheet, 8);
            addPinCardRow(sheet, "2×2 紧凑方形卡（4 Agent）", "自动展示各服务最紧缺窗口（Antigravity 默认 Gemini 5h），支持叠放",
                    QuotaCompactWidget.class, manager, dialog, pal);
            space(sheet, 8);
            addPinCardRow(sheet, "4×2 横向双栏/三栏卡", "并排对比多项服务周限与会话额度，支持 4×2 叠放",
                    QuotaMediumWidget.class, manager, dialog, pal);
            space(sheet, 8);
            addPinCardRow(sheet, "4×3 全景配额大卡", "多栏完整窗口列表，支持上下滑动与自动翻页轮播",
                    QuotaWidget.class, manager, dialog, pal);
        }

        // ColorOS / Battery background sync helper
        PowerManager pm = getSystemService(PowerManager.class);
        boolean ignoringBattery = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        if (QuotaStyle.isColorOS() || !ignoringBattery) {
            space(sheet, 16);
            LinearLayout tip = vertical(13);
            tip.setBackground(borderedShape(pal.surfaceAlt, pal.line, 16));
            LinearLayout tipHead = line();
            tipHead.addView(icon(R.drawable.ic_battery_bolt, pal.warn), dp(16), dp(16));
            space(tipHead, 6);
            tipHead.addView(text("ColorOS 息屏同步保活建议", 13f, pal.ink, true));
            tip.addView(tipHead);
            space(tip, 4);
            tip.addView(text("为避免省电策略延后 15 分钟后台同步，建议在「应用详情 → 耗电管理」开启「允许完全后台行为」。",
                    12f, pal.muted, false));
            space(tip, 9);
            TextView openSettings = text("打开应用耗电管理设置", 12.5f, pal.accent, true);
            openSettings.setGravity(Gravity.CENTER);
            openSettings.setMinHeight(dp(38));
            tappable(openSettings, borderedShape(pal.surface, pal.accent, 11), pal.ripple, () -> {
                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null));
                startActivity(intent);
            });
            tip.addView(openSettings);
            sheet.addView(tip);
        }

        space(sheet, 14);
        secondaryButton(sheet, "完成", pal, dialog::dismiss);
        dialog.show();
    }

    private void addDefaultThemeBtn(LinearLayout row, int mode, String label, int current,
            QuotaStyle.AppPalette pal, Dialog parentDialog, boolean rightGap) {
        boolean active = current == mode;
        TextView btn = text(label, 13f, active ? pal.accent : pal.ink, active);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(40));
        tappable(btn, borderedShape(active ? pal.accentSoft : pal.surfaceAlt, active ? pal.accent : 0, 12), pal.ripple, () -> {
            QuotaWidget.setDefaultTheme(this, mode);
            QuotaWidget.render(this);
            render();
            parentDialog.dismiss();
            widgetStudio();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (rightGap) lp.rightMargin = dp(8);
        row.addView(btn, lp);
    }

    private void addPinCardRow(LinearLayout parent, String title, String subtitle, Class<?> providerCls,
            AppWidgetManager manager, Dialog dialog, QuotaStyle.AppPalette pal) {
        LinearLayout item = line();
        item.setPadding(dp(14), dp(12), dp(12), dp(12));
        LinearLayout textCol = vertical(0);
        textCol.addView(text(title, 14.5f, pal.ink, true));
        space(textCol, 2);
        textCol.addView(text(subtitle, 11.5f, pal.muted, false));
        expand(item, textCol);
        space(item, 8);
        TextView add = text("添加", 12.5f, 0xffffffff, true);
        add.setPadding(dp(12), dp(6), dp(12), dp(6));
        add.setBackground(shape(pal.accent, 10));
        item.addView(add);
        tappable(item, borderedShape(pal.surfaceAlt, pal.line, 15), pal.ripple, () -> {
            boolean ok = manager.requestPinAppWidget(new ComponentName(this, providerCls), null, null);
            dialog.dismiss();
            if (!ok) {
                Toast.makeText(this, "当前桌面不支持弹窗添加，请长按桌面空白处在「卡片/插件」中添加", Toast.LENGTH_LONG).show();
            }
        });
        parent.addView(item);
    }

    private void sync() {
        if (syncing) return;
        syncing = true;
        render();
        QuotaJob.fetch(this, () -> {
            syncing = false;
            if (!isDestroyed()) render();
        });
    }

    private EditText styledInput(String value, String hint, int inputType, QuotaStyle.AppPalette pal) {
        EditText edit = new EditText(this);
        edit.setText(value);
        edit.setHint(hint);
        edit.setHintTextColor(pal.muted);
        edit.setTextColor(pal.ink);
        edit.setTextSize(14.5f);
        edit.setInputType(inputType);
        edit.setBackground(borderedShape(pal.surfaceAlt, pal.line, 13));
        edit.setPadding(dp(13), dp(12), dp(13), dp(12));
        return edit;
    }

    private void connection() {
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        LinearLayout sheet = vertical(0);
        Dialog dialog = createSheet(sheet, pal);
        space(sheet, 14);
        sheet.addView(text("连接设置", 20, pal.ink, true));
        space(sheet, 4);
        sheet.addView(text("通过 HTTPS 读取只读配额快照，令牌采用 Android Keystore 本地加密。", 12.5f, pal.muted, false));

        space(sheet, 16);
        sheet.addView(text("服务器 HTTPS 地址", 12.5f, pal.muted, true));
        space(sheet, 6);
        EditText address = styledInput(store.endpoint(), "https://example.com/codexbar-mobile/v1/snapshot",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, pal);
        sheet.addView(address);

        space(sheet, 12);
        sheet.addView(text("读取令牌 (Bearer Token)", 12.5f, pal.muted, true));
        space(sheet, 6);
        EditText token = styledInput("", store.endpoint().isEmpty() ? "粘贴只读访问令牌" : "沿用当前已保存令牌可留空",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, pal);
        sheet.addView(token);

        space(sheet, 18);
        primaryButton(sheet, "保存并同步", pal, () -> {
            if (configure(address.getText().toString(), token.getText().toString().trim())) dialog.dismiss();
        });
        space(sheet, 9);
        LinearLayout bottomRow = line();
        TextView importBtn = text("导入配对文件", 13.5f, pal.accent, true);
        importBtn.setGravity(Gravity.CENTER);
        importBtn.setMinHeight(dp(44));
        tappable(importBtn, shape(pal.accentSoft, 13), pal.ripple, () -> {
            dialog.dismiss();
            importFile();
        });
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, -2, 1);
        ip.rightMargin = dp(8);
        bottomRow.addView(importBtn, ip);

        TextView cancelBtn = text("取消", 13.5f, pal.muted, true);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setMinHeight(dp(44));
        tappable(cancelBtn, shape(pal.surfaceAlt, 13), pal.ripple, dialog::dismiss);
        bottomRow.addView(cancelBtn, new LinearLayout.LayoutParams(0, -2, 1));
        sheet.addView(bottomRow);
        dialog.show();
    }

    private boolean configure(String address, String token) {
        try {
            store.configure(address, token);
            QuotaJob.schedule(this);
            QuotaWidget.render(this);
            QuotaJob.fetch(this, this::render);
            return true;
        } catch (Exception e) {
            Toast.makeText(this, e instanceof IllegalArgumentException ? e.getMessage() : "无法保存配对信息",
                    Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void importFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        startActivityForResult(intent, 7);
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (request != 7 || result != RESULT_OK || intent == null || intent.getData() == null) return;
        try (InputStream stream = getContentResolver().openInputStream(intent.getData())) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[1024];
            for (int n; (n = stream.read(b)) != -1;) {
                if (buf.size() + n > 8192) throw new IllegalArgumentException();
                buf.write(b, 0, n);
            }
            JSONObject pair = new JSONObject(buf.toString("UTF-8"));
            configure(pair.getString("endpoint"), pair.getString("token"));
        } catch (Exception invalid) {
            Toast.makeText(this, "无法读取配对文件", Toast.LENGTH_LONG).show();
        }
    }

    // Pill-capped horizontal quota bar rendered with anti-aliased round rects.
    private static final class QuotaBar extends View {
        private final double percent;
        private final int trackColor, fillColor;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        QuotaBar(Context ctx, double percent, int trackColor, int fillColor) {
            super(ctx);
            this.percent = Math.max(0, Math.min(100, percent));
            this.trackColor = trackColor;
            this.fillColor = fillColor;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            rect.set(0, 0, w, h);
            paint.setColor(trackColor);
            canvas.drawRoundRect(rect, r, r, paint);
            if (percent > 0) {
                float fw = Math.max(h, (float) (w * (percent / 100.0)));
                rect.set(0, 0, Math.min(w, fw), h);
                paint.setColor(fillColor);
                canvas.drawRoundRect(rect, r, r, paint);
            }
        }
    }
}
