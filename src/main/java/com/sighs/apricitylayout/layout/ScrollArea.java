package com.sighs.apricitylayout.layout;

import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineLayoutResult.DirectTextLayout;
import com.sighs.apricitylayout.api.content.InlineLayoutResult.TextRunLayout;
import com.sighs.apricitylayout.api.geometry.BoxMetrics;
import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.ResolvedEdges;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.api.style.PositionType;
import com.sighs.apricitylayout.layout.block.NormalFlow;
import com.sighs.apricitylayout.layout.positioned.Positioning;
import com.sighs.apricitylayout.measure.IntrinsicMeasurement;
import com.sighs.apricitylayout.tree.LayoutNode;

import java.util.IdentityHashMap;
import java.util.Map;

/** Untransformed, unscrolled bounds, measured relative to each border box. */
public final class ScrollArea {
    private final Map<LayoutNode, Bounds> bounds = new IdentityHashMap<>();

    public void clear() { bounds.clear(); }

    public Size measure(LayoutNode node, Size port, Size control, boolean scrollable) {
        BoxMetrics box = Box.of(node).metrics();
        double x = box.offset("left"), y = box.offset("top");
        Bounds area = bounds.computeIfAbsent(node, key -> new Bounds());
        // End padding belongs to the in-flow content of scroll containers.
        // Escaping descendants and absolute boxes contribute their actual edges.
        ResolvedEdges padding = scrollable ? box.padding() : ResolvedEdges.ZERO;
        if (control != null) area.addFlow(x, y, control.width(), control.height(), padding, ResolvedEdges.ZERO);
        else {
            addText(node, area, x, y, padding);
            for (LayoutNode child : node.children()) {
                if (child.style().display() == Display.NONE || child.style().position() == PositionType.FIXED) continue;
                LayoutNode owner = node;
                Position offset = Positioning.getOffset(child);
                double left = offset.x, top = offset.y;
                if (child.style().position() == PositionType.ABSOLUTE) {
                    owner = Positioning.findContainingBlock(child);
                    if (owner == null) owner = node.root();
                    // Static wrappers do not clip an absolute box owned by an ancestor.
                    for (LayoutNode p = node; p != owner && p != null; p = p.parent()) {
                        Position shift = Positioning.getOffset(p);
                        left += shift.x;
                        top += shift.y;
                    }
                }
                Bounds target = owner == node ? area : bounds.computeIfAbsent(owner, key -> new Bounds());
                addChild(target, owner, child, left, top,
                        scrollable && child.style().position() != PositionType.ABSOLUTE ? padding : null);
            }
        }
        double width = node.getComputedStyle().reversedAxis(true)
                ? x + box.innerSize().width() + box.padding().right() - area.left
                : area.right - x + box.padding().left();
        double height = node.getComputedStyle().reversedAxis(false)
                ? y + box.innerSize().height() + box.padding().bottom() - area.top
                : area.bottom - y + box.padding().top();
        return new Size(Math.max(port.width(), width), Math.max(port.height(), height));
    }

    private void addChild(Bounds area, LayoutNode owner, LayoutNode child, double x, double y, ResolvedEdges padding) {
        BoxMetrics box = Box.of(child).metrics();
        x += box.margin().left();
        y += box.margin().top();
        double w = box.elementSize().width(), h = box.elementSize().height();
        // A positioned box wholly beyond the scroll origin is unreachable on both axes.
        if (child.style().position() == PositionType.ABSOLUTE && owner.isScrollContainer()) {
            BoxMetrics container = Box.of(owner).metrics();
            double left = container.border().left() + container.gutter().left();
            double top = container.border().top() + container.gutter().top();
            if (owner.getComputedStyle().reversedAxis(true) ? x >= left + container.clientSize().width() : x + w <= left) return;
            if (owner.getComputedStyle().reversedAxis(false) ? y >= top + container.clientSize().height() : y + h <= top) return;
        }
        area.add(x, y, w, h);
        if (padding != null) area.addFlow(x, y, w, h, padding, box.margin());
        Bounds nested = bounds.get(child);
        if (nested == null || child.textControl()) return;
        if (child.style().overflowX() == Overflow.VISIBLE) {
            area.right = Math.max(area.right, x + nested.right);
            area.left = Math.min(area.left, x + nested.left);
        }
        if (child.style().overflowY() == Overflow.VISIBLE) {
            area.top = Math.min(area.top, y + nested.top);
            area.bottom = Math.max(area.bottom, y + nested.bottom);
        }
    }

    private static void addText(LayoutNode node, Bounds area, double x, double y, ResolvedEdges padding) {
        if (!node.hasInlineContent() || node.replaced()) return;
        if (node.children().isEmpty()) {
            InlineContent text = node.inlineContent();
            if (text.content == null || text.content.isEmpty()) return;
            InlineContent.WrappedText wrap = IntrinsicMeasurement.wrappedText(node);
            double width = wrap.width();
            if (text.textIndent != 0 && !wrap.lines().isEmpty())
                width = Math.max(width, text.textIndent + text.width(wrap.lines().get(0)));
            if (node.getComputedStyle().reversedAxis(true)) x += Box.of(node).innerSize().width() - width;
            area.addFlow(x, y, width, text.measuredHeight(wrap), padding, ResolvedEdges.ZERO);
            return;
        }
        if (!node.hasLayoutSource()) return;
        boolean mixed = false;
        for (Object run : node.inlineChildren()) {
            if (run instanceof InlineContent.InlineRun || run instanceof LayoutNode
                    && ((LayoutNode) run).style().display() == Display.INLINE) {
                mixed = true;
                break;
            }
        }
        if (!mixed) return;
        if (node.getComputedStyle().isFlexDisplay() || node.getComputedStyle().isGridDisplay()) {
            for (DirectTextLayout run : Layout.computeDirectTextLayouts(node)) {
                InlineContent.WrappedText wrap = run.wrapped() == null ? run.text().wrap(0) : run.wrapped();
                area.addFlow(run.position().x, run.position().y, wrap.width(), run.text().measuredHeight(wrap), padding, ResolvedEdges.ZERO);
            }
        } else {
            for (TextRunLayout run : NormalFlow.computeTextRuns(node)) {
                double right = run.x() + run.maxWidth();
                if (run.lineCount() > 1) right = Math.max(run.maxWidth(), run.x() + run.text().width(run.lines().get(0)));
                area.addFlow(x, y + run.y(), right, run.text().measuredHeight(run.wrapped()), padding, ResolvedEdges.ZERO);
            }
        }
    }

    private static final class Bounds {
        double left = Double.POSITIVE_INFINITY, top = Double.POSITIVE_INFINITY, right, bottom;
        void addFlow(double x, double y, double width, double height, ResolvedEdges padding, ResolvedEdges margin) {
            left = Math.min(left, x - margin.left() - padding.left());
            top = Math.min(top, y - margin.top() - padding.top());
            right = Math.max(right, x + width + margin.right() + padding.right());
            bottom = Math.max(bottom, y + height + margin.bottom() + padding.bottom());
        }

        void add(double x, double y, double width, double height) {
            left = Math.min(left, x);
            top = Math.min(top, y);
            right = Math.max(right, x + width);
            bottom = Math.max(bottom, y + height);
        }
    }
}
