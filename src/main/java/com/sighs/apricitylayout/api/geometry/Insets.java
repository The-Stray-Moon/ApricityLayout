package com.sighs.apricitylayout.api.geometry;

import com.sighs.apricitylayout.api.style.Length;


public final class Insets {
    private final Length top, right, bottom, left;

    public Insets(Length top, Length right, Length bottom, Length left) {
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.left = left;
    }

    public static Insets auto() {
        return new Insets(Length.auto(), Length.auto(), Length.auto(), Length.auto());
    }

    public static Insets zero() {
        return new Insets(Length.px(0), Length.px(0), Length.px(0), Length.px(0));
    }

    public Length top() {
        return top;
    }

    public Length right() {
        return right;
    }

    public Length bottom() {
        return bottom;
    }

    public Length left() {
        return left;
    }
}
