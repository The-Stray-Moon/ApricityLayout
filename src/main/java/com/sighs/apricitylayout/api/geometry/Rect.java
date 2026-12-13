package com.sighs.apricitylayout.api.geometry;


public final class Rect {
    private final double x, y, width, height;

    public Rect(double x, double y, double width, double height) {
        this.x = x;
        this.y = y;
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double width() {
        return width;
    }

    public double height() {
        return height;
    }

    public double right() {
        return x + width;
    }

    public double bottom() {
        return y + height;
    }

    public Rect withPosition(double nextX, double nextY) {
        return new Rect(nextX, nextY, width, height);
    }

    public String toString() {
        return "Rect(" + x + ", " + y + ", " + width + ", " + height + ")";
    }
}
