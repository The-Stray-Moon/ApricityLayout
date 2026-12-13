package com.sighs.apricitylayout.api.style;


public final class FlexStyle {
    private final Direction direction;
    private final Wrap wrap;
    private final Alignment justifyContent;
    private final Alignment alignItems;
    private final Alignment alignContent;
    private final Length rowGap, columnGap, basis;
    private final double grow, shrink;
    private final int order;

    private FlexStyle(Builder b) {
        direction = b.direction;
        wrap = b.wrap;
        justifyContent = b.justifyContent;
        alignItems = b.alignItems;
        alignContent = b.alignContent;
        rowGap = b.rowGap;
        columnGap = b.columnGap;
        basis = b.basis;
        grow = b.grow;
        shrink = b.shrink;
        order = b.order;
    }

    public static FlexStyle defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Direction direction() {
        return direction;
    }

    public Wrap wrap() {
        return wrap;
    }

    public Alignment justifyContent() {
        return justifyContent;
    }

    public Alignment alignItems() {
        return alignItems;
    }

    public Alignment alignContent() {
        return alignContent;
    }

    public Length rowGap() {
        return rowGap;
    }

    public Length columnGap() {
        return columnGap;
    }

    public Length basis() {
        return basis;
    }

    public double grow() {
        return grow;
    }

    public double shrink() {
        return shrink;
    }

    public int order() {
        return order;
    }

    public static final class Builder {
        private Direction direction = Direction.ROW;
        private Wrap wrap = Wrap.NOWRAP;
        private Alignment justifyContent = Alignment.START;
        private Alignment alignItems = Alignment.STRETCH;
        private Alignment alignContent = Alignment.STRETCH;
        private Length rowGap = Length.px(0), columnGap = Length.px(0), basis = Length.auto();
        private double grow = 0, shrink = 1;
        private int order = 0;

        public Builder direction(Direction v) {
            direction = v;
            return this;
        }

        public Builder wrap(Wrap v) {
            wrap = v;
            return this;
        }

        public Builder justifyContent(Alignment v) {
            justifyContent = v;
            return this;
        }

        public Builder alignItems(Alignment v) {
            alignItems = v;
            return this;
        }

        public Builder alignContent(Alignment v) {
            alignContent = v;
            return this;
        }

        public Builder rowGap(Length v) {
            rowGap = v;
            return this;
        }

        public Builder columnGap(Length v) {
            columnGap = v;
            return this;
        }

        public Builder basis(Length v) {
            basis = v;
            return this;
        }

        public Builder grow(double v) {
            grow = Math.max(0, v);
            return this;
        }

        public Builder shrink(double v) {
            shrink = Math.max(0, v);
            return this;
        }

        public Builder order(int v) {
            order = v;
            return this;
        }

        public FlexStyle build() {
            return new FlexStyle(this);
        }
    }

    public enum Direction {ROW, ROW_REVERSE, COLUMN, COLUMN_REVERSE}

    public enum Wrap {NOWRAP, WRAP, WRAP_REVERSE}
}
