package com.sighs.apricitylayout.layout;


import com.sighs.apricitylayout.api.style.Alignment;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineLayoutResult.DirectTextLayout;
import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.layout.block.NormalFlow;
import com.sighs.apricitylayout.layout.flex.FlexLayout;
import com.sighs.apricitylayout.layout.grid.GridLayout;
import com.sighs.apricitylayout.layout.table.TableLayout;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.FlowStyle;

import java.util.List;

public final class Layout {
    public static Display usedDisplay(LayoutNode element) {
        FlowStyle style = element.getComputedStyle();
        Display display = style.style.display();
        LayoutNode parent = element.parent();
        if (parent != null && style.isInFlow() && "none".equals(style.cssFloat)
                && !parent.getComputedStyle().isFlexDisplay() && !parent.getComputedStyle().isGridDisplay()) {
            return display;
        }
        switch (display) {
            case INLINE: return Display.BLOCK;
            case INLINE_BLOCK: return Display.FLOW_ROOT;
            case INLINE_FLEX: return Display.FLEX;
            case INLINE_GRID: return Display.GRID;
            default: return display;
        }
    }

    /** Distance from the border box's logical block start to the requested baseline. */
    public static double baseline(LayoutNode element, Size size, boolean last, boolean horizontal) {
        FlowStyle style = element.getComputedStyle();
        double extent = horizontal ? size.height() : size.width();
        if (style.inlineAxis(true) != horizontal) return horizontal ? extent : extent / 2;
        if (style.isFlexDisplay()) return FlexLayout.baseline(element, size, last);
        if (style.isGridDisplay()) return GridLayout.baseline(element, size, last);
        Box box = Box.of(element);
        double start = box.offset(horizontal ? "top" : style.reversedAxis(true) ? "right" : "left");
        InlineContent text = element.inlineContent();
        if (horizontal && text != null && !InlineContent.blank(text.content)) {
            double width = Sizing.innerWidth(element, size.width() - box.getBorderHorizontal() - box.getPaddingHorizontal());
            double preceding = last ? Math.max(0, text.measuredHeight(text.wrapAtWidth(width)) - text.lineHeight) : 0;
            return start + text.baseline() + preceding;
        }
        for (LayoutNode child : element.children()) {
            FlowStyle childStyle = child.getComputedStyle();
            if (!childStyle.isInFlow()) continue;
            if (!childStyle.display.startsWith("inline")) {
                if (horizontal && !InlineContent.blank(child.textContent())) {
                    return start + Box.of(child).getMarginTop() + baseline(child, Sizing.natural(child), last, true);
                }
                break;
            }
            Size natural = Sizing.natural(child);
            Box childBox = Box.of(child);
            return start + (horizontal ? natural.height() + childBox.getMarginVertical()
                    : (natural.width() + childBox.getMarginHorizontal()) / 2);
        }
        return horizontal ? extent : extent / 2;
    }

    static Size resolveAssignedSize(LayoutNode element) {
        if (Sizing.isNaturalMeasurementContext()) return null;
        Size gridSize = GridLayout.resolveAssignedSize(element);
        if (gridSize != null && element.parent() != null
                && element.parent().getComputedStyle().isGridDisplay()
                && element.getComputedStyle().isInFlow()) return gridSize;
        return TableLayout.resolveAssignedSize(element);
    }

    public static Double assignedTextContentWidth(LayoutNode element) {
        if (Sizing.isNaturalMeasurementContext() || !"table-cell".equals(element.getComputedStyle().display))
            return null;
        Size assigned = TableLayout.resolveAssignedSize(element);
        if (assigned == null) return null;
        Box box = Box.of(element);
        return Sizing.innerWidth(element, assigned.width() - box.getBorderHorizontal() - box.getPaddingHorizontal());
    }

    static ItemSize resolveItemSize(LayoutNode element, Box box, double width, double height,
                                    boolean widthAuto, boolean heightAuto, double horizontalBox,
                                    double verticalBox, Double parentHeight, boolean allowAssignment) {
        LayoutNode parent = element.parent();
        if (parent != null && element.getComputedStyle().isInFlow() && parent.getComputedStyle().isFlexDisplay()) {
            return FlexLayout.resolveItemUsedSize(element, box, width, height, widthAuto, heightAuto,
                    horizontalBox, verticalBox, parentHeight, allowAssignment);
        }
        return new ItemSize(width, height, false, false, false);
    }

    static boolean usesContentBasedAutoWidth(LayoutNode element, boolean allowAssignment) {
        return FlexLayout.usesContentBasedAutoWidth(element, allowAssignment);
    }

    static boolean indefiniteFlexHeight(LayoutNode item) {
        LayoutNode container = item.parent();
        if (container == null || !container.getComputedStyle().isFlexDisplay()) return false;
        FlowStyle style = item.getComputedStyle();
        FlowStyle flex = container.getComputedStyle();
        return style.height.auto() && style.inlineAxis(true) && flex.inlineAxis(true) && style.flexBasisLength().auto()
                && flex.height.auto() && flex.minHeight.hasNumber() && !Sizing.hasInsetResolvedSize(container, false)
                && FlexLayout.of(container).flexDirection.contains("column");
    }

    static boolean stretchesAutoWidth(LayoutNode element) {
        LayoutNode parent = element.parent();
        return parent != null && parent.getComputedStyle().isFlexDisplay()
                && FlexLayout.of(parent).flexDirection.contains("column") && FlexLayout.shouldStretchCrossAxis(element, parent);
    }

    static double autoContentHeightAtWidth(LayoutNode element, double width, double fallback) {
        if (element.getComputedStyle().isFlexDisplay()) {
            double gutter = element.gutter(true);
            return FlexLayout.autoContentHeightAtWidth(element, Sizing.innerWidth(element, width), fallback - gutter) + gutter;
        }
        return fallback;
    }

    static Size constrainedContentSize(LayoutNode element, double width) {
        return "table".equals(element.getComputedStyle().display) ? TableLayout.contentAtWidth(element, width) : null;
    }

    public static ContainingArea containingArea(LayoutNode element, LayoutNode containingBlock) {
        return GridLayout.absoluteArea(element, containingBlock);
    }

    public static double textOffset(LayoutNode node, boolean horizontal, double space, Alignment textAlign) {
        if (node != null && node.getComputedStyle().isFlexDisplay()) {
            FlowStyle style = node.getComputedStyle();
            boolean main = horizontal != style.flexDirection.contains("column");
            String align = main ? style.justifyContent : style.alignItems;
            if ("center".equals(align)) return space / 2;
            if ("flex-end".equals(align) || "end".equals(align)) return space;
        }
        if (!horizontal) return 0;
        if (textAlign == Alignment.CENTER) return space / 2;
        return textAlign == Alignment.RIGHT ? space : 0;
    }

    public static List<DirectTextLayout> computeDirectTextLayouts(LayoutNode element) {
        return element.getComputedStyle().isGridDisplay()
                ? GridLayout.computeDirectTextLayouts(element) : FlexLayout.computeDirectTextLayouts(element);
    }

    public static InlineContent directText(LayoutNode parent, String content) {
        return parent.inlineContent().direct(content);
    }

    public static Position computeChildPosition(LayoutNode element, LayoutNode parent, List<LayoutNode> siblings) {
        if (parent == null) return Position.ZERO;
        FlowStyle parentStyle = parent.getComputedStyle();
        if (parentStyle.style.display().isTableStructure()) {
            return TableLayout.computeChildPosition(element, parent);
        }
        if (parentStyle.isGridDisplay()) {
            return GridLayout.computeChildPosition(element, parent, siblings);
        }
        if (parentStyle.isFlexDisplay()) {
            return FlexLayout.computeChildPosition(element, parent, siblings);
        }
        return NormalFlow.computeChildPosition(element, parent, siblings);
    }

    public static Size computeContentSize(LayoutNode element) {
        if (element == null) return Size.ZERO;
        FlowStyle style = element.getComputedStyle();
        if (style.style.display().isTableStructure()) return TableLayout.computeContentSize(element);
        if (style.isGridDisplay()) {
            return GridLayout.computeContentSize(element);
        }
        if (style.isFlexDisplay()) {
            return FlexLayout.computeContentSize(element);
        }
        return NormalFlow.computeContentSize(element);
    }

    public static boolean isFlexDisplay(String display) {
        if (display == null) return false;
        String value = display.trim().toLowerCase();
        return "flex".equals(value) || "inline-flex".equals(value);
    }

    public static boolean isGridDisplay(String display) {
        if (display == null) return false;
        String value = display.trim().toLowerCase();
        return "grid".equals(value) || "inline-grid".equals(value);
    }

    public static boolean isReplacedElement(LayoutNode element) {
        return element != null && element.replaced();
    }

    public static boolean isInFlow(FlowStyle style) {
        if (style == null) return false;
        return style.isInFlow();
    }

    public static final class ContainingArea {
        final double x;
        final double y;
        final double width;
        final double height;

        public ContainingArea(double x, double y, double width, double height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public double width() {
            return width;
        }

        public double height() {
            return height;
        }

    }

    public static final class ItemSize {
        final double contentWidth;
        final double contentHeight;
        final boolean mainSizeAssigned;
        final boolean crossSizeStretched;
        final boolean verticalMainAxis;

        public ItemSize(double contentWidth, double contentHeight, boolean mainSizeAssigned,
                 boolean crossSizeStretched, boolean verticalMainAxis) {
            this.contentWidth = contentWidth;
            this.contentHeight = contentHeight;
            this.mainSizeAssigned = mainSizeAssigned;
            this.crossSizeStretched = crossSizeStretched;
            this.verticalMainAxis = verticalMainAxis;
        }

        public double contentWidth() {
            return contentWidth;
        }

        public double contentHeight() {
            return contentHeight;
        }

        public boolean mainSizeAssigned() {
            return mainSizeAssigned;
        }

        public boolean crossSizeStretched() {
            return crossSizeStretched;
        }

        public boolean verticalMainAxis() {
            return verticalMainAxis;
        }

    }
}
