package com.sighs.apricitylayout.api.geometry;


public final class Size {
    public static final Size ZERO = new Size(0, 0);
    private final double width, height;
    public Size(double width, double height) {
        this.width = width;
        this.height = height;
    }

    public Size add(Size value) {
        return new Size(width + value.width, height + value.height);
    }

    public double width() {
        return width;
    }

    public double height() {
        return height;
    }

}
