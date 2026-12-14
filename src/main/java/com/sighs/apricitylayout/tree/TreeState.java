package com.sighs.apricitylayout.tree;


import com.sighs.apricitylayout.api.content.InlineContentProvider;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.geometry.LayoutReport;
import com.sighs.apricitylayout.api.geometry.LayoutResult;
import com.sighs.apricitylayout.api.host.LayoutSource;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.measure.MeasureCallback;
import com.sighs.apricitylayout.api.measure.MeasureMode;
import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Rect;
import com.sighs.apricitylayout.api.scroll.ScrollInfo;
import com.sighs.apricitylayout.api.scroll.ScrollProvider;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.layout.block.FloatFlow;
import com.sighs.apricitylayout.layout.positioned.Positioning;
import com.sighs.apricitylayout.measure.IntrinsicMeasurement;
import com.sighs.apricitylayout.measure.LayoutMeasureCache;
import com.sighs.apricitylayout.value.FlowStyle;

import java.util.*;
import java.util.function.Supplier;

/**
 * Single-threaded retained layout. Handles have identity only inside the creating tree.
 */
public final class TreeState<C> {
    private static final ThreadLocal<LayoutNode> ACTIVE = new ThreadLocal<>();
    private final Set<LayoutNode> scrollers = new HashSet<>();
    private int nextId;
    private long structureVersion;

    public static LayoutNode active() {
        return ACTIVE.get();
    }

    public LayoutNode createNode(C owner) {
        return new LayoutNode(this, ++nextId, owner);
    }

    void structureChanged() {
        structureVersion++;
    }

    public LayoutNode node(NodeId id) {
        LayoutNode node = LayoutNode.from(id);
        if (node.tree != this) throw new IllegalArgumentException("Foreign node");
        return node;
    }

    public void bind(LayoutNode node, LayoutSource source) {
        node.source = Objects.requireNonNull(source);
        scrollers.remove(node);
        markDirty(node);
    }

    public void childrenChanged(LayoutNode node) {
        if (node.source == null) throw new IllegalArgumentException("Expected a bound node");
        node.detachChildren();
        structureChanged();
    }

    public void removeNode(LayoutNode node) {
        if (node.parent != null) removeChild(node.parent, node);
        release(node);
        structureVersion++;
    }

    private void release(LayoutNode n) {
        for (LayoutNode child : n.children) release(child);
        scrollers.remove(n);
        n.measureProvider = n.inlineProvider = n.scrollProvider = null;
        n.content = null;
        n.computed = null;
        n.style = LayoutStyle.defaults();
        n.styleIdentity = null;
        n.children.clear();
        n.parent = null;
        n.removed = true;
        n.source = null;
        n.owner = null;
        n.inline = null;
        n.measure = null;
        n.scroll = null;
    }

    public void setStyle(LayoutNode node, LayoutStyle style) {
        if (node.style == style) return;
        node.style = Objects.requireNonNull(style);
        node.computed = null;
        markDirty(node);
    }

    @SuppressWarnings("unchecked")
    public C getOwner(LayoutNode node) {
        return (C) node.owner;
    }

    public long structureVersion() {
        return structureVersion;
    }

    public void insertChild(LayoutNode parent, LayoutNode child, int index) {
        if (index < 0 || index > parent.children.size()) throw new IndexOutOfBoundsException();
        for (LayoutNode p = parent; p != null; p = p.parent) if (p == child) throw new IllegalArgumentException("Cycle");
        if (child.parent == parent) {
            index = Math.min(index, parent.children.size() - 1);
            if (parent.children.get(index) == child) return;
        }
        if (child.parent != null) removeChild(child.parent, child);
        child.constraints = null;
        child.parent = parent;
        parent.children.add(index, child);
        structureVersion++;
        markSubtreeDirty(child);
    }

    public void removeChild(LayoutNode parent, LayoutNode child) {
        if (!parent.children.remove(child)) return;
        child.parent = null;
        structureVersion++;
        markDirty(parent);
        markSubtreeDirty(child);
    }

    public void setMeasureCallback(LayoutNode node, MeasureCallback<C> callback) {
        if (node.measureProvider == callback) return;
        node.measureProvider = callback;
        node.measure = callback == null ? null : new IntrinsicMeasurement(input -> callback.measure(getOwner(node), input));
        markDirty(node);
    }

    public void setInlineContentProvider(LayoutNode node, InlineContentProvider<C> provider) {
        if (node.inlineProvider == provider) return;
        node.inlineProvider = provider;
        node.inline = provider == null ? null : () -> provider.getInlineContent(getOwner(node));
        markDirty(node);
    }

    public void setScrollProvider(LayoutNode node, ScrollProvider<C> provider) {
        if (node.scrollProvider == provider) return;
        node.scrollProvider = provider;
        node.scroll = provider == null ? null : () -> provider.getScrollInfo(getOwner(node));
        node.scrollInfo = null;
        if (provider == null || node.source != null) scrollers.remove(node);
        else scrollers.add(node);
        markDirty(node);
    }

    public void markDirty(LayoutNode node) {
        node.localDirty = true;
        if (node.content != null) node.content.invalidateMeasurements();
        node.content = null;
        if (node.measure != null) node.measure.invalidate();
        for (LayoutNode n = node; n != null; n = n.parent) invalidate(n);
    }

    private void invalidate(LayoutNode n) {
        n.version++;
        n.dirty = true;
        n.size.current = null;
        n.position.current = null;
    }

    void floatExclusionsChanged(LayoutNode node) {
        invalidate(node);
        prepare(node, node.environment, true);
    }

    private void descend(LayoutNode node) {
        for (LayoutNode c : node.children) {
            invalidate(c);
            if (c.content != null) c.content.invalidateMeasurements();
            c.content = null;
            if (c.measure != null) c.measure.invalidate();
            c.localDirty = true;
            descend(c);
        }
    }

    public void markSubtreeDirty(LayoutNode node) {
        markDirty(node);
        descend(node);
    }

    public <T> T query(LayoutNode node, Supplier<T> query) {
        LayoutNode previous = ACTIVE.get();
        ACTIVE.set(node);
        try {
            return query.get();
        } finally {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }

    public LayoutResult resolve(LayoutNode node) {
        return query(node, () -> geometry(node));
    }

    private LayoutResult geometry(LayoutNode node) {
        FlowStyle style = node.getComputedStyle();
        if ("none".equals(style.display)) return node.result = LayoutResult.hidden();
        Position pos = Positioning.of(node);
        Size used = Sizing.of(node);
        Box box = Box.of(node);
        Rect border = new Rect(pos.x, pos.y, used.width(), used.height());
        Rect padding = new Rect(pos.x + box.getBorderLeft(), pos.y + box.getBorderTop(),
                Math.max(0, used.width() - box.getBorderHorizontal()), Math.max(0, used.height() - box.getBorderVertical()));
        Size inner = box.innerSize();
        Rect content = new Rect(padding.x() + box.getPaddingLeft(), padding.y() + box.getPaddingTop(), inner.width(), inner.height());
        double baseline = inner.height();
        if (node.measure != null && node.measure.result() != null) baseline = node.measure.result().baseline();
        else if (node.inline != null && !node.textContent().isEmpty()) baseline = node.inlineContent().baseline();
        return node.result = new LayoutResult(border, padding, content, inner, content.y() + baseline, true, !style.isInFlow() || FloatFlow.floats(node));
    }

    public LayoutReport compute(LayoutNode root, LayoutConstraints constraints, LayoutEnvironment<C> environment) {
        Objects.requireNonNull(constraints);
        Objects.requireNonNull(environment);
        if (root.parent != null) throw new IllegalArgumentException("Compute requires a root node");
        for (LayoutNode node : scrollers) {
            if (node.root() != root) continue;
            ScrollInfo next = Objects.requireNonNull(node.scroll.get());
            if (!next.matches(node.scrollInfo)) markDirty(node);
            node.scrollInfo = next;
        }
        if (!environment.matches(root.environment) || !constraints.matches(root.constraints)) markSubtreeDirty(root);
        if (root.source == null && !root.dirty) return new LayoutReport(0, root.subtreeCount, 0, true);
        return query(root, () -> {
            LayoutMeasureCache.begin();
            try (MeasurementScope.MeasurementProbe probe = MeasurementScope.probeMeasurements()) {
                root.constraints = constraints;
                prepare(root, environment, false);
                if (root.measure == null && constraints.widthMode() == MeasureMode.EXACTLY
                        && constraints.heightMode() == MeasureMode.EXACTLY)
                    root.size.set(new Size(constraints.width(), constraints.height()));
                int computed = visit(root, false, false, false);
                return new LayoutReport(computed, root.subtreeCount - computed, probe.count(), false);
            } finally {
                LayoutMeasureCache.end();
            }
        });
    }

    // A sibling can shift a box or affect its flex/grid allocation. Descendants
    // can keep their measurements when the containing block stays the same.
    private void prepare(LayoutNode node, LayoutEnvironment<?> env, boolean inherited) {
        node.environment = env;
        boolean changed = inherited || node.localDirty || node.source != null;
        // A cell can change column widths and row spans outside its own row group.
        boolean sharedTracks = node.getComputedStyle().style.display().isTableStructure();
        for (LayoutNode child : node.children()) {
            child.position.current = null;
            child.size.current = null;
            if ((changed || sharedTracks) && !child.dirty) invalidate(child);
            if (child.dirty) prepare(child, env, changed);
        }
    }

    private int visit(LayoutNode node, boolean hidden, boolean staticAncestorMoved, boolean areaChanged) {
        FlowStyle style = node.getComputedStyle();
        hidden |= "none".equals(style.display);
        // Absolute offsets cancel the local offsets between the node and its containing block.
        boolean absolute = "absolute".equals(style.position);
        if (absolute && (staticAncestorMoved || areaChanged)) node.position.current = null;
        if (absolute && areaChanged) node.size.current = null;
        LayoutResult previous = node.result;
        if (hidden) node.result = LayoutResult.hidden();
        else geometry(node);
        Rect before = previous.contentBox(), after = node.result.contentBox();
        boolean resized = previous.isVisible() != node.result.isVisible()
                || before.width() != after.width() || before.height() != after.height();
        boolean moved = before.x() != after.x() || before.y() != after.y();
        boolean staticNode = "static".equals(style.position);
        boolean propagateArea = staticNode && areaChanged && node.hasAbsoluteDescendant;
        if (!node.dirty && !resized && !moved && !propagateArea) {
            node.result = previous;
            return 0;
        }
        // Dirty nodes were prepared before the size pass. Clearing them again would
        // discard this pass's measurements and reflow against a different parent size.
        if (resized && !node.dirty) prepare(node, node.environment, true);
        boolean staticChainMoved = staticNode && (staticAncestorMoved || moved);
        // A grid's tracks can move independently of the intervening static wrappers.
        boolean changedContainingBlock = propagateArea || !staticNode && (resized || style.isGridDisplay() && node.dirty);
        // A flex allocation becomes definite after the item has measured its contents.
        // Clear all provisional percentages before the first sibling asks for placement.
        if (!hidden && node.hasAllocatedHeight()) {
            for (LayoutNode child : node.children()) {
                if (child.getComputedStyle().dependsOnParentHeight()) child.size.current = null;
            }
        }
        node.subtreeCount = 1;
        node.hasAbsoluteDescendant = false;
        int computed = 1;
        for (LayoutNode child : node.children()) {
            FlowStyle childStyle = child.getComputedStyle();
            if (moved && "fixed".equals(childStyle.position) && (childStyle.left.auto() && childStyle.right.auto()
                    || childStyle.top.auto() && childStyle.bottom.auto())) child.position.current = null;
            computed += visit(child, hidden, staticChainMoved, changedContainingBlock);
            node.hasAbsoluteDescendant |= "absolute".equals(childStyle.position)
                    || "static".equals(childStyle.position) && child.hasAbsoluteDescendant;
            node.subtreeCount += child.subtreeCount;
        }
        node.localDirty = node.dirty = false;
        return computed;
    }
}
