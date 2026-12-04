package com.philot.app.inject;

import android.content.Context;

/** Reads Philot's live palette so the injector screen matches the original UI. */
final class Palette {

    int bg;
    int cardBg;
    int surface;
    int textMain;
    int textSub;
    int accent;
    int onAccent;
    int border;
    int divider;
    int inputBg;
    int infoBg;
    int success;
    int warning;
    boolean dark;

    static Palette load(Context ctx) {
        Palette p = new Palette();
        p.defaults(false);
        try {
            Class<?> settingsCls = Class.forName("com.philot.app.AppSettings");
            Object settings = settingsCls.getConstructor(Context.class).newInstance(ctx);
            boolean dark = (Boolean) settingsCls.getMethod("isDark").invoke(settings);
            int accent = (Integer) settingsCls.getMethod("accent").invoke(settings);
            p.dark = dark;

            Class<?> themeCls = Class.forName("com.philot.app.ui.Theme");
            Object theme = themeCls.getMethod("of", boolean.class, int.class).invoke(null, dark, accent);
            p.bg = getInt(themeCls, theme, "bg", p.bg);
            p.cardBg = getInt(themeCls, theme, "cardBg", p.cardBg);
            p.surface = getInt(themeCls, theme, "surface", p.cardBg);
            p.textMain = getInt(themeCls, theme, "textMain", p.textMain);
            p.textSub = getInt(themeCls, theme, "textSub", p.textSub);
            p.accent = getInt(themeCls, theme, "accent", p.accent);
            p.onAccent = getInt(themeCls, theme, "onAccent", p.onAccent);
            p.border = getInt(themeCls, theme, "border", p.border);
            p.divider = getInt(themeCls, theme, "divider", p.divider);
            p.inputBg = getInt(themeCls, theme, "inputBg", p.inputBg);
            p.infoBg = getInt(themeCls, theme, "infoBg", p.infoBg);
            p.success = getInt(themeCls, theme, "success", p.success);
            p.warning = getInt(themeCls, theme, "warning", p.warning);
        } catch (Throwable ignored) {
            p.defaults(p.dark);
        }
        return p;
    }

    private static int getInt(Class<?> cls, Object obj, String field, int fallback) {
        try {
            return cls.getField(field).getInt(obj);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private void defaults(boolean dark) {
        this.dark = dark;
        if (dark) {
            bg = 0xFF1A1A1A;
            cardBg = 0xFF232323;
            surface = 0xFF2A2A2A;
            textMain = 0xFFF2F2F2;
            textSub = 0xFF9AA0A6;
            accent = 0xFF6A85B5;
            onAccent = 0xFFFFFFFF;
            border = 0x33FFFFFF;
            divider = 0x22FFFFFF;
            inputBg = 0xFF202020;
            infoBg = 0xFF262626;
            success = 0xFF7BC67E;
            warning = 0xFFE0A458;
        } else {
            bg = 0xFFFFFFFF;
            cardBg = 0xFFF5F6F8;
            surface = 0xFFFFFFFF;
            textMain = 0xFF1A1A1A;
            textSub = 0xFF6B7280;
            accent = 0xFF4B608C;
            onAccent = 0xFFFFFFFF;
            border = 0x22000000;
            divider = 0x14000000;
            inputBg = 0xFFF1F2F4;
            infoBg = 0xFFF3F5F8;
            success = 0xFF2E7D32;
            warning = 0xFFB26A00;
        }
    }
}
