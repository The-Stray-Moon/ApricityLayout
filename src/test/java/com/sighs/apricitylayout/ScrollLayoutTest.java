package com.sighs.apricitylayout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.scroll.*;
import com.sighs.apricitylayout.api.style.*;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static com.sighs.apricitylayout.api.style.Length.*;
import static org.junit.jupiter.api.Assertions.*;

class ScrollLayoutTest {
    private final LayoutTree<String> tree = new LayoutTree<>();
    private final NodeId root = tree.createNode("root");
    private final LayoutConstraints constraints = LayoutConstraints.exact(100, 60);
    private final LayoutEnvironment<String> env = LayoutEnvironment.of(100, 60);

    private NodeId add(NodeId parent, LayoutStyle.Builder style) {
        NodeId child = tree.createNode("child");
        tree.setStyle(child, style.build());
        tree.appendChild(parent, child);
        return child;
    }
    private LayoutStyle.Builder fixed(int w, int h) { return LayoutStyle.builder().width(px(w)).height(px(h)); }
    private LayoutStyle.Builder scroll(Overflow value) { return LayoutStyle.builder().overflowX(value).overflowY(value); }
    private ScrollMetrics layout() {
        tree.compute(root, constraints, env);
        return tree.getScrollMetrics(root);
    }

    @Test void defaultOverlayTracksStillReportOverflowAndDoNotReduceThePort() {
        tree.setStyle(root, scroll(Overflow.AUTO).build());
        add(root, fixed(141, 80));
        ScrollMetrics result = layout();
        assertEquals(41, result.maxScrollLeft());
        assertEquals(20, result.maxScrollTop());
        assertEquals(0, result.verticalGutter());
        assertTrue(result.horizontal() && result.vertical());
        assertSame(result, layout());
    }

    @Test void independentlySizedTracksTriggerEachOtherAndDisappear() {
        tree.setStyle(root, scroll(Overflow.AUTO).scrollbar(new ScrollbarStyle(ScrollbarGutter.AUTO, 5, 8)).build());
        NodeId child = add(root, fixed(97, 61));
        ScrollMetrics result = layout();
        assertEquals(5, result.maxScrollLeft());
        assertEquals(6, result.maxScrollTop());
        assertEquals(92, tree.getLayout(root).contentSize().width());
        tree.removeChild(root, child);
        result = layout();
        assertEquals(100, result.content().width());
        assertEquals(60, result.port().height());
        assertFalse(result.vertical() || result.horizontal());
    }

    @Test void pausedPassDoesNotPublishProvisionalGeometryOrResetScrollbars() {
        tree.setStyle(root, scroll(Overflow.AUTO).scrollbar(new ScrollbarStyle(ScrollbarGutter.AUTO, 8, 8)).build());
        NodeId child = add(root, LayoutStyle.builder().height(px(65)));
        ScrollMetrics saved = layout();
        assertEquals(92, tree.resolveBoxMetrics(child).innerSize().width());
        ScrollPass pass = tree.beginScrollPass(java.util.Collections.singletonList(root));
        try (ScrollPass.Scope ignored = pass.enter()) {
            assertFalse(pass.advance());
            assertEquals(100, tree.resolve(child).contentSize().width());
        }
        assertSame(saved, tree.getScrollMetrics(root));
        assertEquals(92, tree.getLayout(child).contentSize().width());
        assertEquals(92, tree.resolveBoxMetrics(child).innerSize().width());
        pass.cancel();
        assertEquals(92, layout().port().width());
    }

    @Test void paddingBelongsToBothMeasurements() {
        tree.setStyle(root, scroll(Overflow.AUTO).padding(Edges.all(px(10))).build());
        assertEquals(100, layout().content().width());
        add(root, fixed(100, 50));
        assertEquals(120, layout().content().width());
        assertEquals(10, layout().maxScrollTop());
    }

    @Test void onlyInFlowContentAddsEndPaddingToScrollableOverflow() {
        NodeId wrapper = add(root, fixed(170, 140));
        for (Overflow mode : new Overflow[]{Overflow.CLIP, Overflow.VISIBLE, Overflow.HIDDEN}) {
            tree.setStyle(root, scroll(mode).padding(Edges.verticalHorizontal(px(4), px(6))).build());
            ScrollMetrics metrics = layout();
            assertEquals(mode == Overflow.HIDDEN ? 182 : 176, metrics.content().width());
            assertEquals(mode == Overflow.HIDDEN ? 148 : 144, metrics.content().height());
        }
        tree.setStyle(wrapper, fixed(25, 20).build());
        add(wrapper, fixed(170, 140));
        assertEquals(176, layout().content().width());
        assertEquals(144, layout().content().height());
    }

    @Test void visibleDescendantsPropagateUntilClipped() {
        tree.setStyle(root, scroll(Overflow.AUTO).build());
        NodeId wrapper = add(root, fixed(40, 20));
        add(wrapper, fixed(160, 130));
        assertEquals(60, layout().maxScrollLeft());
        tree.setStyle(wrapper, fixed(40, 20).overflowX(Overflow.CLIP).build());
        assertEquals(0, layout().maxScrollLeft());
        assertEquals(70, layout().maxScrollTop());
        tree.setStyle(wrapper, fixed(40, 20).overflowY(Overflow.HIDDEN).build());
        assertEquals(0, layout().maxScrollTop());
        assertEquals(110, tree.getScrollMetrics(wrapper).maxScrollTop());
    }

    @Test void floatingAndAbsoluteBoxesContributeButFixedAndHiddenDoNot() {
        tree.setStyle(root, scroll(Overflow.AUTO).position(PositionType.RELATIVE).build());
        NodeId wrapper = add(root, fixed(12, 12).overflowX(Overflow.CLIP));
        add(wrapper, fixed(30, 10).position(PositionType.ABSOLUTE).inset(new Insets(px(65), auto(), auto(), px(90))));
        add(root, fixed(500, 500).display(Display.NONE));
        add(root, fixed(500, 500).position(PositionType.FIXED));
        assertEquals(20, layout().maxScrollLeft());
        assertEquals(15, layout().maxScrollTop());
        add(root, fixed(140, 10).floatType(FloatType.LEFT));
        assertEquals(40, layout().maxScrollLeft());
    }

    @Test void positionedBoxesOutsideTheReachableQuadrantDoNotEnlargeTheOtherAxis() {
        tree.setStyle(root, scroll(Overflow.AUTO).position(PositionType.RELATIVE).build());
        add(root, fixed(50, 50).position(PositionType.ABSOLUTE).inset(new Insets(px(100), auto(), auto(), px(-100))));
        add(root, fixed(50, 50).position(PositionType.ABSOLUTE).inset(new Insets(px(-100), auto(), auto(), px(100))));
        assertEquals(0, layout().maxScrollLeft());
        assertEquals(0, layout().maxScrollTop());
    }

    @Test void textAndScrollOffsetsAreIndependent() {
        AtomicInteger calls = new AtomicInteger(), left = new AtomicInteger();
        tree.setStyle(root, scroll(Overflow.AUTO).build());
        tree.setScrollProvider(root, key -> new ScrollInfo(left.get(), 0, 100, 60, 0, 0));
        NodeId child = add(root, fixed(50, 15));
        tree.setInlineContentProvider(child, key -> new InlineContent("abcdefghijk", 10, InlineContent.WhiteSpace.NORMAL) {
            public double baseline() { return 8; }
            public double width(String line) { calls.incrementAndGet(); return line.length() * 10; }
            public InlineContent run(String value) { return this; }
        });
        ScrollMetrics result = layout();
        assertEquals(10, result.maxScrollLeft());
        int measurements = calls.get();
        left.set(8);
        assertEquals(0, tree.compute(root, constraints, env).measuredNodes());
        assertEquals(-8, tree.getLayout(child).borderBox().x());
        assertSame(result, tree.getScrollMetrics(root));
        assertEquals(measurements, calls.get());
    }

    @Test void stableRequiresScrollableOverflowAndScrollIsMandatory() {
        for (Overflow overflow : Overflow.values()) {
            tree.setStyle(root, scroll(overflow).scrollbar(new ScrollbarStyle(ScrollbarGutter.STABLE, 4, 8)).build());
            ScrollMetrics m = layout();
            assertEquals(overflow.scrollable() ? 92 : 100, m.port().width());
            assertEquals(overflow == Overflow.SCROLL ? 56 : 60, m.port().height());
        }
        assertEquals(Overflow.HIDDEN, Overflow.CLIP.pairedWith(Overflow.AUTO));
        assertEquals(Overflow.AUTO, Overflow.VISIBLE.pairedWith(Overflow.HIDDEN));
    }
}
