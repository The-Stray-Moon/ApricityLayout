package com.sighs.apricitylayout.layout.block;


import java.util.List;

public final class FloatLayout {
    private FloatLayout() {}

    public static Span span(List<Exclusion> floats, double y, double height, double width) {
        double left = 0;
        double right = width;
        double nextY = Double.POSITIVE_INFINITY;
        for (Exclusion box : floats) {
            if (box.bottom <= y || box.bottom <= box.top || box.top >= y + height) continue;
            if (box.right <= 0 || box.left >= width) continue;
            if (box.leftSide) left = Math.max(left, box.right);
            else right = Math.min(right, box.left);
            nextY = Math.min(nextY, box.bottom);
        }
        return new Span(left, right, nextY);
    }

    public static final class Span {
        private final double left;
        private final double right;
        private final double nextY;

        public Span(double left, double right, double nextY) {
            this.left = left;
            this.right = right;
            this.nextY = nextY;
        }

        public double left() { return left; }
        public double right() { return right; }
        public double nextY() { return nextY; }
    }

    public static final class Exclusion {
        private final boolean leftSide;
        private final double left;
        private final double right;
        private final double top;
        private final double bottom;

        public Exclusion(boolean leftSide, double left, double right, double top, double bottom) {
            this.leftSide = leftSide;
            this.left = left;
            this.right = right;
            this.top = top;
            this.bottom = bottom;
        }

        public boolean leftSide() { return leftSide; }
        public double left() { return left; }
        public double right() { return right; }
        public double top() { return top; }
        public double bottom() { return bottom; }

        public boolean matches(Exclusion other) {
            return leftSide == other.leftSide && left == other.left && right == other.right
                    && top == other.top && bottom == other.bottom;
        }

        public Exclusion translate(double x, double y) {
            return new Exclusion(leftSide, left + x, right + x, top + y, bottom + y);
        }
    }
}
