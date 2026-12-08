package com.codexbar.android;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import java.util.Locale;

/**
 * OPPO ColorOS Aquamorphic (水生设计) visual tokens for App and desktop widgets.
 */
final class QuotaStyle {
    static final int THEME_AUTO = 0;
    static final int THEME_LIGHT = 1;
    static final int THEME_DARK = 2;
    static final int THEME_AURORA = 3;

    static final class AppPalette {
        final boolean dark;
        final int bg, surface, surfaceAlt, elevatedTab, line, cardStroke;
        final int ink, subInk, muted;
        final int accent, accentSoft, ripple;
        final int ok, okSoft, warn, warnSoft, crit, critSoft;
        final int[] heroGradient;

        AppPalette(boolean dark) {
            this.dark = dark;
            if (dark) {
                bg = 0xff0C0E14;
                surface = 0xff171B24;
                surfaceAlt = 0xff212735;
                elevatedTab = 0xff2E3648;
                line = 0x16FFFFFF;
                cardStroke = 0x15FFFFFF;
                ink = 0xffF3F6FC;
                subInk = 0xffBDC6D9;
                muted = 0xff848FA6;
                accent = 0xff4D94FF;
                accentSoft = 0xff192B48;
                ripple = 0x2466A3FF;
                ok = 0xff2EE59D;
                okSoft = 0xff123229;
                warn = 0xffFFB020;
                warnSoft = 0xff362812;
                crit = 0xffFF5C77;
                critSoft = 0xff3A1822;
                heroGradient = new int[]{0xff0F1D30, 0xff15304D, 0xff114352};
            } else {
                bg = 0xffF4F7FB;
                surface = 0xffFFFFFF;
                surfaceAlt = 0xffEDF2F9;
                elevatedTab = 0xffFFFFFF;
                line = 0x120F172A;
                cardStroke = 0x0A0F172A;
                ink = 0xff121826;
                subInk = 0xff3E485B;
                muted = 0xff6E788C;
                accent = 0xff0066FF;
                accentSoft = 0xffE8F1FF;
                ripple = 0x1A0066FF;
                ok = 0xff00B578;
                okSoft = 0xffE5F8F0;
                warn = 0xffEA8000;
                warnSoft = 0xffFFF3E0;
                crit = 0xffF03852;
                critSoft = 0xffFFE9EC;
                heroGradient = new int[]{0xff0E2238, 0xff133858, 0xff0F4C5C};
            }
        }
    }

    static final class WidgetPalette {
        final int mode;
        final boolean dark;
        final int bgRes, cellRes, pillRes;
        final int ink, muted, value, okValue, warnValue, critValue, iconTint;

        WidgetPalette(int mode, boolean systemDark) {
            this.mode = mode;
            if (mode == THEME_AURORA) {
                dark = true;
                bgRes = R.drawable.widget_bg_aurora;
                cellRes = R.drawable.widget_cell_aurora;
                pillRes = R.drawable.widget_pill_aurora;
                ink = 0xffF8FAFF;
                muted = 0xffBCCCE4;
                value = 0xffF4F9FF;
                okValue = 0xff5EEAD4;
                warnValue = 0xffFCD34D;
                critValue = 0xffFDA4AF;
                iconTint = 0xffD8E6FA;
            } else if (mode == THEME_DARK || (mode == THEME_AUTO && systemDark)) {
                dark = true;
                bgRes = mode == THEME_AUTO ? R.drawable.widget_bg : R.drawable.widget_bg_dark;
                cellRes = mode == THEME_AUTO ? R.drawable.widget_cell_auto : R.drawable.widget_cell_dark;
                pillRes = mode == THEME_AUTO ? R.drawable.widget_pill_auto : R.drawable.widget_pill_dark;
                ink = 0xffF3F6FC;
                muted = 0xff8D98AF;
                value = 0xffF8FAFF;
                okValue = 0xff2EE59D;
                warnValue = 0xffFFB020;
                critValue = 0xffFF5C77;
                iconTint = 0xffCED6E6;
            } else {
                dark = false;
                bgRes = mode == THEME_AUTO ? R.drawable.widget_bg : R.drawable.widget_bg_light;
                cellRes = mode == THEME_AUTO ? R.drawable.widget_cell_auto : R.drawable.widget_cell_light;
                pillRes = mode == THEME_AUTO ? R.drawable.widget_pill_auto : R.drawable.widget_pill_light;
                ink = 0xff121826;
                muted = 0xff687387;
                value = 0xff121826;
                okValue = 0xff00A870;
                warnValue = 0xffD97706;
                critValue = 0xffE11D48;
                iconTint = 0xff384357;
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
            case THEME_LIGHT: return "浅色";
            case THEME_DARK: return "深色";
            case THEME_AURORA: return "深海";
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
        if (id == null) return dark ? 0xff4D94FF : 0xff0066FF;
        switch (id.toLowerCase(Locale.ROOT)) {
            case "codex": return dark ? 0xff2EE59D : 0xff00A870;
            case "claude": return dark ? 0xffF59E6C : 0xffD46A3E;
            case "antigravity": return dark ? 0xff6AA6FF : 0xff2563EB;
            case "cursor": return dark ? 0xff94A3B8 : 0xff334155;
            case "gemini": return dark ? 0xff7C9BFF : 0xff3B66F5;
            case "copilot": return dark ? 0xff38BDF8 : 0xff0284C7;
            case "kimi": return dark ? 0xff60A5FA : 0xff1D4ED8;
            case "zai": return dark ? 0xffA78BFA : 0xff6D28D9;
            default: return dark ? 0xff4D94FF : 0xff0066FF;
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

    /** Window name for the narrow 4x3 grid cells, e.g. "Gemini 5h" and "Claude 周" instead of "Gemin…". */
    static String shortLabel(String raw) {
        return label(raw).replace("Claude/GPT", "Claude").replace(" · 5 小时", " 5h").replace(" · 每周", " 周")
                .replace("积分余额", "积分").replace(" 专属", "");
    }

    static String label(String raw) {
        if (raw == null) return "";
        // Cached snapshots store this placeholder row verbatim and settings compare against it, so only rename it here.
        if (Dashboard.READ_FAILED.equals(raw)) return "读取失败";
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
