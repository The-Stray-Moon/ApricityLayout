package com.sighs.apricitylayout.api.scroll;

import java.util.Objects;

/** Space occupied by each track including host-defined insets, in layout units. */
public final class ScrollbarStyle {
    public static final ScrollbarStyle OVERLAY = new ScrollbarStyle(ScrollbarGutter.AUTO, 0, 0);
    private final ScrollbarGutter gutter;
    private final double height, width;

    public ScrollbarStyle(ScrollbarGutter gutter, double horizontalHeight, double verticalWidth) {
        this.gutter = Objects.requireNonNull(gutter);
        height = thickness(horizontalHeight);
        width = thickness(verticalWidth);
    }

    private static double thickness(double value) {
        if (!Double.isFinite(value) || value < 0) throw new IllegalArgumentException("Invalid track thickness");
        return value;
    }

    public ScrollbarGutter gutter() { return gutter; }
    public double horizontalHeight() { return height; }
    public double verticalWidth() { return width; }
}
