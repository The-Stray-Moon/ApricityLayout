package com.sighs.apricitylayout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.geometry.Borders;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.style.*;
import com.sighs.apricitylayout.api.style.GridTemplate.GridLine;
import org.junit.jupiter.api.Test;

import static com.sighs.apricitylayout.api.style.GridTemplate.AxisTemplate.tracks;
import static com.sighs.apricitylayout.api.style.GridTemplate.GridTrack.fixed;
import static com.sighs.apricitylayout.api.style.Length.*;
import static org.junit.jupiter.api.Assertions.*;

class PositionedLayoutTest {
    private final LayoutTree<String> tree = new LayoutTree<>();
    private final NodeId root = tree.createNode("root");

    private NodeId child(NodeId parent, LayoutStyle.Builder style) {
        NodeId node = tree.createNode("box");
        tree.setStyle(node, style.build());
        tree.appendChild(parent, node);
        return node;
    }

    private void layout() {
        tree.compute(root, LayoutConstraints.exact(900, 600), LayoutEnvironment.of(900, 600));
    }

    private static LayoutStyle.Builder box(int width, int height) {
        return LayoutStyle.builder().width(px(width)).height(px(height));
    }

    private void check(NodeId node, double x, double y, double w, double h) {
        Rect rect = tree.getLayout(node).borderBox();
        assertArrayEquals(new double[]{x, y, w, h},
                new double[]{rect.x(), rect.y(), rect.width(), rect.height()}, 1e-7, rect.toString());
    }

    private static GridLine line(int value) {
        return value == 0 ? GridTemplate.AUTO_LINE : new GridLine(false, value, null, false);
    }

    private static GridTemplate lines(int column, int columnEnd, int row, int rowEnd) {
        return GridTemplate.builder().columnLines(line(column), line(columnEnd))
                .rowLines(line(row), line(rowEnd)).build();
    }

    private static LayoutStyle.Builder fill() {
        return LayoutStyle.builder().position(PositionType.ABSOLUTE).width(percent(100)).height(percent(100));
    }

    @Test void flexStaticPositionUsesMarginBoxAndIgnoresFlowSiblings() {
        NodeId flex = child(root, box(200, 100).display(Display.FLEX).position(PositionType.RELATIVE)
                .border(new Borders(Edges.all(px(5)))).justifyContent(Alignment.FLEX_END));
        child(flex, box(80, 50));
        NodeId badge = child(flex, box(30, 40).position(PositionType.ABSOLUTE).margin(Edges.all(px(20))));
        layout();
        check(badge, 155, 25, 30, 40);
    }

    @Test void flexUsesOuterContainingBlockOnlyForTheExplicitAxisAndSize() {
        tree.setStyle(root, LayoutStyle.builder().position(PositionType.RELATIVE).build());
        NodeId header = child(root, box(100, 10));
        NodeId flex = child(root, box(200, 100).display(Display.FLEX).padding(Edges.all(px(10)))
                .margin(Edges.all(px(7))).alignItems(Alignment.CENTER).justifyContent(Alignment.END));
        NodeId child = child(flex, LayoutStyle.builder().width(percent(10)).height(px(20))
                .position(PositionType.ABSOLUTE).inset(new Insets(auto(), auto(), auto(), percent(5))));
        layout();
        check(child, 45, 67, 90, 20);
        tree.setStyle(header, box(100, 30).build());
        layout();
        check(child, 45, 87, 90, 20);
        tree.markSubtreeDirty(root);
        layout();
        check(child, 45, 87, 90, 20);
    }

    @Test void flexReverseAndSafeOverflowUseTheCorrectEdges() {
        NodeId flex = child(root, box(100, 60).display(Display.FLEX).position(PositionType.RELATIVE)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN_REVERSE).build())
                .justifyContent(Alignment.FLEX_START).alignItems(Alignment.CENTER));
        NodeId centered = child(flex, box(20, 10).position(PositionType.ABSOLUTE));
        NodeId large = child(flex, box(120, 10).position(PositionType.ABSOLUTE).alignSelf(Alignment.SAFE_END));
        layout();
        check(centered, 40, 50, 20, 10);
        check(large, 0, 50, 120, 10);
    }

    @Test void gridAutoEdgesReachPaddingAndLinesExcludeOuterGaps() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fixed(px(100)), fixed(px(100))))
                .rows(tracks(fixed(px(50)), fixed(px(50)))).build();
        GridStyle gaps = GridStyle.builder().columnGap(px(50)).rowGap(px(25)).build();
        NodeId grid = child(root, box(800, 200).display(Display.GRID).template(template).grid(gaps).position(PositionType.RELATIVE)
                .padding(Edges.all(px(15))).border(new Borders(Edges.all(px(5)))));
        NodeId whole = child(grid, fill());
        NodeId tail = child(grid, fill().template(lines(2, 0, 2, 9)));
        NodeId span = child(grid, fill().template(lines(1, 3, 2, 3)));
        layout();
        check(whole, 5, 5, 830, 230);
        check(tail, 170, 95, 665, 140);
        check(span, 20, 95, 250, 50);
        assertEquals(250, tree.cachedContainingBlockPaddingBoxWidth(span));
        assertEquals(50, tree.cachedContainingBlockPaddingBoxHeight(span));
    }

    @Test void gridDescendantResolvesPaddingAndInsetsAgainstItsArea() {
        GridTemplate.AxisTemplate axis = tracks(fixed(px(50)), fixed(px(20)));
        GridTemplate template = GridTemplate.builder().columns(axis).rows(axis).build();
        NodeId grid = child(root, box(70, 70).display(Display.GRID).template(template).position(PositionType.RELATIVE));
        NodeId wrapper = child(grid, LayoutStyle.builder().template(lines(2, 3, 2, 3)));
        NodeId badge = child(wrapper, LayoutStyle.builder().position(PositionType.ABSOLUTE)
                .template(lines(1, 1, 1, 1)).padding(Edges.all(percent(100)))
                .inset(new Insets(percent(10), auto(), auto(), percent(20))));
        layout();
        check(badge, 10, 5, 100, 100);
    }

    @Test void staticGridUsesContentAlignmentAndOuterPercentageBasis() {
        tree.setStyle(root, LayoutStyle.builder().position(PositionType.RELATIVE).build());
        NodeId grid = child(root, box(200, 100).display(Display.GRID).margin(Edges.all(px(10)))
                .padding(Edges.all(px(5))).alignItems(Alignment.CENTER));
        NodeId badge = child(grid, LayoutStyle.builder().position(PositionType.ABSOLUTE).template(lines(2, 3, 2, 3))
                .width(percent(10)).height(px(20)).justifySelf(Alignment.END));
        layout();
        check(badge, 125, 55, 90, 20);
    }

    @Test void rtlGridMirrorsLinesAndRecomputesAfterTrackChange() {
        LayoutStyle.Builder gridStyle = box(300, 100).display(Display.GRID).direction(Direction.RTL)
                .padding(new Edges(px(0), px(30), px(0), px(10))).position(PositionType.RELATIVE);
        GridTemplate template = GridTemplate.builder().columns(tracks(fixed(px(100)), fixed(px(50)))).build();
        NodeId grid = child(root, gridStyle.template(template));
        NodeId badge = child(grid, fill().width(percent(50)).template(lines(2, -1, 0, 0)));
        layout();
        check(badge, 185, 0, 25, 100);
        GridTemplate updated = GridTemplate.builder().columns(tracks(fixed(px(40)), fixed(px(80)))).build();
        tree.setStyle(grid, gridStyle.template(updated).build());
        layout();
        check(badge, 230, 0, 40, 100);
        tree.markSubtreeDirty(root);
        layout();
        check(badge, 230, 0, 40, 100);
    }

    @Test void verticalGridMapsColumnsToYAndRowsToX() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fixed(px(20)), fixed(px(40))))
                .rows(tracks(fixed(px(10)), fixed(px(30)))).build();
        NodeId grid = child(root, box(100, 80).display(Display.GRID).template(template)
                .writingMode(WritingMode.VERTICAL_RL).position(PositionType.RELATIVE));
        NodeId child = child(grid, box(10, 10).position(PositionType.ABSOLUTE).template(lines(2, 3, 2, 3))
                .alignSelf(Alignment.CENTER).justifySelf(Alignment.LAST_BASELINE));
        layout();
        check(child, 70, 50, 10, 10);
    }

    @Test void selfAlignmentFitsContentsBeforeSharingAutoMargins() {
        NodeId holder = child(root, box(40, 40).position(PositionType.RELATIVE));
        NodeId aligned = child(holder, LayoutStyle.builder().position(PositionType.ABSOLUTE)
                .alignSelf(Alignment.START).inset(Insets.zero()).margin(Edges.all(auto())));
        child(aligned, box(20, 20));
        NodeId vertical = child(root, box(40, 40).position(PositionType.RELATIVE).writingMode(WritingMode.VERTICAL_RL));
        NodeId orthogonal = child(vertical, LayoutStyle.builder().position(PositionType.ABSOLUTE)
                .alignSelf(Alignment.START).inset(Insets.zero()).margin(Edges.all(auto())));
        child(orthogonal, box(20, 20));
        layout();
        check(aligned, 0, 10, 40, 20);
        check(orthogonal, 10, 40, 20, 40);
    }

    @Test void verticalBlockStartsAtTheRightEdgeOfAStretchedAbsoluteBox() {
        NodeId holder = child(root, box(40, 40).position(PositionType.RELATIVE));
        NodeId aligned = child(holder, LayoutStyle.builder().position(PositionType.ABSOLUTE)
                .writingMode(WritingMode.VERTICAL_RL).alignSelf(Alignment.START)
                .inset(Insets.zero()).margin(Edges.all(auto())));
        NodeId content = child(aligned, box(20, 20).writingMode(WritingMode.VERTICAL_RL));
        layout();
        check(content, 20, 10, 20, 20);
    }

    @Test void stickyItemUsesItsScrollingGridsContentBounds() {
        GridTemplate.AxisTemplate axis = tracks(fixed(px(100)), fixed(px(100)));
        GridTemplate template = GridTemplate.builder().columns(axis).rows(axis).build();
        NodeId grid = child(root, box(200, 200).display(Display.GRID).template(template)
                .overflowX(Overflow.AUTO).overflowY(Overflow.AUTO));
        NodeId sticky = child(grid, box(20, 20).position(PositionType.STICKY)
                .inset(new Insets(px(90), auto(), auto(), px(90))));
        layout();
        check(sticky, 90, 90, 20, 20);
        tree.setStyle(grid, box(200, 200).display(Display.GRID).template(template).build());
        layout();
        check(sticky, 80, 80, 20, 20);
    }

    @Test void absoluteTableFitsAnonymousCell() {
        NodeId holder = child(root, box(40, 40).position(PositionType.RELATIVE));
        NodeId table = child(holder, LayoutStyle.builder().display(Display.TABLE).position(PositionType.ABSOLUTE)
                .inset(Insets.zero()).margin(Edges.all(auto())));
        NodeId content = child(table, box(20, 20));
        layout();
        check(table, 10, 10, 20, 20);
        check(content, 10, 10, 20, 20);
    }

    @Test void opposingInsetsSubtractMarginsAndRespectAutoMargins() {
        NodeId grid = child(root, box(180, 100).display(Display.GRID).position(PositionType.RELATIVE));
        NodeId stretch = child(grid, LayoutStyle.builder().position(PositionType.ABSOLUTE).margin(Edges.all(px(5)))
                .inset(Insets.zero()));
        NodeId center = child(grid, box(20, 10).position(PositionType.ABSOLUTE).margin(Edges.all(auto()))
                .inset(Insets.zero()));
        layout();
        check(stretch, 5, 5, 170, 90);
        check(center, 80, 45, 20, 10);
    }

    @Test void emptyGridCannotAcquireImplicitTracksFromAbsoluteLines() {
        NodeId grid = child(root, box(200, 200).display(Display.GRID).position(PositionType.RELATIVE)
                .padding(Edges.all(px(15))));
        NodeId badge = child(grid, fill().template(lines(2, 3, 2, 3)));
        layout();
        check(badge, 0, 0, 230, 230);
        assertTrue(tree.getGridLayout(grid).columnSizes().isEmpty());
    }

    @Test void parentAndGridShareTheirCollapsedTopMargin() {
        NodeId outer = child(root, box(500, 400).position(PositionType.RELATIVE));
        NodeId grid = child(outer, box(300, 200).display(Display.GRID).padding(Edges.all(px(5)))
                .margin(Edges.verticalHorizontal(px(20), px(30))));
        NodeId badge = child(grid, fill());
        layout();
        check(outer, 0, 20, 500, 400);
        check(grid, 30, 20, 310, 210);
        check(badge, 35, 25, 500, 400);
    }

    @Test void rtlGridAndPositionedChildShareTheSameOverflowingArea() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fixed(px(90)), fixed(px(110)))).build();
        NodeId grid = child(root, box(150, 100).display(Display.GRID).position(PositionType.RELATIVE)
                .template(template).direction(Direction.RTL));
        NodeId item = child(grid, LayoutStyle.builder().template(lines(1, 3, 1, 2)).height(px(50)));
        NodeId badge = child(grid, fill().template(lines(1, 3, 1, 2)));
        layout();
        check(item, -50, 0, 200, 50);
        check(badge, -50, 0, 200, 100);
    }

    @Test void safeCenterUsesSpaceAroundTheStaticCenterInTheOuterBlock() {
        NodeId outer = child(root, box(200, 100).position(PositionType.RELATIVE));
        NodeId flex = child(outer, box(50, 50).display(Display.FLEX)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build())
                .margin(new Edges(px(0), px(0), px(0), px(125))));
        NodeId badge = child(flex, box(220, 10).position(PositionType.ABSOLUTE).alignSelf(Alignment.SAFE_CENTER));
        layout();
        check(badge, 100, 0, 220, 10);
    }

    @Test void positionedGridUsesContentBoxMinimumsForTrackSizing() {
        NodeId block = child(root, box(200, 100).position(PositionType.RELATIVE));
        NodeId grid = child(block, LayoutStyle.builder().display(Display.GRID).position(PositionType.ABSOLUTE)
                .justifyContent(Alignment.STRETCH)
                .inset(Insets.zero()).minWidth(px(200)).minHeight(px(100)).padding(Edges.all(px(10))));
        NodeId item = child(grid, LayoutStyle.builder());
        layout();
        check(grid, 0, 0, 220, 120);
        check(item, 10, 10, 200, 100);
    }

    @Test void opposingInsetsGiveAWrappingColumnDefiniteSpace() {
        NodeId block = child(root, box(100, 100).position(PositionType.RELATIVE));
        FlexStyle columns = FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).wrap(FlexStyle.Wrap.WRAP).build();
        NodeId flex = child(block, LayoutStyle.builder().display(Display.FLEX).flex(columns)
                .position(PositionType.ABSOLUTE).inset(Insets.zero()).padding(Edges.all(px(10))));
        NodeId first = child(flex, LayoutStyle.builder().height(px(50)));
        NodeId second = child(flex, LayoutStyle.builder().flex(FlexStyle.builder().basis(px(50)).grow(1).build()));
        layout();
        check(first, 10, 10, 40, 50);
        check(second, 50, 10, 40, 80);
        tree.setStyle(block, box(100, 140).position(PositionType.RELATIVE).build());
        layout();
        check(first, 10, 10, 80, 50);
        check(second, 10, 60, 80, 70);
    }

    @Test void staticAxisInsideOrdinaryWrapperStartsAtItsContentEdge() {
        NodeId grid = child(root, box(200, 100).display(Display.GRID).position(PositionType.RELATIVE));
        NodeId wrapper = child(grid, box(80, 60).padding(Edges.all(px(10))));
        NodeId badge = child(wrapper, box(10, 10).position(PositionType.ABSOLUTE)
                .inset(new Insets(px(30), auto(), auto(), auto())));
        layout();
        check(badge, 10, 30, 10, 10);
    }

    @Test void staticWrapperDoesNotHideSiblingDrivenTrackChanges() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fixed(px(40)), GridTemplate.AUTO_TRACK)).build();
        NodeId grid = child(root, box(300, 100).display(Display.GRID).template(template).position(PositionType.RELATIVE));
        NodeId wrapper = child(grid, box(40, 20));
        NodeId sibling = child(grid, box(50, 20));
        NodeId badge = child(wrapper, fill().template(lines(2, 3, 0, 0)).inset(Insets.zero()));
        layout();
        check(badge, 40, 0, 50, 100);
        tree.setStyle(sibling, box(90, 20).build());
        layout();
        check(badge, 40, 0, 90, 100);
        assertEquals(90, tree.cachedContainingBlockPaddingBoxWidth(badge));
        tree.markSubtreeDirty(root);
        layout();
        check(badge, 40, 0, 90, 100);
    }

    @Test void staticPositionFollowsClearedFloatAndPrecedingMargin() {
        child(root, box(100, 20).margin(new Edges(px(0), px(0), px(5), px(0))));
        child(root, box(100, 30).display(Display.FLEX).floatType(FloatType.LEFT));
        child(root, LayoutStyle.builder().clearType(ClearType.BOTH));
        NodeId overlay = child(root, box(80, 20).display(Display.FLEX).position(PositionType.ABSOLUTE));
        layout();
        check(overlay, 0, 55, 80, 20);
    }

    @Test void fixedAutoAxisFollowsFlexWhileExplicitAxisStaysInViewport() {
        NodeId header = child(root, box(80, 20));
        NodeId flex = child(root, box(80, 60).display(Display.FLEX).alignItems(Alignment.CENTER));
        NodeId badge = child(flex, box(10, 10).position(PositionType.FIXED)
                .inset(new Insets(auto(), px(5), auto(), auto())));
        layout();
        check(badge, 885, 45, 10, 10);
        tree.setStyle(header, box(80, 50).build());
        layout();
        check(badge, 885, 75, 10, 10);
    }

    @Test void verticalGridPercentageTracksUseLogicalDimensions() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fixed(percent(50))))
                .rows(tracks(fixed(percent(25)))).build();
        NodeId grid = child(root, box(200, 80).display(Display.GRID).template(template)
                .writingMode(WritingMode.VERTICAL_RL).position(PositionType.RELATIVE));
        NodeId badge = child(grid, fill().template(lines(1, 2, 1, 2)));
        layout();
        check(badge, 150, 0, 50, 40);
    }

    @Test void percentageTracksUseAssignedGridSizeAfterFlexShrink() {
        NodeId flex = child(root, box(120, 80).display(Display.FLEX));
        GridTemplate template = GridTemplate.builder().columns(tracks(fixed(percent(50)))).build();
        NodeId grid = child(flex, box(200, 80).minWidth(px(0)).display(Display.GRID)
                .template(template).position(PositionType.RELATIVE));
        NodeId badge = child(grid, fill().template(lines(1, 2, 0, 0)));
        layout();
        check(grid, 0, 0, 120, 80);
        check(badge, 0, 0, 60, 80);
    }
}
