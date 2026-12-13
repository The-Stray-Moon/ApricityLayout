package com.sighs.apricitylayout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;

import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.geometry.LayoutReport;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.style.Direction;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.FlexStyle;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Length;
import com.sighs.apricitylayout.api.style.LengthContext;
import com.sighs.apricitylayout.api.style.LengthExpression;
import com.sighs.apricitylayout.api.style.PositionType;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LayoutTreeTest {
    @Test void lengthResolvesAgainstRuntimeContext() {
        LengthContext context = new LengthContext(200, 10, 16, 800, 600);
        assertEquals(50, Length.percent(25).resolve(context), 0.0001);
        assertEquals(20, Length.em(2).resolve(context), 0.0001);
        assertEquals(160, Length.vw(20).resolve(context), 0.0001);
        assertEquals(140, Length.calc(LengthExpression.percent(50).add(LengthExpression.px(40))).resolve(context), 0.0001);
    }

    @Test void compoundLengthsUseTheCurrentFontViewportAndContainingBlock() {
        LengthContext context = new LengthContext(200, 10, 16, 800, 600);
        Length preferred = Length.sum(Length.percent(25), Length.rem(1));
        Length limit = Length.min(Length.vh(10), Length.vw(10));
        assertEquals(60, Length.clamp(Length.em(2), preferred, limit).resolve(context), 0.0001);
        assertEquals(66, Length.max(preferred, limit).resolve(context), 0.0001);
        assertEquals(20, Length.clamp(Length.em(2), preferred, limit)
                .resolve(new LengthContext(4, 10, 16, 800, 600)), 0.0001);
        assertNull(Length.sum(Length.auto(), Length.px(1)).resolve(context));
    }

    @Test void treePropagatesDirtyAndReusesCleanResults() {
        LayoutTree<String> tree = new LayoutTree<String>();
        NodeId root = tree.createNode("root");
        NodeId child = tree.createNode("child");
        tree.appendChild(root, child);
        tree.setStyle(root, LayoutStyle.builder().width(Length.px(100)).height(Length.px(40)).build());
        tree.setStyle(child, LayoutStyle.builder().width(Length.px(20)).height(Length.px(10)).build());
        LayoutReport first = tree.compute(root, LayoutConstraints.exact(100, 40), LayoutEnvironment.<String>of(100, 40));
        assertTrue(first.computedNodes() >= 2);
        LayoutReport second = tree.compute(root, LayoutConstraints.exact(100, 40), LayoutEnvironment.<String>of(100, 40));
        assertTrue(second.cacheHit());
        assertEquals(0, second.computedNodes());
        tree.setStyle(child, LayoutStyle.builder().width(Length.px(30)).height(Length.px(10)).build());
        LayoutReport third = tree.compute(root, LayoutConstraints.exact(100, 40), LayoutEnvironment.<String>of(100, 40));
        assertFalse(third.cacheHit());
        assertTrue(third.computedNodes() >= 2);
    }

    @Test void blockAndFlexProduceChildGeometry() {
        LayoutTree<String> tree = new LayoutTree<String>();
        NodeId root = tree.createNode("root");
        NodeId first = tree.createNode("first");
        NodeId second = tree.createNode("second");
        tree.appendChild(root, first); tree.appendChild(root, second);
        tree.setStyle(root, LayoutStyle.builder().display(Display.FLEX).width(Length.px(100)).height(Length.px(20)).flex(FlexStyle.builder().direction(FlexStyle.Direction.ROW).grow(0).build()).build());
        tree.setStyle(first, LayoutStyle.builder().width(Length.px(30)).height(Length.px(10)).build());
        tree.setStyle(second, LayoutStyle.builder().width(Length.px(20)).height(Length.px(10)).build());
        tree.compute(root, LayoutConstraints.exact(100, 20), LayoutEnvironment.<String>of(100, 20));
        assertEquals(0, tree.getLayout(first).borderBox().x(), 0.0001);
        assertEquals(30, tree.getLayout(second).borderBox().x(), 0.0001);
    }

    @Test void absoluteChildUsesInset() {
        LayoutTree<String> tree = new LayoutTree<String>();
        NodeId root=tree.createNode("root"), child=tree.createNode("child"); tree.appendChild(root,child);
        tree.setStyle(root, LayoutStyle.builder().width(Length.px(100)).height(Length.px(50)).build());
        tree.setStyle(child, LayoutStyle.builder().position(PositionType.ABSOLUTE).width(Length.px(10)).height(Length.px(8)).inset(new Insets(Length.px(5),Length.auto(),Length.auto(),Length.px(7))).build());
        tree.compute(root, LayoutConstraints.exact(100,50), LayoutEnvironment.<String>of(100,50));
        assertEquals(7, tree.getLayout(child).borderBox().x(), 0.0001);
        assertEquals(5, tree.getLayout(child).borderBox().y(), 0.0001);
    }
}
