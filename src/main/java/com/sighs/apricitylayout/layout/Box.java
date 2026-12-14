package com.sighs.apricitylayout.layout;

import com.sighs.apricitylayout.api.geometry.BoxMetrics;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.ResolvedEdges;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Length;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.tree.LayoutNode;

public final class Box {
    final LayoutNode element;
    private LayoutStyle sidesStyle;
    private boolean fixedEdges;
    private BoxMetrics.Sides cachedSides;
    private BoxMetrics cachedMetrics;

    public Box(LayoutNode element) {
        this.element = element;
    }

    public static Box of(LayoutNode node) {
        node.style();
        return node.box;
    }

    public boolean isBorderBox() {
        return element.getComputedStyle().isBorderBox();
    }

    public Size elementSize() {
        return Sizing.of(element);
    }

    double resolve(Length value) {
        if (value.isAuto()) return 0;
        if (value.pixels()) return value.number();
        Double pixels = value.resolve(element.context(value.dependsOnPercentage() ? Sizing.getScaleWidth(element) : 0));
        return pixels == null ? 0 : pixels;
    }

    public boolean isMarginAuto(String side) {
        Edges m = element.style().margin();
        switch (side) {
            case "left":
                return m.left().isAuto();
            case "top":
                return m.top().isAuto();
            case "bottom":
                return m.bottom().isAuto();
            default:
                return m.right().isAuto();
        }
    }

    public double offset(String side) {
        return sides().offset(side, element.gutters());
    }

    /** Compute edges without asking for this node's size or position. */
    public BoxMetrics.Sides sides() {
        LayoutStyle style = element.getComputedStyle().style;
        if (sidesStyle == style && fixedEdges) return cachedSides;
        Edges m = style.margin(), p = style.padding(), b = style.border().widths();
        ResolvedEdges margin = resolveEdges(m, false), padding = resolveEdges(p, true), border = resolveEdges(b, true);
        if (sidesStyle == style && margin.matches(cachedSides.margin()) && padding.matches(cachedSides.padding())
                && border.matches(cachedSides.border())) return cachedSides;
        sidesStyle = style;
        fixedEdges = fixed(m) && fixed(p) && fixed(b);
        cachedSides = new BoxMetrics.Sides(margin, padding, border, m.top().isAuto(), m.right().isAuto(),
                m.bottom().isAuto(), m.left().isAuto());
        return cachedSides;
    }

    private static boolean fixed(Edges e) {
        return fixed(e.top()) && fixed(e.right()) && fixed(e.bottom()) && fixed(e.left());
    }

    private static boolean fixed(Length l) {
        return l.pixels() || l.isAuto();
    }

    private ResolvedEdges resolveEdges(Edges edges, boolean nonnegative) {
        double t = resolve(edges.top()), r = resolve(edges.right()), b = resolve(edges.bottom()), l = resolve(edges.left());
        if (nonnegative) {
            t = Math.max(0, t);
            r = Math.max(0, r);
            b = Math.max(0, b);
            l = Math.max(0, l);
        }
        return t == 0 && r == 0 && b == 0 && l == 0 ? ResolvedEdges.ZERO : new ResolvedEdges(t, r, b, l);
    }

    public BoxMetrics metrics() {
        Size size = Sizing.of(element);
        BoxMetrics.Sides sides = sides();
        ResolvedEdges gutter = element.gutters();
        if (cachedMetrics == null || cachedMetrics.elementSize() != size || cachedMetrics.sides() != sides
                || !cachedMetrics.gutter().matches(gutter)) {
            cachedMetrics = new BoxMetrics(size, sides, gutter);
        }
        return cachedMetrics;
    }

    public Size size() {
        return metrics().outerSize();
    }

    public Size innerSize() {
        return metrics().innerSize();
    }

    public double getMarginLeft() {
        return resolve(element.style().margin().left());
    }

    public double getMarginTop() {
        return resolve(element.style().margin().top());
    }

    public double getMarginRight() {
        return resolve(element.style().margin().right());
    }

    public double getMarginBottom() {
        return resolve(element.style().margin().bottom());
    }

    public double getMarginHorizontal() {
        return getMarginLeft() + getMarginRight();
    }

    public double getMarginVertical() {
        return getMarginTop() + getMarginBottom();
    }

    public double getPaddingLeft() {
        return Math.max(0, resolve(element.style().padding().left()));
    }

    public double getPaddingTop() {
        return Math.max(0, resolve(element.style().padding().top()));
    }

    public double getPaddingRight() {
        return Math.max(0, resolve(element.style().padding().right()));
    }

    public double getPaddingBottom() {
        return Math.max(0, resolve(element.style().padding().bottom()));
    }

    public double getPaddingHorizontal() {
        return getPaddingLeft() + getPaddingRight();
    }

    public double getPaddingVertical() {
        return getPaddingTop() + getPaddingBottom();
    }

    public double getBorderLeft() {
        return Math.max(0, resolve(element.style().border().widths().left()));
    }

    public double getBorderTop() {
        return Math.max(0, resolve(element.style().border().widths().top()));
    }

    public double getBorderRight() {
        return Math.max(0, resolve(element.style().border().widths().right()));
    }

    public double getBorderBottom() {
        return Math.max(0, resolve(element.style().border().widths().bottom()));
    }

    public double getBorderHorizontal() {
        return getBorderLeft() + getBorderRight();
    }

    public double getBorderVertical() {
        return getBorderTop() + getBorderBottom();
    }
}
