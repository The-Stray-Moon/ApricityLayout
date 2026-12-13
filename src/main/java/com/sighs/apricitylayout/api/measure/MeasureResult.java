package com.sighs.apricitylayout.api.measure;


public final class MeasureResult {
    private final double width, height, baseline;

    public MeasureResult(double width, double height, double baseline) {
        this.width = Math.max(0, width);
        this.height = Math.max(0, height);
        this.baseline = baseline;
    }

    public static MeasureResult of(double width, double height) {
        return new MeasureResult(width, height, height);
    }

    public double width() {
        return width;
    }

    public double height() {
        return height;
    }

    public double baseline() {
        return baseline;
    }
}
