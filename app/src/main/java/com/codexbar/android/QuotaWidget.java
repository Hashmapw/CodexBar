package com.codexbar.android;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;
import java.util.Set;

public final class QuotaWidget extends AppWidgetProvider {
    private static final String REFRESH = "com.codexbar.android.REFRESH";
    private static final String RESET = "com.codexbar.android.RESET";
    private static final String ROTATE = "com.codexbar.android.ROTATE";

    private static SharedPreferences rotation(Context ctx) {
        return ctx.getSharedPreferences("widget-rotation", Context.MODE_PRIVATE);
    }

    private static PendingIntent broadcast(Context ctx, String action, int id) {
        Intent intent = new Intent(ctx, QuotaWidget.class).setAction(action)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        return PendingIntent.getBroadcast(ctx, id, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void render(Context ctx) {
        AppWidgetManager manager = AppWidgetManager.getInstance(ctx);
        int[] ids = manager.getAppWidgetIds(new ComponentName(ctx, QuotaWidget.class));
        if (ids.length == 0) return;
        QuotaStore store = new QuotaStore(ctx);
        Dashboard data = store.dashboard();
        Set<String> hidden = store.hidden();
        int visible = 0;
        long next = Long.MAX_VALUE, now = System.currentTimeMillis();
        for (Dashboard.Provider provider : data.providers) {
            if (hidden.contains(provider.id)) continue;
            visible++;
            for (Dashboard.Row row : provider.rows) if (row.reset > now) next = Math.min(next, row.reset);
        }
        PendingIntent open = PendingIntent.getActivity(ctx, 0, new Intent(ctx, DashboardActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        for (int id : ids) {
            boolean playing = rotation(ctx).getBoolean(String.valueOf(id), false);
            int collection = playing ? R.id.pages : R.id.windows;
            Bundle options = manager.getAppWidgetOptions(id);
            boolean landscape = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            int width = options.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
                    : AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320);
            float scale = Math.max(1f, ctx.getResources().getConfiguration().fontScale);
            int columns = width >= 20 + 4 * 90 * scale ? 4 : 3;
            int pageSize = 0;
            if (playing) {
                int height = options.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
                        : AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 140);
                // Allow two lines for a window name and room for its value and countdown.
                pageSize = Math.max(1, Math.min(8, (int) ((height - 60 - 36 * scale) / (66 * scale))));
            }
            RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.widget);
            Uri adapterKey = new Uri.Builder().scheme("codexbar").authority("grid")
                    .appendPath(String.valueOf(id)).appendPath(String.valueOf(columns)).appendPath(String.valueOf(pageSize)).build();
            Intent adapter = new Intent(ctx, WidgetRows.class).setData(adapterKey)
                    .putExtra("columns", columns).putExtra("pageSize", pageSize);
            views.setRemoteAdapter(collection, adapter);
            views.setViewVisibility(R.id.windows, visible > 0 && !playing ? View.VISIBLE : View.GONE);
            views.setViewVisibility(R.id.pages, visible > 0 && playing ? View.VISIBLE : View.GONE);
            views.setViewVisibility(R.id.empty, visible == 0 ? View.VISIBLE : View.GONE);
            views.setTextViewText(R.id.empty, store.endpoint().isEmpty() ? "点此连接 CodexBar" : "暂无可见配额 · 打开应用查看");
            views.setTextViewText(R.id.status, store.status(data));
            views.setImageViewResource(R.id.rotate, playing ? R.drawable.ic_pause : R.drawable.ic_play);
            views.setContentDescription(R.id.rotate, playing ? "暂停轮播并返回列表" : "自动轮播供应商");
            views.setOnClickPendingIntent(R.id.open, open);
            views.setOnClickPendingIntent(R.id.empty, open);
            views.setOnClickPendingIntent(R.id.rotate, broadcast(ctx, ROTATE, id));
            views.setOnClickPendingIntent(R.id.refresh, store.endpoint().isEmpty() ? open : broadcast(ctx, REFRESH, 0));
            manager.updateAppWidget(id, views);
            manager.notifyAppWidgetViewDataChanged(id, collection);
        }
        AlarmManager alarms = ctx.getSystemService(AlarmManager.class);
        PendingIntent alarm = broadcast(ctx, RESET, 0);
        if (next == Long.MAX_VALUE) alarms.cancel(alarm);
        else alarms.set(AlarmManager.RTC, next + 1000, alarm);
    }

    @Override public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        String action = intent.getAction();
        if (ROTATE.equals(action)) {
            String key = String.valueOf(intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1));
            SharedPreferences prefs = rotation(ctx);
            prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply();
            render(ctx);
        } else if (REFRESH.equals(action) || RESET.equals(action)) {
            render(ctx);
            QuotaJob.request(ctx);
        } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) render(ctx);
    }

    @Override public void onUpdate(Context ctx, AppWidgetManager manager, int[] ids) {
        render(ctx);
        QuotaJob.schedule(ctx);
        QuotaJob.request(ctx);
    }

    @Override public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager manager, int id, Bundle options) {
        render(ctx);
    }

    @Override public void onDeleted(Context ctx, int[] ids) {
        SharedPreferences.Editor edit = rotation(ctx).edit();
        for (int id : ids) edit.remove(String.valueOf(id));
        edit.apply();
    }

    @Override public void onDisabled(Context ctx) {
        ctx.getSystemService(AlarmManager.class).cancel(broadcast(ctx, RESET, 0));
    }
}
