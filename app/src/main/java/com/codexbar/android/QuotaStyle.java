package com.codexbar.android;

import java.util.Locale;

final class QuotaStyle {
    static final int INK = 0xff242234, MUTED = 0xff666577, ACCENT = 0xff6853aa;
    static final int LINE = 0xffe6e3ed, PAPER = 0xfff6f5f9, LILAC = 0xffeee9fb;
    static final String PAIRING_PATH = "~/Library/Application Support/CodexBar Mobile/pairing.json";

    static int mark(String id) {
        switch (id) {
            case "codex": return R.drawable.brand_codex;
            case "claude": return R.drawable.brand_claude;
            case "antigravity": return R.drawable.brand_antigravity;
            case "zai": return R.drawable.brand_zai;
            default: return R.drawable.ic_quota;
        }
    }

    static int ink(String id) {
        switch (id) {
            case "codex": return 0xff378579;
            case "claude": return 0xffbd6845;
            case "antigravity": return 0xff6278b4;
            default: return ACCENT;
        }
    }

    static String label(String raw) {
        switch (raw.toLowerCase(Locale.ROOT)) {
            case "weekly": return "每周";
            case "session": return "会话";
            case "credits": return "积分余额";
            case "5-hour": return "5 小时";
            default: return raw.replace(" 5-hour", " · 5 小时").replace(" weekly", " · 每周").replace(" only", " 专属");
        }
    }

    private QuotaStyle() {}
}
