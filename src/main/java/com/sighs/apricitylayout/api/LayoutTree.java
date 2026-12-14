package com.sighs.apricitylayout.api;

import com.sighs.apricitylayout.api.content.InlineContent.WrappedText;
import com.sighs.apricitylayout.api.content.InlineContentProvider;
import com.sighs.apricitylayout.measure.IntrinsicMeasurement;
import com.sighs.apricitylayout.api.content.InlineLayoutResult;
import com.sighs.apricitylayout.api.geometry.GridLayoutResult;
import com.sighs.apricitylayout.api.geometry.BoxMetrics;
import com.sighs.apricitylayout.api.scroll.ScrollMetrics;
import com.sighs.apricitylayout.api.scroll.ScrollPass;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.api.geometry.LayoutReport;
import com.sighs.apricitylayout.api.geometry.LayoutResult;
import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.host.LayoutSource;
import com.sighs.apricitylayout.api.measure.MeasureCallback;
import com.sighs.apricitylayout.api.scroll.ScrollProvider;
import com.sighs.apricitylayout.api.style.Alignment;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.LayoutStyle;


import com.sighs.apricitylayout.api.content.InlineLayoutResult.DirectTextLayout;
import com.sighs.apricitylayout.api.content.InlineLayoutResult.TextRunLayout;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.layout.block.NormalFlow;
import com.sighs.apricitylayout.layout.grid.GridLayout;
import com.sighs.apricitylayout.layout.inline.LineBoxLayout;
import com.sighs.apricitylayout.layout.positioned.Positioning;
import com.sighs.apricitylayout.layout.positioned.StickyLayout;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.tree.TreeState;

import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/** Single-threaded layout tree. All operations validate the handle against this tree. */
public final class LayoutTree<C> {
    private final TreeState<C> state = new TreeState<>();

    public NodeId createNode(C owner) {
        return state.createNode(owner);
    }

    public void removeNode(NodeId node) {
        state.removeNode(state.node(node));
    }

    public C getOwner(NodeId node) {
        return state.getOwner(state.node(node));
    }

    public LayoutStyle getStyle(NodeId node) {
        return state.node(node).getComputedStyle().style;
    }

    /** Display used for layout after blockifying flex/grid items, floats and positioned boxes. */
    public Display getUsedDisplay(NodeId node) {
        return Layout.usedDisplay(state.node(node));
    }

    public void setStyle(NodeId node, LayoutStyle style) {
        state.setStyle(state.node(node), style);
    }

    public List<NodeId> getChildren(NodeId node) {
        return Collections.unmodifiableList(state.node(node).children());
    }

    public long structureVersion() {
        return state.structureVersion();
    }

    public void appendChild(NodeId parent, NodeId child) {
        LayoutNode container = state.node(parent);
        state.insertChild(container, state.node(child), container.children().size());
    }

    public void insertChild(NodeId parent, NodeId child, int index) {
        state.insertChild(state.node(parent), state.node(child), index);
    }

    public void removeChild(NodeId parent, NodeId child) {
        state.removeChild(state.node(parent), state.node(child));
    }

    public void setMeasureCallback(NodeId node, MeasureCallback<C> callback) {
        state.setMeasureCallback(state.node(node), callback);
    }

    public void setInlineContentProvider(NodeId node, InlineContentProvider<C> provider) {
        state.setInlineContentProvider(state.node(node), provider);
    }

    public void setScrollProvider(NodeId node, ScrollProvider<C> provider) {
        state.setScrollProvider(state.node(node), provider);
    }

    public void markDirty(NodeId node) {
        state.markDirty(state.node(node));
    }

    public void markSubtreeDirty(NodeId node) {
        state.markSubtreeDirty(state.node(node));
    }

    public LayoutReport compute(NodeId root, LayoutConstraints constraints, LayoutEnvironment<C> environment) {
        return state.compute(state.node(root), constraints, environment);
    }

    public LayoutResult getLayout(NodeId node) {
        return state.node(node).result();
    }

    public BoxMetrics.Sides resolveBoxSides(NodeId node) {
        if (state.suspended(state.node(node))) return getLayout(node).boxMetrics().sides();
        return query(node, n -> Box.of(n).sides());
    }

    public BoxMetrics resolveBoxMetrics(NodeId node) {
        if (state.suspended(state.node(node))) return getLayout(node).boxMetrics();
        return query(node, n -> Box.of(n).metrics());
    }

    public ScrollMetrics getScrollMetrics(NodeId node) {
        return state.scrollMetrics(state.node(node));
    }

    /** Supply the roots affected by a host-managed full or partial layout. */
    public ScrollPass beginScrollPass(List<NodeId> roots) {
        return state.beginScrollPass(roots);
    }

    public GridLayoutResult getGridLayout(NodeId node) {
        return query(node, GridLayout::details);
    }

    public InlineLayoutResult getInlineLayout(NodeId node) {
        return LineBoxLayout.details(state.node(node));
    }

    /** All text lines, including those hidden by line clamping, with source offsets. */
    public WrappedText getWrappedText(NodeId node) {
        return query(node, IntrinsicMeasurement::wrappedText);
    }

    /** Text dimensions in the current measurement context, including line clamping. */
    public Size measureText(NodeId node) {
        return query(node, IntrinsicMeasurement::text);
    }

    /** Optional lazy host integration. The source supplies relationships and invalidation versions. */
    public void bind(NodeId node, LayoutSource source) {
        state.bind(state.node(node), source);
    }

    public void childrenChanged(NodeId node) {
        state.childrenChanged(state.node(node));
    }

    public LayoutResult resolve(NodeId node) {
        return state.resolve(state.node(node));
    }

    public Size cachedSize(NodeId node) {
        return state.node(node).size.get();
    }

    public Position cachedPosition(NodeId node) {
        return state.node(node).position.get();
    }

    public void assignSize(NodeId node, Size value) {
        state.node(node).size.set(value);
    }

    public void assignPosition(NodeId node, Position value) {
        state.node(node).position.set(value);
    }

    private <T> T query(NodeId id, Function<LayoutNode, T> operation) {
        LayoutNode node = state.node(id);
        return state.query(node, () -> operation.apply(node));
    }

    /** Resolve just one part of the geometry during a host-managed partial pass. */
    public Size resolveSize(NodeId node) {
        return query(node, Sizing::of);
    }

    public Position offset(NodeId node) {
        return query(node, Positioning::getOffset);
    }

    public Position renderOrigin(NodeId node) {
        return query(node, Positioning::forRender);
    }

    public Size contentSize(NodeId node) {
        return query(node, Layout::computeContentSize);
    }

    public Size minContent(NodeId node) {
        return query(node, Sizing::minContent);
    }

    public Size natural(NodeId node) {
        return query(node, Sizing::natural);
    }

    public Size naturalAtContentWidth(NodeId node, double width) {
        return query(node, n -> Sizing.naturalAtContentWidth(n, width));
    }

    public Size unconstrainedNatural(NodeId node, boolean minimum) {
        return query(node, n -> Sizing.unconstrainedNatural(n, minimum));
    }

    public Double naturalContentWidthConstraint(NodeId node) {
        return query(node, Sizing::getNaturalContentWidthConstraint);
    }

    public Double naturalMeasurementWidthContext(NodeId node) {
        return query(node, Sizing::getNaturalMeasurementWidthContext);
    }

    public boolean hasNaturalWidthConstraint(NodeId node) {
        return query(node, Sizing::hasNaturalWidthConstraint);
    }

    public double scaleWidth(NodeId node) {
        return query(node, Sizing::getScaleWidth);
    }

    public double scaleHeight(NodeId node) {
        return query(node, Sizing::getScaleHeight);
    }

    public Double cachedContainingBlockPaddingBoxWidth(NodeId node) {
        return query(node, Sizing::getCachedContainingBlockPaddingBoxWidth);
    }

    public Double cachedContainingBlockPaddingBoxHeight(NodeId node) {
        return query(node, Sizing::getCachedContainingBlockPaddingBoxHeight);
    }

    public Double assignedTextContentWidth(NodeId node) {
        return query(node, Layout::assignedTextContentWidth);
    }

    public List<DirectTextLayout> directTextLayouts(NodeId node) {
        return query(node, Layout::computeDirectTextLayouts);
    }

    public List<TextRunLayout> textRuns(NodeId node) {
        return query(node, NormalFlow::computeTextRuns);
    }

    public boolean isInlineTextPaintedByAncestor(NodeId node) {
        return NormalFlow.isInlineTextPaintedByAncestor(state.node(node));
    }

    public boolean usesFloatLines(NodeId node) {
        return NormalFlow.usesFloatLines(state.node(node));
    }

    public boolean hasStickyAncestorOrSelf(NodeId node) {
        return StickyLayout.affectsGeometry(state.node(node));
    }

    public double textOffset(NodeId node, boolean horizontal, double space, Alignment alignment) {
        return Layout.textOffset(state.node(node), horizontal, space, alignment);
    }
}
