package com.codexbar.android;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Stores and resolves user-configurable display rules for each OPPO/Android widget size
 * (2x2 compact, 4x2 medium, 4x3 full) and per-widget instance overrides.
 */
final class WidgetPolicy {
    private static final String PREFS = "widget-policy-v1";

    static final String RULE_DEFAULT = "default";
    static final String RULE_BINDING = "rule:binding";
    static final String RULE_SESSION = "rule:session";
    static final String RULE_WEEKLY = "rule:weekly";
    static final String RULE_FIRST = "rule:first";

    static final String SEC_AUTO = "auto";
    static final String SEC_NONE = "none";

    static final int HERO_WEEKLY = 0;
    static final int HERO_SOONEST = 1;
    static final int HERO_BINDING = 2;
    static final int HERO_HIDDEN = 3;

    static final class AgentRule {
        String primarySpec = RULE_DEFAULT;
        String secondarySpec = SEC_AUTO;
        final Set<String> hiddenWindows = new HashSet<>();

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("primary", primarySpec);
            o.put("secondary", secondarySpec);
            if (!hiddenWindows.isEmpty()) o.put("hiddenWindows", new JSONArray(hiddenWindows));
            return o;
        }

        static AgentRule fromJson(JSONObject o) {
            AgentRule r = new AgentRule();
            if (o == null) return r;
            r.primarySpec = o.optString("primary", RULE_DEFAULT);
            r.secondarySpec = o.optString("secondary", SEC_AUTO);
            JSONArray hw = o.optJSONArray("hiddenWindows");
            if (hw != null) {
                for (int i = 0; i < hw.length(); i++) {
                    String w = hw.optString(i, "");
                    if (!w.isEmpty()) r.hiddenWindows.add(w);
                }
            }
            return r;
        }
    }

    static final class ScopeConfig {
        boolean enabledOverride; // Used only for widget_<id> scopes
        int columns = 0;         // 0 = auto, or 2 / 3 / 4
        int maxRows = 0;         // 2x2: 0(auto=4) or 2/3/4; 4x3 flip: 0(auto) or 1/2/3/4
        boolean paging = true;   // Show < 1/2 > on 2x2 & 4x2 when overflowing
        boolean autoFlip = false;// Default carousel mode for 4x3
        String defaultRule = RULE_BINDING;
        final List<String> providerOrder = new ArrayList<>();
        final Set<String> disabledProviders = new HashSet<>();
        final Map<String, AgentRule> agents = new HashMap<>();

        AgentRule agent(String id) {
            AgentRule r = agents.get(id);
            if (r == null) {
                r = defaultAgentRule(id);
                agents.put(id, r);
            }
            return r;
        }

        static AgentRule defaultAgentRule(String id) {
            AgentRule r = new AgentRule();
            if ("antigravity".equalsIgnoreCase(id)) {
                r.primarySpec = "label:Gemini 5-hour";
            }
            return r;
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("override", enabledOverride);
            o.put("columns", columns);
            o.put("maxRows", maxRows);
            o.put("paging", paging);
            o.put("autoFlip", autoFlip);
            o.put("defaultRule", defaultRule);
            o.put("order", new JSONArray(providerOrder));
            o.put("disabled", new JSONArray(disabledProviders));
            JSONObject map = new JSONObject();
            for (Map.Entry<String, AgentRule> e : agents.entrySet()) {
                map.put(e.getKey(), e.getValue().toJson());
            }
            o.put("agents", map);
            return o;
        }

        static ScopeConfig fromJson(JSONObject o) {
            ScopeConfig c = new ScopeConfig();
            if (o == null) return c;
            c.enabledOverride = o.optBoolean("override", false);
            c.columns = o.optInt("columns", 0);
            c.maxRows = o.optInt("maxRows", 0);
            c.paging = o.optBoolean("paging", true);
            c.autoFlip = o.optBoolean("autoFlip", false);
            c.defaultRule = o.optString("defaultRule", RULE_BINDING);
            JSONArray ord = o.optJSONArray("order");
            if (ord != null) {
                for (int i = 0; i < ord.length(); i++) {
                    String id = ord.optString(i, "");
                    if (!id.isEmpty() && !c.providerOrder.contains(id)) c.providerOrder.add(id);
                }
            }
            JSONArray dis = o.optJSONArray("disabled");
            if (dis != null) {
                for (int i = 0; i < dis.length(); i++) {
                    String id = dis.optString(i, "");
                    if (!id.isEmpty()) c.disabledProviders.add(id);
                }
            }
            JSONObject map = o.optJSONObject("agents");
            if (map != null) {
                JSONArray names = map.names();
                for (int i = 0; names != null && i < names.length(); i++) {
                    String k = names.optString(i, "");
                    if (!k.isEmpty()) c.agents.put(k, AgentRule.fromJson(map.optJSONObject(k)));
                }
            }
            return c;
        }
    }

    private final SharedPreferences prefs;

    WidgetPolicy(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String sizeKey(int kind) {
        if (kind == QuotaWidget.KIND_COMPACT) return "size_1";
        if (kind == QuotaWidget.KIND_MEDIUM) return "size_2";
        return "size_3";
    }

    /** Same names as the launcher's widget picker and the size tabs in settings. */
    static String sizeTitle(int kind) {
        if (kind == QuotaWidget.KIND_COMPACT) return "2×2 速览";
        if (kind == QuotaWidget.KIND_MEDIUM) return "4×2 双栏";
        return "4×3 全景";
    }

    int heroMode() {
        return prefs.getInt("hero_mode", HERO_WEEKLY);
    }

    void setHeroMode(int mode) {
        prefs.edit().putInt("hero_mode", mode).apply();
    }

    static String heroModeName(int mode) {
        switch (mode) {
            case HERO_SOONEST: return "最快重置";
            case HERO_BINDING: return "余量最少";
            case HERO_HIDDEN: return "不显示";
            default: return "周限重置";
        }
    }

    static String heroModeHint(int mode) {
        switch (mode) {
            case HERO_SOONEST: return "突出显示最先重置的配额，不限周期";
            case HERO_BINDING: return "突出显示剩余比例最低的配额";
            case HERO_HIDDEN: return "首页直接显示服务列表，可在「桌面卡片」中恢复";
            default: return "突出显示最先重置的每周配额";
        }
    }

    ScopeConfig loadSize(int kind) {
        String raw = prefs.getString(sizeKey(kind), "");
        if (raw.isEmpty()) return new ScopeConfig();
        try { return ScopeConfig.fromJson(new JSONObject(raw)); }
        catch (JSONException invalid) { return new ScopeConfig(); }
    }

    void saveSize(int kind, ScopeConfig cfg) {
        try { prefs.edit().putString(sizeKey(kind), cfg.toJson().toString()).apply(); }
        catch (JSONException ignored) {}
    }

    void resetSize(int kind) {
        prefs.edit().remove(sizeKey(kind)).apply();
    }

    ScopeConfig loadWidgetOverride(int widgetId) {
        String raw = prefs.getString("widget_" + widgetId, "");
        if (raw.isEmpty()) return null;
        try { return ScopeConfig.fromJson(new JSONObject(raw)); }
        catch (JSONException invalid) { return null; }
    }

    void saveWidgetOverride(int widgetId, ScopeConfig cfg) {
        if (cfg == null || !cfg.enabledOverride) {
            prefs.edit().remove("widget_" + widgetId).apply();
            return;
        }
        try { prefs.edit().putString("widget_" + widgetId, cfg.toJson().toString()).apply(); }
        catch (JSONException ignored) {}
    }

    void removeWidget(int widgetId) {
        prefs.edit().remove("widget_" + widgetId).apply();
    }

    ScopeConfig effective(int kind, int widgetId) {
        ScopeConfig over = widgetId != -1 ? loadWidgetOverride(widgetId) : null;
        if (over != null && over.enabledOverride) return over;
        return loadSize(kind);
    }

    // Persist seen window names per provider so idle buckets remain selectable in settings.
    void recordKnownWindows(Dashboard data) {
        if (data == null || data.providers.isEmpty()) return;
        SharedPreferences.Editor edit = prefs.edit();
        boolean changed = false;
        for (Dashboard.Provider p : data.providers) {
            Set<String> known = new LinkedHashSet<>(prefs.getStringSet("win_" + p.id, Collections.emptySet()));
            int before = known.size();
            for (Dashboard.Row r : p.rows) {
                if (r.label != null && !r.label.isEmpty()
                        && !Dashboard.NO_QUOTA.equals(r.label) && !Dashboard.READ_FAILED.equals(r.label)) {
                    known.add(r.label);
                }
            }
            if (known.size() != before) {
                edit.putStringSet("win_" + p.id, known);
                changed = true;
            }
        }
        if (changed) edit.apply();
    }

    List<String> knownWindowsFor(Dashboard.Provider p) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (p != null) {
            for (Dashboard.Row r : p.rows) {
                if (r.label != null && !r.label.isEmpty()
                        && !Dashboard.NO_QUOTA.equals(r.label) && !Dashboard.READ_FAILED.equals(r.label)) {
                    set.add(r.label);
                }
            }
            set.addAll(prefs.getStringSet("win_" + p.id, Collections.emptySet()));
            String id = p.id.toLowerCase(Locale.ROOT);
            if ("codex".equals(id)) set.addAll(Arrays.asList("5-hour", "Weekly"));
            else if ("claude".equals(id)) set.addAll(Arrays.asList("Session", "Weekly"));
            else if ("antigravity".equals(id)) {
                set.addAll(Arrays.asList("Gemini 5-hour", "Gemini weekly", "Claude/GPT 5-hour", "Claude/GPT weekly"));
            }
        }
        return new ArrayList<>(set);
    }

    static List<Dashboard.Provider> orderedProviders(Dashboard data, ScopeConfig cfg, Set<String> globalHidden,
            boolean applyDisabled) {
        List<Dashboard.Provider> pool = new ArrayList<>();
        Map<String, Dashboard.Provider> byId = new HashMap<>();
        for (Dashboard.Provider p : data.providers) {
            byId.put(p.id, p);
        }
        for (String id : cfg.providerOrder) {
            Dashboard.Provider p = byId.remove(id);
            if (p != null) pool.add(p);
        }
        for (Dashboard.Provider p : data.providers) {
            if (byId.containsKey(p.id)) pool.add(p);
        }
        if (!applyDisabled) return pool;
        List<Dashboard.Provider> out = new ArrayList<>();
        for (Dashboard.Provider p : pool) {
            if (cfg.disabledProviders.contains(p.id)) continue;
            if (!cfg.enabledOverride && globalHidden != null && globalHidden.contains(p.id)) continue;
            out.add(p);
        }
        return out;
    }

    static List<Dashboard.Provider> filterFullRows(List<Dashboard.Provider> providers, ScopeConfig cfg) {
        List<Dashboard.Provider> out = new ArrayList<>(providers.size());
        for (Dashboard.Provider p : providers) {
            AgentRule rule = cfg.agents.get(p.id);
            if (rule == null || rule.hiddenWindows.isEmpty()) {
                out.add(p);
                continue;
            }
            Dashboard.Provider copy = p.copyMeta();
            for (Dashboard.Row r : p.rows) {
                if (!rule.hiddenWindows.contains(r.label)) copy.rows.add(r);
            }
            if (copy.rows.isEmpty() && !p.rows.isEmpty()) copy.rows.add(p.rows.get(0));
            out.add(copy);
        }
        return out;
    }

    static Dashboard.Row resolvePrimary(Dashboard.Provider p, ScopeConfig cfg, long now) {
        if (p == null || p.rows.isEmpty()) return null;
        AgentRule rule = cfg != null ? cfg.agent(p.id) : ScopeConfig.defaultAgentRule(p.id);
        String spec = rule.primarySpec == null || rule.primarySpec.isEmpty() ? RULE_DEFAULT : rule.primarySpec;
        if (RULE_DEFAULT.equals(spec)) {
            spec = cfg != null ? cfg.defaultRule : RULE_BINDING;
        }
        Dashboard.Row matched = matchSpec(p, spec, null, now);
        if (matched != null) return matched;
        String fallbackRule = cfg != null ? cfg.defaultRule : RULE_BINDING;
        Dashboard.Row fb = matchSpec(p, fallbackRule, null, now);
        return fb != null ? fb : p.rows.get(0);
    }

    static Dashboard.Row resolveSecondary(Dashboard.Provider p, Dashboard.Row primary, ScopeConfig cfg, long now) {
        if (p == null || p.rows.size() <= 1) return null;
        AgentRule rule = cfg != null ? cfg.agent(p.id) : ScopeConfig.defaultAgentRule(p.id);
        String spec = rule.secondarySpec == null || rule.secondarySpec.isEmpty() ? SEC_AUTO : rule.secondarySpec;
        if (SEC_NONE.equals(spec)) return null;
        if (!SEC_AUTO.equals(spec)) {
            Dashboard.Row matched = matchSpec(p, spec, primary, now);
            if (matched != null) return matched;
        }
        return Dashboard.secondaryRow(p, primary);
    }

    private static Dashboard.Row matchSpec(Dashboard.Provider p, String spec, Dashboard.Row exclude, long now) {
        if (spec == null) return null;
        if (spec.startsWith("label:")) {
            String target = spec.substring(6).trim();
            for (Dashboard.Row r : p.rows) {
                if (r != exclude && r.label != null && r.label.equalsIgnoreCase(target)) return r;
            }
            // Fuzzy family+cadence match for Antigravity if wording varies slightly
            if ("Gemini 5-hour".equalsIgnoreCase(target)) {
                for (Dashboard.Row r : p.rows) {
                    if (r != exclude && Double.isFinite(r.percent) && Dashboard.isGemini5Hour(r.label)) return r;
                }
            }
            return null;
        }
        if (RULE_SESSION.equals(spec)) {
            Dashboard.Row best = null;
            for (Dashboard.Row r : p.rows) {
                if (r == exclude || !Double.isFinite(r.percent) || Dashboard.isWeekly(r.label)) continue;
                if (best == null || r.percent < best.percent) best = r;
            }
            return best;
        }
        if (RULE_WEEKLY.equals(spec)) {
            Dashboard.Row activeWeekly = null, anyWeekly = null;
            for (Dashboard.Row r : p.rows) {
                if (r == exclude || !Double.isFinite(r.percent) || !Dashboard.isWeekly(r.label)) continue;
                if (anyWeekly == null) anyWeekly = r;
                if (r.reset > now && (activeWeekly == null || r.reset < activeWeekly.reset)) activeWeekly = r;
            }
            return activeWeekly != null ? activeWeekly : anyWeekly;
        }
        if (RULE_FIRST.equals(spec)) {
            for (Dashboard.Row r : p.rows) {
                if (r != exclude) return r;
            }
            return null;
        }
        // Default RULE_BINDING: lowest remaining percent; ties keep provider's natural order
        Dashboard.Row binding = null;
        for (Dashboard.Row r : p.rows) {
            if (r == exclude || !Double.isFinite(r.percent)) continue;
            if (binding == null || r.percent < binding.percent) binding = r;
        }
        return binding;
    }

    static String ruleLabel(String spec) {
        if (spec == null || RULE_DEFAULT.equals(spec)) return "跟随默认";
        if (RULE_BINDING.equals(spec)) return "余量最少";
        if (RULE_SESSION.equals(spec)) return "5 小时优先";
        if (RULE_WEEKLY.equals(spec)) return "周限优先";
        if (RULE_FIRST.equals(spec)) return "第一项";
        if (SEC_AUTO.equals(spec)) return "自动";
        if (SEC_NONE.equals(spec)) return "不显示";
        if (spec.startsWith("label:")) return QuotaStyle.label(spec.substring(6));
        return spec;
    }
}
