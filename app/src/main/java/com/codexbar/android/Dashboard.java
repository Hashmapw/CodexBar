package com.codexbar.android;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class Dashboard {
    /** Extra age tolerated beyond the Mac's own threshold before cached data counts as old: one missed phone sync. */
    static final long SYNC_GRACE_MS = 30 * 60_000L;
    static final int FRESH = 0, PARTIAL = 1, MAC_OFFLINE = 2, NOT_SYNCED = 3;
    static final String NO_QUOTA = "尚无可用配额", READ_FAILED = "主机读取失败";

    final List<Provider> providers = new ArrayList<>();
    long generatedAt;
    long staleSeconds = 900;
    long fetchedAt;
    /** Server clock minus phone clock at the last sync, so freshness does not depend on the phone's time setting. */
    long skew;
    /** The Mac had stopped publishing when the phone last synced. */
    boolean offlineAtFetch;

    static final class Provider {
        final String id, name;
        final List<Row> rows = new ArrayList<>();
        /** When the Mac measured these rows (0 = unknown, use the snapshot time). */
        long measuredAt;
        /** The Mac could not refresh this provider at the last sync; rows are the last good values. */
        boolean staleAtFetch;
        String note = "";
        Provider(String id, String name) { this.id = id; this.name = name; }

        Provider copyMeta() {
            Provider copy = new Provider(id, name);
            copy.measuredAt = measuredAt;
            copy.staleAtFetch = staleAtFetch;
            copy.note = note;
            return copy;
        }

        boolean hasQuota() {
            for (Row r : rows) if (Double.isFinite(r.percent) || !r.value.isEmpty()) return true;
            return false;
        }

        double lowestPercent() {
            double min = Double.NaN;
            for (Row r : rows) {
                if (Double.isFinite(r.percent)) min = Double.isNaN(min) ? r.percent : Math.min(min, r.percent);
            }
            return min;
        }
    }

    static final class Row {
        final String label, value;
        final double percent, amount;
        final long reset;
        Row(String label, String value, double percent, long reset, double amount) {
            this.label = label;
            this.value = value;
            this.percent = percent;
            this.reset = reset;
            this.amount = amount;
        }
    }

    // MARK: - Freshness

    long serverNow() { return System.currentTimeMillis() + skew; }

    long staleMs() { return staleSeconds * 1000L; }

    long dataTime(Provider p) { return p.measuredAt > 0 ? p.measuredAt : generatedAt; }

    boolean aged(long serverNow) { return generatedAt > 0 && serverNow - generatedAt > staleMs() + SYNC_GRACE_MS; }

    /** Last known values that may no longer be accurate: shown, but struck through and labelled. */
    boolean isStale(Provider p, long serverNow) {
        if (generatedAt <= 0 || !p.hasQuota()) return false;
        return offlineAtFetch || p.staleAtFetch || serverNow - dataTime(p) > staleMs() + SYNC_GRACE_MS;
    }

    int freshness(List<Provider> visible, long serverNow) {
        if (generatedAt <= 0) return FRESH;
        if (offlineAtFetch) return MAC_OFFLINE;
        if (aged(serverNow)) return NOT_SYNCED;
        for (Provider p : visible) if (isStale(p, serverNow)) return PARTIAL;
        return FRESH;
    }

    /** Phone wall-clock time at which the first provider that is fresh now turns stale, or Long.MAX_VALUE. */
    long nextStaleAt(long serverNow) {
        long next = Long.MAX_VALUE;
        for (Provider p : providers) {
            if (!p.hasQuota() || isStale(p, serverNow)) continue;
            next = Math.min(next, dataTime(p) + staleMs() + SYNC_GRACE_MS + 1000 - skew);
        }
        return next;
    }

    /** Short reason for a stale provider, e.g. "Mac 离线 · 截至 22:10". */
    String staleNote(Provider p, long serverNow) {
        String reason = offlineAtFetch ? "Mac 离线" : (!p.note.isEmpty() ? p.note : (aged(serverNow) ? "未同步" : "数据过时"));
        return reason + " · 截至 " + when(dataTime(p));
    }

    static final class FeaturedReset {
        final Provider provider;
        final Row row;
        final String customTitle;
        FeaturedReset(Provider provider, Row row, String customTitle) {
            this.provider = provider;
            this.row = row;
            this.customTitle = customTitle;
        }
        String title() { return customTitle; }
    }

    static boolean isWeekly(String raw) {
        if (raw == null) return false;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return lower.equals("weekly") || lower.endsWith(" weekly")
                || lower.equals("每周") || lower.endsWith("· 每周") || lower.endsWith(" 每周");
    }

    static FeaturedReset pickFeaturedReset(List<Provider> visibleProviders, long now) {
        return pickFeaturedReset(visibleProviders, now, WidgetPolicy.HERO_WEEKLY);
    }

    static FeaturedReset pickFeaturedReset(List<Provider> visibleProviders, long now, int heroMode) {
        if (heroMode == WidgetPolicy.HERO_HIDDEN) return null;
        if (heroMode == WidgetPolicy.HERO_BINDING) {
            Provider minP = null;
            Row minR = null;
            for (Provider p : visibleProviders) {
                for (Row r : p.rows) {
                    if (!Double.isFinite(r.percent)) continue;
                    if (minR == null || r.percent < minR.percent) {
                        minR = r;
                        minP = p;
                    }
                }
            }
            if (minR != null && minR.reset > now) return new FeaturedReset(minP, minR, "最紧缺配额");
        }
        Provider weeklyProvider = null, anyProvider = null;
        Row weeklyRow = null, anyRow = null;
        for (Provider provider : visibleProviders) {
            for (Row row : provider.rows) {
                if (!Double.isFinite(row.percent) || row.reset <= now) continue;
                if (isWeekly(row.label) && (weeklyRow == null || row.reset < weeklyRow.reset)) {
                    weeklyRow = row;
                    weeklyProvider = provider;
                }
                if (anyRow == null || row.reset < anyRow.reset) {
                    anyRow = row;
                    anyProvider = provider;
                }
            }
        }
        if (heroMode == WidgetPolicy.HERO_SOONEST && anyRow != null) {
            return new FeaturedReset(anyProvider, anyRow, isWeekly(anyRow.label) ? "周限重置" : "下次重置");
        }
        if (weeklyRow != null) return new FeaturedReset(weeklyProvider, weeklyRow, "周限重置");
        if (anyRow != null) return new FeaturedReset(anyProvider, anyRow, "下次重置");
        return null;
    }

    static boolean isGemini5Hour(String raw) {
        if (raw == null) return false;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return lower.contains("gemini") && (lower.contains("5-hour") || lower.contains("5h") || !isWeekly(lower));
    }

    // Widget headline selection:
    // - Antigravity defaults to Gemini 5-hour when present;
    // - Other providers select the binding lane (lowest remaining percent; ties keep natural order where 5h/session is first).
    static Row primaryRow(Provider provider, long now) {
        if (provider == null || provider.rows.isEmpty()) return null;
        if ("antigravity".equalsIgnoreCase(provider.id)) {
            for (Row row : provider.rows) {
                if (Double.isFinite(row.percent) && isGemini5Hour(row.label)) return row;
            }
        }
        Row binding = null;
        for (Row row : provider.rows) {
            if (!Double.isFinite(row.percent)) continue;
            if (binding == null || row.percent < binding.percent) {
                binding = row;
            }
        }
        return binding != null ? binding : provider.rows.get(0);
    }

    static Row secondaryRow(Provider provider, Row primary) {
        if (provider == null) return null;
        Row tightestPercent = null;
        for (Row row : provider.rows) {
            if (row != primary && Double.isFinite(row.percent)) {
                if (tightestPercent == null || row.percent < tightestPercent.percent) tightestPercent = row;
            }
        }
        if (tightestPercent != null) return tightestPercent;
        for (Row row : provider.rows) {
            if (row != primary && !row.value.isEmpty()) return row;
        }
        for (Row row : provider.rows) {
            if (row != primary) return row;
        }
        return null;
    }

    static long instant(String input) {
        try { return Instant.parse(input).toEpochMilli(); }
        catch (RuntimeException invalid) { return 0; }
    }

    static String time(long millis) {
        return DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT)
                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(millis));
    }

    /** "22:10" today, "昨天 22:10" / "明天 08:00" one day away, otherwise "12-03 22:10". */
    static String when(long millis) {
        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime at = Instant.ofEpochMilli(millis).atZone(zone);
        long days = at.toLocalDate().toEpochDay() - LocalDate.now(zone).toEpochDay();
        String clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).format(at);
        if (days == 0) return clock;
        if (days == -1) return "昨天 " + clock;
        if (days == 1) return "明天 " + clock;
        return time(millis);
    }

    static String number(double value) {
        NumberFormat fmt = NumberFormat.getNumberInstance(Locale.getDefault());
        fmt.setMaximumFractionDigits(2);
        return fmt.format(value);
    }

    /** Remaining share rounded down, so the display never promises more than is left. */
    static String percent(double value) {
        if (value > 0 && value < 1) return "<1%";
        return (int) Math.floor(value + 1e-9) + "%";
    }

    private static JSONArray rowsJson(Provider provider) throws JSONException {
        JSONArray rows = new JSONArray();
        for (Row r : provider.rows) {
            JSONObject o = new JSONObject().put("label", r.label);
            if (Double.isFinite(r.percent)) o.put("percent", r.percent).put("reset", r.reset);
            if (Double.isFinite(r.amount)) o.put("amount", r.amount);
            rows.put(o);
        }
        return rows;
    }

    /**
     * Keeps only display fields of a fresh snapshot (account identity and raw diagnostics never enter the cache) and
     * merges it with the previous cache: a provider the Mac could not read keeps its last good rows, marked stale with
     * their original measurement time, instead of turning into an error line.
     */
    static JSONObject merge(JSONObject source, String previousCache, long serverNow, long localNow) throws JSONException {
        if (source.getInt("schemaVersion") != 1) throw new JSONException("Unsupported snapshot version");
        long generatedAt = instant(source.getString("generatedAt"));
        long staleSeconds = Math.max(60, source.optLong("staleAfterSeconds", 900));
        long staleMs = staleSeconds * 1000L;
        Dashboard previous = read(previousCache);
        Map<String, Provider> lastGood = new HashMap<>();
        for (Provider p : previous.providers) {
            if (p.hasQuota()) {
                if (p.measuredAt <= 0) p.measuredAt = previous.generatedAt;
                lastGood.put(p.id, p);
            }
        }
        JSONArray list = source.getJSONArray("providers");
        JSONArray saved = new JSONArray();
        for (int i = 0; i < list.length(); i++) {
            JSONObject p = list.getJSONObject(i);
            if (!p.optBoolean("enabled", true)) continue;
            String id = p.getString("id");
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
            boolean failed = !p.isNull("error");
            long measured = instant(p.optString("updatedAt", ""));
            if (measured <= 0) measured = generatedAt;
            boolean stale = failed || serverNow - measured > staleMs;
            String note = failed ? "Mac 读取失败" : "";
            Provider old = lastGood.get(id);
            if (rows.length() == 0 && old != null) {
                rows = rowsJson(old);
                measured = old.measuredAt;
                stale = true;
                if (note.isEmpty()) note = "暂无新数据";
            } else if (rows.length() == 0) {
                rows.put(new JSONObject().put("label", failed ? READ_FAILED : NO_QUOTA));
                stale = false;
            }
            saved.put(new JSONObject().put("id", id).put("name", p.optString("name", id)).put("measuredAt", measured)
                    .put("stale", stale).put("note", note).put("rows", rows));
        }
        return new JSONObject().put("version", 2).put("generatedAt", generatedAt).put("staleSeconds", staleSeconds)
                .put("fetchedAt", localNow).put("skew", serverNow - localNow)
                .put("offline", generatedAt > 0 && serverNow - generatedAt > staleMs).put("providers", saved);
    }

    static Dashboard read(String cache) {
        Dashboard result = new Dashboard();
        if (cache == null || cache.isEmpty()) return result;
        try {
            JSONObject saved = new JSONObject(cache);
            result.generatedAt = saved.getLong("generatedAt");
            result.staleSeconds = Math.max(60, saved.optLong("staleSeconds", 900));
            result.fetchedAt = saved.optLong("fetchedAt", 0);
            result.skew = saved.optLong("skew", 0);
            result.offlineAtFetch = saved.optBoolean("offline", false);
            JSONArray list = saved.getJSONArray("providers");
            for (int i = 0; i < list.length(); i++) {
                JSONObject p = list.getJSONObject(i);
                Provider provider = new Provider(p.getString("id"), p.getString("name"));
                provider.measuredAt = p.optLong("measuredAt", 0);
                provider.staleAtFetch = p.optBoolean("stale", false);
                provider.note = p.optString("note", "");
                JSONArray rows = p.getJSONArray("rows");
                for (int j = 0; j < rows.length(); j++) {
                    JSONObject row = rows.getJSONObject(j);
                    double percent = row.optDouble("percent");
                    double amount = row.has("amount") ? row.optDouble("amount") : Double.NaN;
                    String value = Double.isFinite(percent) ? percent(percent) : "";
                    if (Double.isFinite(amount)) value = number(amount);
                    provider.rows.add(new Row(row.getString("label"), value, percent, row.optLong("reset"), amount));
                }
                result.providers.add(provider);
            }
        } catch (JSONException invalid) { return new Dashboard(); }
        return result;
    }

    static String resetLabel(Row row, long now) {
        if (row.reset <= 0) return Double.isFinite(row.percent) ? "未提供重置时间" : "";
        if (row.reset <= now) return "已过重置时间 · 等待新数据";
        long minutes = (row.reset - now + 59999) / 60000;
        if (minutes >= 1440) return "距重置 " + minutes / 1440 + " 天 " + (minutes % 1440) / 60 + " 小时";
        if (minutes >= 60) return "距重置 " + minutes / 60 + " 小时 " + minutes % 60 + " 分";
        return "距重置 " + minutes + " 分";
    }

    static String resetCountdown(Row row, long now) {
        if (row == null || row.reset <= 0) return "";
        if (row.reset <= now) return "等待刷新";
        long minutes = (row.reset - now + 59999) / 60000;
        if (minutes >= 1440) return (minutes / 1440) + " 天 " + ((minutes % 1440) / 60) + " 小时";
        if (minutes >= 60) return (minutes / 60) + " 小时 " + (minutes % 60) + " 分";
        return minutes + " 分";
    }

    static String compactCountdown(Row row, long now) {
        if (row == null || row.reset <= 0) return "";
        if (row.reset <= now) return "待刷新";
        long minutes = (row.reset - now + 59999) / 60000;
        if (minutes >= 1440) {
            long days = minutes / 1440, hours = (minutes % 1440) / 60;
            return hours > 0 ? days + "天" + hours + "h" : days + "天";
        }
        if (minutes >= 60) return (minutes / 60) + "h" + (minutes % 60) + "m";
        return minutes + "m";
    }
}
