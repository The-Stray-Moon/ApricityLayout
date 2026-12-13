package com.sighs.apricitylayout.api.measure;


public final class MeasureInput {
    private final double availableWidth, availableHeight, fontSize, lineHeight;
    private final MeasureMode widthMode, heightMode;

    public MeasureInput(double availableWidth, double availableHeight, MeasureMode widthMode, MeasureMode heightMode, double fontSize, double lineHeight) {
        this.availableWidth = availableWidth;
        this.availableHeight = availableHeight;
        this.widthMode = widthMode;
        this.heightMode = heightMode;
        this.fontSize = fontSize;
        this.lineHeight = lineHeight;
    }

    public double availableWidth() {
        return availableWidth;
    }

    public double availableHeight() {
        return availableHeight;
    }

    public MeasureMode widthMode() {
        return widthMode;
    }

    public MeasureMode heightMode() {
        return heightMode;
    }

    public double fontSize() {
        return fontSize;
    }

    public double lineHeight() {
        return lineHeight;
    }

    public boolean matches(MeasureInput other) {
        return other != null
                && availableWidth == other.availableWidth
                && availableHeight == other.availableHeight
                && widthMode == other.widthMode
                && heightMode == other.heightMode
                && fontSize == other.fontSize
                && lineHeight == other.lineHeight;
    }
}
