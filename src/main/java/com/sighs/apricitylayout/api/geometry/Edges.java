package com.sighs.apricitylayout.api.geometry;

import com.sighs.apricitylayout.api.style.Length;


public final class Edges {
    private final Length top, right, bottom, left;

    public Edges(Length top, Length right, Length bottom, Length left) {
        this.top = require(top);
        this.right = require(right);
        this.bottom = require(bottom);
        this.left = require(left);
    }

    public static Edges zero() {
        return all(Length.px(0));
    }

    public static Edges all(Length value) {
        return new Edges(value, value, value, value);
    }

    public static Edges verticalHorizontal(Length vertical, Length horizontal) {
        return new Edges(vertical, horizontal, vertical, horizontal);
    }

    private static Length require(Length value) {
        if (value == null) throw new NullPointerException("edge");
        return value;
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
