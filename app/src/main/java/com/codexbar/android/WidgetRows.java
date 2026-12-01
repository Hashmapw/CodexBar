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
    @Override public RemoteViewsFactory onGetViewFactory(Intent intent) {
        final int pageSize = intent.getIntExtra("pageSize", 0);
        return new RemoteViewsFactory() {
            final List<RemoteViews> views = new ArrayList<>();

            public void onCreate() { onDataSetChanged(); }
            public void onDataSetChanged() {
                QuotaStore store = new QuotaStore(WidgetRows.this);
                views.clear();
                Set<String> hidden = store.hidden();
                for (Dashboard.Provider provider : store.dashboard().providers) {
                    if (hidden.contains(provider.id)) continue;
                    if (pageSize == 0) {
                        views.add(header(provider, ""));
                        for (Dashboard.Row row : provider.rows) views.add(bind(row));
                    } else {
                        addPages(views, provider, pageSize);
                    }
                }
            }
            public void onDestroy() { views.clear(); }
            public int getCount() { return views.size(); }
            public RemoteViews getViewAt(int pos) { return pos >= 0 && pos < views.size() ? views.get(pos) : null; }
            public RemoteViews getLoadingView() { return null; }
            public int getViewTypeCount() { return pageSize == 0 ? 2 : 1; }
            public long getItemId(int pos) { return pos; }
            public boolean hasStableIds() { return false; }
        };
    }

    private RemoteViews header(Dashboard.Provider provider, String page) {
        RemoteViews header = new RemoteViews(getPackageName(), R.layout.widget_section);
        header.setImageViewResource(R.id.mark, QuotaStyle.mark(provider.id));
        header.setTextViewText(R.id.section_name, provider.name);
        header.setTextViewText(R.id.page_number, page);
        return header;
    }

    private void addPages(List<RemoteViews> views, Dashboard.Provider provider, int size) {
        int count = Math.max(1, (provider.rows.size() + size - 1) / size);
        for (int i = 0; i < count; i++) {
            RemoteViews page = new RemoteViews(getPackageName(), R.layout.widget_page);
            page.removeAllViews(R.id.section_content);
            page.addView(R.id.section_content, header(provider, count > 1 ? (i + 1) + " / " + count : ""));
            int end = Math.min((i + 1) * size, provider.rows.size());
            for (int j = i * size; j < end; j++) page.addView(R.id.section_content, bind(provider.rows.get(j)));
            views.add(page);
        }
    }

    private RemoteViews bind(Dashboard.Row row) {
        RemoteViews view = new RemoteViews(getPackageName(), R.layout.widget_row);
        view.setTextViewText(R.id.title, QuotaStyle.label(row.label));
        view.setTextViewText(R.id.value, row.value);
        long now = System.currentTimeMillis();
        boolean countdown = row.reset > now;
        view.setViewVisibility(R.id.timer, countdown ? View.VISIBLE : View.GONE);
        String detail = Dashboard.resetLabel(row, now);
        view.setViewVisibility(R.id.detail, countdown || detail.isEmpty() ? View.GONE : View.VISIBLE);
        view.setTextViewText(R.id.detail, detail);
        if (countdown) {
            view.setChronometerCountDown(R.id.timer, true);
            view.setChronometer(R.id.timer, SystemClock.elapsedRealtime() + (row.reset - now), "距重置 %s", true);
        }
        return view;
    }
}
