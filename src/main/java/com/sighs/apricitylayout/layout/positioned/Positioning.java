package com.sighs.apricitylayout.layout.positioned;


import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.Dimension;
import com.sighs.apricitylayout.value.FlowStyle;

import java.util.IdentityHashMap;
import java.util.Locale;

public final class Positioning {
    private Positioning() {}

    public static Position getOffset(LayoutNode element) {
        if (element == null) return Position.ZERO;

        Position cache = element.position.get();
        if (cache != null) return cache;

        FlowStyle style = element.getComputedStyle();
        Position resultPosition = Position.ZERO;
        LayoutNode parent = element.parent();
        String positionType = style.position == null ? "static" : style.position;

        // 基础流式位置（absolute/fixed 不参与常规流布局）
        if (!"absolute".equals(positionType) && !"fixed".equals(positionType) && parent != null) {
            resultPosition = Layout.computeChildPosition(element, parent, parent.children());
        }

        // relative: 在原流位置上偏移
        if ("relative".equals(positionType)) {
            resultPosition = resultPosition.add(resolveRelativeShift(element));
        }

        // absolute/fixed: 以 containing block 进行偏移定位
        if ("absolute".equals(positionType) || "fixed".equals(positionType)) {
            resultPosition = "fixed".equals(positionType)
                    ? FixedLayout.offset(element) : AbsoluteLayout.offset(element);
        }

        element.position.set(resultPosition);
        return resultPosition;
    }

    /**
     * Visual border-box origin in document coordinates, before CSS transforms.
     */
    public static Position of(LayoutNode element) {
        if (element == null) return Position.ZERO;
        Position origin = forRender(element);
        Box box = Box.of(element);
        return new Position(origin.x + box.getMarginLeft(), origin.y + box.getMarginTop());
    }

    /**
     * Resolves the element's layout origin in the coordinate space used by painting.
     * A descendant enters each participating ancestor through that ancestor's rendered
     * border-box origin, so its margin must be crossed once. An absolutely positioned
     * element bypasses ancestors between itself and its containing block; their margins
     * must not leak back into the paint position.
     */
    public static Position forRender(LayoutNode element) {
        return forRender(element, null, false);
    }

    static Position forRender(LayoutNode element, IdentityHashMap<LayoutNode, Position> sticky, boolean skipOwnSticky) {
        if (element == null) return Position.ZERO;
        double x = 0.0;
        double y = 0.0;
        boolean skippingMargins = false;
        LayoutNode resumeMarginAt = null;
        for (LayoutNode e : element.route()) {
            Position offset = Positioning.getOffset(e);
            x += offset.x;
            y += offset.y;
            if (e != element) {
                boolean crossesMargin = !skippingMargins || e == resumeMarginAt;
                if (crossesMargin) {
                    Box box = Box.of(e);
                    x += box.getMarginLeft();
                    y += box.getMarginTop();
                }
                if (skippingMargins && e == resumeMarginAt) {
                    skippingMargins = false;
                    resumeMarginAt = null;
                }
                x -= e.getScrollLeft();
                y -= e.getScrollTop();
            }
            if ((!skippingMargins || e == resumeMarginAt) && !(skipOwnSticky && e == element)
                    && StickyLayout.hasInsets(e)) {
                if (sticky == null) sticky = new IdentityHashMap<>();
                Position shift = sticky.get(e);
                if (shift == null) {
                    shift = StickyLayout.offset(e, sticky);
                    sticky.put(e, shift);
                }
                x += shift.x;
                y += shift.y;
            }
            if ("absolute".equals(e.getComputedStyle().position)) {
                skippingMargins = true;
                resumeMarginAt = findContainingBlock(e);
            }
            if ("fixed".equals(e.getComputedStyle().position)) break;
        }
        return x == 0.0 && y == 0.0 ? Position.ZERO : new Position(x, y);
    }

    static boolean isSet(Dimension value) {
        return !value.auto();
    }

    private static Position resolveRelativeShift(LayoutNode element) {
        FlowStyle style = element.getComputedStyle();
        double basisW = Sizing.getScaleWidth(element);
        double basisH = Sizing.getScaleHeight(element);
        double left = isSet(style.left) ? Sizing.resolveLength(style.left, basisW, 0) : 0;
        double right = isSet(style.right) ? Sizing.resolveLength(style.right, basisW, 0) : 0;
        double top = isSet(style.top) ? Sizing.resolveLength(style.top, basisH, 0) : 0;
        double bottom = isSet(style.bottom) ? Sizing.resolveLength(style.bottom, basisH, 0) : 0;
        return new Position(left - right, top - bottom);
    }

    /**
     * CSS2 §10.1：absolute 的包含块是最近的 position ≠ static 的祖先
     * （relative/absolute/fixed）的 padding box；没有这样的祖先时返回 null，
     * 表示使用初始包含块（文档视口，随内容滚动，区别于 fixed）。
     */
    public static LayoutNode findContainingBlock(LayoutNode element) {
        if (element != null && "fixed".equals(element.getComputedStyle().position)) return null;
        for (LayoutNode e = element == null ? null : element.parent(); e != null; e = e.parent()) {
            String position = e.getComputedStyle().position;
            if (position == null) continue;
            String value = position.trim().toLowerCase(Locale.ROOT);
            if (!value.isEmpty() && !"static".equals(value) && !"unset".equals(value)) return e;
        }
        return null;
    }
}
