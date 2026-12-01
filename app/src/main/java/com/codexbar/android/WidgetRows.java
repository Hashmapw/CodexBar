package com.codexbar.android;

import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class WidgetRows extends RemoteViewsService {
    private static final int HEADER = -1;

    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        final int columns = intent.getIntExtra("columns", 3) == 4 ? 4 : 3;
        final int pageSize = intent.getIntExtra("pageSize", 0);
        return new RemoteViewsFactory() {
            final List<RemoteViews> views = new ArrayList<>();

            public void onCreate() { onDataSetChanged(); }
            public void onDataSetChanged() {
                QuotaStore store = new QuotaStore(WidgetRows.this);
                Set<String> hidden = store.hidden();
                List<Dashboard.Provider> providers = new ArrayList<>();
                for (Dashboard.Provider provider : store.dashboard().providers) {
                    if (!hidden.contains(provider.id)) providers.add(provider);
                }
                views.clear();
                for (int start = 0; start < providers.size(); start += columns) {
                    List<Dashboard.Provider> group = providers.subList(start, Math.min(start + columns, providers.size()));
                    addGroup(views, group, Math.min(columns, providers.size()), pageSize);
                }
            }
            public void onDestroy() { views.clear(); }
            public int getCount() { return views.size(); }
            public RemoteViews getViewAt(int pos) { return pos >= 0 && pos < views.size() ? views.get(pos) : null; }
            public RemoteViews getLoadingView() { return null; }
            public int getViewTypeCount() { return 1; }
            public long getItemId(int pos) { return pos; }
            public boolean hasStableIds() { return false; }
        };
    }

    private void addGroup(List<RemoteViews> views, List<Dashboard.Provider> providers, int columns, int pageSize) {
        int depth = 0;
        for (Dashboard.Provider p : providers) depth = Math.max(depth, p.rows.size());
        if (pageSize == 0) {
            views.add(line(providers, columns, HEADER));
            for (int row = 0; row < depth; row++) views.add(line(providers, columns, row));
            return;
        }
        // A rotating page uses the same columns as the scrollable list; repeat their names on continuation pages.
        for (int start = 0; start < Math.max(1, depth); start += pageSize) {
            RemoteViews page = new RemoteViews(getPackageName(), R.layout.widget_page);
            page.removeAllViews(R.id.section_content);
            page.addView(R.id.section_content, line(providers, columns, HEADER));
            for (int row = start; row < Math.min(start + pageSize, depth); row++) {
                page.addView(R.id.section_content, line(providers, columns, row));
            }
            views.add(page);
        }
    }

    private RemoteViews line(List<Dashboard.Provider> providers, int columns, int row) {
        RemoteViews line = new RemoteViews(getPackageName(), R.layout.widget_grid_line);
        line.removeAllViews(R.id.columns);
        for (int col = 0; col < columns; col++) {
            Dashboard.Provider provider = col < providers.size() ? providers.get(col) : null;
            RemoteViews cell = new RemoteViews(getPackageName(), row == HEADER ? R.layout.widget_section : R.layout.widget_row);
            // Invisible cells keep both a ragged group and its last quota line aligned with the provider headers.
            if (provider == null || row >= provider.rows.size()) {
                cell.setViewVisibility(R.id.cell, View.INVISIBLE);
            } else if (row == HEADER) {
                cell.setImageViewResource(R.id.mark, QuotaStyle.mark(provider.id));
                cell.setTextViewText(R.id.section_name, provider.name);
            } else {
                bind(cell, provider.rows.get(row));
            }
            line.addView(R.id.columns, cell);
        }
        return line;
    }

    private void bind(RemoteViews view, Dashboard.Row row) {
        view.setTextViewText(R.id.title, QuotaStyle.label(row.label));
        view.setTextViewText(R.id.value, row.value);
        view.setViewVisibility(R.id.value, row.value.isEmpty() ? View.GONE : View.VISIBLE);
        long now = System.currentTimeMillis();
        boolean countdown = row.reset > now;
        view.setViewVisibility(R.id.timer, countdown ? View.VISIBLE : View.GONE);
        String detail = Dashboard.resetLabel(row, now);
        view.setViewVisibility(R.id.detail, countdown || detail.isEmpty() ? View.GONE : View.VISIBLE);
        view.setTextViewText(R.id.detail, detail);
        if (countdown) {
            view.setChronometerCountDown(R.id.timer, true);
            view.setChronometer(R.id.timer, SystemClock.elapsedRealtime() + (row.reset - now), "↻ %s", true);
            view.setContentDescription(R.id.timer, "重置时间 " + Dashboard.time(row.reset));
        }
    }
}
