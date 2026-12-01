package com.codexbar.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.ComponentName;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import static com.codexbar.android.QuotaStyle.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

public final class DashboardActivity extends Activity {
    private QuotaStore store;
    private ScrollView scroll;
    private LinearLayout content;
    private boolean syncing;
    private final Handler handler = new Handler();
    private final Runnable updateClock = new Runnable() {
        @Override public void run() { render(); handler.postDelayed(this, 60_000); }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> render();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new QuotaStore(this);
        scroll = new ScrollView(this);
        content = vertical(20);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content);
        setContentView(scroll);
        QuotaJob.schedule(this);
        if (!store.endpoint().isEmpty() && System.currentTimeMillis() - store.prefs.getLong("attempt", 0) > 60_000) sync();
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
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private LinearLayout vertical(int padding) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        return layout;
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return v;
    }
    private Button button(String label, Runnable click) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(label);
        b.setTextColor(ACCENT);
        b.setAllCaps(false);
        b.setOnClickListener(v -> click.run());
        return b;
    }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    private LinearLayout line() {
        LinearLayout v = new LinearLayout(this);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private void space(LinearLayout parent, int amount) {
        android.widget.Space gap = new android.widget.Space(this);
        if (parent.getOrientation() == LinearLayout.VERTICAL) parent.addView(gap, 1, dp(amount));
        else parent.addView(gap, dp(amount), 1);
    }
    private void expand(LinearLayout parent, View view) {
        parent.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
    }
    private ImageView icon(int asset, int tint) {
        ImageView v = new ImageView(this);
        v.setImageResource(asset);
        if (tint != 0) v.setColorFilter(tint);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }
    private void tappable(View view, GradientDrawable background, Runnable action) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x266e5d9d), background, null));
        view.setOnClickListener(v -> action.run());
        view.setFocusable(true);
    }
    private ImageView iconButton(int asset, String label, Runnable action) {
        ImageView v = icon(asset, INK);
        v.setPadding(dp(13), dp(13), dp(13), dp(13));
        v.setContentDescription(label);
        tappable(v, shape(0xffeeecf3, 16), action);
        return v;
    }
    private void primary(LinearLayout box, String label, Runnable action) {
        TextView b = text(label, 16, 0xffffffff, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(50));
        tappable(b, shape(0xff59468e, 15), action);
        box.addView(b, -1, -2);
    }
    private void render() {
        if (content == null || isDestroyed()) return;
        content.removeAllViews();
        LinearLayout top = line();
        top.addView(icon(R.drawable.ic_quota, 0), dp(32), dp(32));
        space(top, 9);
        expand(top, text("CodexBar", 20, INK, true));
        boolean connected = !store.endpoint().isEmpty();
        if (connected) {
            ImageView refresh = iconButton(R.drawable.ic_refresh, "刷新", this::sync);
            refresh.setEnabled(!syncing);
            top.addView(refresh, dp(46), dp(46));
            space(top, 6);
        }
        top.addView(iconButton(R.drawable.ic_settings, "连接设置", this::connection), dp(46), dp(46));
        content.addView(top);
        space(content, 24);
        if (!connected) { onboarding(); return; }

        Dashboard data = store.dashboard();
        content.addView(text("配额总览", 32, INK, true));
        space(content, 5);
        content.addView(text(syncing ? "正在同步…" : store.status(data), 13, MUTED, false));
        Set<String> hidden = store.hidden();
        Dashboard.Provider nextProvider = null;
        Dashboard.Row next = null;
        long now = System.currentTimeMillis();
        for (Dashboard.Provider provider : data.providers) {
            if (hidden.contains(provider.id)) continue;
            for (Dashboard.Row row : provider.rows) {
                if (Double.isFinite(row.percent) && row.reset > now && (next == null || row.reset < next.reset)) {
                    next = row;
                    nextProvider = provider;
                }
            }
        }
        if (next != null) {
            space(content, 16);
            resetCard(nextProvider, next, now);
        }
        space(content, 16);
        LinearLayout section = line();
        expand(section, text("服务配额", 19, INK, true));
        addTool(section, R.drawable.ic_filter, "筛选", "显示服务", this::filters);
        AppWidgetManager manager = getSystemService(AppWidgetManager.class);
        if (manager.isRequestPinAppWidgetSupported()) addTool(section, R.drawable.ic_widget, "小组件", "添加小组件", () ->
                manager.requestPinAppWidget(new ComponentName(this, QuotaWidget.class), null, null));
        content.addView(section);
        space(content, 4);
        boolean visible = false;
        for (Dashboard.Provider provider : data.providers) {
            if (hidden.contains(provider.id)) continue;
            providerCard(provider, now);
            visible = true;
        }
        if (!visible && !syncing) content.addView(text("暂无可显示的服务", 16, MUTED, false));
    }

    private void addTool(LinearLayout parent, int asset, String label, String description, Runnable click) {
        LinearLayout tool = line();
        tool.setPadding(dp(8), 0, dp(6), 0);
        tool.setMinimumHeight(dp(48));
        tool.addView(icon(asset, MUTED), dp(16), dp(16));
        space(tool, 4);
        tool.addView(text(label, 13, MUTED, false));
        tool.setContentDescription(description);
        tappable(tool, shape(PAPER, 12), click);
        parent.addView(tool);
    }

    private GradientDrawable heroBackground() {
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff26243e, 0xff392f53, 0xff48375e});
        bg.setCornerRadius(dp(22));
        return bg;
    }
    private void resetCard(Dashboard.Provider provider, Dashboard.Row row, long now) {
        LinearLayout hero = line();
        hero.setBackground(heroBackground());
        hero.setPadding(dp(20), dp(20), dp(17), dp(20));
        LinearLayout info = vertical(0);
        LinearLayout overline = line();
        overline.addView(icon(R.drawable.ic_clock, 0xffdecaf9), dp(15), dp(15));
        space(overline, 6);
        overline.addView(text("下次重置", 13, 0xffe2cff9, true));
        info.addView(overline);
        space(info, 9);
        String due = Dashboard.resetLabel(row, now).replace("距重置 ", "");
        TextView duration = text(due, 27, 0xffffffff, true);
        info.addView(duration);
        space(info, 5);
        info.addView(text(provider.name + "  /  " + label(row.label), 13, 0xffded7eb, false));
        expand(hero, info);
        space(hero, 6);
        FrameLayout gauge = new FrameLayout(this);
        gauge.addView(new QuotaRing(this, row.percent), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout center = vertical(0);
        center.setGravity(Gravity.CENTER);
        TextView pct = text(row.value, 18, 0xfffbf8ff, true);
        pct.setFontFeatureSettings("tnum");
        pct.setGravity(Gravity.CENTER);
        pct.setSingleLine(true);
        pct.setAutoSizeTextTypeUniformWithConfiguration(11, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        center.addView(pct);
        TextView caption = text("剩余", 11, 0xffded1ef, false);
        caption.setGravity(Gravity.CENTER);
        center.addView(caption);
        gauge.addView(center, new FrameLayout.LayoutParams(-1, -1));
        hero.addView(gauge, dp(92), dp(92));
        content.addView(hero);
    }

    private void providerCard(Dashboard.Provider p, long now) {
        LinearLayout box = vertical(16);
        GradientDrawable surface = shape(0xffffffff, 18);
        surface.setStroke(dp(1), LINE);
        box.setBackground(surface);
        content.addView(box, -1, -2);
        space(content, 10);
        LinearLayout head = line();
        ImageView mark = icon(mark(p.id), 0);
        head.addView(mark, dp(24), dp(24));
        space(head, 9);
        expand(head, text(p.name, 18, INK, true));
        box.addView(head);
        for (Dashboard.Row row : p.rows) {
            space(box, 11);
            LinearLayout line = line();
            expand(line, text(label(row.label), 14, INK, false));
            TextView value = text(row.value, 18, INK, true);
            value.setFontFeatureSettings("tnum");
            line.addView(value);
            box.addView(line);
            if (Double.isFinite(row.percent)) {
                space(box, 5);
                ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                android.graphics.drawable.ClipDrawable fill = new android.graphics.drawable.ClipDrawable(
                        shape(ink(p.id), 6), Gravity.LEFT, android.graphics.drawable.ClipDrawable.HORIZONTAL);
                android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{shape(0xffeeecf2, 6), fill});
                layers.setId(0, android.R.id.background);
                layers.setId(1, android.R.id.progress);
                bar.setProgressDrawable(layers);
                bar.setMax(1000);
                bar.setProgress((int) Math.round(row.percent * 10));
                box.addView(bar, -1, dp(5));
            }
            String reset = Dashboard.resetLabel(row, now);
            if (!reset.isEmpty()) {
                space(box, 4);
                if (row.reset > 0) reset += "   ·   " + Dashboard.time(row.reset);
                box.addView(text(reset, 12, MUTED, false));
            }
        }
    }

    private void onboarding() {
        content.addView(text("连接你的 Mac", 32, INK, true));
        space(content, 10);
        content.addView(text("将 Mac 上的配额同步到手机和桌面小组件。", 16, MUTED, false));
        space(content, 24);
        LinearLayout file = vertical(21);
        file.setBackground(heroBackground());
        file.addView(icon(R.drawable.ic_file, 0xffddc9ff), dp(35), dp(35));
        space(file, 18);
        file.addView(text("pairing.json", 28, 0xffffffff, true));
        space(file, 7);
        file.addView(text("Mac 生成的配对文件，包含服务器地址和只读令牌。首次连接时导入一次即可。", 15, 0xffe3dced, false));
        content.addView(file);
        space(content, 22);
        content.addView(text("文件在哪里？", 17, INK, true));
        space(content, 7);
        content.addView(text("在 Mac 的访达按 ⇧⌘G，粘贴下面的路径。把文件私下传到这部手机，再点导入。", 15, MUTED, false));
        space(content, 10);
        TextView path = text(PAIRING_PATH, 13, ACCENT, false);
        path.setTextIsSelectable(true);
        path.setTypeface(Typeface.MONOSPACE);
        path.setPadding(dp(12), dp(10), dp(12), dp(10));
        path.setBackground(shape(LILAC, 10));
        content.addView(path);
        space(content, 22);
        primary(content, "导入配对文件", this::importFile);
        content.addView(button("手动输入连接信息", this::connection));
    }

    private void sync() {
        if (syncing) return;
        syncing = true;
        render();
        QuotaJob.fetch(this, () -> { syncing = false; if (!isDestroyed()) render(); });
    }
    private void filters() {
        Dashboard data = store.dashboard();
        String[] labels = new String[data.providers.size()];
        boolean[] selected = new boolean[labels.length];
        Set<String> hidden = new HashSet<>(store.hidden());
        for (int i = 0; i < labels.length; i++) {
            Dashboard.Provider provider = data.providers.get(i);
            labels[i] = provider.name;
            selected[i] = !hidden.contains(provider.id);
        }
        new AlertDialog.Builder(this).setTitle("在首页和桌面显示")
                .setMultiChoiceItems(labels, selected, (dialog, i, checked) -> {
                    String id = data.providers.get(i).id;
                    if (checked) hidden.remove(id); else hidden.add(id);
                }).setNegativeButton("取消", null).setPositiveButton("保存", (d, w) -> {
                    store.prefs.edit().putStringSet("hidden", hidden).apply();
                    QuotaWidget.render(this);
                }).show();
    }
    private void connection() {
        LinearLayout form = vertical(18);
        EditText address = new EditText(this), token = new EditText(this);
        address.setHint("HTTPS 快照地址");
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(store.endpoint());
        token.setHint(store.endpoint().isEmpty() ? "读取令牌" : "沿用当前令牌可留空");
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(text("服务器地址", 13, MUTED, true));
        form.addView(address);
        space(form, 12);
        form.addView(text("读取令牌", 13, MUTED, true));
        form.addView(token);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("连接设置").setView(form)
                .setNeutralButton("导入文件", (d, w) -> importFile()).setNegativeButton("取消", null)
                .setPositiveButton("保存", null).create();
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v -> {
            if (configure(address.getText().toString(), token.getText().toString().trim())) dialog.dismiss();
        });
    }
    private boolean configure(String address, String token) {
        try {
            store.configure(address, token);
            QuotaJob.schedule(this);
            QuotaWidget.render(this);
            // Always enqueue after pairing, including when a refresh for a previous endpoint is finishing.
            QuotaJob.fetch(this, this::render);
            return true;
        } catch (Exception e) {
            Toast.makeText(this, e instanceof IllegalArgumentException ? e.getMessage() : "无法保存配对信息", Toast.LENGTH_LONG).show();
            return false;
        }
    }
    private void importFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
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
        } catch (Exception invalid) { Toast.makeText(this, "无法读取配对文件", Toast.LENGTH_LONG).show(); }
    }
}
