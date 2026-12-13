package com.sighs.apricitylayout.api.style;


public final class TableStyle {
    private final Layout layout;
    private final int columns, rows;
    public TableStyle(Layout layout, int columns, int rows) {
        this.layout = layout;
        this.columns = Math.max(1, columns);
        this.rows = Math.max(0, rows);
    }

    public static TableStyle defaults() {
        return of(Layout.AUTO);
    }

    public static TableStyle of(Layout layout) {
        return new TableStyle(layout, 1, 1);
    }

    public Layout layout() {
        return layout;
    }

    public int columnSpan() {
        return columns;
    }

    public int rowSpan() {
        return rows;
    }

    public enum Layout {AUTO, FIXED}
}
