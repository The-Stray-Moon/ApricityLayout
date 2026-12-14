package com.sighs.apricitylayout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.scroll.ScrollInfo;
import com.sighs.apricitylayout.api.scroll.ScrollMetrics;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.api.style.PositionType;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static com.sighs.apricitylayout.api.style.Length.auto;
import static com.sighs.apricitylayout.api.style.Length.px;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ScrollPositionTest {
    private final LayoutTree<String> tree = new LayoutTree<>();
    private final NodeId root = tree.createNode("root");

    private NodeId child(NodeId parent, LayoutStyle.Builder style) {
        NodeId child = tree.createNode("child");
        tree.setStyle(child, style.build());
        tree.appendChild(parent, child);
        return child;
    }

    private LayoutStyle.Builder fixed(int width, int height) {
        return LayoutStyle.builder().width(px(width)).height(px(height));
    }

    private void layout() {
        tree.compute(root, LayoutConstraints.exact(100, 60), LayoutEnvironment.of(100, 60));
    }

    @Test void stickyUsesTheFinalContentHeightOnTheFirstScrolledFrame() {
        tree.setStyle(root, LayoutStyle.builder().overflowY(Overflow.AUTO).build());
        tree.setScrollProvider(root, owner -> new ScrollInfo(0, 80, 100, 60, 0, 0));
        NodeId sticky = child(root, fixed(80, 10).position(PositionType.STICKY)
                .inset(new Insets(px(0), auto(), auto(), auto())));
        child(root, fixed(80, 150));
        layout();
        assertEquals(100, tree.getScrollMetrics(root).maxScrollTop());
        assertEquals(0, tree.getLayout(sticky).borderBox().y());
        assertEquals(0, tree.resolve(sticky).borderBox().y());
    }

    @Test void absoluteDescendantScrollsWithItsContainingBlockAndBypassesStaticScrollers() {
        tree.setStyle(root, LayoutStyle.builder().position(PositionType.RELATIVE).overflowY(Overflow.AUTO).build());
        AtomicInteger outer = new AtomicInteger();
        tree.setScrollProvider(root, owner -> new ScrollInfo(0, outer.get(), 100, 60, 0, 0));
        NodeId scroller = child(root, fixed(80, 30).overflowY(Overflow.AUTO));
        tree.setScrollProvider(scroller, owner -> new ScrollInfo(0, 20, 80, 30, 0, 0));
        NodeId absolute = child(scroller, fixed(40, 40).position(PositionType.ABSOLUTE)
                .inset(new Insets(px(10), auto(), auto(), px(10))));
        NodeId normal = child(scroller, fixed(40, 120));
        child(root, fixed(40, 80));
        layout();
        assertEquals(-20, tree.getLayout(normal).borderBox().y());
        assertEquals(10, tree.getLayout(absolute).borderBox().y());
        outer.set(5);
        layout();
        assertEquals(-25, tree.getLayout(normal).borderBox().y());
        assertEquals(5, tree.getLayout(absolute).borderBox().y());
    }

    @Test void inlineFlexItemUsesItsBlockDisplayForOverflow() {
        tree.setStyle(root, LayoutStyle.builder().display(Display.FLEX).build());
        NodeId item = child(root, fixed(80, 30).display(Display.INLINE).overflowY(Overflow.AUTO));
        child(item, fixed(120, 100));
        layout();
        assertEquals(Display.BLOCK, tree.getUsedDisplay(item));
        assertEquals(40, tree.getScrollMetrics(item).maxScrollLeft());
        assertEquals(70, tree.getScrollMetrics(item).maxScrollTop());
    }

    @Test void hiddenAncestorClearsDescendantMetricsUntilShownAgain() {
        NodeId parent = child(root, fixed(90, 50));
        NodeId scroller = child(parent, fixed(70, 30).overflowY(Overflow.AUTO));
        child(scroller, fixed(120, 100));
        layout();
        assertEquals(70, tree.getScrollMetrics(scroller).maxScrollTop());
        tree.setStyle(parent, LayoutStyle.builder().display(Display.NONE).build());
        layout();
        assertFalse(tree.getLayout(scroller).isVisible());
        ScrollMetrics hidden = tree.getScrollMetrics(scroller);
        assertEquals(0, hidden.port().width());
        assertEquals(0, hidden.content().height());
        assertEquals(0, hidden.maxScrollTop());
        tree.setStyle(parent, fixed(90, 50).build());
        layout();
        assertEquals(70, tree.getScrollMetrics(scroller).maxScrollTop());
    }
}
