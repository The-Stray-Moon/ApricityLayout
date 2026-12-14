package com.sighs.apricitylayout.tree;


import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.host.LayoutEnvironment;
import com.sighs.apricitylayout.api.geometry.LayoutResult;
import com.sighs.apricitylayout.api.host.LayoutSource;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.api.style.LengthContext;
import com.sighs.apricitylayout.api.NodeId;
import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.scroll.ScrollInfo;
import com.sighs.apricitylayout.api.scroll.ScrollMetrics;
import com.sighs.apricitylayout.api.geometry.ResolvedEdges;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.block.FloatLayout.Exclusion;
import com.sighs.apricitylayout.measure.IntrinsicMeasurement;
import com.sighs.apricitylayout.layout.flex.FlexLayout;
import com.sighs.apricitylayout.layout.grid.GridLayout;
import com.sighs.apricitylayout.value.FlowStyle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Retained state and lazy host bindings for a node. TreeState owns its lifetime.
 */
public final class LayoutNode extends NodeId {
    final TreeState<?> tree;
    final List<LayoutNode> children = new ArrayList<>();
    public final Box box = new Box(this);
    public final Slot<Size> size = new Slot<>(true);
    public final Slot<Position> position = new Slot<>(false);
    Object owner;
    boolean removed;
    LayoutNode parent;
    LayoutSource source;
    LayoutStyle style = LayoutStyle.defaults();
    FlowStyle computed;
    long version = 1;
    Object styleIdentity;
    long sourceVersion = Long.MIN_VALUE;
    boolean dirty = true;
    int subtreeCount = 1;
    LayoutResult result = LayoutResult.hidden();
    LayoutEnvironment<?> environment = LayoutEnvironment.of(0, 0);
    LayoutConstraints constraints;
    Supplier<InlineContent> inline;
    Supplier<ScrollInfo> scroll;
    IntrinsicMeasurement measure;
    Object measureProvider, inlineProvider, scrollProvider;
    ScrollInfo scrollInfo;
    ScrollMetrics metrics = ScrollMetrics.EMPTY;
    long scrollDependency = Long.MIN_VALUE;
    InlineContent content;
    boolean localDirty = true;
    boolean hasAbsoluteDescendant;
    private List<Exclusion> floatExclusions = Collections.emptyList();
    public FlexLayout flexCache;
    public GridLayout gridCache;
    public Layout.ContainingArea absoluteGridArea;
    public long explicitHeightMemoDep = Long.MIN_VALUE;
    public double explicitHeightMemoValue;
    private Object routeIdentity;
    private LayoutNode[] sourceRoute;
    private Object childrenIdentity;
    private long childrenVersion = Long.MIN_VALUE;
    private int childrenCount = -1;

    LayoutNode(TreeState<?> tree, int value, Object owner) {
        super(value);
        this.tree = tree;
        this.owner = owner;
    }

    public static LayoutNode from(NodeId id) {
        if (!(id instanceof LayoutNode) || ((LayoutNode) id).removed)
            throw new IllegalArgumentException("Invalid or removed node");
        return (LayoutNode) id;
    }

    public LayoutNode parent() {
        if (source != null) {
            NodeId id = source.parent();
            parent = id == null ? null : from(id);
        }
        return parent;
    }

    public List<LayoutNode> children() {
        if (source != null && (childrenIdentity != source.childrenIdentity() || childrenVersion != source.nodeVersion()
                || childrenCount != source.childCount())) {
            List<NodeId> next = source.children();
            if (!children.equals(next)) {
                for (LayoutNode old : children) if (old.parent == this) old.parent = null;
                children.clear();
                for (NodeId id : next) children.add(from(id));
                for (LayoutNode child : children) child.parent = this;
                tree.structureChanged();
            }
            childrenIdentity = source.childrenIdentity();
            childrenVersion = source.nodeVersion();
            childrenCount = source.childCount();
        }
        return children;
    }

    void detachChildren() {
        for (LayoutNode child : children) if (child.parent == this) child.parent = null;
        children.clear();
        childrenIdentity = null;
    }

    public List<Object> inlineChildren() {
        return source != null ? source.inlineChildren() : new ArrayList<Object>(children);
    }

    public LayoutNode[] route() {
        if (source != null) {
            Object identity = source.routeIdentity();
            if (sourceRoute == null || identity != routeIdentity) {
                routeIdentity = identity;
                NodeId[] ids = source.route();
                sourceRoute = new LayoutNode[ids.length];
                for (int i = 0; i < ids.length; i++) sourceRoute[i] = from(ids[i]);
            }
            return sourceRoute;
        }
        List<LayoutNode> route = new ArrayList<>();
        for (LayoutNode p = this; p != null; p = p.parent()) route.add(p);
        return route.toArray(new LayoutNode[0]);
    }

    public LayoutNode root() {
        LayoutNode n = this;
        while (n.parent() != null) n = n.parent();
        return n;
    }

    public long layoutDependency() {
        return source == null ? version : source.layoutVersion();
    }

    public long textDependency() {
        return source == null ? version : source.textVersion();
    }

    public FlowStyle getComputedStyle() {
        Object identity = source == null ? null : source.styleIdentity();
        if (source != null && (computed == null || styleIdentity != identity || sourceVersion != source.nodeVersion())) {
            styleIdentity = identity;
            style = source.style();
            sourceVersion = source.nodeVersion();
            computed = null;
        }
        if (computed == null) computed = new FlowStyle(this, style);
        return computed;
    }

    public LayoutEnvironment<?> environment() {
        return source == null ? environment : source.environment();
    }

    public LengthContext context(double basis) {
        LayoutEnvironment<?> env = environment();
        return new LengthContext(basis, env.defaultFontSize(), env.rootFontSize(), env.viewportWidth(), env.viewportHeight());
    }

    public Size viewport() {
        return source == null ? new Size(viewportWidth(), viewportHeight()) : source.viewport();
    }

    public double viewportWidth() {
        return source == null ? environment.viewportWidth() : source.viewportWidth();
    }

    public double viewportHeight() {
        return source == null ? environment.viewportHeight() : source.viewportHeight();
    }

    public String textContent() {
        return source == null ? inlineContent().content : source.textContent();
    }

    public String translatedContent() {
        return source == null ? null : source.translatedContent();
    }

    /** Bound hosts supply min/max limits as outer box sizes. */
    public boolean usesOuterSizeLimits() {
        return source != null || getComputedStyle().isBorderBox();
    }

    public boolean textControl() {
        return source != null && source.textControl();
    }

    public boolean centerBaseline() {
        return source != null && source.centerBaseline();
    }

    public boolean lineBreak() {
        return source != null && source.lineBreak();
    }

    public boolean replaced() {
        return measure != null || source != null && source.replaced();
    }

    public boolean atomicInline() {
        return source != null ? source.atomicInline() : replaced();
    }

    public boolean hasLayoutSource() {
        return source != null;
    }

    public boolean hasIntrinsicSize() {
        return measure != null;
    }

    public boolean isScrollContainer() {
        return source != null ? source.scrollContainer() : scroll != null || style().overflowX().scrollable()
                || style().overflowY().scrollable();
    }

    public double gutter(boolean horizontal) {
        ResolvedEdges edges = gutters();
        return horizontal ? edges.vertical() : edges.horizontal();
    }

    public boolean scrollViewport() { return source != null && source.scrollViewport(); }

    public ResolvedEdges gutters() {
        ScrollMetrics current = tree.trial(this);
        if (current != ScrollMetrics.EMPTY) return current.gutter();
        return ScrollLayout.initialGutter(this);
    }

    long scrollVersion() {
        return 31 * layoutDependency() + textDependency();
    }

    private ScrollInfo scrollInfo() {
        return source == null && scrollInfo != null ? scrollInfo : scroll.get();
    }

    public double getScrollLeft() {
        return scroll == null ? 0 : scrollInfo().scrollLeft();
    }

    public double getScrollTop() {
        return scroll == null ? 0 : scrollInfo().scrollTop();
    }

    public LayoutResult result() {
        return result;
    }

    public boolean hasAllocatedHeight() {
        FlowStyle style = getComputedStyle();
        return style.dependsOnParentHeight() || style.height.auto() && parent != null
                && parent.getComputedStyle().isFlexDisplay();
    }

    // Exclusions are relative to this block. They can change even when its own box stays put.
    public void updateFloatExclusions(List<Exclusion> next) {
        if (source != null || floatExclusions == next) return;
        List<Exclusion> previous = floatExclusions;
        floatExclusions = next;
        if (localDirty) return;
        if (previous.size() == next.size()) {
            int i = 0;
            while (i < next.size() && previous.get(i).matches(next.get(i))) i++;
            if (i == next.size()) return;
        }
        tree.floatExclusionsChanged(this);
    }

    public LayoutStyle style() {
        if (computed == null) getComputedStyle();
        return style;
    }

    public LayoutConstraints constraints() {
        return constraints;
    }

    public boolean hasInlineContent() {
        return inline != null;
    }

    public boolean baselineControl() {
        return source != null && source.baselineControl();
    }

    public Size intrinsic(boolean text) {
        if (measure != null) return measure.resolve(this);
        if (!text) return null;
        return IntrinsicMeasurement.text(this);
    }

    public Size scrollContent() {
        Size size = tree.trial(this).content();
        if (source != null || scroll == null) return size;
        ScrollInfo s = scrollInfo();
        return new Size(Math.max(size.width(), s.contentWidth()), Math.max(size.height(), s.contentHeight()));
    }

    public InlineContent inlineContent() {
        if (inline == null) return InlineContent.EMPTY;
        if (source != null) return inline.get();
        if (content == null) content = Objects.requireNonNull(inline.get());
        return content;
    }

    public final class Slot<T> {
        final boolean dimension;
        long dependency;
        T current;

        Slot(boolean dimension) {
            this.dimension = dimension;
        }

        public T get() {
            if (source != null && current != null && dependency != layoutDependency()) {
                set(null);
                if (dimension) source.sizeInvalidated();
            }
            return current;
        }

        public void set(T value) {
            current = value;
            if (source == null) return;
            if (value != null) dependency = layoutDependency();
            if (dimension) source.publishSize((Size) value);
            else source.publishPosition((Position) value);
        }
    }
}
