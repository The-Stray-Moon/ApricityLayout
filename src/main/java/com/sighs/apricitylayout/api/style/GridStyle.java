package com.sighs.apricitylayout.api.style;

/** Grid container spacing and alignment. Tracks and placement are defined by {@link GridTemplate}. */
public final class GridStyle {
    private final Length columnGap, rowGap;
    private final Alignment justifyContent;
    private final Alignment alignContent;

    private GridStyle(Builder b) {
        columnGap = b.columnGap;
        rowGap = b.rowGap;
        justifyContent = b.justifyContent;
        alignContent = b.alignContent;
    }

    public static GridStyle defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Length columnGap() {
        return columnGap;
    }

    public Length rowGap() {
        return rowGap;
    }

    public Alignment justifyContent() {
        return justifyContent;
    }

    public Alignment alignContent() {
        return alignContent;
    }

    public static final class Builder {
        private Length columnGap = Length.px(0), rowGap = Length.px(0);
        private Alignment justifyContent = Alignment.START;
        private Alignment alignContent = Alignment.STRETCH;

        public Builder columnGap(Length v) {
            columnGap = v;
            return this;
        }

        public Builder rowGap(Length v) {
            rowGap = v;
            return this;
        }

        public Builder justifyContent(Alignment v) {
            justifyContent = v;
            return this;
        }

        public Builder alignContent(Alignment v) {
            alignContent = v;
            return this;
        }

        public GridStyle build() {
            return new GridStyle(this);
        }
    }

    public enum AutoFlow {
        ROW, COLUMN, ROW_DENSE, COLUMN_DENSE
    }
}
