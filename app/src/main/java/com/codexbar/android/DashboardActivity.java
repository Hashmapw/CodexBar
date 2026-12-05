package com.codexbar.android;

import android.app.Activity;
import android.app.AlertDialog;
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
import android.widget.Toast;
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
    // Pairing form state. The form is built once and updated in place, so the minute timer and preference changes
    // never wipe what the person is typing.
    private boolean pairFormShown, pairing, repairing;
    private EditText pairAddress, pairCode;
    private TextView pairButton, pairError;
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
        content.setPadding(basePad + left, Math.max(dp(14), top + dp(10)), basePad + right, dp(28) + bottom);
    }

    // MARK: - View helpers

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

    private static void strike(TextView view, boolean on) {
        int flags = view.getPaintFlags();
        view.setPaintFlags(on ? flags | Paint.STRIKE_THRU_TEXT_FLAG : flags & ~Paint.STRIKE_THRU_TEXT_FLAG);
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

    private TextView primaryButton(LinearLayout box, String label, QuotaStyle.AppPalette pal, Runnable action) {
        TextView b = text(label, 15.5f, 0xffffffff, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(50));
        tappable(b, shape(pal.accent, 16), 0x33ffffff, action);
        box.addView(b, -1, -2);
        return b;
    }

    private TextView secondaryButton(LinearLayout box, String label, QuotaStyle.AppPalette pal, Runnable action) {
        TextView b = text(label, 14.5f, pal.ink, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(46));
        tappable(b, borderedShape(pal.surface, pal.line, 16), pal.ripple, action);
        box.addView(b, -1, -2);
        return b;
    }

    private GradientDrawable heroBackground(QuotaStyle.AppPalette pal) {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, pal.heroGradient);
        bg.setCornerRadius(dp(24));
        return bg;
    }

    // MARK: - Screen

    private void render() {
        if (content == null || isDestroyed()) return;
        boolean connected = !store.endpoint().isEmpty();
        boolean showPairing = !connected || repairing;
        // Keep the pairing form (and the half-typed code) alive across timer ticks and preference writes.
        if (showPairing && pairFormShown) return;
        pairFormShown = false;
        final int prevScroll = scroll != null ? scroll.getScrollY() : 0;
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        scroll.setBackgroundColor(pal.bg);
        content.removeAllViews();

        LinearLayout top = line();
        top.addView(icon(R.drawable.ic_quota, 0), dp(34), dp(34));
        space(top, 10);
        LinearLayout brandCol = vertical(0);
        brandCol.addView(text("CodexBar", 19, pal.ink, true));
        Dashboard data = store.dashboard();
        if (connected && !repairing) {
            int health = store.health(data);
            String statusText = syncing ? "正在同步…" : store.status(data);
            int dotColor = syncing ? pal.accent : (health == QuotaStore.FAIL ? pal.crit : (health == QuotaStore.WARN ? pal.warn : pal.ok));
            LinearLayout sub = line();
            View dot = new View(this);
            dot.setBackground(shape(dotColor, 4));
            sub.addView(dot, dp(6.5f), dp(6.5f));
            space(sub, 5);
            TextView st = text(statusText, 11.5f, pal.muted, false);
            st.setMaxLines(1);
            st.setEllipsize(TextUtils.TruncateAt.END);
            sub.addView(st);
            brandCol.addView(sub);
        } else {
            brandCol.addView(text("AI 配额看板与桌面卡片", 11.5f, pal.muted, false));
        }
        expand(top, brandCol);
        if (connected && !repairing) {
            ImageView refresh = iconButton(R.drawable.ic_refresh, "刷新配额", pal, this::sync);
            refresh.setEnabled(!syncing);
            refresh.setAlpha(syncing ? 0.45f : 1f);
            top.addView(refresh, dp(42), dp(42));
            space(top, 7);
            top.addView(iconButton(R.drawable.ic_settings, "连接设置", pal, this::connectionSheet), dp(42), dp(42));
        }
        content.addView(top);
        space(content, 18);

        if (showPairing) {
            pairingForm(pal);
            return;
        }

        if (store.unpaired()) {
            unpairedCard(pal);
            space(content, 14);
        }
        WidgetPolicy policy = new WidgetPolicy(this);
        policy.recordKnownWindows(data);
        List<Dashboard.Provider> visibleProviders = store.visibleProviders(data, null);
        long now = System.currentTimeMillis();
        long serverNow = data.serverNow();
        int freshness = data.freshness(visibleProviders, serverNow);
        if (freshness != Dashboard.FRESH && !store.unpaired()) {
            staleBanner(data, visibleProviders, freshness, serverNow, pal);
            space(content, 14);
        }

        int heroMode = policy.heroMode();
        Dashboard.FeaturedReset featured = Dashboard.pickFeaturedReset(visibleProviders, now, heroMode);
        if (featured != null) {
            resetHeroCard(data, featured, heroMode, policy, visibleProviders, now, serverNow, pal);
            space(content, 18);
        }

        LinearLayout section = line();
        expand(section, text("服务配额", 18, pal.ink, true));
        LinearLayout cardBtn = line();
        cardBtn.setPadding(dp(10), dp(6), dp(11), dp(6));
        cardBtn.addView(icon(R.drawable.ic_widget, pal.accent), dp(15), dp(15));
        space(cardBtn, 5);
        cardBtn.addView(text("桌面卡片", 12.5f, pal.accent, true));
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
                providerCard(data, provider, now, serverNow, pal);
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

    private void unpairedCard(QuotaStyle.AppPalette pal) {
        LinearLayout card = vertical(16);
        card.setBackground(borderedShape(pal.critSoft, 0, 18));
        card.addView(text("这台手机的配对已失效", 15.5f, pal.crit, true));
        space(card, 4);
        card.addView(text("令牌可能已在服务器上撤销。下面显示的是最后一次同步的数据，重新配对后恢复更新。", 13, pal.ink, false));
        space(card, 12);
        primaryButton(card, "重新配对", pal, this::startRepair);
        content.addView(card);
    }

    private void staleBanner(Dashboard data, List<Dashboard.Provider> visible, int freshness, long serverNow,
            QuotaStyle.AppPalette pal) {
        String title, detail;
        if (freshness == Dashboard.MAC_OFFLINE) {
            title = "Mac 已离线";
            detail = "显示的是 " + Dashboard.when(data.generatedAt) + " 的数据，额度可能已经变化（数值带删除线）。Mac 恢复联网后会自动更新。";
        } else if (freshness == Dashboard.NOT_SYNCED) {
            title = "手机暂未同步";
            detail = "显示的是 " + Dashboard.when(data.generatedAt) + " 的数据。请检查网络；ColorOS 上可在「应用详情 → 耗电管理」允许 CodexBar 后台运行。";
        } else {
            List<String> names = new ArrayList<>();
            for (Dashboard.Provider p : visible) if (data.isStale(p, serverNow)) names.add(p.name);
            title = "部分服务暂时读取失败";
            detail = TextUtils.join("、", names) + " 显示的是上次成功读取的数据（数值带删除线），其他服务正常更新。";
        }
        LinearLayout card = line();
        card.setGravity(Gravity.TOP);
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        card.setBackground(borderedShape(pal.warnSoft, 0, 18));
        ImageView clock = icon(R.drawable.ic_clock, pal.warn);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(18), dp(18));
        ip.topMargin = dp(1);
        card.addView(clock, ip);
        space(card, 10);
        LinearLayout col = vertical(0);
        col.addView(text(title, 14.5f, pal.ink, true));
        space(col, 3);
        col.addView(text(detail, 12.5f, pal.muted, false));
        expand(card, col);
        content.addView(card);
    }

    private void resetHeroCard(Dashboard data, Dashboard.FeaturedReset featured, int heroMode, WidgetPolicy policy,
            List<Dashboard.Provider> visible, long now, long serverNow, QuotaStyle.AppPalette pal) {
        boolean stale = data.isStale(featured.provider, serverNow);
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
        if (stale) {
            space(badgeWrap, 6);
            TextView old = text("过时数据", 11f, 0xffFCD34D, true);
            old.setPadding(dp(7), dp(3), dp(7), dp(3));
            old.setBackground(shape(0x33FBBF24, 8));
            badgeWrap.addView(old);
        }
        info.addView(badgeWrap);

        space(info, 10);
        TextView duration = text(Dashboard.resetCountdown(featured.row, now), 26, 0xffffffff, true);
        duration.setFontFeatureSettings("tnum");
        info.addView(duration);
        space(info, 5);
        String meta = featured.provider.name + " · " + QuotaStyle.label(featured.row.label)
                + " · " + Dashboard.when(featured.row.reset);
        info.addView(text(meta, 12.5f, 0xffD8D4EA, false));
        expand(mainRow, info);

        space(mainRow, 10);
        FrameLayout gauge = new FrameLayout(this);
        gauge.addView(new QuotaRing(this, featured.row.percent, stale), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout center = vertical(0);
        center.setGravity(Gravity.CENTER);
        TextView pct = text(featured.row.value, 17, stale ? 0xffBEB8D6 : 0xffffffff, true);
        pct.setFontFeatureSettings("tnum");
        pct.setGravity(Gravity.CENTER);
        pct.setSingleLine(true);
        pct.setAutoSizeTextTypeUniformWithConfiguration(11, 17, 1, TypedValue.COMPLEX_UNIT_SP);
        strike(pct, stale);
        center.addView(pct);
        TextView cap = text(stale ? "上次" : "剩余", 10.5f, 0xffD8D4EA, false);
        cap.setGravity(Gravity.CENTER);
        center.addView(cap);
        gauge.addView(center, new FrameLayout.LayoutParams(-1, -1));
        mainRow.addView(gauge, dp(88), dp(88));
        hero.addView(mainRow);

        // Two facts the big countdown does not already say: the tightest quota and the next reset of any kind.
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
            View divider = new View(this);
            divider.setBackgroundColor(0x22FFFFFF);
            hero.addView(divider, -1, dp(1));
            space(hero, 10);
            LinearLayout kpis = line();
            kpis.setGravity(Gravity.TOP);
            addHeroMetric(kpis, "最低余量", lowR != null ? lowR.value : "—",
                    lowR != null ? lowP.name + " · " + QuotaStyle.label(lowR.label) : "", lowP != null && data.isStale(lowP, serverNow));
            addHeroMetric(kpis, "最快重置", soonR != null ? Dashboard.resetCountdown(soonR, now) : "—",
                    soonR != null ? soonP.name + " · " + QuotaStyle.label(soonR.label) : "", false);
            hero.addView(kpis);
        }
        content.addView(hero);
    }

    private void addHeroMetric(LinearLayout row, String title, String value, String caption, boolean stale) {
        LinearLayout col = vertical(0);
        col.addView(text(title, 10.5f, 0xffBEB8D6, false));
        TextView val = text(value, 14f, 0xffffffff, true);
        val.setFontFeatureSettings("tnum");
        strike(val, stale);
        col.addView(val);
        if (!caption.isEmpty()) {
            TextView cap = text(caption, 10.5f, 0xffBEB8D6, false);
            cap.setMaxLines(1);
            cap.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(cap);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void filterStrip(Dashboard data, QuotaStyle.AppPalette pal) {
        HorizontalScrollView strip = new HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout row = line();
        Set<String> hidden = new HashSet<>(store.hidden());
        boolean allVisible = hidden.isEmpty();

        TextView allChip = chipView("全部 " + data.providers.size(), allVisible, pal);
        tappable(allChip, borderedShape(allVisible ? pal.accentSoft : pal.surface,
                allVisible ? pal.accentSoft : pal.line, 12), pal.ripple, () -> {
            store.prefs.edit().putStringSet("hidden", new HashSet<>()).apply();
            QuotaWidget.render(this);
        });
        row.addView(allChip);

        for (Dashboard.Provider p : data.providers) {
            space(row, 7);
            boolean shown = !hidden.contains(p.id);
            TextView chip = chipView(p.name, shown, pal);
            tappable(chip, borderedShape(shown ? pal.accentSoft : pal.surface,
                    shown ? pal.accentSoft : pal.line, 12), pal.ripple, () -> {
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
            wrap.setBackground(borderedShape(pal.surfaceAlt, pal.line, 10));
            ImageView img = icon(res, 0);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER);
            wrap.addView(img, lp);
            return wrap;
        }
        TextView mono = text(p.name.isEmpty() ? "A" : p.name.substring(0, 1).toUpperCase(Locale.ROOT),
                14, 0xffffffff, true);
        mono.setGravity(Gravity.CENTER);
        mono.setBackground(shape(accent, 10));
        return mono;
    }

    private TextView pill(String label, int fg, int bg) {
        TextView pill = text(label, 11f, fg, true);
        pill.setPadding(dp(8.5f), dp(3.5f), dp(8.5f), dp(3.5f));
        pill.setBackground(shape(bg, 9));
        return pill;
    }

    private void providerCard(Dashboard data, Dashboard.Provider p, long now, long serverNow, QuotaStyle.AppPalette pal) {
        boolean stale = data.isStale(p, serverNow);
        LinearLayout box = vertical(0);
        box.setPadding(dp(16), dp(14), dp(16), dp(15));
        box.setBackground(borderedShape(pal.surface, pal.line, 20));

        LinearLayout head = line();
        head.addView(providerAvatar(p, pal), dp(32), dp(32));
        space(head, 10);
        expand(head, text(p.name, 16.5f, pal.ink, true));
        double lowest = p.lowestPercent();
        if (stale) {
            head.addView(pill("过时", pal.warn, pal.warnSoft));
        } else if (!Double.isNaN(lowest)) {
            String badge = lowest < 10 ? "即将耗尽" : (lowest < 25 ? "余量偏低" : "正常");
            int fg = lowest < 10 ? pal.crit : (lowest < 25 ? pal.warn : pal.ok);
            int bg = lowest < 10 ? pal.critSoft : (lowest < 25 ? pal.warnSoft : pal.okSoft);
            head.addView(pill(badge, fg, bg));
        }
        box.addView(head);
        if (stale) {
            space(box, 6);
            box.addView(text(data.staleNote(p, serverNow) + " · 额度可能已变化", 11.5f, pal.warn, false));
        }

        for (Dashboard.Row row : p.rows) {
            space(box, 12);
            boolean message = row.value.isEmpty() && !Double.isFinite(row.percent);
            LinearLayout rowHead = line();
            TextView lbl = text(QuotaStyle.label(row.label), 14, message ? pal.muted : pal.ink, false);
            lbl.setMaxLines(1);
            lbl.setEllipsize(TextUtils.TruncateAt.END);
            expand(rowHead, lbl);
            if (row.reset > 0) {
                space(rowHead, 8);
                boolean passed = row.reset <= now;
                rowHead.addView(icon(R.drawable.ic_clock, pal.muted), dp(12), dp(12));
                space(rowHead, 3);
                TextView cd = text(passed ? "已过重置时间" : Dashboard.resetCountdown(row, now), 12, pal.muted, false);
                cd.setFontFeatureSettings("tnum");
                cd.setMaxLines(1);
                rowHead.addView(cd);
            }
            if (!row.value.isEmpty()) {
                space(rowHead, 12);
                int valColor = stale ? pal.muted : (Double.isFinite(row.percent) && row.percent < 10 ? pal.crit
                        : (Double.isFinite(row.percent) && row.percent < 25 ? pal.warn : pal.ink));
                TextView value = text(row.value, 17f, valColor, true);
                value.setFontFeatureSettings("tnum");
                strike(value, stale);
                rowHead.addView(value);
            }
            if (row.reset > 0) {
                String when = QuotaStyle.label(row.label) + " · " + Dashboard.when(row.reset) + " 重置";
                rowHead.setContentDescription(QuotaStyle.label(row.label) + " " + row.value + "，" + when);
                rowHead.setOnClickListener(v -> Toast.makeText(this, when, Toast.LENGTH_SHORT).show());
            }
            box.addView(rowHead);
            if (Double.isFinite(row.percent)) {
                space(box, 7);
                int fill = stale ? ((pal.muted & 0x00FFFFFF) | 0x66000000) : QuotaStyle.barColor(p.id, row.percent, pal);
                box.addView(new QuotaBar(this, row.percent, pal.surfaceAlt, fill), -1, dp(6));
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
                ? "确认 Mac 上的上报任务在运行，然后点右上角刷新。"
                : "点上方筛选标签重新开启需要显示的服务。", 13, pal.muted, false);
        desc.setGravity(Gravity.CENTER);
        card.addView(desc);
        content.addView(card);
    }

    // MARK: - Pairing

    private TextView stepTitle(String number, String title, QuotaStyle.AppPalette pal, LinearLayout parent) {
        LinearLayout row = line();
        TextView n = text(number, 12f, pal.accent, true);
        n.setGravity(Gravity.CENTER);
        n.setBackground(shape(pal.accentSoft, 11));
        row.addView(n, dp(22), dp(22));
        space(row, 9);
        TextView t = text(title, 14.5f, pal.ink, true);
        expand(row, t);
        parent.addView(row);
        return t;
    }

    private EditText styledInput(String value, String hint, int inputType, QuotaStyle.AppPalette pal) {
        EditText edit = new EditText(this);
        edit.setText(value);
        edit.setHint(hint);
        edit.setHintTextColor(pal.muted);
        edit.setTextColor(pal.ink);
        edit.setTextSize(15f);
        edit.setInputType(inputType);
        edit.setSingleLine(true);
        edit.setBackground(borderedShape(pal.surfaceAlt, pal.line, 13));
        edit.setPadding(dp(13), dp(12), dp(13), dp(12));
        return edit;
    }

    private void pairingForm(QuotaStyle.AppPalette pal) {
        pairFormShown = true;
        content.addView(text(repairing ? "重新配对" : "配对你的服务器", 28, pal.ink, true));
        space(content, 6);
        content.addView(text("输入中转服务器地址和服务器上显示的 8 位配对码，不需要传任何文件。", 14, pal.muted, false));
        space(content, 18);

        LinearLayout card = vertical(0);
        card.setPadding(dp(16), dp(16), dp(16), dp(18));
        card.setBackground(borderedShape(pal.surface, pal.line, 22));

        stepTitle("1", "服务器地址", pal, card);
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
        stepTitle("2", "在服务器上运行", pal, card);
        space(card, 8);
        LinearLayout cmdBox = line();
        cmdBox.setPadding(dp(13), dp(9), dp(9), dp(9));
        cmdBox.setBackground(shape(pal.surfaceAlt, 12));
        TextView cmd = text(PAIR_COMMAND, 14.5f, pal.ink, true);
        cmd.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        cmd.setTextIsSelectable(true);
        expand(cmdBox, cmd);
        LinearLayout copyBtn = line();
        copyBtn.setPadding(dp(9), dp(6), dp(10), dp(6));
        copyBtn.addView(icon(R.drawable.ic_copy, pal.accent), dp(14), dp(14));
        space(copyBtn, 4);
        copyBtn.addView(text("复制", 12f, pal.accent, true));
        tappable(copyBtn, shape(pal.accentSoft, 9), pal.ripple, () -> {
            ClipboardManager cm = getSystemService(ClipboardManager.class);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("CodexBar", PAIR_COMMAND));
                Toast.makeText(this, "已复制命令", Toast.LENGTH_SHORT).show();
            }
        });
        cmdBox.addView(copyBtn);
        card.addView(cmdBox, -1, -2);
        space(card, 6);
        card.addView(text("服务器上已有 CodexBar CLI 时改用 codexbar-mobile pair。配对码 10 分钟内有效，只能用一次。",
                12, pal.muted, false));

        space(card, 18);
        stepTitle("3", "输入 8 位配对码", pal, card);
        space(card, 8);
        pairCode = styledInput("", "K7QF2MXD", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, pal);
        pairCode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pairCode.setTextSize(24f);
        pairCode.setLetterSpacing(0.32f);
        pairCode.setGravity(Gravity.CENTER);
        pairCode.setImeOptions(EditorInfo.IME_ACTION_DONE);
        // Codes are upper-case letters and digits; O/I/L typed by mistake become 0/1 like on the server.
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
                if (s.length() == 8 && !pairing && pairAddress.getText().toString().trim().length() > 0) submitPairing();
            }
        });
        pairCode.setOnEditorActionListener((v, actionId, event) -> {
            submitPairing();
            return true;
        });
        card.addView(pairCode, -1, -2);

        space(card, 10);
        pairError = text("", 13, pal.crit, false);
        pairError.setVisibility(View.GONE);
        card.addView(pairError);
        space(card, 10);
        pairButton = primaryButton(card, "配对", pal, this::submitPairing);
        if (repairing) {
            space(card, 8);
            TextView cancel = secondaryButton(card, "取消", pal, () -> {
                repairing = false;
                pairFormShown = false;
                render();
            });
            cancel.setMinHeight(dp(44));
        }
        content.addView(card);

        space(content, 14);
        content.addView(text("配对后手机只保存自己的只读令牌（Android Keystore 加密）。在服务器上运行 codexbar devices "
                + "可查看已配对的手机，codexbar revoke 可随时撤销。", 12, pal.muted, false));
        if (saved.isEmpty()) pairAddress.requestFocus();
        else pairCode.requestFocus();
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
        pairButton.setText("正在配对…");
        pairButton.setAlpha(0.6f);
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
                    Toast.makeText(this, "已配对，正在同步配额", Toast.LENGTH_SHORT).show();
                    repairing = false;
                    pairFormShown = false;
                    QuotaJob.schedule(this);
                    QuotaWidget.render(this);
                    sync();
                } else {
                    pairButton.setText("配对");
                    pairButton.setAlpha(1f);
                    pairError.setText(message);
                    pairError.setTextColor(pal.crit);
                    pairError.setVisibility(View.VISIBLE);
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

    // MARK: - Connection sheet

    private void infoRow(LinearLayout parent, String label, String value, QuotaStyle.AppPalette pal) {
        LinearLayout row = line();
        row.setGravity(Gravity.TOP);
        TextView l = text(label, 13, pal.muted, false);
        row.addView(l, dp(64), -2);
        TextView v = text(value, 13.5f, pal.ink, false);
        v.setTextIsSelectable(true);
        expand(row, v);
        parent.addView(row);
    }

    private void connectionSheet() {
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        LinearLayout sheet = vertical(0);
        Dialog dialog = createSheet(sheet, pal);
        space(sheet, 14);
        sheet.addView(text("连接设置", 20, pal.ink, true));
        space(sheet, 14);
        String server;
        try { server = QuotaStore.origin(store.endpoint()); } catch (IllegalArgumentException e) { server = store.endpoint(); }
        infoRow(sheet, "服务器", server, pal);
        space(sheet, 9);
        infoRow(sheet, "本机", deviceName(), pal);
        space(sheet, 9);
        infoRow(sheet, "状态", store.status(store.dashboard()), pal);
        space(sheet, 18);
        primaryButton(sheet, "重新配对", pal, () -> {
            dialog.dismiss();
            startRepair();
        });
        space(sheet, 9);
        TextView disconnect = text("断开这台手机", 14.5f, pal.crit, true);
        disconnect.setGravity(Gravity.CENTER);
        disconnect.setMinHeight(dp(46));
        tappable(disconnect, borderedShape(pal.surface, pal.line, 16), pal.ripple, () -> {
            dialog.dismiss();
            confirmDisconnect();
        });
        sheet.addView(disconnect, -1, -2);
        space(sheet, 9);
        secondaryButton(sheet, "完成", pal, dialog::dismiss);
        dialog.show();
    }

    private void confirmDisconnect() {
        new AlertDialog.Builder(this)
                .setTitle("断开这台手机？")
                .setMessage("手机会删除本机令牌和缓存的配额，并在服务器上撤销这台手机的访问。之后可以随时重新配对。")
                .setNegativeButton("取消", null)
                .setPositiveButton("断开", (d, w) -> new Thread(() -> {
                    store.disconnect();
                    handler.post(() -> {
                        if (isDestroyed()) return;
                        QuotaWidget.render(this);
                        pairFormShown = false;
                        render();
                    });
                }, "codexbar-disconnect").start())
                .show();
    }

    // MARK: - Widget studio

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
        sheet.addView(text("可为 2×2、4×2、4×3 每个尺寸分别配置各 Agent 的显示窗口、排序与翻页/轮播策略，实时生效无需重装。"
                + "Mac 离线时卡片保留最后的数值并加删除线。", 12.5f, pal.muted, false));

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
