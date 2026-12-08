package com.codexbar.android;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.StrikethroughSpan;
import android.view.View;
import android.widget.RemoteViews;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class QuotaWidget extends AppWidgetProvider {
    private static final String REFRESH = "com.codexbar.android.REFRESH";
    private static final String RESET = "com.codexbar.android.RESET";
    private static final String ROTATE = "com.codexbar.android.ROTATE";
    private static final String PREV_PAGE = "com.codexbar.android.PREV_PAGE";
    private static final String NEXT_PAGE = "com.codexbar.android.NEXT_PAGE";
    private static final long DAY_MS = 86_400_000L;

    static final int KIND_COMPACT = 1;
    static final int KIND_MEDIUM = 2;
    static final int KIND_FULL = 3;

    static SharedPreferences configPrefs(Context ctx) {
        return ctx.getSharedPreferences("widget-rotation", Context.MODE_PRIVATE);
    }

    static int defaultTheme(Context ctx) {
        return configPrefs(ctx).getInt("default_theme", QuotaStyle.THEME_AUTO);
    }

    static void setDefaultTheme(Context ctx, int mode) {
        configPrefs(ctx).edit().putInt("default_theme", mode).apply();
    }

    static int widgetTheme(Context ctx, int id) {
        SharedPreferences prefs = configPrefs(ctx);
        int specific = prefs.getInt("theme_" + id, -1);
        return specific >= 0 ? specific : defaultTheme(ctx);
    }

    private static int[] collectIds(Context ctx, AppWidgetManager manager) {
        Class<?>[] classes = new Class<?>[]{QuotaWidget.class, QuotaMediumWidget.class, QuotaCompactWidget.class};
        List<Integer> list = new ArrayList<>();
        for (Class<?> cls : classes) {
            for (int id : manager.getAppWidgetIds(new ComponentName(ctx, cls))) list.add(id);
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < list.size(); i++) out[i] = list.get(i);
        return out;
    }

    private static boolean ownsWidget(Context ctx, int id) {
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return false;
        AppWidgetManager manager = AppWidgetManager.getInstance(ctx);
        for (int existing : collectIds(ctx, manager)) {
            if (existing == id) return true;
        }
        return false;
    }

    static int detectKind(Context ctx, AppWidgetManager manager, int id) {
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(id);
        if (info != null && info.provider != null) {
            String cls = info.provider.getClassName();
            if (QuotaCompactWidget.class.getName().equals(cls)) return KIND_COMPACT;
            if (QuotaMediumWidget.class.getName().equals(cls)) return KIND_MEDIUM;
        }
        return KIND_FULL;
    }

    private static PendingIntent broadcast(Context ctx, String action, int id, int slot) {
        Intent intent = new Intent(ctx, QuotaWidget.class).setAction(action)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        return PendingIntent.getBroadcast(ctx, id * 16 + slot, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void bindBars(RemoteViews views, int okId, int warnId, int critId, int staleId,
            double percent, boolean stale) {
        if (!Double.isFinite(percent)) {
            views.setViewVisibility(okId, View.GONE);
            views.setViewVisibility(warnId, View.GONE);
            views.setViewVisibility(critId, View.GONE);
            views.setViewVisibility(staleId, View.GONE);
            return;
        }
        int progress = (int) Math.round(Math.max(0, Math.min(100, percent)) * 10);
        int active = stale ? staleId : (percent < 10 ? critId : (percent < 25 ? warnId : okId));
        int[] all = new int[]{okId, warnId, critId, staleId};
        for (int bar : all) {
            if (bar == active) {
                views.setViewVisibility(bar, View.VISIBLE);
                views.setProgressBar(bar, 1000, progress, false);
            } else {
                views.setViewVisibility(bar, View.GONE);
            }
        }
    }

    static void bindCountdown(RemoteViews views, int timerId, int detailId, Dashboard.Row row,
            long now, QuotaStyle.WidgetPalette pal, boolean explicitColors) {
        if (explicitColors) {
            views.setTextColor(timerId, pal.muted);
            views.setTextColor(detailId, pal.muted);
        }
        long rem = row != null ? row.reset - now : 0;
        boolean liveTimer = row != null && rem > 0 && rem < DAY_MS;
        views.setViewVisibility(timerId, liveTimer ? View.VISIBLE : View.GONE);
        String detail = "";
        if (row != null && !liveTimer) {
            // Cells are narrow: a passed reset gets the same short word as the app's list, a missing one nothing.
            if (rem >= DAY_MS) detail = "↻ " + Dashboard.resetCountdown(row, now);
            else if (row.reset > 0) detail = "待刷新";
        }
        views.setViewVisibility(detailId, !liveTimer && !detail.isEmpty() ? View.VISIBLE : View.GONE);
        views.setTextViewText(detailId, detail);
        if (liveTimer) {
            views.setChronometerCountDown(timerId, true);
            views.setChronometer(timerId, SystemClock.elapsedRealtime() + rem, "↻ %s", true);
            views.setContentDescription(timerId, "重置时间 " + Dashboard.time(row.reset));
        }
    }

    /**
     * Launchers re-apply an update onto the existing views when the layout is unchanged, so a colour set in one state
     * (stale, low) survives into the next unless every state sets its own. Auto theme keeps the day/night resource.
     */
    static void themedColor(RemoteViews views, int viewId, int colorRes, int resolved, QuotaStyle.WidgetPalette pal) {
        if (pal.mode == QuotaStyle.THEME_AUTO && Build.VERSION.SDK_INT >= 31) {
            views.setColorStateList(viewId, "setTextColor", colorRes);
        } else {
            views.setTextColor(viewId, resolved);
        }
    }

    private static void applyValueColor(RemoteViews views, int viewId, double percent,
            QuotaStyle.WidgetPalette pal, boolean forceExplicit) {
        if (Double.isFinite(percent) && percent < 10) {
            views.setTextColor(viewId, pal.mode == QuotaStyle.THEME_AUTO ? 0xffE11D48 : pal.critValue);
        } else if (Double.isFinite(percent) && percent < 25) {
            views.setTextColor(viewId, pal.mode == QuotaStyle.THEME_AUTO ? 0xffD97706 : pal.warnValue);
        } else if (forceExplicit || pal.mode != QuotaStyle.THEME_AUTO) {
            views.setTextColor(viewId, pal.value);
        } else {
            themedColor(views, viewId, R.color.w_value, pal.value, pal);
        }
    }

    /** Last known values stay visible but struck through when cached data is stale. */
    static CharSequence valueText(String value, boolean stale) {
        if (!stale || value == null || value.isEmpty()) return value == null ? "" : value;
        SpannableString text = new SpannableString(value);
        text.setSpan(new StrikethroughSpan(), 0, value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return text;
    }

    static void applyStaleColor(RemoteViews views, int viewId, QuotaStyle.WidgetPalette pal) {
        themedColor(views, viewId, R.color.w_muted, pal.muted, pal);
    }

    static void bindValue(RemoteViews views, int viewId, Dashboard.Row row, boolean stale, QuotaStyle.WidgetPalette pal,
            boolean forceExplicit) {
        String value = row != null ? row.value : "";
        views.setTextViewText(viewId, valueText(value, stale));
        if (stale) applyStaleColor(views, viewId, pal);
        else applyValueColor(views, viewId, row != null ? row.percent : Double.NaN, pal, forceExplicit);
    }

    private static void bindHeaderDot(RemoteViews views, QuotaStore store, Dashboard data,
            List<Dashboard.Provider> providers) {
        int health = store.health(data);
        // Errors (revoked pairing, unreachable server) show even before the first snapshot arrives.
        if (store.endpoint().isEmpty() || (data.generatedAt <= 0 && health != QuotaStore.FAIL)) {
            views.setViewVisibility(R.id.status_dot, View.GONE);
            return;
        }
        views.setViewVisibility(R.id.status_dot, View.VISIBLE);
        int freshness = data.freshness(providers, data.serverNow());
        int res;
        String description;
        if (health == QuotaStore.FAIL) {
            res = R.drawable.widget_dot_crit;
            description = store.unpaired() ? "配对已失效" : "同步失败";
        } else if (health == QuotaStore.WARN || freshness != Dashboard.FRESH) {
            res = R.drawable.widget_dot_warn;
            if (freshness == Dashboard.MAC_OFFLINE) description = "Mac 已离线，数据已过时";
            else if (!store.lastError().isEmpty() || freshness == Dashboard.NOT_SYNCED) description = "数据已过时";
            else description = "部分数据已过时";
        } else {
            res = R.drawable.widget_dot_ok;
            description = "已同步";
        }
        views.setImageViewResource(R.id.status_dot, res);
        // The 2x2 card has no status line; the dot is its only offline cue, so screen readers must get it too.
        views.setContentDescription(R.id.status_dot, description);
    }

    private static String calmStatusText(QuotaStore store, Dashboard data, List<Dashboard.Provider> providers) {
        if (store.endpoint().isEmpty()) return "未连接";
        if (store.unpaired()) return "配对失效";
        if (data.generatedAt <= 0) return store.lastError().isEmpty() ? "等待数据" : "同步失败";
        String stamp = Dashboard.when(data.generatedAt);
        if (!store.lastError().isEmpty()) return "过时 · " + stamp;
        switch (data.freshness(providers, data.serverNow())) {
            case Dashboard.MAC_OFFLINE: return "离线 · " + stamp;
            case Dashboard.NOT_SYNCED: return "过时 · " + stamp;
            case Dashboard.PARTIAL: return "部分过时 · " + stamp;
            default: return stamp;
        }
    }

    static void bindStatus(RemoteViews views, QuotaStore store, Dashboard data,
            List<Dashboard.Provider> providers, QuotaStyle.WidgetPalette pal) {
        bindHeaderDot(views, store, data, providers);
        views.setTextViewText(R.id.status, calmStatusText(store, data, providers));
        int health = store.health(data);
        boolean auto = pal.mode == QuotaStyle.THEME_AUTO;
        if (health == QuotaStore.FAIL) views.setTextColor(R.id.status, auto ? 0xffE11D48 : pal.critValue);
        else if (health == QuotaStore.WARN || data.freshness(providers, data.serverNow()) != Dashboard.FRESH) {
            views.setTextColor(R.id.status, auto ? 0xffD97706 : pal.warnValue);
        } else {
            themedColor(views, R.id.status, R.color.w_muted, pal.muted, pal);
        }
    }

    static void render(Context ctx) {
        AppWidgetManager manager = AppWidgetManager.getInstance(ctx);
        QuotaStore store = new QuotaStore(ctx);
        Dashboard data = store.dashboard();
        WidgetPolicy policy = new WidgetPolicy(ctx);
        policy.recordKnownWindows(data);

        int[] ids = collectIds(ctx, manager);
        if (ids.length == 0) return;

        long now = System.currentTimeMillis();
        long next = data.nextStaleAt(data.serverNow());
        PendingIntent open = PendingIntent.getActivity(ctx, 0, new Intent(ctx, DashboardActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent refreshIntent = store.endpoint().isEmpty() ? open : broadcast(ctx, REFRESH, 0, 1);
        Set<String> globalHidden = store.hidden();

        for (int id : ids) {
            Bundle options = manager.getAppWidgetOptions(id);
            boolean landscape = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            int width = options.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
                    : AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 280);
            int height = options.getInt(landscape ? AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
                    : AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180);
            int kind = detectKind(ctx, manager, id);
            if (kind == KIND_FULL && width < 205 && height < 175) kind = KIND_COMPACT;

            WidgetPolicy.ScopeConfig cfg = policy.effective(kind, id);
            List<Dashboard.Provider> providers = WidgetPolicy.orderedProviders(data, cfg, globalHidden, true);
            for (Dashboard.Provider p : providers) {
                for (Dashboard.Row r : p.rows) {
                    if (r.reset > now) {
                        next = Math.min(next, r.reset);
                        if (r.reset - DAY_MS > now) next = Math.min(next, r.reset - DAY_MS);
                    }
                }
            }
            QuotaStyle.WidgetPalette pal = QuotaStyle.widgetPalette(ctx, widgetTheme(ctx, id));

            if (kind == KIND_COMPACT) {
                manager.updateAppWidget(id, buildCompact(ctx, id, store, data, providers, cfg, pal, open, refreshIntent, now));
            } else if (kind == KIND_MEDIUM) {
                manager.updateAppWidget(id, buildMedium(ctx, id, width, store, data, providers, cfg, pal, open, refreshIntent, now));
            } else {
                updateFull(ctx, manager, id, width, height, store, data, providers, cfg, pal, open, refreshIntent);
            }
        }

        AlarmManager alarms = ctx.getSystemService(AlarmManager.class);
        PendingIntent alarm = broadcast(ctx, RESET, 0, 2);
        if (next == Long.MAX_VALUE) alarms.cancel(alarm);
        else alarms.set(AlarmManager.RTC, next + 1000, alarm);
    }

    private static final int[][] COMPACT_IDS = new int[][]{
        {R.id.slot0, R.id.s0_mark, R.id.s0_name, R.id.s0_val, R.id.s0_ok, R.id.s0_warn, R.id.s0_crit, R.id.s0_stale, R.id.s0_timer, R.id.s0_detail},
        {R.id.slot1, R.id.s1_mark, R.id.s1_name, R.id.s1_val, R.id.s1_ok, R.id.s1_warn, R.id.s1_crit, R.id.s1_stale, R.id.s1_timer, R.id.s1_detail},
        {R.id.slot2, R.id.s2_mark, R.id.s2_name, R.id.s2_val, R.id.s2_ok, R.id.s2_warn, R.id.s2_crit, R.id.s2_stale, R.id.s2_timer, R.id.s2_detail},
        {R.id.slot3, R.id.s3_mark, R.id.s3_name, R.id.s3_val, R.id.s3_ok, R.id.s3_warn, R.id.s3_crit, R.id.s3_stale, R.id.s3_timer, R.id.s3_detail}
    };

    private static RemoteViews buildCompact(Context ctx, int id, QuotaStore store, Dashboard data,
            List<Dashboard.Provider> providers, WidgetPolicy.ScopeConfig cfg, QuotaStyle.WidgetPalette pal,
            PendingIntent open, PendingIntent refreshIntent, long now) {
        long serverNow = data.serverNow();
        RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.widget_compact);
        boolean explicit = pal.mode != QuotaStyle.THEME_AUTO;
        views.setInt(android.R.id.background, "setBackgroundResource", pal.bgRes);
        views.setInt(R.id.refresh, "setBackgroundResource", pal.pillRes);
        views.setInt(R.id.pager_box, "setBackgroundResource", pal.pillRes);
        themedColor(views, R.id.header_title, R.color.w_ink, pal.ink, pal);
        themedColor(views, R.id.page_label, R.color.w_muted, pal.muted, pal);
        if (explicit) {
            views.setInt(R.id.refresh, "setColorFilter", pal.iconTint);
            views.setInt(R.id.prev_page, "setColorFilter", pal.iconTint);
            views.setInt(R.id.next_page, "setColorFilter", pal.iconTint);
        }
        bindHeaderDot(views, store, data, providers);
        views.setOnClickPendingIntent(R.id.open, open);
        views.setOnClickPendingIntent(R.id.empty, open);
        views.setOnClickPendingIntent(R.id.refresh, refreshIntent);

        if (providers.isEmpty()) {
            views.setTextViewText(R.id.header_title, "AI 配额");
            views.setViewVisibility(R.id.empty, View.VISIBLE);
            views.setViewVisibility(R.id.pager_box, View.GONE);
            for (int[] slot : COMPACT_IDS) views.setViewVisibility(slot[0], View.GONE);
            if (explicit) views.setTextColor(R.id.empty, pal.muted);
            views.setTextViewText(R.id.empty, store.endpoint().isEmpty() ? "轻点连接 Mac" : "暂无可显示的服务");
            return views;
        }
        views.setViewVisibility(R.id.empty, View.GONE);
        int perPage = cfg.maxRows >= 2 && cfg.maxRows <= 4 ? cfg.maxRows : 4;

        // Single-provider focus mode: expand up to perPage visible windows of that provider.
        if (providers.size() == 1) {
            Dashboard.Provider p = providers.get(0);
            WidgetPolicy.AgentRule rule = cfg.agent(p.id);
            List<Dashboard.Row> visibleRows = new ArrayList<>();
            for (Dashboard.Row r : p.rows) {
                if (!rule.hiddenWindows.contains(r.label)) visibleRows.add(r);
            }
            if (visibleRows.isEmpty()) visibleRows = p.rows;
            boolean stale = data.isStale(p, serverNow);
            views.setTextViewText(R.id.header_title, p.name);
            views.setViewVisibility(R.id.pager_box, View.GONE);
            int limit = Math.min(perPage, visibleRows.size());
            for (int i = 0; i < 4; i++) {
                if (i < limit) {
                    views.setViewVisibility(COMPACT_IDS[i][0], View.VISIBLE);
                    views.setOnClickPendingIntent(COMPACT_IDS[i][0], open);
                    Dashboard.Row r = visibleRows.get(i);
                    bindCompactSlot(views, i, p, r, QuotaStyle.label(r.label), pal, explicit, now, stale);
                } else {
                    views.setViewVisibility(COMPACT_IDS[i][0], View.GONE);
                }
            }
            return views;
        }

        // Multi-agent overview: show up to perPage Agents per page using each Agent's configured rule.
        views.setTextViewText(R.id.header_title, "AI 配额");
        int totalPages = cfg.paging ? (providers.size() + perPage - 1) / perPage : 1;
        int page = cfg.paging ? Math.max(0, Math.min(totalPages - 1, configPrefs(ctx).getInt("page_" + id, 0))) : 0;
        if (totalPages > 1) {
            views.setViewVisibility(R.id.pager_box, View.VISIBLE);
            views.setTextViewText(R.id.page_label, (page + 1) + "/" + totalPages);
            views.setOnClickPendingIntent(R.id.prev_page, broadcast(ctx, PREV_PAGE, id, 3));
            views.setOnClickPendingIntent(R.id.next_page, broadcast(ctx, NEXT_PAGE, id, 4));
        } else {
            views.setViewVisibility(R.id.pager_box, View.GONE);
        }

        int start = page * perPage;
        int slotsOnCard = Math.min(perPage, providers.size());
        for (int i = 0; i < 4; i++) {
            int slotId = COMPACT_IDS[i][0];
            if (i >= slotsOnCard) {
                views.setViewVisibility(slotId, View.GONE);
                continue;
            }
            int idx = start + i;
            if (idx >= providers.size()) {
                views.setViewVisibility(slotId, View.INVISIBLE);
                continue;
            }
            Dashboard.Provider p = providers.get(idx);
            Dashboard.Row r = WidgetPolicy.resolvePrimary(p, cfg, now);
            String title = compactSlotTitle(p, r);
            views.setViewVisibility(slotId, View.VISIBLE);
            views.setOnClickPendingIntent(slotId, open);
            bindCompactSlot(views, i, p, r, title, pal, explicit, now, data.isStale(p, serverNow));
        }
        return views;
    }

    static String compactSlotTitle(Dashboard.Provider p, Dashboard.Row row) {
        if (row == null || row.value.isEmpty()) return p.name;
        String raw = row.label == null ? "" : row.label.trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        if ("antigravity".equalsIgnoreCase(p.id)) {
            String bucket = raw.replace("Claude/GPT", "Claude")
                    .replace(" 5-hour", " · 5h")
                    .replace(" weekly", " · 周")
                    .replace(" only", "");
            return bucket.isEmpty() ? "Antigravity" : bucket;
        }
        String tag;
        if (lower.equals("5-hour")) tag = "5h";
        else if (lower.equals("session")) tag = "会话";
        else if (lower.equals("weekly")) tag = "周";
        else if (lower.equals("credits")) tag = "积分";
        else {
            tag = raw.replace("Claude/GPT", "Claude")
                    .replace(" 5-hour", " 5h")
                    .replace(" weekly", " 周")
                    .replace(" only", "");
        }
        return tag.isEmpty() ? p.name : p.name + " · " + tag;
    }

    private static void bindCompactSlot(RemoteViews views, int idx, Dashboard.Provider p, Dashboard.Row row,
            String title, QuotaStyle.WidgetPalette pal, boolean explicit, long now, boolean stale) {
        int[] ids = COMPACT_IDS[idx];
        views.setInt(ids[0], "setBackgroundResource", pal.cellRes);
        themedColor(views, ids[2], R.color.w_ink, pal.ink, pal);
        themedColor(views, ids[8], R.color.w_muted, pal.muted, pal);
        themedColor(views, ids[9], R.color.w_muted, pal.muted, pal);
        views.setImageViewResource(ids[1], QuotaStyle.mark(p.id));
        views.setTextViewText(ids[2], title);
        String val = row != null ? row.value : "";
        views.setViewVisibility(ids[3], val.isEmpty() ? View.GONE : View.VISIBLE);
        bindValue(views, ids[3], row, stale, pal, false);
        bindBars(views, ids[4], ids[5], ids[6], ids[7], row != null ? row.percent : Double.NaN, stale);

        long rem = row != null ? row.reset - now : 0;
        boolean liveTimer = row != null && rem > 0 && rem < DAY_MS;
        views.setViewVisibility(ids[8], liveTimer ? View.VISIBLE : View.GONE);
        String shortText = "";
        if (row != null && !liveTimer) {
            String compact = Dashboard.compactCountdown(row, now);
            if (!compact.isEmpty()) shortText = rem >= DAY_MS ? "↻" + compact : compact;
        }
        views.setViewVisibility(ids[9], !liveTimer && !shortText.isEmpty() ? View.VISIBLE : View.GONE);
        views.setTextViewText(ids[9], shortText);
        if (liveTimer) {
            views.setChronometerCountDown(ids[8], true);
            views.setChronometer(ids[8], SystemClock.elapsedRealtime() + rem, "↻%s", true);
            views.setContentDescription(ids[8], "重置时间 " + Dashboard.time(row.reset));
        }
    }

    private static final int[][] MED_IDS = new int[][]{
        {R.id.m0, R.id.m0_mark, R.id.m0_name, R.id.m0_w0_label, R.id.m0_w0_val, R.id.m0_ok, R.id.m0_warn, R.id.m0_crit, R.id.m0_stale,
            R.id.m0_w1_box, R.id.m0_w1_label, R.id.m0_w1_val, R.id.m0_timer, R.id.m0_detail},
        {R.id.m1, R.id.m1_mark, R.id.m1_name, R.id.m1_w0_label, R.id.m1_w0_val, R.id.m1_ok, R.id.m1_warn, R.id.m1_crit, R.id.m1_stale,
            R.id.m1_w1_box, R.id.m1_w1_label, R.id.m1_w1_val, R.id.m1_timer, R.id.m1_detail},
        {R.id.m2, R.id.m2_mark, R.id.m2_name, R.id.m2_w0_label, R.id.m2_w0_val, R.id.m2_ok, R.id.m2_warn, R.id.m2_crit, R.id.m2_stale,
            R.id.m2_w1_box, R.id.m2_w1_label, R.id.m2_w1_val, R.id.m2_timer, R.id.m2_detail}
    };

    private static RemoteViews buildMedium(Context ctx, int id, int width, QuotaStore store, Dashboard data,
            List<Dashboard.Provider> providers, WidgetPolicy.ScopeConfig cfg, QuotaStyle.WidgetPalette pal,
            PendingIntent open, PendingIntent refreshIntent, long now) {
        RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.widget_medium);
        boolean explicit = pal.mode != QuotaStyle.THEME_AUTO;
        views.setInt(android.R.id.background, "setBackgroundResource", pal.bgRes);
        views.setInt(R.id.refresh, "setBackgroundResource", pal.pillRes);
        views.setInt(R.id.pager_box, "setBackgroundResource", pal.pillRes);
        themedColor(views, R.id.header_title, R.color.w_ink, pal.ink, pal);
        themedColor(views, R.id.page_label, R.color.w_muted, pal.muted, pal);
        if (explicit) {
            views.setInt(R.id.refresh, "setColorFilter", pal.iconTint);
            views.setInt(R.id.prev_page, "setColorFilter", pal.iconTint);
            views.setInt(R.id.next_page, "setColorFilter", pal.iconTint);
        }
        bindStatus(views, store, data, providers, pal);
        long serverNow = data.serverNow();
        views.setOnClickPendingIntent(R.id.open, open);
        views.setOnClickPendingIntent(R.id.empty, open);
        views.setOnClickPendingIntent(R.id.refresh, refreshIntent);

        if (providers.isEmpty()) {
            views.setViewVisibility(R.id.empty, View.VISIBLE);
            views.setViewVisibility(R.id.cards_row, View.GONE);
            views.setViewVisibility(R.id.pager_box, View.GONE);
            if (explicit) views.setTextColor(R.id.empty, pal.muted);
            views.setTextViewText(R.id.empty, store.endpoint().isEmpty() ? "轻点连接 Mac" : "暂无可显示的服务");
            return views;
        }
        views.setViewVisibility(R.id.empty, View.GONE);
        views.setViewVisibility(R.id.cards_row, View.VISIBLE);

        float scale = Math.max(1f, ctx.getResources().getConfiguration().fontScale);
        int maxCols = cfg.columns >= 2 && cfg.columns <= 3 ? cfg.columns : (width >= 325 * scale ? 3 : 2);
        int cols = Math.min(maxCols, providers.size());
        int totalPages = cfg.paging ? (providers.size() + cols - 1) / cols : 1;
        int page = cfg.paging ? Math.max(0, Math.min(totalPages - 1, configPrefs(ctx).getInt("page_" + id, 0))) : 0;
        if (totalPages > 1) {
            views.setViewVisibility(R.id.pager_box, View.VISIBLE);
            views.setTextViewText(R.id.page_label, (page + 1) + "/" + totalPages);
            views.setOnClickPendingIntent(R.id.prev_page, broadcast(ctx, PREV_PAGE, id, 3));
            views.setOnClickPendingIntent(R.id.next_page, broadcast(ctx, NEXT_PAGE, id, 4));
        } else {
            views.setViewVisibility(R.id.pager_box, View.GONE);
        }

        int start = page * cols;
        for (int c = 0; c < 3; c++) {
            int[] slot = MED_IDS[c];
            if (c >= cols) {
                views.setViewVisibility(slot[0], View.GONE);
                continue;
            }
            int idx = start + c;
            if (idx >= providers.size()) {
                views.setViewVisibility(slot[0], View.INVISIBLE);
                continue;
            }
            Dashboard.Provider p = providers.get(idx);
            Dashboard.Row r0 = WidgetPolicy.resolvePrimary(p, cfg, now);
            Dashboard.Row r1 = WidgetPolicy.resolveSecondary(p, r0, cfg, now);
            views.setViewVisibility(slot[0], View.VISIBLE);
            views.setOnClickPendingIntent(slot[0], open);
            views.setInt(slot[0], "setBackgroundResource", pal.cellRes);
            themedColor(views, slot[2], R.color.w_ink, pal.ink, pal);
            themedColor(views, slot[3], R.color.w_muted, pal.muted, pal);
            themedColor(views, slot[10], R.color.w_muted, pal.muted, pal);
            views.setImageViewResource(slot[1], QuotaStyle.mark(p.id));
            views.setTextViewText(slot[2], p.name);
            views.setTextViewText(slot[3], r0 != null ? QuotaStyle.label(r0.label) : "");
            boolean stale = data.isStale(p, serverNow);
            String v0 = r0 != null ? r0.value : "";
            views.setViewVisibility(slot[4], v0.isEmpty() ? View.GONE : View.VISIBLE);
            bindValue(views, slot[4], r0, stale, pal, false);
            bindBars(views, slot[5], slot[6], slot[7], slot[8], r0 != null ? r0.percent : Double.NaN, stale);

            if (r1 != null) {
                views.setViewVisibility(slot[9], View.VISIBLE);
                views.setTextViewText(slot[10], QuotaStyle.label(r1.label));
                bindValue(views, slot[11], r1, stale, pal, false);
            } else {
                views.setViewVisibility(slot[9], View.GONE);
            }
            bindCountdown(views, slot[12], slot[13], r0, now, pal, explicit);
        }
        return views;
    }

    private static void updateFull(Context ctx, AppWidgetManager manager, int id, int width, int height,
            QuotaStore store, Dashboard data, List<Dashboard.Provider> providers, WidgetPolicy.ScopeConfig cfg,
            QuotaStyle.WidgetPalette pal, PendingIntent open, PendingIntent refreshIntent) {
        SharedPreferences prefs = configPrefs(ctx);
        boolean playing = prefs.contains(String.valueOf(id)) ? prefs.getBoolean(String.valueOf(id), false) : cfg.autoFlip;
        int collection = playing ? R.id.pages : R.id.windows;
        float scale = Math.max(1f, ctx.getResources().getConfiguration().fontScale);
        int columns = cfg.columns >= 2 && cfg.columns <= 4
                ? cfg.columns
                : (width >= 355 * scale ? 4 : (width >= 245 * scale ? 3 : 2));
        int pageSize = 0;
        if (playing) {
            pageSize = cfg.maxRows >= 1 && cfg.maxRows <= 4
                    ? cfg.maxRows
                    : Math.max(1, Math.min(6, (int) ((height - 46 - 28 * scale) / (58 * scale))));
        }

        RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        views.setInt(android.R.id.background, "setBackgroundResource", pal.bgRes);
        views.setInt(R.id.rotate, "setBackgroundResource", pal.pillRes);
        views.setInt(R.id.refresh, "setBackgroundResource", pal.pillRes);
        themedColor(views, R.id.header_title, R.color.w_ink, pal.ink, pal);
        themedColor(views, R.id.empty, R.color.w_muted, pal.muted, pal);
        if (pal.mode != QuotaStyle.THEME_AUTO) {
            views.setInt(R.id.rotate, "setColorFilter", pal.iconTint);
            views.setInt(R.id.refresh, "setColorFilter", pal.iconTint);
        }

        int themeMode = widgetTheme(ctx, id);
        Uri adapterKey = new Uri.Builder().scheme("codexbar").authority("grid")
                .appendPath(String.valueOf(id)).appendPath(String.valueOf(columns))
                .appendPath(String.valueOf(pageSize)).appendPath(String.valueOf(themeMode)).build();
        Intent adapter = new Intent(ctx, WidgetRows.class).setData(adapterKey)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra("columns", columns)
                .putExtra("pageSize", pageSize);
        views.setRemoteAdapter(collection, adapter);
        views.setPendingIntentTemplate(collection, open);

        int visible = providers.size();
        views.setViewVisibility(R.id.windows, visible > 0 && !playing ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.pages, visible > 0 && playing ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.empty, visible == 0 ? View.VISIBLE : View.GONE);
        views.setTextViewText(R.id.empty, store.endpoint().isEmpty() ? "轻点连接 Mac" : "暂无可显示的服务");
        bindStatus(views, store, data, providers, pal);
        views.setImageViewResource(R.id.rotate, playing ? R.drawable.ic_pause : R.drawable.ic_play);
        views.setContentDescription(R.id.rotate, playing ? "停止轮播" : "自动轮播");
        views.setOnClickPendingIntent(R.id.open, open);
        views.setOnClickPendingIntent(R.id.empty, open);
        views.setOnClickPendingIntent(R.id.rotate, broadcast(ctx, ROTATE, id, 5));
        views.setOnClickPendingIntent(R.id.refresh, refreshIntent);
        manager.updateAppWidget(id, views);
        manager.notifyAppWidgetViewDataChanged(id, collection);
    }

    @Override public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        String action = intent.getAction();
        int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (ROTATE.equals(action) && ownsWidget(ctx, id)) {
            String key = String.valueOf(id);
            SharedPreferences prefs = configPrefs(ctx);
            boolean defaultFlip = new WidgetPolicy(ctx).effective(KIND_FULL, id).autoFlip;
            boolean current = prefs.contains(key) ? prefs.getBoolean(key, false) : defaultFlip;
            prefs.edit().putBoolean(key, !current).apply();
            render(ctx);
        } else if ((PREV_PAGE.equals(action) || NEXT_PAGE.equals(action)) && ownsWidget(ctx, id)) {
            SharedPreferences prefs = configPrefs(ctx);
            int cur = prefs.getInt("page_" + id, 0);
            int delta = NEXT_PAGE.equals(action) ? 1 : -1;
            prefs.edit().putInt("page_" + id, Math.max(0, cur + delta)).apply();
            render(ctx);
        } else if (REFRESH.equals(action) || RESET.equals(action)) {
            render(ctx);
            QuotaJob.request(ctx);
        } else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
            render(ctx);
        }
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
        SharedPreferences.Editor edit = configPrefs(ctx).edit();
        WidgetPolicy policy = new WidgetPolicy(ctx);
        for (int id : ids) {
            edit.remove(String.valueOf(id))
                    .remove("page_" + id)
                    .remove("theme_" + id)
                    .remove("providers_" + id);
            policy.removeWidget(id);
        }
        edit.apply();
    }

    @Override public void onDisabled(Context ctx) {
        AppWidgetManager manager = AppWidgetManager.getInstance(ctx);
        if (collectIds(ctx, manager).length == 0) {
            ctx.getSystemService(AlarmManager.class).cancel(broadcast(ctx, RESET, 0, 2));
        }
    }
}
