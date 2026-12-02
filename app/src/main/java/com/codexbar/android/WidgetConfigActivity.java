package com.codexbar.android;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;

/**
 * Entry point for OPPO ColorOS long-press "Edit Card" (APPWIDGET_CONFIGURE).
 * Forwards directly to WidgetSettingsActivity scoped to the tapped widget instance.
 */
public final class WidgetConfigActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
        Intent intent = getIntent();
        if (intent != null && intent.getExtras() != null) {
            widgetId = intent.getExtras().getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        }
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_CANCELED);
            finish();
            return;
        }
        AppWidgetManager mgr = AppWidgetManager.getInstance(this);
        int kind = QuotaWidget.detectKind(this, mgr, widgetId);
        QuotaWidget.render(this);
        setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
        startActivity(new Intent(this, WidgetSettingsActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                .putExtra(WidgetSettingsActivity.EXTRA_KIND, kind));
        finish();
    }
}
