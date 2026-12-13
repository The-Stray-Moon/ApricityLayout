package com.sighs.apricitylayout.layout.flex;


import java.util.Locale;

/**
 * 盒对齐关键字的规范化形式（start/end/center/stretch），grid 的
 * justify/align 与 flex 的交叉轴对齐共用，避免各布局器重复解析同一组字符串。
 */
enum Align {
    START, CENTER, END, STRETCH;

    /**
     * 把 CSS 对齐关键字归一化到枚举；未识别或 unset/auto 时回退到 fallback。
     */
    static Align normalize(String raw, Align fallback) {
        if (raw == null) return fallback;
        raw = raw.trim().toLowerCase(Locale.ROOT);
        if (raw.trim().isEmpty() || "unset".equals(raw) || "auto".equals(raw)) return fallback;
        switch (raw) {
            case "start":
            case "flex-start":
            case "left":
            case "top":
                return START;
            case "center":
                return CENTER;
            case "end":
            case "flex-end":
            case "right":
            case "bottom":
                return END;
            case "stretch":
                return STRETCH;
            default:
                return fallback;
        }
    }
}
