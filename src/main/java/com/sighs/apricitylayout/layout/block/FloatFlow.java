package com.sighs.apricitylayout.layout.block;


import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.FlowStyle;

/**
 * Margin-box exclusions in the coordinates of one normal-flow content box.
 */
public final class FloatFlow {
    public static boolean floats(LayoutNode element) {
        FlowStyle style = element.getComputedStyle();
        if (!style.isInFlow() || "none".equals(style.cssFloat)) return false;
        LayoutNode parent = element.parent();
        if (parent == null) return false;
        FlowStyle container = parent.getComputedStyle();
        return !container.isFlexDisplay() && !container.isGridDisplay();
    }

    static boolean isolates(LayoutNode element) {
        FlowStyle style = element.getComputedStyle();
        String display = style.display;
        LayoutNode parent = element.parent();
        return parent == null || floats(element) || !style.isInFlow()
                || "flow-root".equals(display) || "inline-block".equals(display)
                || style.isFlexDisplay() || style.isGridDisplay()
                || style.style.display().isTableStructure() || "table-cell".equals(display)
                || scrollable(style.overflowX()) || scrollable(style.overflowY())
                || Layout.isReplacedElement(element) || element.isScrollContainer()
                || parent.getComputedStyle().isFlexDisplay() || parent.getComputedStyle().isGridDisplay();
    }

    private static boolean scrollable(Overflow overflow) {
        return overflow != Overflow.VISIBLE && overflow != Overflow.CLIP;
    }
}
