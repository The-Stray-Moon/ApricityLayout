package com.sighs.apricitylayout.api.content;

import com.sighs.apricitylayout.api.geometry.Rect;


public final class LineBox {
    private final Rect bounds;
    private final double baseline;

    public LineBox(Rect bounds, double baseline) {
        this.bounds = bounds;
        this.baseline = baseline;
    }

    public Rect bounds() {
        return bounds;
    }

    public double baseline() {
        return baseline;
    }
}
