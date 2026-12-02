package com.codexbar.android;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import java.util.Locale;

final class QuotaStyle {
    static final String PAIRING_PATH = "~/Library/Application Support/CodexBar Mobile/pairing.json";

    static final int THEME_AUTO = 0;
    static final int THEME_LIGHT = 1;
    static final int THEME_DARK = 2;
    static final int THEME_AURORA = 3;

    static final class AppPalette {
        final boolean dark;
        final int bg, surface, surfaceAlt, line, ink, muted, accent, accentSoft, ripple;
        final int ok, okSoft, warn, warnSoft, crit, critSoft;
        final int[] heroGradient;

        AppPalette(boolean dark) {
            this.dark = dark;
            if (dark) {
                bg = 0xff101218;
                surface = 0xff1A1E28;
                surfaceAlt = 0xff242937;
                line = 0xff2C3242;
                ink = 0xffF4F6FC;
                muted = 0xff949DB2;
                accent = 0xff818CF8;
                accentSoft = 0xff232742;
                ripple = 0x2893A0FF;
                ok = 0xff2DD4BF;
                okSoft = 0xff143332;
                warn = 0xffFBBF24;
                warnSoft = 0xff362A14;
                crit = 0xffFB7185;
                critSoft = 0xff3A1922;
                heroGradient = new int[]{0xff1E1C36, 0xff2B264C, 0xff1D3244};
            } else {
                bg = 0xffF4F6FB;
                surface = 0xffFFFFFF;
                surfaceAlt = 0xffEAEFF8;
                line = 0xffE2E7F2;
                ink = 0xff171A24;
                muted = 0xff626A7D;
                accent = 0xff4F46E5;
                accentSoft = 0xffECEBFF;
                ripple = 0x204F46E5;
                ok = 0xff0D9488;
                okSoft = 0xffE6F7F4;
                warn = 0xffD97706;
                warnSoft = 0xffFEF3C7;
                crit = 0xffE11D48;
                critSoft = 0xffFFE4E8;
                heroGradient = new int[]{0xff201E38, 0xff312952, 0xff233A4F};
            }
        }
    }

    static final class WidgetPalette {
        final int mode;
        final boolean dark;
        final int bgRes, cellRes, pillRes;
        final int ink, muted, value, warnValue, critValue, iconTint;

        WidgetPalette(int mode, boolean systemDark) {
            this.mode = mode;
            if (mode == THEME_AURORA) {
                dark = true;
                bgRes = R.drawable.widget_bg_aurora;
                cellRes = R.drawable.widget_cell_aurora;
                pillRes = R.drawable.widget_pill_aurora;
                ink = 0xffFBF8FF;
                muted = 0xffD4CAE8;
                value = 0xffF5EDFF;
                warnValue = 0xffFCD34D;
                critValue = 0xffFDA4AF;
                iconTint = 0xffE5D8FA;
            } else if (mode == THEME_DARK || (mode == THEME_AUTO && systemDark)) {
                dark = true;
                bgRes = mode == THEME_AUTO ? R.drawable.widget_bg : R.drawable.widget_bg_dark;
                cellRes = mode == THEME_AUTO ? R.drawable.widget_cell_auto : R.drawable.widget_cell_dark;
                pillRes = mode == THEME_AUTO ? R.drawable.widget_pill_auto : R.drawable.widget_pill_dark;
                ink = 0xffF4F6FC;
                muted = 0xff97A0B5;
                value = 0xffF8FAFF;
                warnValue = 0xffFBBF24;
                critValue = 0xffFB7185;
                iconTint = 0xffD0D7E6;
            } else {
                dark = false;
                bgRes = mode == THEME_AUTO ? R.drawable.widget_bg : R.drawable.widget_bg_light;
                cellRes = mode == THEME_AUTO ? R.drawable.widget_cell_auto : R.drawable.widget_cell_light;
                pillRes = mode == THEME_AUTO ? R.drawable.widget_pill_auto : R.drawable.widget_pill_light;
                ink = 0xff171A24;
                muted = 0xff636B7E;
                value = 0xff171A24;
                warnValue = 0xffC26A04;
                critValue = 0xffDC2626;
                iconTint = 0xff3D4558;
            }
        }
    }

    static boolean isDark(Context ctx) {
        int night = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    static AppPalette appPalette(Context ctx) {
        return new AppPalette(isDark(ctx));
    }

    static WidgetPalette widgetPalette(Context ctx, int mode) {
        return new WidgetPalette(mode, isDark(ctx));
    }

    static String themeName(int mode) {
        switch (mode) {
            case THEME_LIGHT: return "水生浅色";
            case THEME_DARK: return "曜石深色";
            case THEME_AURORA: return "极光暗紫";
            default: return "跟随系统";
        }
    }

    static boolean isColorOS() {
        String brand = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        return brand.contains("oppo") || brand.contains("oneplus") || brand.contains("realme");
    }

    static int brandDrawable(String id) {
        if (id == null) return 0;
        switch (id.toLowerCase(Locale.ROOT)) {
            case "codex": return R.drawable.brand_codex;
            case "claude": return R.drawable.brand_claude;
            case "antigravity": return R.drawable.brand_antigravity;
            case "zai": return R.drawable.brand_zai;
            case "cursor": return R.drawable.brand_cursor;
            case "gemini": return R.drawable.brand_gemini;
            case "copilot": return R.drawable.brand_copilot;
            case "kimi": return R.drawable.brand_kimi;
            case "qwen":
            case "qwencloud":
            case "alibaba": return R.drawable.brand_qwen;
            default: return 0;
        }
    }

    static int mark(String id) {
        int res = brandDrawable(id);
        return res != 0 ? res : R.drawable.ic_quota;
    }

    static int ink(String id, boolean dark) {
        if (id == null) return dark ? 0xff818CF8 : 0xff4F46E5;
        switch (id.toLowerCase(Locale.ROOT)) {
            case "codex": return dark ? 0xff2DD4BF : 0xff0F8A77;
            case "claude": return dark ? 0xffF59E6C : 0xffC4653E;
            case "antigravity": return dark ? 0xff7DA2FF : 0xff4C66B8;
            case "cursor": return dark ? 0xff94A3B8 : 0xff334155;
            case "gemini": return dark ? 0xff818CF8 : 0xff4F46E5;
            case "copilot": return dark ? 0xff38BDF8 : 0xff0284C7;
            case "kimi": return dark ? 0xff60A5FA : 0xff2563EB;
            case "zai": return dark ? 0xffA78BFA : 0xff6D28D9;
            default: return dark ? 0xff818CF8 : 0xff4F46E5;
        }
    }

    static int barColor(String providerId, double percent, AppPalette pal) {
        if (!Double.isFinite(percent)) return pal.accent;
        if (percent < 10) return pal.crit;
        if (percent < 25) return pal.warn;
        return ink(providerId, pal.dark);
    }

    static int widgetValueColor(double percent, WidgetPalette pal) {
        if (!Double.isFinite(percent)) return pal.value;
        if (percent < 10) return pal.critValue;
        if (percent < 25) return pal.warnValue;
        return pal.value;
    }

    static String label(String raw) {
        if (raw == null) return "";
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
