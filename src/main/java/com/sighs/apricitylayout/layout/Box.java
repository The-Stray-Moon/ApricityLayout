package com.sighs.apricitylayout.layout;


import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.style.Length;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.tree.LayoutNode;

public final class Box {
    final LayoutNode element;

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
        switch (side) {
            case "left": return getBorderLeft() + getPaddingLeft();
            case "right": return getBorderRight() + getPaddingRight();
            case "bottom": return getBorderBottom() + getPaddingBottom();
            default: return getBorderTop() + getPaddingTop();
        }
    }

    public Size size() {
        Size s = Sizing.of(element);
        return new Size(s.width() + getMarginHorizontal(), s.height() + getMarginVertical());
    }

    public Size innerSize() {
        Size s = Sizing.of(element);
        return new Size(Math.max(0, s.width() - getBorderHorizontal() - getPaddingHorizontal() - element.gutter(false)),
                Math.max(0, s.height() - getBorderVertical() - getPaddingVertical() - element.gutter(true)));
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
        return resolve(element.style().padding().left());
    }

    public double getPaddingTop() {
        return resolve(element.style().padding().top());
    }

    public double getPaddingRight() {
        return resolve(element.style().padding().right());
    }

    public double getPaddingBottom() {
        return resolve(element.style().padding().bottom());
    }

    public double getPaddingHorizontal() {
        return getPaddingLeft() + getPaddingRight();
    }

    public double getPaddingVertical() {
        return getPaddingTop() + getPaddingBottom();
    }

    public double getBorderLeft() {
        return resolve(element.style().border().widths().left());
    }

    public double getBorderTop() {
        return resolve(element.style().border().widths().top());
    }

    public double getBorderRight() {
        return resolve(element.style().border().widths().right());
    }

    public double getBorderBottom() {
        return resolve(element.style().border().widths().bottom());
    }

    public double getBorderHorizontal() {
        return getBorderLeft() + getBorderRight();
    }

    public double getBorderVertical() {
        return getBorderTop() + getBorderBottom();
    }
}
