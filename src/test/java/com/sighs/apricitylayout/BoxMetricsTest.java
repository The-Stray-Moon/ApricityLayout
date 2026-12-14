package com.sighs.apricitylayout;

import com.sighs.apricitylayout.api.LayoutTree;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.geometry.Borders;
import com.sighs.apricitylayout.api.geometry.BoxMetrics;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.geometry.LayoutResult;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.scroll.ScrollbarGutter;
import com.sighs.apricitylayout.api.scroll.ScrollbarStyle;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.api.style.PositionType;
import org.junit.jupiter.api.Test;

import static com.sighs.apricitylayout.api.style.Length.*;
import static org.junit.jupiter.api.Assertions.*;

class BoxMetricsTest {
    private final LayoutTree<String> tree = new LayoutTree<>();
    private final NodeId root = tree.createNode("root");

    private void layout(double width, double height) {
        tree.compute(root, LayoutConstraints.exact(width, height), LayoutEnvironment.of(width, height));
    }

    private static void rect(Rect r, double x, double y, double width, double height) {
        assertArrayEquals(new double[]{x, y, width, height},
                new double[]{r.x(), r.y(), r.width(), r.height()}, 1e-7);
    }

    @Test void sidesAreAvailableBeforeMeasurementAndPreserveAutoAndSignedMargins() {
        tree.setMeasureCallback(root, (owner, input) -> { throw new AssertionError("Unexpected measurement"); });
        tree.setStyle(root, LayoutStyle.builder().margin(new Edges(px(-2), auto(), px(3), px(-8)))
                .padding(new Edges(px(-5), px(2), px(3), px(4))).border(new Borders(Edges.all(px(1)))).build());
        BoxMetrics.Sides sides = tree.resolveBoxSides(root);
        assertSame(sides, tree.resolveBoxSides(root));
        assertEquals(-8, sides.margin().horizontal());
        assertEquals(1, sides.margin().vertical());
        assertTrue(sides.isMarginAuto("right"));
        assertFalse(sides.isMarginAuto("left"));
        assertEquals(0, sides.padding().top());
        assertEquals(6, sides.padding().horizontal());
        assertEquals(2, sides.border().vertical());
        assertNull(tree.cachedSize(root));
        assertNull(tree.cachedPosition(root));
    }

    @Test void bothEdgesMoveContentAndChildrenWithoutMovingTheBorderOrBackground() {
        tree.setStyle(root, LayoutStyle.builder().border(new Borders(Edges.all(px(2))))
                .padding(new Edges(px(3), px(5), px(7), px(9))).overflowY(Overflow.AUTO)
                .scrollbar(new ScrollbarStyle(ScrollbarGutter.STABLE_BOTH_EDGES, 6, 8)).build());
        NodeId child = tree.createNode("child");
        tree.setStyle(child, LayoutStyle.builder().width(px(10)).height(px(10)).build());
        tree.appendChild(root, child);
        layout(120, 60);
        LayoutResult result = tree.getLayout(root);
        rect(result.borderBox(), 0, 0, 120, 60);
        rect(result.paddingBox(), 2, 2, 116, 56);
        rect(result.clientBox(), 10, 2, 100, 56);
        rect(result.contentBox(), 19, 5, 86, 46);
        rect(tree.getLayout(child).borderBox(), 19, 5, 10, 10);
        rect(tree.resolve(root).contentBox(), 19, 5, 86, 46);
        BoxMetrics box = result.boxMetrics();
        assertEquals(102, box.rawInnerSize().width());
        assertEquals(16, box.gutter().horizontal());
        assertEquals(19, box.offset("left"));
        assertSame(box.innerSize(), result.contentSize());
        assertSame(box, tree.resolveBoxMetrics(root));
    }

    @Test void percentagesFollowTheContainingWidthAndAutoSpaceIsAppliedOnce() {
        NodeId child = tree.createNode("center");
        tree.setStyle(child, LayoutStyle.builder().width(px(40)).height(px(20))
                .margin(Edges.verticalHorizontal(px(0), auto())).padding(Edges.all(percent(5))).build());
        tree.appendChild(root, child);
        layout(200, 80);
        LayoutResult before = tree.getLayout(child);
        rect(before.borderBox(), 70, 0, 60, 40);
        assertEquals(70, before.renderOrigin().x);
        assertTrue(before.boxMetrics().isMarginAuto("left"));
        layout(300, 80);
        LayoutResult after = tree.getLayout(child);
        rect(after.borderBox(), 115, 0, 70, 50);
        assertEquals(15, after.boxMetrics().padding().top());
        assertEquals(10, before.boxMetrics().padding().top());
    }

    @Test void movingTheBorderTranslatesAllBoxesAndTheBaselineTogether() {
        tree.setStyle(root, LayoutStyle.builder().position(PositionType.RELATIVE).build());
        NodeId child = tree.createNode("badge");
        tree.setStyle(child, LayoutStyle.builder().position(PositionType.ABSOLUTE)
                .inset(new Insets(percent(50), auto(), auto(), percent(50)))
                .margin(new Edges(px(-10), px(0), px(0), px(-10)))
                .width(px(8)).height(px(8)).padding(Edges.all(px(3))).border(new Borders(Edges.all(px(1)))).build());
        tree.appendChild(root, child);
        layout(100, 40);
        LayoutResult result = tree.getLayout(child);
        assertEquals(50, result.renderOrigin().x);
        assertEquals(20, result.renderOrigin().y);
        rect(result.borderBox(), 40, 10, 16, 16);
        LayoutResult moved = result.withPosition(32, 6);
        assertEquals(42, moved.renderOrigin().x);
        assertEquals(16, moved.renderOrigin().y);
        assertSame(result.boxMetrics(), moved.boxMetrics());
        rect(moved.paddingBox(), 33, 7, 14, 14);
        rect(moved.clientBox(), 33, 7, 14, 14);
        rect(moved.contentBox(), 36, 10, 8, 8);
        assertEquals(result.baseline() - 4, moved.baseline());
        assertTrue(moved.isOutOfFlow());
    }

    @Test void signedExtentsSurviveAnUndersizedAssignmentAndReassignment() {
        tree.setStyle(root, LayoutStyle.builder().margin(Edges.all(px(-8))).padding(Edges.all(px(5))).build());
        tree.assignSize(root, new Size(6, 7));
        BoxMetrics before = tree.resolveBoxMetrics(root);
        assertEquals(-10, before.outerSize().width());
        assertEquals(-3, before.rawInnerSize().height());
        assertEquals(0, before.innerSize().height());
        tree.assignSize(root, new Size(40, 30));
        BoxMetrics after = tree.resolveBoxMetrics(root);
        assertEquals(24, after.outerSize().width());
        assertEquals(20, after.innerSize().height());
        assertSame(after, tree.resolveBoxMetrics(root));
    }

    @Test void hiddenResultDiscardsPreviousGeometry() {
        tree.setStyle(root, LayoutStyle.builder().padding(Edges.all(px(5))).build());
        layout(100, 50);
        tree.setStyle(root, LayoutStyle.builder().display(Display.NONE).build());
        layout(100, 50);
        LayoutResult result = tree.getLayout(root);
        assertFalse(result.isVisible());
        rect(result.clientBox(), 0, 0, 0, 0);
        assertEquals(0, result.boxMetrics().padding().horizontal());
        assertEquals(0, result.baseline());
    }
}
