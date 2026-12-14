package com.sighs.apricitylayout.api.geometry;

/** One immutable snapshot of the dimensions used for layout, independent of document position. */
public final class BoxMetrics {
    public static final BoxMetrics ZERO = new BoxMetrics(Size.ZERO, Sides.ZERO, ResolvedEdges.ZERO);
    private final Sides sides;
    private final ResolvedEdges gutter;
    private final Size element, outer, rawInner, inner, client;

    public BoxMetrics(Size element, Sides sides, ResolvedEdges gutter) {
        this.element = element;
        this.sides = sides;
        this.gutter = gutter;
        ResolvedEdges margin = sides.margin(), border = sides.border(), padding = sides.padding();
        outer = new Size(element.width() + margin.horizontal(), element.height() + margin.vertical());
        rawInner = new Size(element.width() - border.horizontal() - padding.horizontal(),
                element.height() - border.vertical() - padding.vertical());
        inner = new Size(Math.max(0, rawInner.width() - gutter.horizontal()),
                Math.max(0, rawInner.height() - gutter.vertical()));
        client = new Size(inner.width() + padding.horizontal(), inner.height() + padding.vertical());
    }

    public Sides sides() { return sides; }
    public ResolvedEdges margin() { return sides.margin(); }
    public ResolvedEdges padding() { return sides.padding(); }
    public ResolvedEdges border() { return sides.border(); }
    public ResolvedEdges gutter() { return gutter; }
    public boolean isMarginAuto(String side) { return sides.isMarginAuto(side); }
    public double offset(String side) { return sides.offset(side, gutter); }
    public Size elementSize() { return element; }
    /** Includes signed margins. Auto space is already part of the node's position. */
    public Size outerSize() { return outer; }
    /** Content extent before scrollbar allocation. Can be negative for an undersized assigned box. */
    public Size rawInnerSize() { return rawInner; }
    /** Available content extent after scrollbar allocation, clamped to zero. */
    public Size innerSize() { return inner; }
    /** Available content plus padding, excluding borders and scrollbar gutters. */
    public Size clientSize() { return client; }

    /** Edge values can be queried before the element has been sized or positioned. */
    public static final class Sides {
        public static final Sides ZERO = new Sides(ResolvedEdges.ZERO, ResolvedEdges.ZERO,
                ResolvedEdges.ZERO, false, false, false, false);
        private final ResolvedEdges margin, padding, border;
        private final boolean autoTop, autoRight, autoBottom, autoLeft;

        public Sides(ResolvedEdges margin, ResolvedEdges padding, ResolvedEdges border,
                     boolean autoTop, boolean autoRight, boolean autoBottom, boolean autoLeft) {
            this.margin = margin;
            this.padding = padding;
            this.border = border;
            this.autoTop = autoTop;
            this.autoRight = autoRight;
            this.autoBottom = autoBottom;
            this.autoLeft = autoLeft;
        }

        public ResolvedEdges margin() { return margin; }
        public ResolvedEdges padding() { return padding; }
        public ResolvedEdges border() { return border; }

        /** Distance from this border edge to the corresponding content edge. */
        public double offset(String side, ResolvedEdges gutter) {
            switch (side) {
                case "top": return border.top() + padding.top() + gutter.top();
                case "right": return border.right() + padding.right() + gutter.right();
                case "bottom": return border.bottom() + padding.bottom() + gutter.bottom();
                case "left": return border.left() + padding.left() + gutter.left();
                default: return 0;
            }
        }

        public boolean isMarginAuto(String side) {
            switch (side) {
                case "top": return autoTop;
                case "right": return autoRight;
                case "bottom": return autoBottom;
                case "left": return autoLeft;
                default: return false;
            }
        }
    }
}
