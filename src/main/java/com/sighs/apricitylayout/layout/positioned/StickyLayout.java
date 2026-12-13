package com.sighs.apricitylayout.layout.positioned;


import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.layout.grid.GridLayout;
import com.sighs.apricitylayout.layout.table.TableLayout;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.Dimension;
import com.sighs.apricitylayout.value.FlowStyle;

import java.util.IdentityHashMap;

/**
 * Resolves visual offsets without changing the box that participates in layout.
 */
public final class StickyLayout {
    static boolean hasInsets(LayoutNode element) {
        FlowStyle style = element.getComputedStyle();
        return "sticky".equals(style.position) && (Positioning.isSet(style.left) || Positioning.isSet(style.right)
                || Positioning.isSet(style.top) || Positioning.isSet(style.bottom));
    }

    public static boolean affectsGeometry(LayoutNode element) {
        for (LayoutNode ancestor : element.route()) {
            if (hasInsets(ancestor)) return true;
            if ("fixed".equals(ancestor.getComputedStyle().position)) break;
        }
        return false;
    }

    static Position offset(LayoutNode element, IdentityHashMap<LayoutNode, Position> offsets) {
        LayoutNode parent = element.parent();
        if (parent == null) return Position.ZERO;
        FlowStyle style = element.getComputedStyle();
        LayoutNode containingBlock = parent;
        while (containingBlock.parent() != null && "inline".equals(containingBlock.getComputedStyle().display)) {
            containingBlock = containingBlock.parent();
        }
        String display = style.display;
        if (style.style.display().isTableStructure() || "table-cell".equals(display)) {
            LayoutNode table = TableLayout.owner(element);
            if (table != null && table != element) containingBlock = table;
        }

        LayoutNode scroller = null;
        for (LayoutNode ancestor = parent; ancestor != null; ancestor = ancestor.parent()) {
            FlowStyle ancestorStyle = ancestor.getComputedStyle();
            if (ancestor.isScrollContainer() || scrollable(ancestorStyle.overflowX()) || scrollable(ancestorStyle.overflowY())) {
                scroller = ancestor;
                break;
            }
            if ("fixed".equals(ancestor.getComputedStyle().position)) break;
        }
        Position portOrigin = Position.ZERO;
        Size portSize;
        if (scroller == null) {
            LayoutNode root = element.root();
            Size viewport = element.viewport();
            portSize = root == null ? viewport : new Size(
                    Math.max(0, viewport.width() - root.gutter(false)),
                    Math.max(0, viewport.height() - root.gutter(true)));
        } else {
            Box box = Box.of(scroller);
            Position origin = Positioning.forRender(scroller, offsets, false);
            portOrigin = new Position(origin.x + box.getMarginLeft() + box.getBorderLeft(),
                    origin.y + box.getMarginTop() + box.getBorderTop());
            Size content = box.innerSize();
            portSize = new Size(content.width() + box.getPaddingHorizontal(), content.height() + box.getPaddingVertical());
        }

        Box containingBox = Box.of(containingBlock);
        Position containerOrigin = Positioning.forRender(containingBlock, offsets, false);
        double x = containerOrigin.x + containingBox.getMarginLeft() - containingBlock.getScrollLeft();
        double y = containerOrigin.y + containingBox.getMarginTop() - containingBlock.getScrollTop();
        Size content = containingBox.innerSize();
        Layout.ContainingArea area = containingBlock == parent && containingBlock != scroller
                && parent.getComputedStyle().isGridDisplay()
                ? GridLayout.inFlowArea(element, parent) : null;
        if (area == null) {
            double width = content.width();
            double height = content.height();
            if (containingBlock == scroller) {
                Size scroll = scroller.scrollContent();
                width = Math.max(width, scroll.width());
                height = Math.max(height, scroll.height());
            }
            area = new Layout.ContainingArea(containingBox.offset("left"), containingBox.offset("top"), width, height);
        }

        Position normal = Positioning.forRender(element, offsets, true);
        Box box = Box.of(element);
        Size size = box.elementSize();
        return new Position(
                offsetAxis(normal.x + box.getMarginLeft(), size.width(), box.getMarginLeft(), box.getMarginRight(),
                        x + area.x(), area.width(), portOrigin.x, portSize.width(),
                        inset(style.left, portSize.width()), inset(style.right, portSize.width()),
                        "rtl".equals(containingBlock.getComputedStyle().direction)),
                offsetAxis(normal.y + box.getMarginTop(), size.height(), box.getMarginTop(), box.getMarginBottom(),
                        y + area.y(), area.height(), portOrigin.y, portSize.height(),
                        inset(style.top, portSize.height()), inset(style.bottom, portSize.height()), false));
    }

    private static boolean scrollable(Overflow value) {
        return value == Overflow.AUTO || value == Overflow.SCROLL || value == Overflow.HIDDEN;
    }

    private static Double inset(Dimension token, double extent) {
        return Positioning.isSet(token) ? Sizing.resolveLength(token, extent, 0) : null;
    }

    public static double offsetAxis(double origin, double size, double marginStart, double marginEnd,
                             double containerStart, double containerSize, double portStart, double portSize,
                             Double start, Double end, boolean reverse) {
        if (start == null && end == null) return 0;
        double innerStart = start == null ? 0 : start;
        double innerEnd = end == null ? 0 : end;
        double deficit = size - (portSize - innerStart - innerEnd);
        if (deficit > 0) {
            if (reverse) innerStart -= deficit;
            else innerEnd -= deficit;
        }
        double shift = 0;
        if (start != null) shift = Math.max(0, portStart + innerStart - origin);
        if (end != null) shift = Math.min(shift, portStart + portSize - innerEnd - origin - size);
        if (shift > 0) {
            double room = containerStart + containerSize - origin - size;
            return Math.min(shift, Math.max(0, room - marginEnd));
        }
        if (shift < 0) {
            double room = origin - containerStart;
            return Math.max(shift, -Math.max(0, room - marginStart));
        }
        return 0;
    }
}
