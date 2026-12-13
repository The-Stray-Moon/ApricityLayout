package com.sighs.apricitylayout.api.geometry;


public final class LayoutResult {
    private final Rect borderBox, paddingBox, contentBox;
    private final Size contentSize;
    private final double baseline;
    private final boolean visible, outOfFlow;

    public LayoutResult(Rect borderBox, Rect paddingBox, Rect contentBox, Size contentSize, double baseline, boolean visible, boolean outOfFlow) {
        this.borderBox = borderBox;
        this.paddingBox = paddingBox;
        this.contentBox = contentBox;
        this.contentSize = contentSize;
        this.baseline = baseline;
        this.visible = visible;
        this.outOfFlow = outOfFlow;
    }

    public static LayoutResult hidden() {
        Rect r = new Rect(0, 0, 0, 0);
        return new LayoutResult(r, r, r, new Size(0, 0), 0, false, false);
    }

    public Rect borderBox() {
        return borderBox;
    }

    public Rect paddingBox() {
        return paddingBox;
    }

    public Rect contentBox() {
        return contentBox;
    }

    public Size contentSize() {
        return contentSize;
    }

    public double baseline() {
        return baseline;
    }

    public boolean isVisible() {
        return visible;
    }

    public boolean isOutOfFlow() {
        return outOfFlow;
    }

    public LayoutResult withPosition(double x, double y) {
        double dx = x - borderBox.x(), dy = y - borderBox.y();
        return new LayoutResult(borderBox.withPosition(x, y), paddingBox.withPosition(paddingBox.x() + dx, paddingBox.y() + dy), contentBox.withPosition(contentBox.x() + dx, contentBox.y() + dy), contentSize, baseline + dy, visible, outOfFlow);
    }
}
