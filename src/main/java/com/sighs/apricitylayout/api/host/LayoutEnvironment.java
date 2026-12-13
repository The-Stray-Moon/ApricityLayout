package com.sighs.apricitylayout.api.host;


public final class LayoutEnvironment<C> {
    private final double viewportWidth, viewportHeight, rootFontSize, defaultFontSize;
    private final long version;

    public LayoutEnvironment(double viewportWidth, double viewportHeight, double rootFontSize, double defaultFontSize, long version) {
        this.viewportWidth = viewportWidth;
        this.viewportHeight = viewportHeight;
        this.rootFontSize = rootFontSize;
        this.defaultFontSize = defaultFontSize;
        this.version = version;
    }

    public static <C> LayoutEnvironment<C> of(double width, double height) {
        return new LayoutEnvironment<C>(width, height, 16, 16, 0);
    }

    public double viewportWidth() {
        return viewportWidth;
    }

    public double viewportHeight() {
        return viewportHeight;
    }

    public double rootFontSize() {
        return rootFontSize;
    }

    public double defaultFontSize() {
        return defaultFontSize;
    }

    public long version() {
        return version;
    }

    public boolean matches(LayoutEnvironment<?> other) {
        return other != null
                && Double.compare(viewportWidth, other.viewportWidth) == 0
                && Double.compare(viewportHeight, other.viewportHeight) == 0
                && Double.compare(rootFontSize, other.rootFontSize) == 0
                && Double.compare(defaultFontSize, other.defaultFontSize) == 0
                && version == other.version;
    }
}
