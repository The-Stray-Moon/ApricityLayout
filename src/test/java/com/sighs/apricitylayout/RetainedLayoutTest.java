package com.sighs.apricitylayout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;

import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineContent.OverflowWrap;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.geometry.LayoutReport;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.measure.MeasureCallback;
import com.sighs.apricitylayout.api.measure.MeasureMode;
import com.sighs.apricitylayout.api.measure.MeasureResult;
import com.sighs.apricitylayout.api.scroll.ScrollInfo;
import com.sighs.apricitylayout.api.style.Alignment;
import com.sighs.apricitylayout.api.style.ClearType;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.FlexStyle;
import com.sighs.apricitylayout.api.style.FloatType;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.api.style.GridStyle;
import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.style.GridTemplate.AxisTemplate;
import com.sighs.apricitylayout.api.style.GridTemplate.GridLine;
import com.sighs.apricitylayout.api.style.GridTemplate.GridTrack;
import com.sighs.apricitylayout.api.style.GridTemplate.TrackBreadth;
import com.sighs.apricitylayout.api.style.GridTemplate.TrackSizingKind;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.PositionType;
import com.sighs.apricitylayout.api.style.TableStyle;
import com.sighs.apricitylayout.api.style.WritingMode;

import com.sighs.apricitylayout.api.content.InlineContent.WhiteSpace;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.sighs.apricitylayout.api.style.GridTemplate.AxisTemplate.tracks;
import static com.sighs.apricitylayout.api.style.GridTemplate.GridTrack.fr;
import static com.sighs.apricitylayout.api.style.Length.*;

class RetainedLayoutTest {
    private final LayoutTree<String> tree = new LayoutTree<>();
    private final NodeId root = tree.createNode("root");
    private final LayoutEnvironment<String> viewport = LayoutEnvironment.of(800, 600);
    private LayoutReport layout() { return tree.compute(root, LayoutConstraints.exact(100, 60), viewport); }
    private Rect box(NodeId node) { return tree.getLayout(node).borderBox(); }
    private NodeId child(NodeId parent, LayoutStyle.Builder builder) {
        NodeId n = tree.createNode("child");
        tree.setStyle(n, builder.build());
        tree.appendChild(parent, n);
        return n;
    }
    private LayoutStyle.Builder fixed(int w, int h) { return LayoutStyle.builder().width(px(w)).height(px(h)); }

    @Test void movesPreserveIdentityAndRemovalInvalidatesDescendants() {
        NodeId a = child(root, fixed(20, 5)), b = child(root, fixed(30, 10));
        NodeId n = child(a, fixed(4, 5));
        tree.insertChild(root, b, 0);
        assertEquals(Arrays.asList(b, a), tree.getChildren(root));
        layout();
        assertEquals(10, box(n).y());
        tree.appendChild(b, n);
        layout();
        assertTrue(tree.getChildren(a).isEmpty());
        assertEquals(0, box(n).y());
        assertThrows(IllegalArgumentException.class, () -> tree.appendChild(n, root));
        assertThrows(IllegalArgumentException.class, () -> tree.getLayout(new LayoutTree<>().createNode(null)));
        tree.removeNode(b);
        assertThrows(IllegalArgumentException.class, () -> tree.getOwner(n));
        assertEquals(Collections.singletonList(a), tree.getChildren(root));
    }

    @Test void hideAndRestoreSubtree() {
        NodeId a = child(root, fixed(40, 10));
        NodeId b = child(a, LayoutStyle.builder().width(percent(50)).height(px(4)));
        layout();
        assertEquals(20, box(b).width());
        tree.setStyle(a, LayoutStyle.builder().display(Display.NONE).build());
        layout();
        assertFalse(tree.getLayout(b).isVisible());
        tree.setStyle(a, fixed(80, 10).build());
        layout();
        assertEquals(40, box(b).width());
    }

    @Test void dirtySiblingMovesFollowingBoxWithoutMeasuringItAgain() {
        NodeId a = child(root, fixed(10, 10));
        NodeId b = child(root, LayoutStyle.builder());
        AtomicInteger calls = new AtomicInteger();
        MeasureCallback<String> measure = (owner, input) -> {
            calls.incrementAndGet();
            return new MeasureResult(23, 8, 6);
        };
        tree.setMeasureCallback(b, measure);
        layout();
        assertEquals(23, box(b).width());
        assertEquals(16, tree.getLayout(b).baseline());
        int initial = calls.get();
        tree.setMeasureCallback(b, measure);
        assertTrue(layout().cacheHit());
        tree.setStyle(a, fixed(30, 10).build());
        assertTrue(layout().reusedNodes() > 0);
        tree.setStyle(a, fixed(10, 15).build());
        layout();
        assertEquals(15, box(b).y());
        assertEquals(initial, calls.get());
        tree.markDirty(b);
        layout();
        assertTrue(calls.get() > initial);
        tree.setMeasureCallback(b, null);
        layout();
        assertEquals(100, box(b).width());
    }

    @Test void autoWidthUsesTheSameMarginAdjustedBasisBeforeAndAfterEditingAFlexItem() {
        NodeId outer = child(root, LayoutStyle.builder().margin(Edges.verticalHorizontal(px(0), px(8))));
        NodeId column = child(outer, LayoutStyle.builder().display(Display.FLEX)
                .flex(FlexStyle.builder().direction(FlexStyle.Direction.COLUMN_REVERSE).build()));
        NodeId item = child(column, LayoutStyle.builder().height(px(10)));
        child(column, LayoutStyle.builder().height(px(10)));
        LayoutStyle original = tree.getStyle(item);
        layout();
        double initial = box(column).width();
        tree.setStyle(item, fixed(37, 19).build());
        layout();
        assertEquals(initial, box(column).width());
        tree.setStyle(item, original);
        layout();
        assertEquals(84, box(column).width());
        assertEquals(84, box(item).width());
        assertTrue(layout().cacheHit());
    }

    @Test void clippedBlockUsesTheSlotEvenWhenItsContentIsWider() {
        NodeId panel = child(root, LayoutStyle.builder().width(px(300)));
        child(panel, fixed(100, 20).floatType(FloatType.LEFT));
        child(panel, fixed(100, 6).floatType(FloatType.LEFT));
        NodeId middle = child(panel, LayoutStyle.builder().overflowX(Overflow.HIDDEN).overflowY(Overflow.HIDDEN));
        child(middle, fixed(150, 10));
        layout();
        assertEquals(box(panel).x() + 200, box(middle).x());
        assertEquals(box(panel).y(), box(middle).y());
        assertEquals(100, box(middle).width());
    }

    @Test void zeroWidthOverflowBoxFitsBetweenOpposingFloats() {
        NodeId panel = child(root, LayoutStyle.builder().width(px(200)));
        child(panel, fixed(100, 200).floatType(FloatType.LEFT));
        child(panel, fixed(100, 200).floatType(FloatType.RIGHT));
        NodeId middle = child(panel, fixed(0, 200).overflowX(Overflow.HIDDEN).overflowY(Overflow.HIDDEN));
        layout();
        assertEquals(box(panel).x() + 100, box(middle).x());
        assertEquals(box(panel).y(), box(middle).y());
    }

    @Test void floatExclusionsChangeInsideAnUnmovedSibling() {
        NodeId independent = child(root, fixed(100, 10));
        NodeId measured = child(independent, LayoutStyle.builder());
        AtomicInteger calls = new AtomicInteger();
        tree.setMeasureCallback(measured, (owner, input) -> {
            calls.incrementAndGet();
            return MeasureResult.of(10, 5);
        });
        NodeId outer = child(root, fixed(100, 60).floatType(FloatType.LEFT));
        NodeId obstacle = child(outer, fixed(30, 30).floatType(FloatType.RIGHT));
        NodeId panel = child(outer, LayoutStyle.builder());
        NodeId floating = child(panel, fixed(90, 10).floatType(FloatType.LEFT));
        layout();
        int initialCalls = calls.get();
        assertTrue(initialCalls > 0);
        assertEquals(30, box(floating).y() - box(panel).y());
        tree.setStyle(obstacle, fixed(30, 17).floatType(FloatType.RIGHT).build());
        layout();
        assertEquals(17, box(floating).y() - box(panel).y());
        tree.setStyle(obstacle, LayoutStyle.builder().display(Display.NONE).build());
        layout();
        assertEquals(0, box(floating).y() - box(panel).y());
        tree.setStyle(obstacle, fixed(30, 30).floatType(FloatType.RIGHT).build());
        layout();
        assertEquals(30, box(floating).y() - box(panel).y());
        assertEquals(initialCalls, calls.get());
        assertTrue(layout().cacheHit());
    }

    @Test void percentageRowGapUsesTheColumnHeightIndependentlyOfSiblings() {
        NodeId outer = child(root, LayoutStyle.builder());
        NodeId header = child(outer, fixed(40, 5));
        FlexStyle flex = FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).rowGap(percent(20)).build();
        NodeId column = child(outer, LayoutStyle.builder().display(Display.FLEX).flex(flex));
        child(column, fixed(20, 10));
        NodeId second = child(column, fixed(20, 10));
        layout();
        assertEquals(20, box(column).height());
        assertEquals(15, box(second).y());
        tree.setStyle(header, fixed(40, 15).build());
        layout();
        assertEquals(25, box(second).y());
        tree.setStyle(column, fixed(100, 40).display(Display.FLEX).flex(flex).build());
        layout();
        assertEquals(33, box(second).y());
    }

    @Test void percentageChildFollowsRedistributedFlexHeight() {
        NodeId wrapper = child(root, fixed(100, 60));
        FlexStyle column = FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).wrap(FlexStyle.Wrap.WRAP).build();
        NodeId flex = child(wrapper, LayoutStyle.builder().display(Display.FLEX).height(px(0))
                .minHeight(percent(100)).flex(column));
        FlexStyle grow = FlexStyle.builder().grow(1).build();
        NodeId first = child(flex, LayoutStyle.builder().flex(grow));
        NodeId second = child(flex, LayoutStyle.builder().flex(grow));
        NodeId nested = child(second, LayoutStyle.builder().height(percent(100)));
        NodeId half = child(nested, LayoutStyle.builder().height(percent(50)));
        NodeId following = child(second, LayoutStyle.builder());
        LayoutStyle original = tree.getStyle(first);
        layout();
        assertEquals(30, box(second).height());
        assertEquals(box(second).height(), box(nested).height());
        assertEquals(15, box(half).height());
        assertEquals(box(nested).bottom(), box(following).y());
        tree.setStyle(first, fixed(37, 20).flex(grow).build());
        layout();
        assertEquals(20, box(second).height());
        assertEquals(box(second).height(), box(nested).height());
        assertEquals(10, box(half).height());
        assertEquals(box(nested).bottom(), box(following).y());
        tree.setStyle(first, original);
        layout();
        assertEquals(30, box(nested).height());
        assertEquals(15, box(half).height());
        assertEquals(box(nested).bottom(), box(following).y());
        assertTrue(layout().cacheHit());
    }

    private static GridTrack fixedTrack(int pixels) {
        return GridTrack.fixed(px(pixels));
    }

    private static GridTemplate spanColumns(int count) {
        return GridTemplate.builder().columnLines(GridTemplate.AUTO_LINE,
                new GridLine(true, count, null, false)).build();
    }

    private LayoutStyle.Builder twoRowGrid() {
        TrackBreadth min = new TrackBreadth(TrackSizingKind.LENGTH, px(10), 0);
        GridTemplate template = GridTemplate.builder().columns(tracks(fixedTrack(50)))
                .rows(tracks(new GridTrack(min, new TrackBreadth(TrackSizingKind.MAX, null, 0), null),
                        new GridTrack(min, new TrackBreadth(TrackSizingKind.FR, null, 1), null))).build();
        return LayoutStyle.builder().display(Display.GRID).template(template);
    }

    @Test void absoluteOnlyLastBlockLetsThePreviousMarginEscape() {
        NodeId body = child(root, LayoutStyle.builder());
        child(body, fixed(50, 20).margin(new Edges(px(0), px(0), px(10), px(0))));
        NodeId last = child(body, LayoutStyle.builder());
        child(last, fixed(5, 5).position(PositionType.ABSOLUTE));
        layout();
        assertEquals(20, box(body).height());
        assertEquals(30, box(last).y());
    }

    @Test void outsideFloatDoesNotPushAnOversizedFloatDown() {
        NodeId owner = child(root, fixed(100, 60));
        child(owner, fixed(10, 50).floatType(FloatType.RIGHT));
        NodeId narrower = child(owner, fixed(75, 20));
        NodeId wide = child(narrower, fixed(95, 20).floatType(FloatType.LEFT));
        layout();
        assertEquals(0, box(wide).y());
    }

    @Test void floatAvoidanceAccountsForTheHeightGeneratedByAnAspectRatio() {
        NodeId owner = child(root, fixed(100, 60));
        child(owner, fixed(25, 25).floatType(FloatType.LEFT));
        child(owner, fixed(25, 25).floatType(FloatType.RIGHT));
        child(owner, fixed(80, 25).floatType(FloatType.LEFT));
        NodeId square = child(owner, LayoutStyle.builder().display(Display.FLOW_ROOT).aspectRatio(1d));
        layout();
        assertEquals(80, box(square).x());
        assertEquals(25, box(square).y());
        assertEquals(20, box(square).width());
    }

    @Test void nestedImageUsesThePaddingBoxOfItsAbsoluteAncestor() {
        NodeId block = child(root, fixed(100, 0).position(PositionType.RELATIVE)
                .padding(new Edges(px(20), px(0), px(0), px(0))));
        NodeId absolute = child(block, LayoutStyle.builder().position(PositionType.ABSOLUTE)
                .width(percent(100)).height(percent(100)));
        NodeId inline = child(absolute, LayoutStyle.builder().display(Display.INLINE_BLOCK).height(percent(100)));
        NodeId image = child(inline, LayoutStyle.builder().display(Display.INLINE).height(percent(100))
                .maxWidth(percent(100)).aspectRatio(2d));
        tree.setMeasureCallback(image, (key, input) -> MeasureResult.of(10, 5));
        layout();
        assertEquals(40, box(inline).width());
        assertEquals(40, box(image).width());
    }

    @Test void stretchedImageTransfersAFixedRowMaximumToAnAutoColumn() {
        TrackBreadth zero = new TrackBreadth(TrackSizingKind.LENGTH, px(0), 0);
        GridTemplate template = GridTemplate.builder()
                .rows(tracks(new GridTrack(GridTemplate.AUTO, zero, null))).build();
        NodeId grid = child(root, LayoutStyle.builder().display(Display.INLINE_GRID).template(template));
        NodeId image = child(grid, LayoutStyle.builder().aspectRatio(2d).padding(Edges.all(px(2)))
                .alignSelf(Alignment.STRETCH).justifySelf(Alignment.STRETCH));
        tree.setMeasureCallback(image, (key, input) -> MeasureResult.of(60, 30));
        layout();
        assertEquals(4, box(grid).width());
        assertEquals(4, box(image).width());
        assertEquals(4, box(image).height());
    }

    @Test void gridAutoRowsWrapTextAtTheItemWidthInsideAWiderColumn() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fixedTrack(80))).build();
        NodeId grid = child(root, LayoutStyle.builder().display(Display.GRID).template(template));
        NodeId label = child(grid, LayoutStyle.builder().width(px(20)));
        tree.setInlineContentProvider(label, key -> new Monospace("abc de"));
        layout();
        assertEquals(20, box(grid).height());
        tree.setStyle(label, LayoutStyle.builder().width(percent(50)).build());
        layout();
        assertEquals(10, box(grid).height());
        tree.setStyle(label, LayoutStyle.builder().maxWidth(px(20)).build());
        layout();
        assertEquals(20, box(grid).height());
    }

    @Test void spanningTextDoesNotEnlargeAMaxContentTrackAcrossAFlexibleTrack() {
        TrackBreadth max = new TrackBreadth(TrackSizingKind.MAX, null, 0);
        GridTemplate template = GridTemplate.builder()
                .columns(tracks(new GridTrack(max, max, null), fr(1))).build();
        NodeId grid = child(root, LayoutStyle.builder().display(Display.GRID).template(template).width(px(40)));
        child(grid, fixed(10, 10));
        NodeId text = child(grid, LayoutStyle.builder().template(spanColumns(2)));
        tree.setInlineContentProvider(text, key -> new Monospace("abcde fghij"));
        layout();
        assertEquals(Arrays.asList(10d, 30d), tree.getGridLayout(grid).columnSizes());
        assertEquals(20, box(text).height());
    }

    @Test void percentageImageWidthDeterminesAutoRowHeight() {
        NodeId grid = child(root, LayoutStyle.builder().display(Display.GRID).width(px(80))
                .justifyContent(Alignment.NORMAL).alignItems(Alignment.NORMAL).justifyItems(Alignment.NORMAL));
        NodeId image = child(grid, LayoutStyle.builder().width(percent(100)).aspectRatio(2d));
        tree.setMeasureCallback(image, (key, input) -> MeasureResult.of(20, 10));
        layout();
        assertEquals(40, box(grid).height());
        assertEquals(40, box(image).height());
        tree.setStyle(image, LayoutStyle.builder().width(percent(50)).aspectRatio(2d).build());
        layout();
        assertEquals(20, box(grid).height());
        assertEquals(20, box(image).height());
    }

    @Test void gridFixedMaximumCapsAutomaticMinimumWithoutClippingIntrinsicImage() {
        TrackBreadth zero = new TrackBreadth(TrackSizingKind.LENGTH, px(0), 0);
        AxisTemplate axis = tracks(new GridTrack(GridTemplate.AUTO, zero, null));
        GridTemplate capped = GridTemplate.builder().columns(axis).rows(axis).build();
        NodeId grid = child(root, LayoutStyle.builder().display(Display.INLINE_GRID).template(capped)
                .alignItems(Alignment.NORMAL).justifyItems(Alignment.NORMAL));
        NodeId image = child(grid, LayoutStyle.builder().aspectRatio(1d).padding(Edges.all(px(2))));
        tree.setMeasureCallback(image, (key, input) -> MeasureResult.of(30, 30));
        layout();
        assertEquals(4, box(grid).width());
        assertEquals(4, box(grid).height());
        assertEquals(34, box(image).width());
        assertEquals(34, box(image).height());
        tree.setStyle(image, LayoutStyle.builder().aspectRatio(1d).padding(Edges.all(px(2)))
                .alignSelf(Alignment.STRETCH).justifySelf(Alignment.STRETCH).build());
        layout();
        assertEquals(4, box(image).width());
        assertEquals(4, box(image).height());
    }

    @Test void replacedGridItemKeepsItsNaturalHeightWhenAColumnIsWider() {
        NodeId outer = child(root, LayoutStyle.builder().display(Display.GRID)
                .justifyContent(Alignment.NORMAL).alignItems(Alignment.NORMAL).justifyItems(Alignment.NORMAL));
        NodeId grid = child(outer, LayoutStyle.builder().display(Display.GRID)
                .justifyContent(Alignment.NORMAL).alignItems(Alignment.NORMAL).justifyItems(Alignment.NORMAL));
        NodeId image = child(grid, LayoutStyle.builder().overflowX(Overflow.CLIP).overflowY(Overflow.CLIP).aspectRatio(1d).minHeight(percent(100)));
        tree.setMeasureCallback(image, (key, input) -> MeasureResult.of(20, 20));
        layout();
        assertEquals(20, box(image).height());
        assertEquals(20, box(grid).height());
    }

    @Test void percentageHeightTransfersToAnAutoGridColumnAfterRowsResolve() {
        GridTemplate template = GridTemplate.builder()
                .columns(tracks(GridTemplate.AUTO_TRACK, GridTemplate.AUTO_TRACK)).build();
        NodeId grid = child(root, fixed(50, 40).display(Display.GRID).template(template)
                .justifyItems(Alignment.NORMAL).alignItems(Alignment.NORMAL));
        NodeId image = child(grid, LayoutStyle.builder().aspectRatio(1d).height(percent(100)));
        tree.setMeasureCallback(image, (key, input) -> MeasureResult.of(10, 10));
        NodeId next = child(grid, fixed(10, 10));
        layout();
        assertEquals(40, box(image).width());
        assertEquals(40, box(next).x());
    }

    @Test void tableMinimumDistributesExcessHeightToRows() {
        NodeId table = child(root, LayoutStyle.builder().display(Display.TABLE).minHeight(px(50)));
        NodeId row = child(table, LayoutStyle.builder().display(Display.TABLE_ROW));
        NodeId cell = child(row, LayoutStyle.builder().display(Display.TABLE_CELL).alignSelf(Alignment.CENTER));
        NodeId content = child(cell, fixed(30, 10));
        layout();
        assertEquals(50, box(row).height());
        assertEquals(50, box(cell).height());
        assertEquals(20, box(content).y());
    }

    @Test void inlineImageStopsMarginCollapseAtItsLineBox() {
        NodeId body = child(root, LayoutStyle.builder().margin(Edges.all(px(8))));
        NodeId paragraph = child(body, LayoutStyle.builder().margin(Edges.verticalHorizontal(px(16), px(0))));
        tree.setInlineContentProvider(paragraph, key -> new Monospace(""));
        NodeId icon = child(paragraph, fixed(20, 20).display(Display.INLINE));
        tree.setMeasureCallback(icon, (key, input) -> MeasureResult.of(20, 20));
        layout();
        assertEquals(16, box(body).y());
        assertEquals(23, box(body).height());
        assertEquals(16, box(icon).y());
    }

    @Test void emptyFirstBlockDoesNotPreventFollowingMarginFromCollapsing() {
        NodeId body = child(root, LayoutStyle.builder());
        child(body, LayoutStyle.builder());
        NodeId first = child(body, fixed(20, 20).margin(Edges.all(px(10))));
        layout();
        assertEquals(10, box(body).y());
        assertEquals(20, box(body).height());
        assertEquals(10, box(first).y());
    }

    @Test void blockInInlineUsesContainingBlockWidthAndPercentageHeight() {
        NodeId block = child(root, fixed(100, 60));
        NodeId inline = child(block, LayoutStyle.builder().display(Display.INLINE));
        NodeId inner = child(inline, LayoutStyle.builder().width(px(20)).height(percent(50)));
        layout();
        assertEquals(30, box(inner).height());
        assertEquals(100, box(inline).width());
    }

    @Test void inlineGridExportsTheFirstRowBaselineToItsLine() {
        NodeId line = child(root, LayoutStyle.builder());
        tree.setInlineContentProvider(line, key -> new Monospace(""));
        NodeId grid = child(line, fixed(40, 30).display(Display.INLINE_GRID));
        NodeId item = child(grid, LayoutStyle.builder());
        tree.setInlineContentProvider(item, key -> new Monospace("a"));
        layout();
        assertEquals(30, box(line).height());
        assertEquals(0, box(grid).y());
    }

    @Test void textInAnAnonymousTableCellRetainsItsLineHeight() {
        NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX));
        NodeId table = child(owner, LayoutStyle.builder().display(Display.TABLE).width(percent(50)));
        tree.setInlineContentProvider(table, key -> new Monospace("abc"));
        layout();
        assertEquals(50, box(table).width());
        assertEquals(10, box(table).height());
        assertEquals(10, box(owner).height());
    }

    @Test void gridPercentageHeightUsesTheTrackAfterSizing() {
        NodeId wrapper = child(root, fixed(50, 40));
        NodeId grid = child(wrapper, twoRowGrid().height(percent(100)));
        NodeId first = child(grid, LayoutStyle.builder().height(percent(100)));
        tree.setInlineContentProvider(first, owner -> new Monospace("XXXXX"));
        NodeId second = child(grid, LayoutStyle.builder().height(percent(100)));
        layout();
        assertEquals(10, box(first).height());
        assertEquals(30, box(second).height());
        tree.setStyle(wrapper, fixed(50, 110).build());
        layout();
        assertEquals(10, box(first).height());
        assertEquals(100, box(second).height());
    }

    @Test void gridAutoHeightIsRestoredAfterChangingAPercentageItem() {
        NodeId wrapper = child(root, fixed(10, 10));
        NodeId grid = child(wrapper, twoRowGrid());
        NodeId item = child(grid, LayoutStyle.builder().width(percent(100)).height(percent(100)));
        tree.setInlineContentProvider(item, owner -> new Monospace("XXXXX"));
        child(grid, LayoutStyle.builder().width(percent(100)).height(percent(100)));
        LayoutStyle original = tree.getStyle(item);
        layout();
        double height = box(grid).height();
        tree.setStyle(item, fixed(37, 19).build());
        layout();
        assertTrue(box(grid).height() > height);
        tree.setStyle(item, original);
        layout();
        assertEquals(height, box(grid).height());
        assertTrue(layout().cacheHit());
    }

    @Test void rootConstraintsAndViewportAreIndependent() {
        NodeId a = child(root, LayoutStyle.builder().width(percent(50)).height(vh(5)));
        tree.compute(root, LayoutConstraints.width(120), viewport);
        assertEquals(120, box(root).width());
        assertEquals(60, box(a).width());
        assertEquals(30, box(a).height());
        assertEquals(30, box(root).height());
        tree.compute(root, LayoutConstraints.width(120), LayoutEnvironment.of(900, 800));
        assertEquals(40, box(a).height());
    }

    @Test void measuredRootGetsLimitAndFontVersion() {
        AtomicInteger calls = new AtomicInteger();
        tree.setMeasureCallback(root, (owner, input) -> {
            assertEquals(MeasureMode.AT_MOST, input.widthMode());
            assertEquals(50, input.availableWidth());
            calls.incrementAndGet();
            return new MeasureResult(30, 60, 9);
        });
        LayoutConstraints limit = LayoutConstraints.available(50, 40);
        tree.compute(root, limit, viewport);
        assertEquals(30, box(root).width());
        assertEquals(40, box(root).height());
        assertEquals(9, tree.getLayout(root).baseline());
        assertTrue(tree.compute(root, limit, viewport).cacheHit());
        tree.compute(root, limit, new LayoutEnvironment<>(800, 600, 16, 16, 1));
        assertEquals(2, calls.get());
    }

    @Test void gridReturnsFixedAndFractionalTracks() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fixedTrack(20), fr(1)))
                .rows(tracks(fixedTrack(15))).build();
        tree.setStyle(root, LayoutStyle.builder().display(Display.GRID).template(template)
                .grid(GridStyle.builder().columnGap(px(5)).build()).build());
        child(root, LayoutStyle.builder());
        NodeId b = child(root, LayoutStyle.builder());
        layout();
        assertEquals(25, box(b).x());
        assertEquals(75, box(b).width());
        assertEquals(Arrays.asList(20d, 75d), tree.getGridLayout(root).columnSizes());
        assertEquals(Collections.singletonList(15d), tree.getGridLayout(root).rowSizes());
    }

    @Test void flexOrdersWrapsAndGrows() {
        tree.setStyle(root, LayoutStyle.builder().display(Display.FLEX).flex(FlexStyle.builder()
                .wrap(FlexStyle.Wrap.WRAP).rowGap(px(5)).build()).build());
        NodeId a = child(root, fixed(60, 10));
        NodeId b = child(root, fixed(60, 10).flex(FlexStyle.builder().order(-1).grow(1).build()));
        layout();
        assertEquals(0, box(b).y());
        assertEquals(100, box(b).width());
        assertTrue(box(a).y() >= 15);
    }

    @Test void flexShrinksOnlyTheFlexibleItem() {
        tree.setStyle(root, LayoutStyle.builder().display(Display.FLEX).build());
        NodeId a = child(root, fixed(60, 10).flex(FlexStyle.builder().shrink(0).build()));
        NodeId b = child(root, fixed(60, 10).minWidth(px(0)));
        layout();
        assertEquals(60, box(a).width());
        assertEquals(60, box(b).x());
        assertEquals(40, box(b).width());
    }

    @Test void gridSpanIncludesTheGapAndReservesBothColumns() {
        GridTemplate template = GridTemplate.builder()
                .columns(tracks(fixedTrack(20), fixedTrack(30), fr(1))).build();
        tree.setStyle(root, LayoutStyle.builder().display(Display.GRID).template(template)
                .grid(GridStyle.builder().columnGap(px(5)).build()).build());
        NodeId first = child(root, LayoutStyle.builder().template(spanColumns(2)));
        NodeId second = child(root, LayoutStyle.builder());
        layout();
        assertEquals(55, box(first).width());
        assertEquals(60, box(second).x());
        assertEquals(40, box(second).width());
    }

    @Test void denseColumnFlowAndSelfAlignmentUseTypedStyleValues() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fixedTrack(50), fixedTrack(50)))
                .rows(tracks(fixedTrack(20), fixedTrack(20))).build();
        tree.setStyle(root, LayoutStyle.builder().display(Display.GRID).template(template)
                .gridAutoFlow(GridStyle.AutoFlow.COLUMN_DENSE).build());
        child(root, fixed(20, 10));
        NodeId second = child(root, fixed(20, 10).justifySelf(Alignment.SAFE_END).alignSelf(Alignment.CENTER));
        layout();
        assertEquals(30, box(second).x());
        assertEquals(25, box(second).y());
    }

    @Test void repeatedColumnsRecomputeWhenTheRootIsResized() {
        setRepeatedGridColumns(false);
        child(root, fixed(10, 10));
        layout();
        assertEquals(Arrays.asList(40d, 40d), tree.getGridLayout(root).columnSizes());
        tree.compute(root, LayoutConstraints.exact(200, 60), viewport);
        assertEquals(Arrays.asList(40d, 40d, 40d, 40d), tree.getGridLayout(root).columnSizes());
    }

    private void setRepeatedGridColumns(boolean autoFit) {
        AxisTemplate unit = AxisTemplate.builder()
                .lineNames(Collections.singletonList("cell"))
                .track(fixedTrack(40)).build();
        AxisTemplate columns = AxisTemplate.builder().autoRepeat(autoFit, unit).build();
        tree.setStyle(root, LayoutStyle.builder().display(Display.GRID)
                .template(GridTemplate.builder().columns(columns).build())
                .grid(GridStyle.builder().columnGap(px(10)).build()).build());
    }

    @Test void autoFillKeepsEmptyColumnsAndRepositionsTheLastNamedCellOnResize() {
        setRepeatedGridColumns(false);
        GridTemplate placement = GridTemplate.builder()
                .columnLines(new GridLine(false, -1, "cell", false), GridTemplate.AUTO_LINE).build();
        NodeId item = child(root, fixed(10, 10).template(placement));
        layout();
        assertEquals(Arrays.asList(40d, 40d), tree.getGridLayout(root).columnSizes());
        assertEquals(50, box(item).x());
        tree.compute(root, LayoutConstraints.exact(200, 60), viewport);
        assertEquals(Arrays.asList(40d, 40d, 40d, 40d), tree.getGridLayout(root).columnSizes());
        assertEquals(150, box(item).x());
        layout();
        assertEquals(50, box(item).x());
    }

    @Test void autoFitRecomputesCollapsedColumnsWhenChildrenChange() {
        setRepeatedGridColumns(true);
        child(root, fixed(10, 10));
        layout();
        assertEquals(Arrays.asList(40d, 0d), tree.getGridLayout(root).columnSizes());
        NodeId second = child(root, fixed(10, 10));
        layout();
        assertEquals(Arrays.asList(40d, 40d), tree.getGridLayout(root).columnSizes());
        assertEquals(50, box(second).x());
        tree.removeNode(second);
        layout();
        assertEquals(Arrays.asList(40d, 0d), tree.getGridLayout(root).columnSizes());
    }

    @Test void gridTemplateDefensivelyCopiesParsedAreasAndImplicitTracks() {
        int[] cells = {0, 1, 1, 2};
        Map<String, int[]> areas = new LinkedHashMap<>();
        List<GridTrack> implicit = new ArrayList<>(Arrays.asList(fixedTrack(15), fixedTrack(25)));
        areas.put("panel", cells);
        GridTemplate template = GridTemplate.builder()
                .areas(areas, 1, 2)
                .autoColumns(implicit)
                .build();
        cells[0] = 9;
        areas.clear();
        implicit.clear();
        assertEquals(0, template.areas().get("panel")[0]);
        template.areas().get("panel")[0] = 7;
        assertEquals(0, template.areas().get("panel")[0]);
        assertEquals(1, template.areaRows());
        assertEquals(2, template.areaColumns());
        assertEquals(2, template.implicit(true).size());
        assertThrows(UnsupportedOperationException.class, () -> template.implicit(true).clear());
    }

    @Test void verticalInlineBoxesShareTheOwnersCentralBaseline() {
        NodeId owner = child(root, fixed(50, 30).writingMode(WritingMode.VERTICAL_RL));
        tree.setInlineContentProvider(owner, key -> new Monospace(""));
        NodeId first = child(owner, fixed(6, 10).display(Display.INLINE_BLOCK));
        NodeId second = child(owner, fixed(20, 10).display(Display.INLINE_BLOCK));
        NodeId next = child(owner, fixed(10, 20).display(Display.INLINE_BLOCK));
        layout();
        assertEquals(37, box(first).x());
        assertEquals(30, box(second).x());
        assertEquals(18, box(next).x());
    }

    @Test void trailingSpaceBelongsToTheInlineOnlyWhenTheNextRunConsumesIt() {
        NodeId line = child(root, LayoutStyle.builder().width(px(100)));
        NodeId first = child(line, LayoutStyle.builder().display(Display.INLINE));
        NodeId second = child(line, LayoutStyle.builder().display(Display.INLINE));
        tree.setInlineContentProvider(first, key -> new Monospace("aa bb "));
        tree.setInlineContentProvider(second, key -> new Monospace("  xx ", WhiteSpace.PRE));
        layout();
        assertEquals(30, box(first).width());
        assertEquals(30, box(second).x());
        assertEquals(25, box(second).width());
        tree.setInlineContentProvider(second, key -> new Monospace("bb"));
        tree.setStyle(line, LayoutStyle.builder().width(px(32)).build());
        layout();
        assertEquals(25, box(first).width());
        assertEquals(0, box(second).x());
        assertEquals(10, box(second).y());
    }

    @Test void inlineWhitespaceDistinguishesIdeographicAndNonBreakingSpaces() {
        Monospace content = new Monospace("word");
        assertNull(content.direct(" \u3000\t"));
        assertNotNull(content.direct("\u00a0"));
    }

    @Test void finalTextWidthDrivesHeightAfterMaxWidthAndAbsoluteInsets() {
        tree.setStyle(root, LayoutStyle.builder().position(PositionType.RELATIVE).build());
        NodeId limited = child(root, LayoutStyle.builder().maxWidth(px(15)).padding(Edges.all(px(2))));
        NodeId positioned = child(root, LayoutStyle.builder().position(PositionType.ABSOLUTE)
                .inset(new Insets(auto(), px(45), auto(), px(40))));
        for (NodeId node : Arrays.asList(limited, positioned)) {
            tree.setInlineContentProvider(node, owner -> new Monospace("abc def"));
        }
        layout();
        assertEquals(19, box(limited).width());
        assertEquals(24, box(limited).height());
        assertEquals(40, box(positioned).x());
        assertEquals(24, tree.natural(limited).height());
        assertEquals(24, tree.naturalAtContentWidth(limited, 100).height());
        assertEquals(20, tree.natural(positioned).height());
        for (NodeId node : Arrays.asList(limited, positioned)) {
            assertEquals(15, tree.getLayout(node).contentBox().width());
            assertEquals(Arrays.asList("abc", "def"), tree.getWrappedText(node).lines());
            assertEquals(20, tree.getLayout(node).contentBox().height());
            assertEquals(20, tree.measureText(node).height());
            assertEquals(2, tree.getInlineLayout(node).lines().size());
        }
    }

    @Test void autoHeightIncludesWrappedLinesOfAMaxWidthFlexItem() {
        NodeId row = child(root, LayoutStyle.builder().display(Display.FLEX));
        NodeId label = child(row, LayoutStyle.builder().maxWidth(px(15)).padding(Edges.all(px(2))));
        tree.setInlineContentProvider(label, owner -> new Monospace("abc def"));
        layout();
        assertEquals(19, box(label).width());
        assertEquals(24, box(row).height());
        assertEquals(24, box(label).height());
        assertEquals(2, tree.getInlineLayout(label).lines().size());
    }

    @Test void floatHeightUsesThePercentageWidthOfItsTextChild() {
        NodeId owner = child(root, LayoutStyle.builder().floatType(FloatType.LEFT));
        NodeId label = child(owner, LayoutStyle.builder().width(percent(50)));
        tree.setInlineContentProvider(label, key -> new Monospace("p p"));
        layout();
        assertEquals(15, box(owner).width());
        assertEquals(7.5, box(label).width());
        assertEquals(20, box(owner).height());
        assertEquals(20, box(label).height());
        assertEquals(2, tree.getWrappedText(label).lines().size());
    }

    @Test void zeroWidthTextUsesEmergencyBreaksForHeightAndLineBoxes() {
        for (OverflowWrap mode : OverflowWrap.values()) {
            Monospace text = new Monospace("abcde");
            text.overflowWrap = mode;
            tree.setInlineContentProvider(root, owner -> text);
            tree.compute(root, LayoutConstraints.width(0), viewport);
            int lines = mode == OverflowWrap.NORMAL ? 1 : 5;
            assertEquals(0, box(root).width());
            assertEquals(lines * 10, box(root).height(), mode.name());
            assertEquals(lines * 10, tree.measureText(root).height(), mode.name());
            assertEquals(lines, tree.getWrappedText(root).lines().size(), mode.name());
            assertEquals(lines, tree.getInlineLayout(root).lines().size(), mode.name());
            assertEquals(mode == OverflowWrap.ANYWHERE ? 5 : 25, text.minWidth(), mode.name());
            assertEquals(Collections.singletonList("abcde"), text.wrap(0).lines());
        }
    }

    @Test void inlineTextWrapsAndReportsBaselines() {
        NodeId text = child(root, LayoutStyle.builder().width(px(20)));
        tree.setInlineContentProvider(text, owner -> new Monospace("abc def"));
        layout();
        assertEquals(20, box(text).height());
        assertEquals(7, tree.getLayout(text).baseline());
        assertEquals(2, tree.getInlineLayout(text).lines().size());
        assertEquals(17, tree.getInlineLayout(text).lines().get(1).baseline());
    }

    @Test void clearMovesPastFloat() {
        child(root, fixed(30, 17).floatType(FloatType.LEFT));
        NodeId cleared = child(root, fixed(10, 5).clearType(ClearType.BOTH));
        layout();
        assertEquals(17, box(cleared).y());
    }

    @Test void fixedUsesViewportAndAbsoluteUsesPositionedParent() {
        tree.setStyle(root, LayoutStyle.builder().position(PositionType.RELATIVE).build());
        Insets inset = new Insets(auto(), px(7), px(3), auto());
        NodeId a = child(root, fixed(10, 8).position(PositionType.ABSOLUTE).inset(inset));
        NodeId b = child(root, fixed(10, 8).position(PositionType.FIXED).inset(inset));
        layout();
        assertEquals(83, box(a).x());
        assertEquals(49, box(a).y());
        assertEquals(783, box(b).x());
        assertEquals(589, box(b).y());
    }

    @Test void absoluteOffsetTracksStaticAncestorsWithoutRemeasuringTheirContent() {
        tree.setStyle(root, LayoutStyle.builder().position(PositionType.RELATIVE).build());
        NodeId header = child(root, fixed(100, 10));
        NodeId panel = child(root, fixed(100, 30));
        NodeId inner = child(panel, fixed(80, 20));
        Insets inset = new Insets(px(3), auto(), auto(), px(4));
        NodeId badge = child(inner, fixed(5, 4).position(PositionType.ABSOLUTE).inset(inset));
        NodeId pinned = child(inner, fixed(5, 4).position(PositionType.FIXED).inset(inset));
        NodeId label = child(inner, LayoutStyle.builder());
        AtomicInteger calls = new AtomicInteger();
        tree.setMeasureCallback(label, (owner, input) -> {
            calls.incrementAndGet();
            return MeasureResult.of(12, 6);
        });
        layout();
        assertEquals(3, box(badge).y());
        assertEquals(-7, tree.offset(badge).y);
        int initialCalls = calls.get();
        assertTrue(initialCalls > 0);

        tree.setStyle(header, fixed(100, 30).build());
        assertFalse(layout().cacheHit());
        assertEquals(30, box(label).y());
        assertEquals(3, box(pinned).y());
        assertEquals(3, box(badge).y());
        assertEquals(-27, tree.offset(badge).y);
        assertEquals(initialCalls, calls.get());
        assertTrue(layout().cacheHit());
        Rect incremental = box(badge);
        tree.markSubtreeDirty(root);
        layout();
        assertEquals(incremental.y(), box(badge).y());
    }

    @Test void horizontalMovementRespectsTheNearestPositionedAncestor() {
        tree.setStyle(root, LayoutStyle.builder().display(Display.FLEX).position(PositionType.RELATIVE).build());
        NodeId sidebar = child(root, fixed(10, 30));
        NodeId panel = child(root, fixed(60, 30));
        NodeId anchor = child(panel, fixed(40, 15).position(PositionType.RELATIVE));
        Insets inset = new Insets(px(3), auto(), auto(), px(4));
        NodeId outer = child(panel, fixed(5, 4).position(PositionType.ABSOLUTE).inset(inset));
        NodeId inner = child(anchor, fixed(5, 4).position(PositionType.ABSOLUTE).inset(inset));
        layout();
        assertEquals(4, box(outer).x());
        assertEquals(14, box(inner).x());
        tree.setStyle(sidebar, fixed(30, 30).build());
        layout();
        assertEquals(34, box(inner).x());
        assertEquals(4, box(outer).x());
        assertEquals(-26, tree.offset(outer).x);
        assertTrue(layout().cacheHit());
    }

    @Test void scrollChangesStickyPositionWithoutStyleChanges() {
        AtomicInteger top = new AtomicInteger();
        tree.setScrollProvider(root, owner -> new ScrollInfo(0, top.get(), 100, 60, 100, 200));
        child(root, fixed(100, 25));
        NodeId sticky = child(root, fixed(30, 10).position(PositionType.STICKY)
                .inset(new Insets(px(5), auto(), auto(), auto())));
        layout();
        assertEquals(25, box(sticky).y());
        top.set(40);
        assertFalse(layout().cacheHit());
        assertEquals(5, box(sticky).y());
        assertTrue(layout().cacheHit());
    }

    @Test void resizingLastRowUpdatesCellsInAnUnmovedTableRow() {
        NodeId table = child(root, LayoutStyle.builder().display(Display.TABLE).width(px(100)));
        NodeId group = child(table, LayoutStyle.builder().display(Display.TABLE_ROW_GROUP));
        NodeId first = child(group, LayoutStyle.builder().display(Display.TABLE_ROW));
        NodeId spanning = child(first, LayoutStyle.builder().display(Display.TABLE_CELL)
                .table(new TableStyle(TableStyle.Layout.AUTO, 1, 2)));
        child(spanning, LayoutStyle.builder().height(px(10)));
        NodeId other = child(first, LayoutStyle.builder().display(Display.TABLE_CELL));
        child(other, LayoutStyle.builder().height(px(10)));
        NodeId second = child(group, LayoutStyle.builder().display(Display.TABLE_ROW));
        NodeId cell = child(second, LayoutStyle.builder().display(Display.TABLE_CELL));
        NodeId content = child(cell, LayoutStyle.builder().height(px(10)));
        layout();
        assertEquals(50, box(spanning).width());
        tree.setStyle(content, fixed(37, 19).build());
        layout();
        Rect updated = box(spanning);
        assertEquals(29, updated.height());
        tree.markSubtreeDirty(root);
        layout();
        assertEquals(box(spanning).width(), updated.width());
        assertEquals(box(spanning).height(), updated.height());
    }

    @Test void nestedFlexColumnReallocatesSpaceWhenOnlyItsHeightChanges() {
        FlexStyle column = FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).grow(1).build();
        tree.setStyle(root, LayoutStyle.builder().display(Display.FLEX).flex(column).build());
        NodeId inner = child(root, LayoutStyle.builder().display(Display.FLEX).flex(column));
        FlexStyle grow = FlexStyle.builder().grow(1).build();
        child(inner, LayoutStyle.builder().flex(grow));
        NodeId second = child(inner, LayoutStyle.builder().flex(grow));
        NodeId footer = child(root, LayoutStyle.builder());
        layout();
        assertEquals(30, box(second).y());
        tree.setStyle(footer, fixed(10, 20).build());
        layout();
        assertEquals(40, box(inner).height());
        assertEquals(20, box(second).y());
        assertEquals(20, box(second).height());
    }

    @Test void columnMinimumUsesTheCurrentPercentageBasisAfterASiblingEdit() {
        NodeId outer = child(root, fixed(100, 50));
        FlexStyle column = FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build();
        NodeId container = child(outer, LayoutStyle.builder().display(Display.FLEX).flex(column));
        FlexStyle rigid = FlexStyle.builder().shrink(0).build();
        child(container, LayoutStyle.builder().height(px(10)).minHeight(percent(50)).flex(rigid));
        NodeId second = child(container, LayoutStyle.builder().height(percent(50)).flex(rigid));
        NodeId last = child(container, LayoutStyle.builder().height(px(100)).maxHeight(percent(50)).flex(rigid));
        layout();
        tree.setStyle(last, fixed(37, 19).maxHeight(percent(50)).flex(rigid).build());
        layout();
        double y = box(second).y();
        tree.markSubtreeDirty(root);
        layout();
        assertEquals(box(second).y(), y);
    }

    @Test void tableCellSpansBothColumns() {
        NodeId table = child(root, LayoutStyle.builder().display(Display.TABLE).width(px(100)));
        NodeId row = child(table, LayoutStyle.builder().display(Display.TABLE_ROW));
        child(row, fixed(30, 10).display(Display.TABLE_CELL));
        child(row, fixed(70, 10).display(Display.TABLE_CELL));
        NodeId next = child(table, LayoutStyle.builder().display(Display.TABLE_ROW));
        NodeId cell = child(next, LayoutStyle.builder().display(Display.TABLE_CELL)
                .table(new TableStyle(TableStyle.Layout.AUTO, 2, 1)).height(px(10)));
        layout();
        assertEquals(100, box(cell).width());
        assertEquals(10, box(cell).y());
    }

    @Test void autoHeightColumnMeasuresTextAtItsUsedCrossWidth() {
        for (FlexStyle.Wrap wrap : FlexStyle.Wrap.values()) {
            FlexStyle column = FlexStyle.builder().direction(FlexStyle.Direction.COLUMN)
                    .wrap(wrap).rowGap(px(3)).build();
            NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX).width(px(25)).flex(column));
            NodeId paragraph = child(owner, LayoutStyle.builder().maxWidth(px(15)));
            tree.setInlineContentProvider(paragraph, key -> new Monospace("aa bb cc dd"));
            NodeId footer = child(owner, fixed(10, 7));
            layout();
            assertEquals(40, box(paragraph).height(), wrap.toString());
            assertEquals(50, box(owner).height(), wrap.toString());
            assertEquals(43, box(footer).y() - box(owner).y(), wrap.toString());
        }
    }

    @Test void columnDirectTextWrapsWhileNowrapAndUnconstrainedNaturalStaySingleLine() {
        FlexStyle column = FlexStyle.builder().direction(FlexStyle.Direction.COLUMN).build();
        NodeId owner = child(root, LayoutStyle.builder().display(Display.FLEX).width(px(15)).flex(column));
        tree.setInlineContentProvider(owner, key -> new Monospace("aa bb cc dd"));
        NodeId nowrap = child(root, LayoutStyle.builder().display(Display.FLEX).width(px(15)).flex(column));
        tree.setInlineContentProvider(nowrap, key -> new Monospace("aa bb cc dd", WhiteSpace.NOWRAP));
        NodeId natural = child(root, LayoutStyle.builder().display(Display.INLINE_FLEX).flex(column));
        tree.setInlineContentProvider(natural, key -> new Monospace("aa bb cc dd"));
        assertEquals(10, tree.unconstrainedNatural(natural, false).height());
        layout();
        assertEquals(40, box(owner).height());
        assertEquals(4, tree.directTextLayouts(owner).get(0).wrapped().lines().size());
        assertEquals(10, box(nowrap).height());
    }

    private static final class Monospace extends InlineContent {
        Monospace(String value) { this(value, WhiteSpace.NORMAL); }
        Monospace(String value, WhiteSpace mode) { super(value, 10, mode); }
        public double width(String value) { return value.length() * 5; }
        public double baseline() { return 7; }
        public InlineContent run(String value) { return new Monospace(value, whiteSpace); }
    }
}
