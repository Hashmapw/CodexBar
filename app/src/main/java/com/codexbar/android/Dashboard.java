package com.codexbar.android;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Dashboard {
    final List<Provider> providers = new ArrayList<>();
    long generatedAt;
    long staleSeconds = 180;

    static final class Provider {
        final String id, name;
        final List<Row> rows = new ArrayList<>();
        Provider(String id, String name) { this.id = id; this.name = name; }
    }

    static final class Row {
        final String label, value;
        final double percent;
        final long reset;
        Row(String label, String value, double percent, long reset) {
            this.label = label;
            this.value = value;
            this.percent = percent;
            this.reset = reset;
        }
    }

    static long instant(String input) {
        try { return Instant.parse(input).toEpochMilli(); }
        catch (RuntimeException invalid) { return 0; }
    }

    static String time(long millis) {
        return DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT)
                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis));
    }

    static String number(double value) {
        NumberFormat fmt = NumberFormat.getNumberInstance(Locale.getDefault());
        fmt.setMaximumFractionDigits(2);
        return fmt.format(value);
    }

    // Keep only display fields in the offline snapshot. Account identity and raw diagnostics never enter it.
    static JSONObject compact(JSONObject source) throws JSONException {
        if (source.getInt("schemaVersion") != 1) throw new JSONException("Unsupported snapshot version");
        JSONArray list = source.getJSONArray("providers");
        JSONArray saved = new JSONArray();
        for (int i = 0; i < list.length(); i++) {
            JSONObject p = list.getJSONObject(i);
            if (!p.optBoolean("enabled", true)) continue;
            JSONArray rows = new JSONArray();
            JSONArray windows = p.optJSONArray("windows");
            for (int j = 0; windows != null && j < windows.length(); j++) {
                JSONObject w = windows.getJSONObject(j);
                if (w.optBoolean("idle")) continue;
                double pct = w.optDouble("remainingPercent");
                if (!Double.isFinite(pct)) pct = 100 - w.optDouble("usedPercent");
                if (!Double.isFinite(pct)) continue;
                rows.put(new JSONObject().put("label", w.optString("label", w.optString("kind")))
                        .put("percent", Math.max(0, Math.min(100, pct))).put("reset", instant(w.optString("resetAt"))));
            }
            JSONObject credits = p.optJSONObject("credits");
            if (credits != null && Double.isFinite(credits.optDouble("remaining"))) {
                rows.put(new JSONObject().put("label", credits.optString("unit", "Credits"))
                        .put("amount", credits.getDouble("remaining")));
            }
            if (rows.length() == 0 || !p.isNull("error")) {
                rows.put(new JSONObject().put("label", p.isNull("error") ? "尚无可用配额" : "主机读取失败"));
            }
            saved.put(new JSONObject().put("id", p.getString("id")).put("name", p.optString("name", p.getString("id")))
                    .put("rows", rows));
        }
        return new JSONObject().put("generatedAt", instant(source.getString("generatedAt")))
                .put("staleSeconds", source.optLong("staleAfterSeconds", 180)).put("providers", saved);
    }

    static Dashboard read(String cache) {
        Dashboard result = new Dashboard();
        if (cache.isEmpty()) return result;
        try {
            JSONObject saved = new JSONObject(cache);
            result.generatedAt = saved.getLong("generatedAt");
            result.staleSeconds = saved.getLong("staleSeconds");
            JSONArray list = saved.getJSONArray("providers");
            for (int i = 0; i < list.length(); i++) {
                JSONObject p = list.getJSONObject(i);
                Provider provider = new Provider(p.getString("id"), p.getString("name"));
                JSONArray rows = p.getJSONArray("rows");
                for (int j = 0; j < rows.length(); j++) {
                    JSONObject row = rows.getJSONObject(j);
                    double percent = row.optDouble("percent");
                    String value = Double.isFinite(percent) ? number(percent) + "%" : "";
                    if (row.has("amount")) value = number(row.getDouble("amount"));
                    provider.rows.add(new Row(row.getString("label"), value, percent, row.optLong("reset")));
                }
                result.providers.add(provider);
            }
        } catch (JSONException invalid) { return new Dashboard(); }
        return result;
    }

    static String resetLabel(Row row, long now) {
        if (row.reset <= 0) return Double.isFinite(row.percent) ? "未提供重置时间" : "";
        if (row.reset <= now) return "重置时间已到 · 等待新数据";
        long minutes = (row.reset - now + 59999) / 60000;
        if (minutes >= 1440) return "距重置 " + minutes / 1440 + " 天 " + (minutes % 1440) / 60 + " 小时";
        if (minutes >= 60) return "距重置 " + minutes / 60 + " 小时 " + minutes % 60 + " 分";
        return "距重置 " + minutes + " 分";
    }
}
