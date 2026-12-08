package com.codexbar.android;

import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;
import java.util.ArrayList;
import java.util.List;

public final class WidgetRows extends RemoteViewsService {
    private static final int[][] HEAD_COLS = new int[][]{
        {R.id.c0_box, R.id.c0_mark, R.id.c0_name},
        {R.id.c1_box, R.id.c1_mark, R.id.c1_name},
        {R.id.c2_box, R.id.c2_mark, R.id.c2_name},
        {R.id.c3_box, R.id.c3_mark, R.id.c3_name}
    };

    private static final int[][] ROW_COLS = new int[][]{
        {R.id.c0_box, R.id.c0_title, R.id.c0_val, R.id.c0_ok, R.id.c0_warn, R.id.c0_crit, R.id.c0_stale, R.id.c0_timer, R.id.c0_detail},
        {R.id.c1_box, R.id.c1_title, R.id.c1_val, R.id.c1_ok, R.id.c1_warn, R.id.c1_crit, R.id.c1_stale, R.id.c1_timer, R.id.c1_detail},
        {R.id.c2_box, R.id.c2_title, R.id.c2_val, R.id.c2_ok, R.id.c2_warn, R.id.c2_crit, R.id.c2_stale, R.id.c2_timer, R.id.c2_detail},
        {R.id.c3_box, R.id.c3_title, R.id.c3_val, R.id.c3_ok, R.id.c3_warn, R.id.c3_crit, R.id.c3_stale, R.id.c3_timer, R.id.c3_detail}
    };

    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        final int widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        final int rawCols = intent.getIntExtra("columns", 3);
        final int columns = Math.max(2, Math.min(4, rawCols));
        final int pageSize = intent.getIntExtra("pageSize", 0);

        return new RemoteViewsFactory() {
            final List<RemoteViews> views = new ArrayList<>();
            Dashboard data = new Dashboard();

            public void onCreate() { onDataSetChanged(); }

            public void onDataSetChanged() {
                QuotaStore store = new QuotaStore(WidgetRows.this);
                WidgetPolicy policy = new WidgetPolicy(WidgetRows.this);
                WidgetPolicy.ScopeConfig cfg = policy.effective(QuotaWidget.KIND_FULL, widgetId);
                data = store.dashboard();
                List<Dashboard.Provider> ordered = WidgetPolicy.orderedProviders(data, cfg, store.hidden(), true);
                List<Dashboard.Provider> providers = WidgetPolicy.filterFullRows(ordered, cfg);
                QuotaStyle.WidgetPalette pal = QuotaStyle.widgetPalette(
                        getApplicationContext(), QuotaWidget.widgetTheme(WidgetRows.this, widgetId));
                long now = System.currentTimeMillis();
                views.clear();
                int actualCols = Math.max(1, Math.min(columns, providers.size()));
                for (int start = 0; start < providers.size(); start += columns) {
                    List<Dashboard.Provider> group = providers.subList(start, Math.min(start + columns, providers.size()));
                    addGroup(views, group, actualCols, pageSize, pal, now, data);
                }
            }

            public void onDestroy() { views.clear(); }
            public int getCount() { return views.size(); }
            public RemoteViews getViewAt(int pos) { return pos >= 0 && pos < views.size() ? views.get(pos) : null; }
            public RemoteViews getLoadingView() { return null; }
            public int getViewTypeCount() { return 3; }
            public long getItemId(int pos) { return pos; }
            public boolean hasStableIds() { return false; }
        };
    }

    private void addGroup(List<RemoteViews> views, List<Dashboard.Provider> providers, int columns, int pageSize,
            QuotaStyle.WidgetPalette pal, long now, Dashboard data) {
        int depth = 0;
        for (Dashboard.Provider p : providers) depth = Math.max(depth, p.rows.size());
        if (pageSize == 0) {
            views.add(buildSection(providers, columns, pal));
            for (int row = 0; row < depth; row++) views.add(buildRow(providers, columns, row, pal, now, data));
            return;
        }
        for (int start = 0; start < Math.max(1, depth); start += pageSize) {
            RemoteViews page = new RemoteViews(getPackageName(), R.layout.widget_page);
            page.removeAllViews(R.id.section_content);
            page.addView(R.id.section_content, buildSection(providers, columns, pal));
            for (int row = start; row < Math.min(start + pageSize, depth); row++) {
                page.addView(R.id.section_content, buildRow(providers, columns, row, pal, now, data));
            }
            page.setOnClickFillInIntent(R.id.section_content, new Intent());
            views.add(page);
        }
    }

    private RemoteViews buildSection(List<Dashboard.Provider> providers, int columns, QuotaStyle.WidgetPalette pal) {
        RemoteViews section = new RemoteViews(getPackageName(), R.layout.widget_grid_section);
        section.setOnClickFillInIntent(R.id.row_root, new Intent());
        boolean explicit = pal.mode != QuotaStyle.THEME_AUTO;
        for (int col = 0; col < 4; col++) {
            int[] ids = HEAD_COLS[col];
            if (col >= columns) {
                section.setViewVisibility(ids[0], View.GONE);
            } else if (col >= providers.size()) {
                section.setViewVisibility(ids[0], View.INVISIBLE);
            } else {
                Dashboard.Provider p = providers.get(col);
                section.setViewVisibility(ids[0], View.VISIBLE);
                section.setInt(ids[0], "setBackgroundResource", pal.pillRes);
                QuotaWidget.themedColor(section, ids[2], R.color.w_ink, pal.ink, pal);
                section.setImageViewResource(ids[1], QuotaStyle.mark(p.id));
                section.setTextViewText(ids[2], p.name);
            }
        }
        return section;
    }

    private RemoteViews buildRow(List<Dashboard.Provider> providers, int columns, int row,
            QuotaStyle.WidgetPalette pal, long now, Dashboard data) {
        long serverNow = data.serverNow();
        RemoteViews line = new RemoteViews(getPackageName(), R.layout.widget_grid_row);
        line.setOnClickFillInIntent(R.id.row_root, new Intent());
        boolean explicit = pal.mode != QuotaStyle.THEME_AUTO;
        for (int col = 0; col < 4; col++) {
            int[] ids = ROW_COLS[col];
            if (col >= columns) {
                line.setViewVisibility(ids[0], View.GONE);
                continue;
            }
            Dashboard.Provider provider = col < providers.size() ? providers.get(col) : null;
            if (provider == null || row >= provider.rows.size()) {
                line.setViewVisibility(ids[0], View.INVISIBLE);
                continue;
            }
            Dashboard.Row item = provider.rows.get(row);
            line.setViewVisibility(ids[0], View.VISIBLE);
            line.setInt(ids[0], "setBackgroundResource", pal.cellRes);
            QuotaWidget.themedColor(line, ids[1], R.color.w_muted, pal.muted, pal);
            line.setTextViewText(ids[1], QuotaStyle.shortLabel(item.label));
            boolean stale = data.isStale(provider, serverNow);
            line.setTextViewText(ids[2], QuotaWidget.valueText(item.value, stale));
            line.setViewVisibility(ids[2], item.value.isEmpty() ? View.GONE : View.VISIBLE);
            if (stale) {
                QuotaWidget.applyStaleColor(line, ids[2], pal);
            } else if (Double.isFinite(item.percent) && item.percent < 10) {
                line.setTextColor(ids[2], explicit ? pal.critValue : 0xffE11D48);
            } else if (Double.isFinite(item.percent) && item.percent < 25) {
                line.setTextColor(ids[2], explicit ? pal.warnValue : 0xffD97706);
            } else if (!explicit && Build.VERSION.SDK_INT >= 31) {
                line.setColorStateList(ids[2], "setTextColor", R.color.w_value);
            } else {
                line.setTextColor(ids[2], pal.value);
            }
            QuotaWidget.bindBars(line, ids[3], ids[4], ids[5], ids[6], item.percent, stale);
            QuotaWidget.bindCountdown(line, ids[7], ids[8], item, now, pal, explicit);
        }
        return line;
    }
}
