package com.sighs.apricitylayout.value;


import com.sighs.apricitylayout.api.style.BoxSizing;
import com.sighs.apricitylayout.api.style.FlexStyle;
import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.api.style.WritingMode;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.tree.LayoutNode;

import java.util.List;
import java.util.Locale;

/**
 * Per-node resolved layout keywords. All dimensions stay relative until layout.
 */
public final class FlowStyle {
    public final LayoutStyle style;
    public final String display, position, cssFloat, clear, flexDirection, flexWrap, alignContent, alignItems,
            alignSelf, justifyContent, justifyItems, justifySelf, gridAutoFlow, direction;
    public final boolean alignToBaseline;
    public final Dimension width, height, minWidth, minHeight, maxWidth, maxHeight, flexBasis, left, top, right, bottom, rowGap, columnGap;
    public final boolean hasFlexBasis;
    public final double flexGrow, flexShrink;
    public final int order;
    public final Double aspectRatio;
    public final GridTemplate template;
    public final List<GridTemplate.GridTrack> gridAutoRows, gridAutoColumns;
    public final GridTemplate.GridLine gridColumnStart, gridColumnEnd, gridRowStart, gridRowEnd;

    public FlowStyle(LayoutNode node, LayoutStyle s) {
        style = s;
        display = keyword(s.display());
        position = keyword(s.position());
        cssFloat = keyword(s.floatType());
        clear = keyword(s.clearType());
        direction = keyword(s.direction());
        FlexStyle f = s.flex();
        flexDirection = keyword(f.direction());
        flexWrap = keyword(f.wrap());
        boolean grid = isGridDisplay();
        alignContent = s.alignContent() != null ? s.alignContent().keyword() : (grid ? s.grid().alignContent() : f.alignContent()).keyword();
        justifyContent = s.justifyContent() != null ? s.justifyContent().keyword() : (grid ? s.grid().justifyContent() : f.justifyContent()).keyword();
        alignItems = s.alignItems() != null ? s.alignItems().keyword() : f.alignItems().keyword();
        alignSelf = s.alignSelf().keyword();
        justifyItems = s.justifyItems().keyword();
        justifySelf = s.justifySelf().keyword();
        gridAutoFlow = keyword(s.gridAutoFlow()).replace('-', ' ');
        alignToBaseline = s.alignToBaseline();
        aspectRatio = s.aspectRatio();
        flexGrow = f.grow();
        flexShrink = f.shrink();
        order = f.order();
        hasFlexBasis = !f.basis().isAuto() || s.contentBasis();
        flexBasis = new Dimension(f.basis(), node);
        left = new Dimension(s.inset().left(), node);
        top = new Dimension(s.inset().top(), node);
        right = new Dimension(s.inset().right(), node);
        bottom = new Dimension(s.inset().bottom(), node);
        rowGap = new Dimension(grid ? s.grid().rowGap() : f.rowGap(), node);
        columnGap = new Dimension(grid ? s.grid().columnGap() : f.columnGap(), node);
        template = s.template() == null ? new GridTemplate(s.grid()) : s.template();
        gridAutoRows = template.implicit(false);
        gridAutoColumns = template.implicit(true);
        gridColumnStart = template.line(true, false);
        gridColumnEnd = template.line(true, true);
        gridRowStart = template.line(false, false);
        gridRowEnd = template.line(false, true);
        width = new Dimension(s.width(), node);
        height = new Dimension(s.height(), node);
        minWidth = new Dimension(s.minWidth(), node);
        minHeight = new Dimension(s.minHeight(), node);
        maxWidth = new Dimension(s.maxWidth(), node);
        maxHeight = new Dimension(s.maxHeight(), node);
    }

    private static String keyword(Enum<?> v) {
        return v.name().toLowerCase(Locale.ROOT).replace('_', '-');
    }

    public boolean isGridDisplay() {
        return Layout.isGridDisplay(display);
    }

    public boolean inlineAxis(boolean horizontal) {
        return horizontal == (style.writingMode() == WritingMode.HORIZONTAL_TB);
    }

    public boolean reversedAxis(boolean horizontal) {
        return inlineAxis(horizontal) ? "rtl".equals(direction) : style.writingMode() == WritingMode.VERTICAL_RL;
    }

    public boolean isFlexDisplay() {
        return Layout.isFlexDisplay(display);
    }

    public boolean isBorderBox() {
        return style.boxSizing() == BoxSizing.BORDER_BOX;
    }

    public boolean isInFlow() {
        return !"none".equals(display) && !"absolute".equals(position) && !"fixed".equals(position);
    }

    public Overflow overflowX() {
        return style.overflowX();
    }

    public Overflow overflowY() {
        return style.overflowY();
    }

    public Dimension widthLength() {
        return width;
    }

    public Dimension heightLength() {
        return height;
    }

    public boolean dependsOnParentHeight() {
        return height.dependsOnPercentage() || minHeight.dependsOnPercentage() || maxHeight.dependsOnPercentage();
    }

    public Dimension minWidthLength() {
        return minWidth;
    }

    public Dimension minHeightLength() {
        return minHeight;
    }

    public Dimension maxWidthLength() {
        return maxWidth;
    }

    public Dimension maxHeightLength() {
        return maxHeight;
    }

    public Dimension flexBasisLength() {
        return flexBasis;
    }
}
