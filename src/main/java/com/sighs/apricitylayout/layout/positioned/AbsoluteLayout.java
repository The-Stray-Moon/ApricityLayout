package com.sighs.apricitylayout.layout.positioned;


import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.layout.block.NormalFlow;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.FlowStyle;

final class AbsoluteLayout {
    private AbsoluteLayout() {}

    /**
     * 包含块原点在父元素坐标系中的偏移：沿父链向上，逐个减去各级祖先相对
     * 其父元素 border-box 原点的偏移，直到（不含）包含块祖先。cb 为 null
     * 时一直减到顶层元素，得到相对文档原点的偏移。最终文档坐标中这些中间
     * 偏移会在 Positioning.of 累加时重新加回并相互抵消。
     */
    private static Position containingBlockShift(LayoutNode element, LayoutNode cb) {
        double x = 0;
        double y = 0;
        for (LayoutNode e = element.parent(); e != null && e != cb; e = e.parent()) {
            Position offset = Positioning.getOffset(e);
            x -= offset.x;
            y -= offset.y;
        }
        return new Position(x, y);
    }

    static Position offset(LayoutNode element) {
        Size selfSize = Sizing.box(element);
        double containerW, containerH, originX, originY;
        LayoutNode containingBlock = Positioning.findContainingBlock(element);
        if (containingBlock != null) {
            Box cbBox = Box.of(containingBlock);
            Size client = cbBox.metrics().clientSize();
            containerW = client.width();
            containerH = client.height();
            Position shift = containingBlockShift(element, containingBlock);
            originX = cbBox.getBorderLeft() + containingBlock.gutters().left() + shift.x;
            originY = cbBox.getBorderTop() + containingBlock.gutters().top() + shift.y;
            Layout.ContainingArea area = Layout.containingArea(element, containingBlock);
            if (area != null) {
                containerW = area.width();
                containerH = area.height();
                originX = area.x() + shift.x;
                originY = area.y() + shift.y;
            }
        } else {
            // 初始包含块：文档视口（随内容滚动，区别于 fixed）
            Layout.ContainingArea window = Positioning.viewport(element);
            containerW = window.width();
            containerH = window.height();
            Position shift = containingBlockShift(element, null);
            originX = window.x() + shift.x;
            originY = window.y() + shift.y;
        }
        return place(element, containingBlock, selfSize, containerW, containerH, originX, originY);
    }

    static Position place(LayoutNode element, LayoutNode cb, Size size, double width, double height, double x, double y) {
        FlowStyle style = element.getComputedStyle();
        LayoutNode parent = element.parent();
        boolean staticX = style.left.auto() && style.right.auto();
        boolean staticY = style.top.auto() && style.bottom.auto();
        Position anchor = Position.ZERO;
        if ((staticX || staticY) && parent != null) {
            FlowStyle container = parent.getComputedStyle();
            if (container.isFlexDisplay() || container.isGridDisplay()) {
                boolean gridArea = container.isGridDisplay() && cb == parent;
                double startX = x, startY = y, spanX = width, spanY = height;
                if (!gridArea) {
                    Box box = Box.of(parent);
                    Size inner = box.innerSize();
                    Position shift = staticOrigin(element, cb);
                    startX = shift.x + box.offset("left");
                    startY = shift.y + box.offset("top");
                    spanX = inner.width();
                    spanY = inner.height();
                }
                anchor = new Position(
                        staticX ? alignStatic(element, cb, true, startX, spanX, size.width(), x, width) : 0,
                        staticY ? alignStatic(element, cb, false, startY, spanY, size.height(), y, height) : 0);
            } else if ("block".equals(style.display) || style.isGridDisplay() || style.isFlexDisplay()) {
                anchor = NormalFlow.computeStaticBlockPosition(element).add(staticOrigin(element, cb));
                boolean horizontal = container.inlineAxis(true);
                if (horizontal ? staticX : staticY) {
                    Size inner = Box.of(parent).innerSize();
                    double free = horizontal ? inner.width() - size.width() : inner.height() - size.height();
                    String align = "auto".equals(style.justifySelf) ? container.justifyItems : style.justifySelf;
                    double offset = alignedOffset(align, free, container.reversedAxis(horizontal), false, style.reversedAxis(horizontal));
                    anchor = horizontal ? new Position(anchor.x + offset, anchor.y) : new Position(anchor.x, anchor.y + offset);
                }
            } else anchor = new Position(x, y);
        }
        return new Position(staticX ? anchor.x : insetOffset(element, cb, true, width, size.width()) + x,
                staticY ? anchor.y : insetOffset(element, cb, false, height, size.height()) + y);
    }

    // forRender skips margins between an absolute descendant and its containing
    // block. A static axis still starts at the actual parent border box.
    private static Position staticOrigin(LayoutNode element, LayoutNode cb) {
        if ("fixed".equals(element.getComputedStyle().position)) return Positioning.of(element.parent());
        double x = 0, y = 0;
        for (LayoutNode node = element.parent(); node != cb; node = node.parent()) {
            Box box = Box.of(node);
            x += box.getMarginLeft();
            y += box.getMarginTop();
        }
        return new Position(x, y);
    }

    private static double alignStatic(LayoutNode element, LayoutNode cb, boolean horizontal, double start, double span,
                                      double size, double origin, double extent) {
        FlowStyle container = element.parent().getComputedStyle();
        FlowStyle style = element.getComputedStyle();
        boolean inline = container.inlineAxis(horizontal);
        boolean flex = container.isFlexDisplay();
        boolean main = flex && inline == container.flexDirection.startsWith("row");
        boolean reverse = container.reversedAxis(horizontal);
        boolean flip = main ? container.flexDirection.endsWith("reverse") : flex && "wrap-reverse".equals(container.flexWrap);
        String align;
        if (main) align = container.justifyContent;
        else if (flex || !inline) align = "auto".equals(style.alignSelf) ? container.alignItems : style.alignSelf;
        else align = "auto".equals(style.justifySelf) ? container.justifyItems : style.justifySelf;
        double free = span - size;
        double result = start + alignedOffset(align, free, reverse, flip, style.reversedAxis(horizontal));
        FlowStyle basis = cb == null ? null : cb.getComputedStyle();
        boolean orthogonal = basis != null && basis.inlineAxis(horizontal) != inline;
        boolean safe = align.startsWith("safe ");
        if (orthogonal && flex) safe = main && style.alignSelf.startsWith("safe ");
        if (!safe) return result;

        // Auto insets leave a symmetric interval about a centered static
        // position. An edge anchor leaves only the space on its inward side.
        boolean fromEnd = basis == null ? reverse : basis.reversedAxis(horizontal);
        double end = origin + extent;
        if (align.endsWith("center")) {
            double center = start + span / 2;
            double radius = Math.min(center - origin, end - center);
            if (size > 2 * radius) return fromEnd ? center + radius - size : center - radius;
        } else if (fromEnd && result + size > end) return end - size;
        else if (!fromEnd && result < origin) return origin;
        return result;
    }

    private static double alignedOffset(String align, double free, boolean reverse, boolean flip, boolean selfReverse) {
        int space = align.indexOf(' ');
        if (align.startsWith("safe ") || align.startsWith("unsafe ")) align = align.substring(space + 1);
        switch (align) {
            case "space-around":
            case "space-evenly": return Math.max(0, free) / 2;
            case "center": return free / 2;
            case "left": case "top": return 0;
            case "right": case "bottom": return free;
            case "self-start": return selfReverse ? free : 0;
            case "self-end": return selfReverse ? 0 : free;
            case "end": case "last baseline": return reverse ? 0 : free;
            case "start": return reverse ? free : 0;
            case "flex-end": return reverse != flip ? 0 : free;
            default: return reverse != flip ? free : 0;
        }
    }

    private static double insetOffset(LayoutNode element, LayoutNode cb, boolean horizontal, double extent, double size) {
        FlowStyle style = element.getComputedStyle();
        boolean before = !(horizontal ? style.left : style.top).auto();
        boolean after = !(horizontal ? style.right : style.bottom).auto();
        double start = Sizing.resolveLength(horizontal ? style.left : style.top, extent, 0);
        double end = extent - size - Sizing.resolveLength(horizontal ? style.right : style.bottom, extent, 0);
        if (!before) return end;
        if (!after) return start;
        Box box = Box.of(element);
        boolean autoStart = box.isMarginAuto(horizontal ? "left" : "top");
        boolean autoEnd = box.isMarginAuto(horizontal ? "right" : "bottom");
        FlowStyle container = cb == null ? null : cb.getComputedStyle();
        boolean reverse = container != null && container.reversedAxis(horizontal);
        if (autoStart && autoEnd) {
            if (end < start && horizontal) return reverse ? end : start;
            return (start + end) / 2;
        }
        if (autoStart) return end;
        if (autoEnd) return start;
        boolean inline = container == null ? horizontal : container.inlineAxis(horizontal);
        String alignment = inline ? style.justifySelf : style.alignSelf;
        if (alignment.startsWith("safe ") && end < start) return reverse ? end : start;
        double result = start + alignedOffset(alignment, end - start, reverse, false, style.reversedAxis(horizontal));
        if (cb != null && (cb.isScrollContainer() || container.overflowX() == Overflow.SCROLL || container.overflowY() == Overflow.SCROLL)
                && !alignment.startsWith("unsafe ")
                && !"auto".equals(alignment) && !"normal".equals(alignment)) {
            return reverse ? Math.min(extent - size, Math.max(0, result)) : Math.max(0, Math.min(extent - size, result));
        }
        return result;
    }
}
