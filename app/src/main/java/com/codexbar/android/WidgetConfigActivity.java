package com.codexbar.android;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Supports OPPO ColorOS long-press "Edit Card" (reconfigurable) without blocking initial placement.
public final class WidgetConfigActivity extends Activity {
    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private int selectedTheme;
    private boolean customProviders;
    private final Set<String> chosen = new HashSet<>();
    private LinearLayout root;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent intent = getIntent();
        if (intent != null && intent.getExtras() != null) {
            widgetId = intent.getExtras().getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        }
        setResult(RESULT_CANCELED, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }
        SharedPreferences prefs = QuotaWidget.configPrefs(this);
        selectedTheme = QuotaWidget.widgetTheme(this, widgetId);
        Set<String> saved = QuotaWidget.widgetProviders(this, widgetId);
        customProviders = !saved.isEmpty();
        chosen.addAll(saved);
        if (chosen.isEmpty()) {
            Dashboard data = new QuotaStore(this).dashboard();
            Set<String> hidden = new QuotaStore(this).hidden();
            for (Dashboard.Provider p : data.providers) {
                if (!hidden.contains(p.id)) chosen.add(p.id);
            }
        }

        Window window = getWindow();
        if (window != null) {
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setPadding(dp(14), dp(14), dp(14), dp(18));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        frame.addView(root);
        scroll.addView(frame);
        setContentView(scroll);
        render();
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private GradientDrawable boxShape(int fill, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private TextView label(String text, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private void gap(LinearLayout parent, int heightDp) {
        Space s = new Space(this);
        parent.addView(s, 1, dp(heightDp));
    }

    private void render() {
        root.removeAllViews();
        QuotaStyle.AppPalette pal = QuotaStyle.appPalette(this);
        root.setBackground(boxShape(pal.surface, pal.line, 26));
        root.setPadding(dp(20), dp(18), dp(20), dp(20));

        View handle = new View(this);
        handle.setBackground(boxShape(pal.line, 0, 3));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(38), dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(handle, hp);
        gap(root, 14);

        root.addView(label("编辑桌面卡片", 20, pal.ink, true));
        gap(root, 4);
        root.addView(label("单独设置这张 ColorOS 桌面卡片的外观与展示服务", 13, pal.muted, false));
        gap(root, 16);

        root.addView(label("卡片外观", 13, pal.muted, true));
        gap(root, 8);
        LinearLayout themeRow1 = new LinearLayout(this), themeRow2 = new LinearLayout(this);
        addThemeChip(themeRow1, QuotaStyle.THEME_AUTO, "跟随系统日夜", pal, true);
        addThemeChip(themeRow1, QuotaStyle.THEME_LIGHT, "水生浅色", pal, false);
        addThemeChip(themeRow2, QuotaStyle.THEME_DARK, "曜石深色", pal, true);
        addThemeChip(themeRow2, QuotaStyle.THEME_AURORA, "极光暗紫", pal, false);
        root.addView(themeRow1);
        gap(root, 8);
        root.addView(themeRow2);

        List<Dashboard.Provider> all = new QuotaStore(this).dashboard().providers;
        if (!all.isEmpty()) {
            gap(root, 18);
            root.addView(label("展示服务", 13, pal.muted, true));
            gap(root, 8);
            LinearLayout modeRow = new LinearLayout(this);
            addScopeChip(modeRow, false, "跟随应用筛选", pal, true);
            addScopeChip(modeRow, true, "仅此卡片自选", pal, false);
            root.addView(modeRow);

            if (customProviders) {
                gap(root, 10);
                for (Dashboard.Provider p : all) {
                    boolean active = chosen.contains(p.id);
                    LinearLayout item = new LinearLayout(this);
                    item.setGravity(Gravity.CENTER_VERTICAL);
                    item.setPadding(dp(14), dp(11), dp(14), dp(11));
                    GradientDrawable bg = boxShape(active ? pal.accentSoft : pal.surfaceAlt,
                            active ? pal.accent : 0, 14);
                    item.setBackground(new RippleDrawable(ColorStateList.valueOf(pal.ripple), bg, null));
                    TextView name = label(p.name, 14.5f, pal.ink, true);
                    item.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
                    item.addView(label(active ? "已选" : "未选", 12.5f, active ? pal.accent : pal.muted, true));
                    item.setOnClickListener(v -> {
                        if (chosen.contains(p.id) && chosen.size() > 1) chosen.remove(p.id);
                        else chosen.add(p.id);
                        render();
                    });
                    root.addView(item);
                    gap(root, 6);
                }
            }
        }

        gap(root, 18);
        LinearLayout actions = new LinearLayout(this);
        TextView cancel = label("取消", 15, pal.muted, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setMinHeight(dp(46));
        cancel.setBackground(new RippleDrawable(ColorStateList.valueOf(pal.ripple), boxShape(pal.surfaceAlt, 0, 14), null));
        cancel.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
        cp.rightMargin = dp(10);
        actions.addView(cancel, cp);

        TextView save = label("保存卡片设置", 15, 0xffffffff, true);
        save.setGravity(Gravity.CENTER);
        save.setMinHeight(dp(46));
        save.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), boxShape(pal.accent, 0, 14), null));
        save.setOnClickListener(v -> saveAndFinish());
        actions.addView(save, new LinearLayout.LayoutParams(0, -2, 1.4f));
        root.addView(actions);
    }

    private void addThemeChip(LinearLayout row, int mode, String title, QuotaStyle.AppPalette pal, boolean rightGap) {
        boolean active = selectedTheme == mode;
        TextView chip = label(title, 13.5f, active ? pal.accent : pal.ink, active);
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(dp(42));
        GradientDrawable bg = boxShape(active ? pal.accentSoft : pal.surfaceAlt, active ? pal.accent : 0, 13);
        chip.setBackground(new RippleDrawable(ColorStateList.valueOf(pal.ripple), bg, null));
        chip.setOnClickListener(v -> { selectedTheme = mode; render(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (rightGap) lp.rightMargin = dp(8);
        row.addView(chip, lp);
    }

    private void addScopeChip(LinearLayout row, boolean custom, String title, QuotaStyle.AppPalette pal, boolean rightGap) {
        boolean active = customProviders == custom;
        TextView chip = label(title, 13f, active ? pal.accent : pal.ink, active);
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(dp(40));
        GradientDrawable bg = boxShape(active ? pal.accentSoft : pal.surfaceAlt, active ? pal.accent : 0, 13);
        chip.setBackground(new RippleDrawable(ColorStateList.valueOf(pal.ripple), bg, null));
        chip.setOnClickListener(v -> { customProviders = custom; render(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (rightGap) lp.rightMargin = dp(8);
        row.addView(chip, lp);
    }

    private void saveAndFinish() {
        SharedPreferences.Editor edit = QuotaWidget.configPrefs(this).edit();
        edit.putInt("theme_" + widgetId, selectedTheme).remove("page_" + widgetId);
        if (customProviders && !chosen.isEmpty()) {
            edit.putStringSet("providers_" + widgetId, new HashSet<>(chosen));
        } else {
            edit.remove("providers_" + widgetId);
        }
        edit.apply();
        QuotaWidget.render(this);
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        finish();
    }
}
