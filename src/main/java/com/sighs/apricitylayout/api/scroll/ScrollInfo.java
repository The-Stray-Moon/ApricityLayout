package com.sighs.apricitylayout.api.scroll;


public final class ScrollInfo {
    private final double scrollLeft, scrollTop, viewportWidth, viewportHeight, contentWidth, contentHeight;

    public ScrollInfo(double scrollLeft, double scrollTop, double viewportWidth, double viewportHeight, double contentWidth, double contentHeight) {
        this.scrollLeft = scrollLeft;
        this.scrollTop = scrollTop;
        this.viewportWidth = viewportWidth;
        this.viewportHeight = viewportHeight;
        this.contentWidth = contentWidth;
        this.contentHeight = contentHeight;
    }

    public double scrollLeft() {
        return scrollLeft;
    }

    public double scrollTop() {
        return scrollTop;
    }

    public double viewportWidth() {
        return viewportWidth;
    }

    public double viewportHeight() {
        return viewportHeight;
    }

    public double contentWidth() {
        return contentWidth;
    }

    public double contentHeight() {
        return contentHeight;
    }

    public boolean matches(ScrollInfo other) {
        return other != null
                && scrollLeft == other.scrollLeft
                && scrollTop == other.scrollTop
                && viewportWidth == other.viewportWidth
                && viewportHeight == other.viewportHeight
                && contentWidth == other.contentWidth
                && contentHeight == other.contentHeight;
    }
}
