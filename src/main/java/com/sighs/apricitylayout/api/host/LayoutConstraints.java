package com.sighs.apricitylayout.api.host;

import com.sighs.apricitylayout.api.measure.MeasureMode;


public final class LayoutConstraints {
    private final double width, height;
    private final MeasureMode widthMode, heightMode;

    public LayoutConstraints(double width, double height, MeasureMode widthMode, MeasureMode heightMode) {
        if (widthMode == null || heightMode == null) throw new NullPointerException("mode");
        if (widthMode != MeasureMode.UNDEFINED && (!Double.isFinite(width) || width < 0)
                || heightMode != MeasureMode.UNDEFINED && (!Double.isFinite(height) || height < 0))
            throw new IllegalArgumentException("A constrained axis needs a finite non-negative size");
        this.width = width;
        this.height = height;
        this.widthMode = widthMode;
        this.heightMode = heightMode;
    }

    public static LayoutConstraints exact(double width, double height) {
        return new LayoutConstraints(width, height, MeasureMode.EXACTLY, MeasureMode.EXACTLY);
    }

    public static LayoutConstraints available(double width, double height) {
        return new LayoutConstraints(width, height, MeasureMode.AT_MOST, MeasureMode.AT_MOST);
    }

    public static LayoutConstraints width(double width) {
        return new LayoutConstraints(width, Double.POSITIVE_INFINITY, MeasureMode.EXACTLY, MeasureMode.UNDEFINED);
    }

    private static double constrain(double value, double limit, MeasureMode mode) {
        if (mode == MeasureMode.EXACTLY) return limit;
        return mode == MeasureMode.AT_MOST ? Math.min(value, limit) : value;
    }

    public double width() {
        return width;
    }

    public double height() {
        return height;
    }

    public MeasureMode widthMode() {
        return widthMode;
    }

    public MeasureMode heightMode() {
        return heightMode;
    }

    public double constrainWidth(double value) {
        return constrain(value, width, widthMode);
    }

    public double constrainHeight(double value) {
        return constrain(value, height, heightMode);
    }

    public boolean matches(LayoutConstraints other) {
        return other != null
                && Double.compare(width, other.width) == 0
                && Double.compare(height, other.height) == 0
                && widthMode == other.widthMode
                && heightMode == other.heightMode;
    }
}
