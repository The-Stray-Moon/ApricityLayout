package com.sighs.apricitylayout.tree;

import com.sighs.apricitylayout.api.geometry.ResolvedEdges;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.geometry.LayoutResult;
import com.sighs.apricitylayout.api.scroll.ScrollMetrics;
import com.sighs.apricitylayout.api.scroll.ScrollPass;
import com.sighs.apricitylayout.api.scroll.ScrollbarGutter;
import com.sighs.apricitylayout.api.scroll.ScrollbarStyle;
import com.sighs.apricitylayout.api.style.Direction;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.api.style.WritingMode;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.ScrollArea;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** A transaction is scoped to its tree. Suspended frames keep their own provisional values. */
final class ScrollLayout implements ScrollPass {
    private final TreeState<?> tree;
    private final List<LayoutNode> order = new ArrayList<>();
    private final Map<LayoutNode, ScrollMetrics> trial = new IdentityHashMap<>();
    private final Map<LayoutNode, LayoutResult> geometry = new IdentityHashMap<>();
    private final ScrollArea area = new ScrollArea();
    private final Map<LayoutNode, Boolean> deferred = new IdentityHashMap<>();
    private int index, remaining;
    private boolean started, changed, published;

    ScrollLayout(TreeState<?> tree) { this.tree = tree; }

    void include(LayoutNode node) { include(node, false); }

    private boolean include(LayoutNode node, boolean hidden) {
        if (trial.containsKey(node)) return trial.get(node) != node.metrics;
        hidden |= node.getComputedStyle().style.display() == Display.NONE;
        boolean dirty = node.source == null || node.scrollDependency != node.scrollVersion()
                || hidden != (node.metrics == ScrollMetrics.EMPTY);
        for (LayoutNode child : node.children()) dirty |= include(child, hidden);
        // A host can update an out-of-flow branch without invalidating its siblings.
        // Leave the other branches at their published widths until a dependency changes.
        trial.put(node, hidden ? ScrollMetrics.EMPTY : dirty ? initial(node) : node.metrics);
        order.add(node);
        return dirty;
    }

    ScrollMetrics current(LayoutNode node) { return trial.getOrDefault(node, node.metrics); }

    boolean contains(LayoutNode node) { return trial.containsKey(node); }

    void stage(LayoutNode node, LayoutResult layout) { geometry.put(node, layout); }

    @Override public void cancel() {
        if (published) return;
        published = true;
        if (tree.suspended == this) tree.suspended = null;
        if (changed) for (LayoutNode node : order) {
            if (!contains(node.parent())) invalidate(node);
        }
    }

    @Override public Scope enter() {
        if (published) throw new IllegalStateException("Closed scroll pass");
        if (tree.suspended == this) tree.suspended = null;
        ScrollLayout previous = tree.pass;
        tree.pass = this;
        return () -> {
            tree.pass = previous;
            if (!published && previous == null) tree.suspended = this;
        };
    }

    @Override public boolean guttersChanged() { return changed; }

    @Override public boolean advance() {
        if (tree.pass != this || published) throw new IllegalStateException("Inactive scroll pass");
        if (!started) {
            // Each axis can acquire space at most once before publication.
            remaining = 2 * order.size();
            for (LayoutNode node : order) {
                if (current(node) == ScrollMetrics.EMPTY) continue;
                ResolvedEdges before = node.metrics == ScrollMetrics.EMPTY ? initialGutter(node) : node.metrics.gutter();
                if (!before.matches(current(node).gutter())) invalidate(node);
            }
            started = true;
        }
        if (index == order.size()) return true;
        LayoutNode node = order.get(index++);
        ScrollMetrics before = trial.get(node);
        if (deferred.containsKey(node)) {
            // Descendants changed. Wait for their new sizes before deciding on this ancestor.
            deferred.put(node.parent(), true);
        } else if (before != ScrollMetrics.EMPTY) {
            if (before == node.metrics && node.scrollDependency != node.scrollVersion()) {
                ScrollMetrics initial = initial(node);
                trial.put(node, initial);
                if (!before.gutter().matches(initial.gutter())) invalidate(node);
            }
            ScrollMetrics start = trial.get(node);
            ScrollMetrics after = tree.query(node, () -> measure(node, start));
            trial.put(node, after);
            if (!start.gutter().matches(after.gutter())) {
                if (--remaining < 0) throw new IllegalStateException("Scrollbar reservations did not converge");
                invalidate(node);
                deferred.put(node.parent(), true);
            }
        }
        // Batch sibling changes into the same reflow.
        if (index == order.size() && !deferred.isEmpty()) {
            index = 0;
            area.clear();
            deferred.clear();
        }
        return index == order.size();
    }

    private void invalidate(LayoutNode node) {
        changed = true;
        geometry.clear();
        if (node.source != null) node.source.guttersChanged();
        else tree.guttersChanged(node);
    }

    @Override public void publish() {
        if (published || !started || index != order.size()) throw new IllegalStateException("Incomplete scroll pass");
        published = true;
        if (tree.suspended == this) tree.suspended = null;
        geometry.forEach((node, result) -> node.result = result);
        for (LayoutNode node : order) {
            node.metrics = trial.get(node);
            node.scrollDependency = node.scrollVersion();
        }
        for (LayoutNode node : order) {
            if (node.source != null) node.source.publishScrollMetrics(node.metrics);
        }
    }

    private static Overflow overflow(LayoutNode node, boolean horizontal) {
        LayoutStyle style = node.style();
        Overflow value = horizontal ? style.overflowX() : style.overflowY();
        if (node.scrollViewport()) return value == Overflow.VISIBLE ? Overflow.AUTO : value;
        if (node.textControl() && value == Overflow.VISIBLE) return Overflow.HIDDEN;
        return Layout.usedDisplay(node) == Display.INLINE && !node.replaced() ? Overflow.VISIBLE : value;
    }

    static ResolvedEdges initialGutter(LayoutNode node) {
        if (node.style().scrollbar() == ScrollbarStyle.OVERLAY) return ResolvedEdges.ZERO;
        return gutter(node, overflow(node, true) == Overflow.SCROLL, overflow(node, false) == Overflow.SCROLL);
    }

    private static ScrollMetrics initial(LayoutNode node) {
        Overflow x = overflow(node, true), y = overflow(node, false);
        return new ScrollMetrics(Size.ZERO, Size.ZERO, x == Overflow.SCROLL, y == Overflow.SCROLL,
                initialGutter(node), x, y, onLeft(node.style()), onTop(node.style()));
    }

    private static boolean onLeft(LayoutStyle style) {
        return style.writingMode() == WritingMode.HORIZONTAL_TB ? style.direction() == Direction.RTL
                : style.writingMode() == WritingMode.VERTICAL_RL;
    }

    private static boolean onTop(LayoutStyle style) {
        return style.writingMode() != WritingMode.HORIZONTAL_TB && style.direction() == Direction.RTL;
    }

    private static ResolvedEdges gutter(LayoutNode node, boolean horizontal, boolean vertical) {
        LayoutStyle style = node.style();
        ScrollbarStyle bars = style.scrollbar();
        if (bars == ScrollbarStyle.OVERLAY) return ResolvedEdges.ZERO;
        boolean stable = bars.gutter() != ScrollbarGutter.AUTO;
        boolean mirror = bars.gutter() == ScrollbarGutter.STABLE_BOTH_EDGES;
        boolean upright = style.writingMode() != WritingMode.HORIZONTAL_TB;
        double height = horizontal || stable && upright && overflow(node, true).scrollable() ? bars.horizontalHeight() : 0;
        double width = vertical || stable && !upright && overflow(node, false).scrollable() ? bars.verticalWidth() : 0;
        if (width == 0 && height == 0) return ResolvedEdges.ZERO;
        boolean left = onLeft(style);
        boolean top = onTop(style);
        return new ResolvedEdges(top || mirror && upright ? height : 0, !left || mirror && !upright ? width : 0,
                !top || mirror && upright ? height : 0, left || mirror && !upright ? width : 0);
    }

    private ScrollMetrics measure(LayoutNode node, ScrollMetrics before) {
        Size port = Box.of(node).metrics().clientSize();
        if (node.scrollViewport()) {
            Size view = node.viewport();
            port = new Size(Math.max(0, view.width() - before.gutter().horizontal()),
                    Math.max(0, view.height() - before.gutter().vertical()));
        }
        Overflow x = overflow(node, true), y = overflow(node, false);
        Size extent = area.measure(node, port, node.textControl() ? node.source.controlContent() : null, x.scrollable() || y.scrollable());
        boolean horizontal = before.horizontal() || x == Overflow.AUTO && extent.width() > port.width() + 0.5;
        boolean vertical = before.vertical() || y == Overflow.AUTO && extent.height() > port.height() + 0.5;
        if (before == node.metrics && before.horizontal() == horizontal && before.vertical() == vertical
                && before.port().width() == port.width() && before.port().height() == port.height()
                && before.content().width() == extent.width() && before.content().height() == extent.height()) return before;
        return new ScrollMetrics(port, extent, horizontal, vertical, gutter(node, horizontal, vertical), x, y,
                before.verticalOnLeft(), before.horizontalOnTop());
    }
}
