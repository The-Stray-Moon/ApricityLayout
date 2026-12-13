package com.sighs.apricitylayout.api.style;


/**
 * Runtime values used to resolve a structured length.
 */
public final class LengthContext {
    private final double percentageBase, fontSize, rootFontSize, viewportWidth, viewportHeight;

    public LengthContext(double percentageBase, double fontSize, double rootFontSize, double viewportWidth, double viewportHeight) {
        this.percentageBase = percentageBase;
        this.fontSize = fontSize;
        this.rootFontSize = rootFontSize;
        this.viewportWidth = viewportWidth;
        this.viewportHeight = viewportHeight;
    }

    public double percentageBase() {
        return percentageBase;
    }

    public double fontSize() {
        return fontSize;
    }

    public double rootFontSize() {
        return rootFontSize;
    }

    public double viewportWidth() {
        return viewportWidth;
    }

    public double viewportHeight() {
        return viewportHeight;
    }
}
