package com.sighs.apricitylayout.api.scroll;

import com.sighs.apricitylayout.api.geometry.ResolvedEdges;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.style.Overflow;

/** Local dimensions before transforms and scrolling. Both sizes include padding. */
public final class ScrollMetrics {
    public static final ScrollMetrics EMPTY = new ScrollMetrics(Size.ZERO, Size.ZERO, false, false,
            ResolvedEdges.ZERO, Overflow.VISIBLE, Overflow.VISIBLE, false, false);
    private final Size port, content;
    private final boolean horizontal, vertical, left, top;
    private final ResolvedEdges gutter;
    private final Overflow x, y;

    public ScrollMetrics(Size port, Size content, boolean horizontal, boolean vertical,
                         ResolvedEdges gutter, Overflow x, Overflow y, boolean left, boolean top) {
        this.left = left;
        this.top = top;
        this.port = port;
        this.content = content;
        this.horizontal = horizontal;
        this.vertical = vertical;
        this.gutter = gutter;
        this.x = x;
        this.y = y;
    }

    public Size port() { return port; }
    public Size content() { return content; }
    public boolean verticalOnLeft() { return left; }
    public boolean horizontalOnTop() { return top; }
    public boolean horizontal() { return horizontal; }
    public boolean vertical() { return vertical; }
    public ResolvedEdges gutter() { return gutter; }
    public double horizontalGutter() { return Math.max(gutter.top(), gutter.bottom()); }
    public double verticalGutter() { return Math.max(gutter.left(), gutter.right()); }
    public double maxScrollLeft() { return x.scrollable() ? Math.max(0, content.width() - port.width()) : 0; }
    public double maxScrollTop() { return y.scrollable() ? Math.max(0, content.height() - port.height()) : 0; }
}
