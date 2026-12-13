package com.sighs.apricitylayout.api.style;


import java.util.Locale;

/**
 * Resolved box alignment, including the overflow position for grid items.
 */
public enum Alignment {
    AUTO, NORMAL, STRETCH, START, END, CENTER, FLEX_START, FLEX_END, SELF_START, SELF_END,
    LEFT, RIGHT, TOP, BOTTOM, BASELINE, FIRST_BASELINE, LAST_BASELINE,
    SPACE_BETWEEN, SPACE_AROUND, SPACE_EVENLY,
    SAFE_START, SAFE_END, SAFE_CENTER, SAFE_FLEX_START, SAFE_FLEX_END, SAFE_SELF_START, SAFE_SELF_END, SAFE_LEFT, SAFE_RIGHT,
    UNSAFE_START, UNSAFE_END, UNSAFE_CENTER, UNSAFE_FLEX_START, UNSAFE_FLEX_END, UNSAFE_SELF_START, UNSAFE_SELF_END,
    UNSAFE_LEFT, UNSAFE_RIGHT;

    private final String keyword = name().toLowerCase(Locale.ROOT).replace('_', '-')
            .replace("safe-", "safe ").replace("-baseline", " baseline");

    public String keyword() {
        return keyword;
    }
}
