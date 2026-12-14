package com.sighs.apricitylayout.api.geometry;

/** Physical edge lengths in layout pixels, in top, right, bottom, left order. */
public final class ResolvedEdges {
    public static final ResolvedEdges ZERO = new ResolvedEdges(0, 0, 0, 0);
    private final double top, right, bottom, left;

    public ResolvedEdges(double top, double right, double bottom, double left) {
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.left = left;
    }

    public double top() { return top; }
    public double right() { return right; }
    public double bottom() { return bottom; }
    public double left() { return left; }
    public double horizontal() { return left + right; }
    public double vertical() { return top + bottom; }

    public boolean matches(ResolvedEdges other) {
        return this == other || other != null && top == other.top && right == other.right
                && bottom == other.bottom && left == other.left;
    }
}
