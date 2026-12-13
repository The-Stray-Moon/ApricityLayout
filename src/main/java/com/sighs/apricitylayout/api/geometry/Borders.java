package com.sighs.apricitylayout.api.geometry;


public final class Borders {
    private final Edges widths;

    public Borders(Edges widths) {
        this.widths = widths == null ? Edges.zero() : widths;
    }

    public static Borders none() {
        return new Borders(Edges.zero());
    }

    public Edges widths() {
        return widths;
    }
}
