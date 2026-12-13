package com.sighs.apricitylayout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.measure.MeasureResult;
import com.sighs.apricitylayout.api.style.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.sighs.apricitylayout.api.style.Length.*;
import static org.junit.jupiter.api.Assertions.*;

class FlexDistributionTest {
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

    @ParameterizedTest
    @CsvSource({"ROW,HORIZONTAL_TB,false", "ROW,HORIZONTAL_TB,true", "COLUMN,HORIZONTAL_TB,false",
            "COLUMN,HORIZONTAL_TB,true", "ROW,VERTICAL_LR,false"})
    void stretchSharesCrossSpaceBetweenLines(FlexStyle.Direction direction, WritingMode mode, boolean maxOnly) {
        boolean column = direction == FlexStyle.Direction.COLUMN || mode == WritingMode.VERTICAL_LR;
        FlexStyle wrap = FlexStyle.builder().direction(direction).wrap(FlexStyle.Wrap.WRAP).build();
        LayoutStyle.Builder style = column ? box(200, 20) : box(20, 200);
        if (maxOnly && column) style.height(auto()).maxHeight(px(20));
        if (maxOnly && !column) style.width(auto()).maxWidth(px(20));
        NodeId parent = child(root, style.display(Display.FLEX).flex(wrap).writingMode(mode));
        FlexStyle rigid = FlexStyle.builder().shrink(0).build();
        child(parent, (column ? box(10, 20) : box(20, 10)).flex(rigid));
        LayoutStyle.Builder autoCross = LayoutStyle.builder().flex(rigid);
        NodeId second = child(parent, column ? autoCross.height(px(20)) : autoCross.width(px(20)));
        child(second, column ? box(30, 10) : box(10, 30));
        layout();
        if (column) check(second, 90, 0, 110, 20);
        else check(second, 0, 90, 20, 110);
    }

    @Test void wrapReversePreservesLogicalStart() {
        NodeId parent = child(root, box(75, 150).display(Display.FLEX).alignContent(Alignment.START)
                .flex(FlexStyle.builder().wrap(FlexStyle.Wrap.WRAP_REVERSE).build()));
        NodeId first = child(parent, box(50, 50));
        NodeId second = child(parent, box(50, 50));
        layout();
        check(first, 0, 50, 50, 50);
        check(second, 0, 0, 50, 50);
    }

    @Test void verticalWrapResolvesPercentGapAfterMeasuringAutoInlineSize() {
        FlexStyle wrap = FlexStyle.builder().wrap(FlexStyle.Wrap.WRAP)
                .columnGap(percent(10)).rowGap(percent(20)).build();
        NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX).writingMode(WritingMode.VERTICAL_LR)
                .alignContent(Alignment.START).justifyContent(Alignment.START).flex(wrap));
        FlexStyle fixed = FlexStyle.builder().shrink(0).build();
        child(owner, box(50, 50).flex(fixed).writingMode(WritingMode.VERTICAL_LR));
        NodeId last = child(owner, box(50, 50).flex(fixed).writingMode(WritingMode.VERTICAL_LR));
        layout();
        check(owner, 0, 0, 100, 100);
        check(last, 50, 0, 50, 50);
    }

    @Test void verticalRtlWrapStartsAtBottomRightAndUsesLogicalGaps() {
        FlexStyle wrap = FlexStyle.builder().wrap(FlexStyle.Wrap.WRAP)
                .rowGap(px(5)).columnGap(percent(10)).build();
        NodeId parent = child(root, box(80, 100).display(Display.FLEX).direction(Direction.RTL)
                .writingMode(WritingMode.VERTICAL_RL).alignContent(Alignment.FLEX_START).flex(wrap));
        NodeId first = child(parent, box(20, 45));
        NodeId second = child(parent, box(20, 45));
        NodeId third = child(parent, box(20, 45));
        layout();
        check(first, 60, 55, 20, 45);
        check(second, 60, 0, 20, 45);
        check(third, 35, 55, 20, 45);
    }

    @Test void columnShrinksDefiniteHeightsByTheirFactors() {
        NodeId parent = child(root, box(80, 100).display(Display.FLEX)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build()));
        NodeId first = child(parent, box(20, 200).minHeight(px(0)).flex(FlexStyle.builder().shrink(.5).build()));
        NodeId second = child(parent, box(20, 200).minHeight(px(0)).flex(FlexStyle.builder().shrink(.25).build()));
        layout();
        check(first, 0, 0, 20, 50);
        check(second, 0, 50, 20, 125);
    }

    @Test void rtlOverflowAndPercentageGapUseTheFlexContentBox() {
        NodeId parent = child(root, box(100, 40).display(Display.FLEX).direction(Direction.RTL)
                .flex(FlexStyle.builder().columnGap(percent(10)).build()));
        FlexStyle rigid = FlexStyle.builder().shrink(0).build();
        NodeId first = child(parent, box(60, 40).flex(rigid));
        NodeId second = child(parent, box(60, 40).flex(rigid));
        layout();
        check(first, 40, 0, 60, 40);
        check(second, -30, 0, 60, 40);
    }

    private NodeId verticalBlock(NodeId owner, int size) {
        NodeId block = child(owner, LayoutStyle.builder().writingMode(WritingMode.VERTICAL_RL));
        child(block, box(size, size).display(Display.INLINE_BLOCK).writingMode(WritingMode.VERTICAL_RL));
        return block;
    }

    @ParameterizedTest
    @CsvSource({"FLEX,BASELINE,25", "FLEX,LAST_BASELINE,15", "GRID,BASELINE,25", "GRID,LAST_BASELINE,15"})
    void nestedFlexExportsItsVerticalBaseline(Display display, Alignment align, int x) {
        NodeId owner = child(root, LayoutStyle.builder().height(px(100)).display(display)
                .gridAutoFlow(GridStyle.AutoFlow.COLUMN).alignItems(align).justifyContent(Alignment.NORMAL)
                .writingMode(WritingMode.VERTICAL_RL));
        NodeId marker = verticalBlock(owner, 20);
        NodeId nested = child(owner, LayoutStyle.builder().display(Display.FLEX)
                .writingMode(WritingMode.VERTICAL_RL).padding(Edges.all(px(10))));
        NodeId first = verticalBlock(nested, 10);
        verticalBlock(nested, 30);
        layout();
        check(owner, 0, 0, 50, 100);
        check(marker, x, 0, 20, display == Display.GRID ? 30 : 20);
        check(nested, 0, display == Display.GRID ? 30 : 20, 50, display == Display.GRID ? 70 : 60);
        check(first, 10, display == Display.GRID ? 40 : 30, 30, 10);
    }

    @Test void wrappedLineAutoMarginTakesPrecedenceOverJustification() {
        NodeId parent = child(root, box(100, 40).display(Display.FLEX).justifyContent(Alignment.SPACE_AROUND)
                .flex(FlexStyle.builder().wrap(FlexStyle.Wrap.WRAP).columnGap(percent(10)).build()));
        child(parent, box(100, 20));
        NodeId second = child(parent, box(20, 20).margin(new Edges(px(0), px(0), px(0), auto())));
        NodeId third = child(parent, box(20, 20));
        layout();
        check(second, 50, 20, 20, 20);
        check(third, 80, 20, 20, 20);
    }

    @Test void growDistributesFromBasisBeforeClampingMinimum() {
        NodeId owner = child(root, box(140, 10).display(Display.FLEX));
        FlexStyle grow = FlexStyle.builder().grow(1).basis(px(20)).build();
        NodeId a = child(owner, LayoutStyle.builder().flex(grow).maxWidth(px(60)));
        NodeId b = child(owner, LayoutStyle.builder().flex(grow).minWidth(px(40)).maxWidth(px(60)));
        NodeId c = child(owner, LayoutStyle.builder().flex(FlexStyle.builder().grow(1).basis(px(40)).build())
                .minWidth(px(10)).maxWidth(px(60)));
        layout();
        check(a, 0, 0, 40, 10);
        check(b, 40, 0, 40, 10);
        check(c, 80, 0, 60, 10);
    }

    @Test void columnMinHeightCanGiveFlexibleItemsExtraSpace() {
        NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX).minHeight(px(100))
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build()));
        NodeId item = child(owner, LayoutStyle.builder().flex(FlexStyle.builder().grow(1).build()));
        NodeId nested = child(item, LayoutStyle.builder().height(percent(100)));
        layout();
        check(item, 0, 0, 900, 100);
        check(nested, 0, 0, 900, 0);
    }

    @Test void floatResolvesChildPercentageAfterFindingShrinkToFitWidth() {
        NodeId holder = child(root, box(0, 30));
        NodeId floating = child(holder, LayoutStyle.builder().floatType(FloatType.LEFT));
        NodeId limited = child(floating, box(80, 20).maxWidth(percent(50)));
        layout();
        check(floating, 0, 0, 80, 20);
        check(limited, 0, 0, 40, 20);
    }

    @Test void floatingRowBoundsEachContributionByItsFlexibility() {
        NodeId holder = child(root, box(0, 100));
        NodeId row = child(holder, LayoutStyle.builder().display(Display.FLEX).floatType(FloatType.LEFT));
        NodeId fixed = child(row, box(200, 20).flex(FlexStyle.builder().basis(px(50)).shrink(0).build()));
        child(fixed, box(100, 10));
        NodeId growing = child(row, box(50, 20).flex(FlexStyle.builder().basis(px(200)).grow(1).shrink(0).build()));
        NodeId shrinking = child(row, box(250, 20).flex(FlexStyle.builder().basis(px(100)).build()));
        layout();
        check(row, 0, 0, 400, 20);
        check(fixed, 0, 0, 100, 20);
        check(growing, 100, 0, 200, 20);
        check(shrinking, 300, 0, 100, 20);
    }

    @Test void floatingRowDistributesSpaceAfterItsWidthIsResolved() {
        NodeId holder = child(root, box(0, 100));
        NodeId row = child(holder, LayoutStyle.builder().display(Display.FLEX).floatType(FloatType.LEFT));
        NodeId first = child(row, box(180, 20).flex(FlexStyle.builder().basis(px(50)).grow(1).shrink(0).build()));
        NodeId second = child(row, box(180, 20).flex(FlexStyle.builder().basis(px(100)).grow(2).shrink(0).build()));
        child(first, box(100, 10));
        child(second, box(100, 10));
        layout();
        check(row, 0, 0, 360, 20);
        check(first, 0, 0, 120, 20);
        check(second, 120, 0, 240, 20);
    }

    @Test void wrappingFloatMinimumIncludesTheWidestItemAndItsMargins() {
        NodeId holder = child(root, box(0, 100));
        NodeId floating = child(holder, LayoutStyle.builder().height(px(100)).display(Display.FLEX)
                .floatType(FloatType.LEFT).flex(FlexStyle.builder().wrap(FlexStyle.Wrap.WRAP).rowGap(px(24)).build()));
        NodeId first = child(floating, LayoutStyle.builder().width(px(200))
                .flex(FlexStyle.builder().basis(px(50)).grow(1).shrink(0).build()));
        NodeId second = child(floating, LayoutStyle.builder().width(px(50))
                .margin(new Edges(px(0), px(0), px(0), px(300)))
                .flex(FlexStyle.builder().basis(px(150)).grow(2).shrink(0).build()));
        layout();
        // The non-shrinking second item's 150px basis and 300px margin set the minimum.
        check(floating, 0, 0, 450, 100);
        check(first, 0, 0, 450, 38);
        check(second, 300, 62, 150, 38);
    }

    @Test void replacedMinimumTransfersAcrossAspectRatio() {
        NodeId parent = child(root, LayoutStyle.builder().display(Display.FLEX).width(px(0)));
        NodeId image = child(parent, LayoutStyle.builder().width(px(100)).minHeight(px(30))
                .overflowX(Overflow.CLIP).overflowY(Overflow.CLIP).aspectRatio(1d));
        tree.setMeasureCallback(image, (owner, input) -> MeasureResult.of(16, 16));
        layout();
        check(image, 0, 0, 30, 30);
        check(parent, 0, 0, 0, 30);
    }

    @Test void imageCrossMaximumLimitsAutomaticBasis() {
        NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX).width(px(10)));
        NodeId image = child(owner, LayoutStyle.builder().aspectRatio(1d).maxHeight(px(5))
                .overflowX(Overflow.CLIP).overflowY(Overflow.CLIP));
        tree.setMeasureCallback(image, (key, input) -> MeasureResult.of(100, 100));
        layout();
        check(image, 0, 0, 5, 5);
    }

    @ParameterizedTest
    @CsvSource({"CENTER,-20", "FLEX_END,-40", "SAFE_CENTER,0", "UNSAFE_CENTER,-20"})
    void overflowingItemsRespectCrossAxisSafety(Alignment alignment, double y) {
        NodeId owner = child(root, box(70, 70).display(Display.FLEX).alignItems(alignment));
        NodeId item = child(owner, box(30, 110));
        layout();
        check(item, 0, y, 30, 110);
    }

    @Test void reverseRowJustifiesLeftAgainstPhysicalEdge() {
        NodeId owner = child(root, box(100, 10).display(Display.FLEX).justifyContent(Alignment.LEFT)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.ROW_REVERSE).build()));
        NodeId item = child(owner, box(20, 10));
        layout();
        check(item, 0, 0, 20, 10);
    }

    @Test void largeExplicitWidthsKeepFullPrecisionWhenShrinking() {
        NodeId row = child(root, box(300, 30).display(Display.FLEX));
        for (int i = 0; i < 3; i++) child(row, box(1_000_000, 30));
        layout();
        check(tree.getChildren(row).get(2), 200, 0, 100, 30);
    }

    @Test void fixedPercentageTableHasAnUnboundedPreferredWidthDuringFlexSizing() {
        NodeId owner = child(root, box(300, 30).display(Display.FLEX));
        NodeId first = child(owner, LayoutStyle.builder());
        child(first, LayoutStyle.builder().width(percent(50)).height(px(30)).display(Display.TABLE)
                .table(new TableStyle(TableStyle.Layout.FIXED, 1, 1)));
        NodeId last = child(owner, box(100, 30).minWidth(px(0)));
        layout();
        assertEquals(300, tree.getLayout(first).borderBox().width(), 0.1);
        assertEquals(0, tree.getLayout(last).borderBox().width(), 0.1);
    }

    @Test void fixedPercentageTableSharesAvailableSpaceWithItsSibling() {
        NodeId owner = child(root, box(300, 30).display(Display.FLEX));
        for (int i = 0; i < 2; i++) {
            NodeId item = child(owner, LayoutStyle.builder());
            child(item, LayoutStyle.builder().width(percent(100)).height(px(30)).display(Display.TABLE)
                    .table(new TableStyle(TableStyle.Layout.FIXED, 1, 1)));
        }
        layout();
        check(tree.getChildren(owner).get(1), 150, 0, 150, 30);
    }

    @Test void autoColumnUsesClampedBasisForItsOwnHeight() {
        NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build()));
        FlexStyle item = FlexStyle.builder().basis(px(20)).build();
        child(owner, LayoutStyle.builder().flex(item));
        child(owner, LayoutStyle.builder().flex(item).minHeight(px(40)));
        layout();
        check(owner, 0, 0, 900, 60);
    }

    @Test void columnImageMinimumUsesStretchedWidth() {
        NodeId owner = child(root, box(50, 10).display(Display.FLEX)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build()));
        NodeId image = child(owner, LayoutStyle.builder().aspectRatio(1d).height(px(100))
                .overflowX(Overflow.CLIP).overflowY(Overflow.CLIP));
        tree.setMeasureCallback(image, (key, input) -> MeasureResult.of(10, 10));
        layout();
        check(image, 0, 0, 50, 50);
    }

    @ParameterizedTest
    @CsvSource({"ROW,20,10", "COLUMN,10,100"})
    void contentMinimumIsCappedByPreferredSizeAndIgnoresBasis(FlexStyle.Direction direction, int w, int h) {
        NodeId owner = child(root, box(10, 10).display(Display.FLEX)
                .flex(FlexStyle.builder().direction(direction).build()));
        NodeId item = child(owner, direction == FlexStyle.Direction.ROW ? LayoutStyle.builder().width(px(20))
                : LayoutStyle.builder().flex(FlexStyle.builder().basis(px(20)).build()));
        child(item, box(100, 100));
        layout();
        check(item, 0, 0, w, h);
    }

    @Test void autoColumnDoesNotResolvePercentagesAgainstItsUsedHeight() {
        NodeId outer = child(root, box(100, 50));
        NodeId owner = child(outer, LayoutStyle.builder().display(Display.FLEX)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build()));
        FlexStyle rigid = FlexStyle.builder().shrink(0).build();
        NodeId a = child(owner, box(10, 10).minHeight(percent(50)).flex(rigid));
        NodeId b = child(owner, LayoutStyle.builder().height(percent(50)).flex(rigid));
        NodeId c = child(owner, box(10, 100).maxHeight(percent(50)).flex(rigid));
        NodeId d = child(owner, LayoutStyle.builder().flex(FlexStyle.builder().basis(percent(50)).shrink(0).build()));
        layout();
        check(a, 0, 0, 10, 10);
        check(b, 0, 10, 100, 0);
        check(c, 0, 10, 10, 100);
        check(d, 0, 110, 100, 0);
    }

    @Test void verticalTableStacksCellsAlongTheInlineAxis() {
        NodeId table = child(root, LayoutStyle.builder().display(Display.TABLE).writingMode(WritingMode.VERTICAL_RL));
        NodeId row = child(table, LayoutStyle.builder().display(Display.TABLE_ROW).writingMode(WritingMode.VERTICAL_RL));
        child(row, box(30, 50).display(Display.TABLE_CELL).writingMode(WritingMode.VERTICAL_RL));
        NodeId cell = child(row, box(30, 50).display(Display.TABLE_CELL).writingMode(WritingMode.VERTICAL_RL));
        layout();
        check(table, 0, 0, 30, 100);
        check(cell, 0, 50, 30, 50);
    }

    @Test void verticalBlocksStackFromTheRightAndFillTheInlineAxis() {
        NodeId owner = child(root, box(100, 80).writingMode(WritingMode.VERTICAL_RL));
        NodeId a = child(owner, LayoutStyle.builder().writingMode(WritingMode.VERTICAL_RL).width(px(30)));
        NodeId b = child(owner, LayoutStyle.builder().writingMode(WritingMode.VERTICAL_RL).width(px(10)));
        NodeId c = child(owner, box(25, 15).position(PositionType.ABSOLUTE));
        layout();
        check(a, 70, 0, 30, 80);
        check(b, 60, 0, 10, 80);
        check(c, 35, 0, 25, 15);
    }

    @Test void absoluteChildUsesBlockParentsInlineAlignment() {
        NodeId owner = child(root, box(100, 80).justifyItems(Alignment.CENTER).alignItems(Alignment.CENTER));
        NodeId item = child(owner, box(50, 40).position(PositionType.ABSOLUTE));
        layout();
        check(item, 25, 0, 50, 40);
    }

    @Test void clipPreservesGridContributionToColumnMinimum() {
        NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build()));
        NodeId grid = child(owner, LayoutStyle.builder().display(Display.GRID).overflowY(Overflow.CLIP)
                .flex(FlexStyle.builder().basis(px(20)).build()));
        child(grid, box(50, 50));
        layout();
        check(grid, 0, 0, 900, 50);
        check(owner, 0, 0, 900, 50);
    }

    @Test void verticalRowGivesAnOrthogonalItemADefiniteInlineExtent() {
        NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX).writingMode(WritingMode.VERTICAL_RL)
                .minHeight(px(100)));
        NodeId item = child(owner, LayoutStyle.builder().flex(FlexStyle.builder().grow(1).build()));
        NodeId nested = child(item, LayoutStyle.builder().height(percent(100)));
        layout();
        check(nested, 0, 0, 0, 100);
    }

    @Test void inlineBlocksSetTheMinimumOfTheShrinkingItem() {
        NodeId owner = child(root, LayoutStyle.builder().width(px(100)).display(Display.FLEX));
        NodeId wide = child(owner, LayoutStyle.builder().width(px(300)));
        NodeId content = child(owner, LayoutStyle.builder());
        child(content, box(12, 12).display(Display.INLINE_BLOCK));
        child(content, box(12, 12).display(Display.INLINE_BLOCK));
        layout();
        check(wide, 0, 0, 88, 24);
        check(content, 88, 0, 12, 24);
    }

    @Test void usedDisplayTracksBlockificationWhenParentChanges() {
        NodeId parent = child(root, box(120, 60).display(Display.FLEX));
        NodeId inline = child(parent, box(20, 10).display(Display.INLINE));
        layout();
        assertEquals(Display.BLOCK, tree.getUsedDisplay(inline));
        assertEquals(Display.INLINE, tree.getStyle(inline).display());
        check(inline, 0, 0, 20, 10);
        tree.setStyle(parent, box(120, 60).build());
        layout();
        assertEquals(Display.INLINE, tree.getUsedDisplay(inline));
    }

    @Test void percentageTableMeasuresRowsAtAssignedFlexWidth() {
        NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX).width(px(200)));
        child(owner, LayoutStyle.builder().width(px(200)));
        NodeId table = child(owner, LayoutStyle.builder().display(Display.TABLE).width(percent(70))
                .flex(FlexStyle.builder().basis(px(200)).build()));
        NodeId row = child(table, LayoutStyle.builder().display(Display.TABLE_ROW));
        for (int i = 0; i < 5; i++) {
            NodeId cell = child(row, LayoutStyle.builder().display(Display.TABLE_CELL));
            child(cell, box(10, 10).display(Display.INLINE_BLOCK));
            child(cell, box(10, 10).display(Display.INLINE_BLOCK));
        }
        layout();
        check(table, 100, 0, 100, 10);
        check(owner, 0, 0, 200, 10);
    }

    @ParameterizedTest
    @CsvSource({"CONTENT_BOX,310,145,10", "BORDER_BOX,300,100,0"})
    void wrappingUsesClampedOuterBasis(BoxSizing sizing, int firstWidth, int nextWidth, int lastY) {
        NodeId owner = child(root, box(600, 20).display(Display.FLEX)
                .flex(FlexStyle.builder().wrap(FlexStyle.Wrap.WRAP).build()));
        NodeId first = child(owner, LayoutStyle.builder().height(px(10)).boxSizing(sizing)
                .flex(FlexStyle.builder().basis(px(600)).grow(1).build()).maxWidth(px(300))
                .padding(Edges.verticalHorizontal(px(0), px(5))));
        FlexStyle grow = FlexStyle.builder().grow(1).build();
        NodeId second = child(owner, box(100, 10).flex(grow));
        child(owner, box(100, 10).flex(grow));
        NodeId last = child(owner, box(100, 10).flex(grow));
        layout();
        check(first, 0, 0, firstWidth, 10);
        check(second, firstWidth, 0, nextWidth, 10);
        check(last, lastY == 0 ? 500 : 0, lastY, lastY == 0 ? 100 : 600, 10);
    }

    @ParameterizedTest
    @CsvSource({"COLUMN,WRAP,LAST_BASELINE,40", "COLUMN_REVERSE,WRAP,BASELINE,25",
            "COLUMN,WRAP_REVERSE,BASELINE,5", "COLUMN_REVERSE,WRAP_REVERSE,BASELINE,35"})
    void columnBaselineUsesTheSelectedLinesOccupiedHeight(FlexStyle.Direction direction,
                                                          FlexStyle.Wrap wrap, Alignment alignment, int y) {
        NodeId owner = child(root, box(180, 80).display(Display.FLEX).alignItems(alignment));
        NodeId marker = child(owner, box(20, 20));
        NodeId inner = child(owner, LayoutStyle.builder().display(Display.FLEX).height(px(50))
                .padding(Edges.verticalHorizontal(px(15), px(0)))
                .flex(FlexStyle.builder().direction(direction).wrap(wrap).build()));
        for (int size : new int[]{20, 30, 10, 35}) child(inner, box(size, size));
        layout();
        check(marker, 0, y, 20, 20);
    }

    @Test void fractionalGrowUsesInitialFreeSpaceAfterFreezingAMinimum() {
        NodeId owner = child(root, box(100, 20).display(Display.FLEX));
        NodeId first = child(owner, LayoutStyle.builder().flex(FlexStyle.builder().basis(px(0)).grow(.25).build()));
        NodeId second = child(owner, LayoutStyle.builder().flex(FlexStyle.builder().basis(px(0)).grow(.75).build()));
        child(second, box(90, 0));
        layout();
        check(first, 0, 0, 10, 20);
        check(second, 10, 0, 90, 20);
    }

    @Test void verticalInlineItemsContributeTheirCombinedHeightToFlexBasis() {
        NodeId owner = child(root, box(150, 400).display(Display.FLEX)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build()));
        FlexStyle grow = FlexStyle.builder().grow(1).build();
        NodeId vertical = child(owner, LayoutStyle.builder().writingMode(WritingMode.VERTICAL_RL).flex(grow));
        NodeId horizontal = child(owner, LayoutStyle.builder().flex(grow));
        for (int i = 0; i < 3; i++) {
            child(vertical, box(10, 20).display(Display.INLINE_BLOCK).writingMode(WritingMode.VERTICAL_RL));
            child(horizontal, box(20, 10).display(Display.INLINE_BLOCK));
        }
        layout();
        check(vertical, 0, 0, 150, 225);
        check(horizontal, 0, 225, 150, 175);
        check(tree.getChildren(vertical).get(2), 140, 40, 10, 20);
    }

    @Test void fractionalFactorsDistributeOnlyTheirShare() {
        NodeId grow = child(root, box(100, 20).display(Display.FLEX));
        NodeId a = child(grow, box(0, 20).flex(FlexStyle.builder().grow(.5).build()));
        NodeId b = child(grow, box(0, 20).flex(FlexStyle.builder().grow(.25).build()));
        NodeId shrink = child(root, box(100, 20).display(Display.FLEX));
        NodeId c = child(shrink, box(200, 20).minWidth(px(0)).flex(FlexStyle.builder().shrink(.5).build()));
        layout();
        check(a, 0, 0, 50, 20);
        check(b, 50, 0, 25, 20);
        check(c, 0, 20, 150, 20);
    }
}
