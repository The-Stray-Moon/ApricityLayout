package com.sighs.apricitylayout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.scroll.ScrollbarGutter;
import com.sighs.apricitylayout.api.scroll.ScrollbarStyle;
import com.sighs.apricitylayout.api.style.Alignment;
import com.sighs.apricitylayout.api.style.Direction;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.FlexStyle;
import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.api.style.PositionType;
import com.sighs.apricitylayout.api.style.WritingMode;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static com.sighs.apricitylayout.api.style.GridTemplate.AxisTemplate.tracks;
import static com.sighs.apricitylayout.api.style.GridTemplate.GridTrack.fr;
import static com.sighs.apricitylayout.api.style.Length.percent;
import static com.sighs.apricitylayout.api.style.Length.px;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ScrollSizingTest {
    private final LayoutTree<String> tree = new LayoutTree<>();
    private final NodeId root = tree.createNode("root");

    private static LayoutStyle.Builder stable() {
        return LayoutStyle.builder().overflowY(Overflow.AUTO)
                .scrollbar(new ScrollbarStyle(ScrollbarGutter.STABLE_BOTH_EDGES, 6, 8));
    }

    private NodeId child(NodeId parent, LayoutStyle.Builder style) {
        NodeId node = tree.createNode("child");
        tree.appendChild(parent, node);
        tree.setStyle(node, style.build());
        return node;
    }

    private void layout() {
        tree.compute(root, LayoutConstraints.exact(100, 60), LayoutEnvironment.of(400, 300));
    }

    private Rect border(NodeId node) { return tree.getLayout(node).borderBox(); }

    private static class Text extends InlineContent {
        Text(String content) { super(content, 10, WhiteSpace.NORMAL); wordBreak = WordBreak.BREAK_ALL; }
        @Override public double width(String value) { return value.length() * 10; }
        @Override public double baseline() { return 8; }
        @Override public InlineContent run(String content) { return new Text(content); }
    }

    @Test void naturalSizesIncludeGuttersAndConstrainedTextUsesTheRemainingWidthOnce() {
        NodeId node = child(root, stable().overflowX(Overflow.SCROLL));
        tree.setInlineContentProvider(node, value -> new Text("abcdefghi"));
        Size preferred = tree.natural(node);
        assertEquals(106, preferred.width());
        assertEquals(16, preferred.height());
        assertEquals(26, tree.minContent(node).width());
        assertEquals(26, tree.naturalAtContentWidth(node, 100).height());
        layout();
        assertEquals(100, border(node).width());
        assertEquals(26, border(node).height());
        assertEquals(84, tree.getLayout(node).contentBox().width());
        assertEquals(Arrays.asList("abcdefgh", "i"), tree.getWrappedText(node).lines());
    }

    @Test void percentageChildrenSeeTheSameSpaceAsTheFinalBox() {
        NodeId node = child(root, stable().width(px(100)).height(px(60)).overflowX(Overflow.SCROLL));
        NodeId nested = child(node, LayoutStyle.builder().width(percent(50)).height(percent(50)));
        layout();
        assertEquals(8, border(nested).x());
        assertEquals(42, border(nested).width());
        assertEquals(27, border(nested).height());
    }

    @Test void gridTracksAndFlexItemsStartInsideTheReservedLeadingEdge() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fr(1), fr(1))).build();
        NodeId container = child(root, stable().display(Display.GRID).template(template));
        NodeId left = child(container, LayoutStyle.builder().height(px(8)));
        NodeId right = child(container, LayoutStyle.builder().height(px(8)));
        NodeId row = child(root, stable().display(Display.FLEX));
        NodeId fill = child(row, LayoutStyle.builder().flex(FlexStyle.builder().grow(1).build()).height(px(10)));
        layout();
        assertEquals(8, border(left).x());
        assertEquals(42, border(left).width());
        assertEquals(50, border(right).x());
        assertEquals(8, border(fill).x());
        assertEquals(84, border(fill).width());
    }

    @Test void autoFillRecountsColumnsWhenTheScrollbarAppearsAndDisappears() {
        GridTemplate.AxisTemplate unit = tracks(GridTemplate.GridTrack.fixed(px(48)));
        GridTemplate template = GridTemplate.builder()
                .columns(GridTemplate.AxisTemplate.builder().autoRepeat(false, unit).build()).build();
        tree.setStyle(root, LayoutStyle.builder().display(Display.GRID).template(template)
                .overflowY(Overflow.AUTO).scrollbar(new ScrollbarStyle(ScrollbarGutter.AUTO, 6, 8)).build());
        child(root, LayoutStyle.builder().height(px(10)));
        layout();
        assertEquals(Arrays.asList(48d, 48d), tree.getGridLayout(root).columnSizes());
        NodeId tall = child(root, LayoutStyle.builder().height(px(80)));
        layout();
        assertEquals(92, tree.getLayout(root).contentBox().width());
        assertEquals(Arrays.asList(48d), tree.getGridLayout(root).columnSizes());
        tree.removeChild(root, tall);
        layout();
        assertEquals(Arrays.asList(48d, 48d), tree.getGridLayout(root).columnSizes());
    }

    @Test void addingAndRemovingOverflowReflowsGridTracksAndTextInTheSamePass() {
        GridTemplate template = GridTemplate.builder().columns(tracks(fr(1))).build();
        tree.setStyle(root, LayoutStyle.builder().display(Display.GRID).template(template).alignContent(Alignment.START)
                .overflowY(Overflow.AUTO).scrollbar(new ScrollbarStyle(ScrollbarGutter.AUTO, 6, 8)).build());
        NodeId text = child(root, LayoutStyle.builder());
        tree.setInlineContentProvider(text, value -> new Text("0123456789"));
        layout();
        assertEquals(100, border(text).width());
        assertEquals(10, border(text).height());
        NodeId extra = child(root, LayoutStyle.builder().height(px(60)));
        layout();
        assertEquals(92, border(text).width());
        assertEquals(20, border(text).height());
        assertEquals(Arrays.asList("012345678", "9"), tree.getWrappedText(text).lines());
        assertEquals(20, tree.getScrollMetrics(root).maxScrollTop());
        tree.removeChild(root, extra);
        layout();
        assertEquals(100, border(text).width());
        assertEquals(10, border(text).height());
        assertEquals(1, tree.getWrappedText(text).lines().size());
        assertEquals(0, tree.getScrollMetrics(root).maxScrollTop());
    }

    @Test void rightToLeftUsesTheLeftGutterForContentAndPositionedChildren() {
        tree.setStyle(root, LayoutStyle.builder().position(PositionType.RELATIVE).direction(Direction.RTL)
                .overflowY(Overflow.AUTO).scrollbar(new ScrollbarStyle(ScrollbarGutter.STABLE, 6, 8)).build());
        NodeId child = child(root, LayoutStyle.builder().position(PositionType.ABSOLUTE).inset(Insets.zero()));
        layout();
        assertEquals(8, tree.getLayout(root).contentBox().x());
        assertEquals(8, border(child).x());
        assertEquals(92, border(child).width());
        assertEquals(60, border(child).height());
    }

    @Test void verticalWritingReservesTopAndBottomUsingTheHorizontalTrackHeight() {
        tree.setStyle(root, stable().writingMode(WritingMode.VERTICAL_RL).position(PositionType.RELATIVE).build());
        NodeId child = child(root, LayoutStyle.builder().position(PositionType.ABSOLUTE).inset(Insets.zero()));
        layout();
        assertEquals(6, tree.getLayout(root).contentBox().y());
        assertEquals(6, border(child).y());
        assertEquals(48, border(child).height());
        assertEquals(100, border(child).width());
    }

    @Test void tableCellTextUsesTheAllocatedColumnWidth() {
        NodeId table = child(root, stable().display(Display.TABLE).width(px(100)));
        NodeId row = child(table, LayoutStyle.builder().display(Display.TABLE_ROW));
        NodeId cell = child(row, LayoutStyle.builder().display(Display.TABLE_CELL));
        tree.setInlineContentProvider(cell, value -> new Text("abcdefghi"));
        layout();
        assertEquals(100, border(table).width());
        assertEquals(8, border(cell).x());
        assertEquals(84, border(cell).width());
        assertEquals(20, border(cell).height());
        assertEquals(2, tree.getWrappedText(cell).lines().size());
    }

    @Test void absoluteInsetsUseTheClientBoxAndFixedInsetsUseTheViewport() {
        NodeId container = child(root, stable().position(PositionType.RELATIVE).height(px(40))
                .padding(Edges.all(px(4))).overflowX(Overflow.SCROLL));
        NodeId absolute = child(container, LayoutStyle.builder().position(PositionType.ABSOLUTE).inset(Insets.zero()));
        NodeId fixed = child(container, LayoutStyle.builder().position(PositionType.FIXED).inset(Insets.zero()));
        layout();
        assertEquals(8, border(absolute).x());
        assertEquals(84, border(absolute).width());
        assertEquals(42, border(absolute).height());
        assertEquals(0, border(fixed).x());
        assertEquals(400, border(fixed).width());
        assertEquals(300, border(fixed).height());
    }
}
