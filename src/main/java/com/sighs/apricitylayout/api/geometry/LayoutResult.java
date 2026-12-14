package com.sighs.apricitylayout.api.geometry;

/** Geometry in document coordinates after scrolling and before visual transforms. */
public final class LayoutResult {
    private static final LayoutResult HIDDEN = new LayoutResult(Position.ZERO, BoxMetrics.ZERO, 0, false, false);
    private final Position renderOrigin;
    private final BoxMetrics metrics;
    private final Rect borderBox, paddingBox, clientBox, contentBox;
    private final double localBaseline;
    private final boolean visible, outOfFlow;

    private LayoutResult(Position origin, BoxMetrics metrics, double localBaseline, boolean visible, boolean outOfFlow) {
        this.renderOrigin = origin;
        this.metrics = metrics;
        this.localBaseline = localBaseline;
        this.visible = visible;
        this.outOfFlow = outOfFlow;
        ResolvedEdges margin = metrics.margin(), border = metrics.border();
        ResolvedEdges padding = metrics.padding(), gutter = metrics.gutter();
        Size size = metrics.elementSize(), client = metrics.clientSize(), inner = metrics.innerSize();
        borderBox = new Rect(origin.x + margin.left(), origin.y + margin.top(), size.width(), size.height());
        paddingBox = new Rect(borderBox.x() + border.left(), borderBox.y() + border.top(),
                size.width() - border.horizontal(), size.height() - border.vertical());
        clientBox = new Rect(paddingBox.x() + gutter.left(), paddingBox.y() + gutter.top(), client.width(), client.height());
        contentBox = new Rect(clientBox.x() + padding.left(), clientBox.y() + padding.top(), inner.width(), inner.height());
    }

    /** The baseline is measured from the top of the content box. */
    public static LayoutResult of(Position renderOrigin, BoxMetrics metrics, double localBaseline, boolean outOfFlow) {
        return new LayoutResult(renderOrigin, metrics, localBaseline, true, outOfFlow);
    }

    public static LayoutResult hidden() { return HIDDEN; }
    /** Position before applying the node's own signed margins. Auto space is already allocated. */
    public Position renderOrigin() { return renderOrigin; }
    public BoxMetrics boxMetrics() { return metrics; }
    public Rect borderBox() { return borderBox; }
    /** Inside the border, including any reserved scrollbar space. */
    public Rect paddingBox() { return paddingBox; }
    /** Available area including padding, excluding scrollbar space. */
    public Rect clientBox() { return clientBox; }
    public Rect contentBox() { return contentBox; }
    public Size contentSize() { return metrics.innerSize(); }
    public double baseline() { return contentBox.y() + localBaseline; }
    public boolean isVisible() { return visible; }
    public boolean isOutOfFlow() { return outOfFlow; }

    /** Move the border box and all its dependent geometry together. */
    public LayoutResult withPosition(double x, double y) {
        if (x == borderBox.x() && y == borderBox.y()) return this;
        Position origin = new Position(x - metrics.margin().left(), y - metrics.margin().top());
        return new LayoutResult(origin, metrics, localBaseline, visible, outOfFlow);
    }
}
