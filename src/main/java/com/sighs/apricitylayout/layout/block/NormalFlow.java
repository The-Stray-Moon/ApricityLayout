package com.sighs.apricitylayout.layout.block;


import com.sighs.apricitylayout.api.content.InlineContent.InlineRun;
import com.sighs.apricitylayout.api.content.InlineContent.WhiteSpace;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineLayoutResult.TextRunLayout;
import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.layout.flex.FlexLayout;
import com.sighs.apricitylayout.layout.inline.LineBoxLayout;
import com.sighs.apricitylayout.measure.LayoutMeasureCache;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.FlowStyle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static com.sighs.apricitylayout.layout.block.BlockLayout.collapseAdjacentMargins;
import static com.sighs.apricitylayout.layout.inline.InlineLayout.normalizeInlineTextFragment;

public final class NormalFlow {
    // FlowState 池：computeFlow 可经子元素位置查询重入，所以用栈式池而非单例。
    // 动画驱动的逐帧布局失效让每个 flow 容器每帧重建 3 个 IdentityHashMap
    // （内部 Object[] 数组重新扩容，JFR 归因约 102MB）；池化后 clear 保容复用。
    private static final ThreadLocal<ArrayDeque<FlowState>> FLOW_STATE_POOL =
            ThreadLocal.withInitial(ArrayDeque::new);

    private static final ThreadLocal<IdentityHashMap<LayoutNode, FloatInput>> FLOAT_INPUTS =
            ThreadLocal.withInitial(IdentityHashMap::new);
    private static final int FLOAT_PROBE = 10;
    private static final FloatInput NO_FLOATS = new FloatInput(java.util.Collections.emptyList(), null);

    public static Position computeChildPosition(LayoutNode element, LayoutNode parent, List<LayoutNode> siblings) {
        Box parentBox = Box.of(parent);
        double lineLimit = parentBox.innerSize().width();
        FlowResult result = getOrComputeFlowLayout(parent, lineLimit);
        Position childPosition = result.childPositions().get(element);
        if (childPosition != null) {
            FlowStyle style = parent.getComputedStyle();
            if (!style.inlineAxis(true) || style.reversedAxis(true) && isInlineLevel(element.getComputedStyle().display)) {
                Size size = Sizing.box(element);
                double x = style.reversedAxis(true) ? lineLimit - childPosition.x - size.width() : childPosition.x;
                double y = style.reversedAxis(false) ? parentBox.innerSize().height() - childPosition.y - size.height() : childPosition.y;
                return new Position(parentBox.offset("left") + x, parentBox.offset("top") + y);
            }
            double offset = 0;
            if ("table-cell".equals(style.display) && "center".equals(style.alignSelf)) {
                double free = parentBox.innerSize().height() - result.metrics().contentSize().height();
                offset = Math.max(0, free / 2);
            }
            return new Position(parentBox.offset("left") + childPosition.x, parentBox.offset("top") + childPosition.y + offset);
        }
        result = computeFlow(parent, parent.inlineChildren(), lineLimit, element);
        FlowMetrics metrics = result.metrics();
        return new Position(
                parentBox.offset("left") + metrics.targetX,
                parentBox.offset("top") + metrics.targetY
        );
    }

    public static Size computeContentSize(LayoutNode element) {
        double lineLimit = resolveLineLimit(element);
        // FlowResult owns both line placement and content extents. Keeping a
        // second size-only cache made those two views invalidate separately.
        return getOrComputeFlowLayout(element, lineLimit).metrics().contentSize();
    }

    public static Size contentAtWidth(LayoutNode element, double width) {
        return getOrComputeFlowLayout(element, Math.max(0, width)).metrics().contentSize();
    }

    public static Double floatAvoidanceWidth(LayoutNode element) {
        return floatInput(element).avoidanceWidth();
    }

    public static boolean hasFloatExclusions(LayoutNode element) {
        return !floatInput(element).exclusions().isEmpty();
    }

    public static boolean usesFloatLines(LayoutNode element) {
        return hasFloatExclusions(element) || containsFloats(element);
    }

    private static boolean containsFloats(LayoutNode owner) {
        Object memo = LayoutMeasureCache.getObject(FLOAT_PROBE, owner, 0, 0, false);
        if (memo != null) return (boolean) memo;
        boolean result = false;
        for (LayoutNode child : owner.children()) {
            if (!child.getComputedStyle().isInFlow()) continue;
            if (FloatFlow.floats(child) || !FloatFlow.isolates(child) && containsFloats(child)) {
                result = true;
                break;
            }
        }
        LayoutMeasureCache.putObject(FLOAT_PROBE, owner, 0, 0, false, result);
        return result;
    }

    private static FloatInput floatInput(LayoutNode element) {
        IdentityHashMap<LayoutNode, FloatInput> active = FLOAT_INPUTS.get();
        FloatInput input = active.get(element);
        if (input != null) return input;
        if (Sizing.isNaturalMeasurementContext()) return NO_FLOATS;
        LayoutNode parent = element.parent();
        if (parent == null || active.containsKey(parent)) return NO_FLOATS;
        if (!containsFloats(parent) && !hasFloatExclusions(parent)) return NO_FLOATS;
        return getOrComputeFlowLayout(parent, resolveLineLimit(parent)).floatInputs().getOrDefault(element, NO_FLOATS);
    }

    public static Position computeStaticBlockPosition(LayoutNode element) {
        LayoutNode parent = element.parent();
        if (parent == null) return Position.ZERO;
        Box box = Box.of(parent);
        FlowState state = obtainState(box.innerSize().width(), null);
        state.floats.addAll(floatInput(parent).exclusions());
        state.floatAware = !state.floats.isEmpty() || containsFloats(parent);
        try {
            List<Object> nodes = parent.inlineChildren();
            for (int i = 0; i < nodes.size() && nodes.get(i) != element; i++) layoutChild(parent, nodes, i, state);
            FlowStyle style = parent.getComputedStyle();
            if (!style.inlineAxis(true)) {
                double x = state.cursorX + state.columnWidth;
                if (style.reversedAxis(true)) x = box.innerSize().width() - x - Sizing.box(element).width();
                return new Position(box.offset("left") + x, box.offset("top"));
            }
            if (state.cursorX > 0 || state.lineHeight > 0) commitLineBreak(state);
            return new Position(box.offset("left"), box.offset("top") + state.cursorY);
        } finally {
            releaseState(state);
        }
    }

    /** Width of the last fragment when its trailing space separates two runs on the same line. */
    public static double inlineEndWidth(LayoutNode element) {
        LayoutNode parent = element.parent();
        if (parent == null || parent.size.get() == null || FLOAT_INPUTS.get().containsKey(parent)
                || !isInlineTextPaintedByAncestor(element)) return 0;
        FlowResult result = getOrComputeFlowLayout(parent, Box.of(parent).innerSize().width());
        return result.inlineEnds.getOrDefault(element, 0d);
    }

    public static List<TextRunLayout> computeTextRuns(LayoutNode element) {
        return getOrComputeFlowLayout(element, resolveLineLimit(element)).textRuns();
    }

    private static FlowResult getOrComputeFlowLayout(LayoutNode element, double lineLimit) {
        boolean natural = Sizing.isNaturalMeasurementContext();
        FloatInput input = floatInput(element);
        boolean cacheable = input.exclusions().isEmpty();
        boolean vertical = !element.getComputedStyle().inlineAxis(true);
        Size used = !natural && (vertical || element.hasAllocatedHeight()) ? element.size.get() : null;
        double height = used == null ? Double.NaN : used.height();
        FlowResult cached = cacheable ? (FlowResult) LayoutMeasureCache.getObject(
                LayoutMeasureCache.LAYOUT_NORMAL_FLOW, element, lineLimit, height, natural) : null;
        if (cached != null) return cached;
        MeasurementScope.recordMeasurement();
        FlowResult result = computeFlow(element, element.inlineChildren(), lineLimit, null);
        if (cacheable) LayoutMeasureCache.putObject(LayoutMeasureCache.LAYOUT_NORMAL_FLOW,
                element, lineLimit, height, natural, result);
        return result;
    }

    public static boolean isInlineTextPaintedByAncestor(LayoutNode element) {
        if (element == null) return false;
        LayoutNode current = element;
        while (current != null) {
            LayoutNode parent = current.parent();
            if (parent == null) return false;

            FlowStyle currentStyle = current.getComputedStyle();
            if (!"inline".equals(normalizeDisplay(currentStyle.display))) return false;
            if (isReplacedLikeElement(current)) return false;
            if (requiresIndependentInlinePaint(current)) return false;

            FlowStyle parentStyle = parent.getComputedStyle();
            if (Layout.isFlexDisplay(parentStyle.display) || Layout.isGridDisplay(parentStyle.display)) {
                return false;
            }

            // The ancestor's inline formatting context recursively flattens
            // style-only wrappers. This includes wrappers whose text lives in
            // a nested inline child, for example <u><strong>text</strong></u>.
            // Letting such a wrapper paint itself would draw the same run once
            // here and once from the ancestor, at different local origins.
            if (shouldFragmentInlineElement(current)) return true;
            if (shouldFragmentInlineElement(parent)) return true;
            current = parent;
        }
        return false;
    }

    private static double resolveLineLimit(LayoutNode element) {
        if (Sizing.isMinContentMeasurementContext()) return 0.000001;
        FlowStyle style = element.getComputedStyle();
        Box box = Box.of(element);
        double horizontalBox = box.getBorderHorizontal() + box.getPaddingHorizontal();
        boolean natural = Sizing.isNaturalMeasurementContext();
        Size used = natural || "inline".equals(style.display) ? null : element.size.get();
        if (used != null) return Math.max(0, used.width() - horizontalBox);
        double parentWidth = Sizing.getScaleWidth(element);
        Double avoidanceWidth = floatAvoidanceWidth(element);
        if (!natural && explicitAutoWidth(style, parentWidth) && avoidanceWidth != null) {
            parentWidth = Math.max(0, avoidanceWidth - box.getMarginHorizontal());
        }
        Double explicitWidth = style.widthLength().resolve(parentWidth);
        Double maxWidth = style.maxWidthLength().resolve(parentWidth);
        if (natural && explicitWidth == null && (maxWidth == null || FloatFlow.floats(element)) && !Sizing.hasNaturalWidthConstraint(element)) {
            return Double.POSITIVE_INFINITY;
        }
        double resolved = explicitWidth == null ? parentWidth : explicitWidth;
        if (explicitWidth != null && style.isBorderBox()) resolved -= horizontalBox;
        if (maxWidth != null) {
            double maxContent = Math.max(0, maxWidth - (style.isBorderBox() ? horizontalBox : 0));
            resolved = Math.min(resolved, maxContent);
        }
        Double minWidth = style.minWidthLength().resolve(parentWidth);
        if (minWidth != null && !(natural && explicitWidth == null && FloatFlow.floats(element))) {
            resolved = Math.max(resolved, minWidth - (style.isBorderBox() ? horizontalBox : 0));
        }
        return Math.max(0, resolved);
    }

    private static boolean explicitAutoWidth(FlowStyle style, double width) {
        return style.widthLength().resolve(width) == null;
    }

    private static FlowState obtainState(double lineLimit, LayoutNode target) {
        FlowState state = FLOW_STATE_POOL.get().poll();
        if (state == null) return new FlowState(lineLimit, target);
        state.reset(lineLimit, target);
        return state;
    }

    private static void releaseState(FlowState state) {
        state.childPositions.clear();
        state.lineAtomicAscents.clear();
        state.lineTextRunAscents.clear();
        state.textRuns.clear();
        state.inlineEnds = java.util.Collections.emptyMap();
        state.lineChildren.clear();
        state.floats.clear();
        state.floatInputs.clear();
        state.lineAlignmentOwner = null;
        ArrayDeque<FlowState> pool = FLOW_STATE_POOL.get();
        if (pool.size() < 16) pool.push(state);
    }

    private static FlowResult computeFlow(LayoutNode owner, List<Object> children, double lineLimit, LayoutNode target) {
        FlowState state = obtainState(lineLimit, target);
        IdentityHashMap<LayoutNode, FloatInput> active = FLOAT_INPUTS.get();
        FloatInput input = floatInput(owner);
        FloatInput previous = active.put(owner, input);
        state.floats.addAll(input.exclusions());
        state.floatAware = !state.floats.isEmpty() || containsFloats(owner);
        if (lineLimit > 0 && !Sizing.isNaturalMeasurementContext() && owner.getComputedStyle().inlineAxis(true)) {
            state.lineAlignmentOwner = owner;
        }
        try {
            if (children.isEmpty() && owner.textContent() != null && !owner.textContent().isEmpty() && state.floatAware) {
                placeInlineText(owner, null, owner.textContent(), state);
            } else {
                layoutChildren(owner, children, state);
            }

            if (!state.foundTarget) {
                state.targetX = 0;
                state.targetY = state.cursorY;
            }

            double contentWidth = Math.max(state.maxLineWidth, state.cursorX);
            double contentHeight = Math.max(state.maxColumnHeight, state.cursorY + state.lineHeight);
            if (state.previousFlowWasBlock && state.previousBlockMarginBottom != 0) {
                FlowStyle style = owner.getComputedStyle();
                if (!style.inlineAxis(true)) {
                    Box box = Box.of(owner);
                    if (style.width.auto() && !FloatFlow.isolates(owner)
                            && (style.reversedAxis(true) ? box.offset("left") : box.getBorderRight() + box.getPaddingRight()) == 0)
                        contentWidth = Math.max(0, contentWidth - state.previousBlockMarginBottom);
                } else if (!Double.isNaN(adjoiningMargin(owner, false))) {
                    contentHeight = Math.max(0, contentHeight - state.previousBlockMarginBottom);
                }
            }
            alignFloatLine(state);
            List<FloatLayout.Exclusion> local = new ArrayList<>(state.floats.subList(input.exclusions().size(), state.floats.size()));
            if (!local.isEmpty() && FloatFlow.isolates(owner)) {
                for (FloatLayout.Exclusion box : local) contentHeight = Math.max(contentHeight, box.bottom());
            }
            return new FlowResult(
                    new FlowMetrics(state.targetX, state.targetY, new Size(contentWidth, contentHeight)),
                    new IdentityHashMap<>(state.childPositions),
                    new ArrayList<>(state.textRuns), state.inlineEnds, new IdentityHashMap<>(state.floatInputs), local
            );
        } finally {
            if (previous == null) active.remove(owner);
            else active.put(owner, previous);
            releaseState(state);
        }
    }

    private static void layoutChildren(LayoutNode owner, List<Object> children, FlowState state) {
        // 索引循环：flow 布局逐帧高频，for-each 迭代器分配 JFR 归因约 8MB。
        for (int i = 0; i < children.size(); i++) {
            if (state.foundTarget) return;
            layoutChild(owner, children, i, state);
        }
    }

    private static void layoutChild(LayoutNode owner, List<Object> children, int index, FlowState state) {
        Object child = children.get(index);
        if (child instanceof InlineRun) {
            InlineRun textNode = (InlineRun) child;
            layoutTextChild(owner, children, index, textNode, state);
            return;
        }
        if (!(child instanceof LayoutNode)) return;
        LayoutNode childElement = (LayoutNode) child;

        if (isLineBreak(childElement) && Layout.isInFlow(childElement.getComputedStyle())) {
            placeLineBreak(owner, state);
            return;
        }

        FlowStyle style = childElement.getComputedStyle();
        if (!Layout.isInFlow(style)) return;
        if (FloatFlow.floats(childElement)) {
            placeFloat(childElement, state);
            return;
        }

        if (isInlineLevel(style.display) && !wrapsBlocks(childElement)) {
            if (!requiresIndependentInlinePaint(childElement) && shouldFragmentInlineElement(childElement)) {
                if (state.floatAware) prepareLine(state, 0, 1);
                int first = state.textRuns.size();
                Position start = new Position(state.cursorX, state.cursorY);
                layoutInlineContent(childElement, state);
                // The first run decides whether a pending space fits or a new line is needed.
                if (state.textRuns.size() > first) {
                    TextRunLayout run = state.textRuns.get(first);
                    start = new Position(run.x(), run.y());
                }
                state.childPositions.put(childElement, start);
                if (state.lineAlignmentOwner != null && first >= state.firstLineRun) state.lineChildren.add(childElement);
                if (state.target == childElement) {
                    state.targetX = start.x;
                    state.targetY = start.y;
                    state.foundTarget = true;
                }
                state.previousFlowWasBlock = false;
                return;
            }
            placeAtomicInline(owner, childElement, state);
            return;
        }

        if (owner.getComputedStyle().inlineAxis(true)) placeBlock(owner, childElement, state);
        else placeVerticalBlock(owner, childElement, state);
    }

    public static boolean wrapsBlocks(LayoutNode inline) {
        if (!"inline".equals(inline.getComputedStyle().display) || inline.atomicInline()) return false;
        for (LayoutNode child : inline.children()) {
            FlowStyle style = child.getComputedStyle();
            if (style.isInFlow() && !FloatFlow.floats(child) && !isInlineLevel(style.display)) return true;
        }
        return false;
    }

    private static void placeVerticalBlock(LayoutNode owner, LayoutNode child, FlowState state) {
        Box box = Box.of(child);
        Size outer = Sizing.isNaturalMeasurementContext()
                ? Sizing.natural(child).add(new Size(box.getMarginHorizontal(), box.getMarginVertical())) : box.size();
        boolean reverse = owner.getComputedStyle().reversedAxis(true);
        double start = reverse ? box.getMarginRight() : box.getMarginLeft();
        double end = reverse ? box.getMarginLeft() : box.getMarginRight();
        double previous = state.previousFlowWasBlock ? state.previousBlockMarginBottom : 0;
        double x = state.cursorX + state.columnWidth + collapseAdjacentMargins(previous, start) - previous - start;
        state.childPositions.put(child, new Position(x, 0));
        state.cursorX = x + outer.width();
        state.maxLineWidth = Math.max(state.maxLineWidth, state.cursorX);
        state.maxColumnHeight = Math.max(state.maxColumnHeight, outer.height());
        resetVerticalLine(state);
        state.previousBlockMarginBottom = end;
        state.previousFlowWasBlock = true;
    }

    /**
     * 文本节点入场前的 white-space 边界处理（CSS 2.1 §16.6.1，white-space 折叠模式）：
     * 纯空白文本节点塌缩成单个空格，但只有在"当前行已有内容、且同一内联格式化
     * 上下文中后面还跟着行内内容"时才真正占位——行首/行尾（块级边界、容器
     * 边缘、<br> 前）的空白会被移除。独立的空白节点保留自己的文本片段。
     * pre 系模式保留原始空白，直接放置。
     */
    private static void layoutTextChild(LayoutNode owner, List<Object> siblings, int index, InlineRun node, FlowState state) {
        WhiteSpace whiteSpace = owner.inlineContent().whiteSpace;
        if (whiteSpace.collapses()) {
            String normalized = normalizeInlineTextFragment(node.getTextContent(), whiteSpace);
            if (normalized.isEmpty()) return;
            if (normalized.indexOf('\n') < 0 && InlineContent.blank(normalized)
                    && !hasFollowingInlineContent(siblings, index + 1, whiteSpace)) return;
        }
        placeInlineText(owner, node, node.getTextContent(), state);
    }

    /**
     * 同一容器后续兄弟中是否还有会在本行产生内容的行内级节点（决定行尾空白是否保留）。
     */
    private static boolean hasFollowingInlineContent(List<Object> siblings, int fromIndex, WhiteSpace whiteSpace) {
        for (int i = fromIndex; i < siblings.size(); i++) {
            Object next = siblings.get(i);
            if (next instanceof InlineRun) {
                InlineRun textNode = (InlineRun) next;
                String normalized = normalizeInlineTextFragment(textNode.getTextContent(), whiteSpace);
                // 纯空白节点自身也可能被边界规则移除，不构成本行内容，继续向后看。
                if (normalized.isEmpty() || InlineContent.blank(normalized)) continue;
                return true;
            }
            if (!(next instanceof LayoutNode)) continue;
            LayoutNode nextElement = (LayoutNode) next;
            FlowStyle nextStyle = nextElement.getComputedStyle();
            if (!Layout.isInFlow(nextStyle) || FloatFlow.floats(nextElement)) continue;
            if (isLineBreak(nextElement)) return false;
            return isInlineLevel(nextStyle.display);
        }
        return false;
    }

    /**
     * <br> 的换行：当前行有内容时提交断行；连续 <br>（空行）也要推进至少一行高度，避免折叠。
     */
    private static void placeLineBreak(LayoutNode owner, FlowState state) {
        if (state.cursorX > 0 || state.lineHeight > 0) {
            commitLineBreak(state);
        } else if (state.cursorY > 0 || !state.textRuns.isEmpty()) {
            double emptyLineHeight = owner == null ? 0 : owner.inlineContent().lineHeight;
            state.cursorY += Math.max(0, emptyLineHeight);
        }
        state.previousFlowWasBlock = false;
    }

    private static boolean isLineBreak(LayoutNode element) {
        return element != null && element.lineBreak();
    }

    private static void placeInlineText(LayoutNode owner, InlineRun node, String content, FlowState state) {
        if (state.floatAware && !Sizing.isMinContentMeasurementContext() && state.lineLimit > 0) {
            LayoutNode textOwner = node == null ? owner : LayoutNode.from(node.owner());
            InlineContent text = LineBoxLayout.prepareText(textOwner.inlineContent(), content,
                    state.cursorX <= state.lineStart || state.pendingSpace > 0);
            if (text != null) placeTextAroundFloats(textOwner, node, text, state);
            return;
        }
        TextRunLayout run = LineBoxLayout.layoutTextRun(owner, node, content, state.textLineLimit,
                state.cursorX, state.cursorY, state.pendingSpace);
        if (run == null) return;
        if (run.startedOnNewLine()) {
            commitLineBreak(state);
            run = LineBoxLayout.layoutTextRun(owner, node, content, state.textLineLimit, state.cursorX, state.cursorY);
            if (run == null) return;
        }
        InlineContent text = run.text();
        if (text.content.startsWith("\n")) state.pendingSpace = 0;
        consumePendingSpace(state);
        state.cursorX = run.x();

        // InlineContent runs on the same line share a painted baseline (the paint
        // backends anchor at InlineContent.renderedBaselineOffset), so each run
        // participates in the line's ascent the same way atomic inlines do.
        double runAscent = run.text().renderedBaseline();
        double runDescent = Math.max(0, run.text().lineHeight - runAscent);
        includeBaselineMetrics(state, runAscent, runDescent);
        run = run.withY(state.cursorY + Math.max(0, state.lineAscent - runAscent));
        state.textRuns.add(run);
        state.lineTextRunAscents.put(run, runAscent);
        if (run.lineCount() > 1) {
            double firstWidth = run.x() + run.text().width(run.lines().get(0));
            state.maxLineWidth = Math.max(state.maxLineWidth, Math.max(firstWidth, run.maxWidth()));
            state.cursorY = run.y() + (run.lineCount() - 1) * run.text().lineHeight;
            state.cursorX = run.lastLineWidth();
            state.lineHeight = Math.max(state.lineHeight, run.text().lineHeight);
            // The continuation line starts with fresh baseline context; entries
            // from the run's first line must not be re-shifted against the new
            // cursorY.
            state.lineAscent = 0;
            state.lineDescent = 0;
            state.lineStrutIncluded = false;
            state.lineAtomicAscents.clear();
            state.lineTextRunAscents.clear();
        } else {
            state.cursorX += run.lastLineWidth();
            state.lineHeight = Math.max(state.lineHeight, run.text().lineHeight);
        }
        state.previousFlowWasBlock = false;
        if (text.content.endsWith("\n")) commitLineBreak(state);
        else if (text.whiteSpace.collapses() && text.content.endsWith(" ")
                && !run.lines().get(run.lineCount() - 1).endsWith(" ")) {
            state.pendingSpace = text.width(" ");
        }
    }

    private static void consumePendingSpace(FlowState state) {
        if (state.pendingSpace == 0) return;
        TextRunLayout previous = state.textRuns.get(state.textRuns.size() - 1);
        if (!Sizing.isNaturalMeasurementContext() && previous.node() == null) {
            if (state.inlineEnds.isEmpty()) state.inlineEnds = new IdentityHashMap<>();
            state.inlineEnds.put(LayoutNode.from(previous.owner()), previous.lastLineWidth() + state.pendingSpace);
        }
        state.cursorX += state.pendingSpace;
        state.pendingSpace = 0;
    }

    private static void layoutInlineContent(LayoutNode element, FlowState state) {
        if (element == null) return;
        if (element.translatedContent() != null) {
            placeInlineText(element, null, element.translatedContent(), state);
            return;
        }
        if (element.inlineChildren().isEmpty()) {
            placeInlineText(element, null, element.textContent(), state);
            return;
        }
        layoutChildren(element, element.inlineChildren(), state);
    }

    private static void placeAtomicInline(LayoutNode owner, LayoutNode childElement, FlowState state) {
        Box childBox = Box.of(childElement);
        Size size;
        if (Sizing.isNaturalMeasurementContext()) {
            Size natural = Sizing.natural(childElement);
            size = new Size(
                    natural.width() + childBox.getMarginHorizontal(),
                    natural.height() + childBox.getMarginVertical()
            );
        } else {
            size = childBox.size();
        }
        if (!owner.getComputedStyle().inlineAxis(true)) {
            placeVerticalInline(owner, childElement, size, state);
            return;
        }
        if (state.floatAware && state.lineLimit > 0) {
            prepareLine(state, size.width(), Math.max(0.000001, size.height()));
        } else if (state.lineLimit > 0 && state.cursorX > 0 && state.cursorX + state.pendingSpace + size.width() > state.lineLimit) {
            commitLineBreak(state);
        }
        if (state.lineAlignmentOwner != null) state.lineChildren.add(childElement);
        consumePendingSpace(state);

        double childY = state.cursorY;
        if (usesBaselineAlignment(childElement)) {
            includeLineStrut(owner, state);
            double childAscent = atomicInlineBaseline(childElement, childBox, size);
            includeBaselineMetrics(state, childAscent, Math.max(0, size.height() - childAscent));
            childY += Math.max(0, state.lineAscent - childAscent);
            state.lineAtomicAscents.put(childElement, childAscent);
        }

        state.childPositions.put(childElement, new Position(state.cursorX, childY));
        if (state.target != null && childElement == state.target) {
            state.targetX = state.cursorX;
            state.targetY = childY;
            state.foundTarget = true;
            return;
        }

        state.cursorX += size.width();
        state.lineHeight = Math.max(state.lineHeight, size.height());
        state.previousFlowWasBlock = false;
    }

    private static void placeVerticalInline(LayoutNode owner, LayoutNode child, Size size, FlowState state) {
        Double limit = Sizing.resolveOwnExplicitContentHeight(owner);
        if (!Sizing.isNaturalMeasurementContext() && owner.size.get() != null) limit = Box.of(owner).innerSize().height();
        if (limit != null && state.lineHeight > 0 && state.lineHeight + size.height() > limit) {
            state.cursorX += state.columnWidth;
            resetVerticalLine(state);
        }
        // Atomic vertical inlines share a central baseline with the host's line strut.
        InlineContent strut = owner.inlineContent();
        double half = size.width() / 2;
        double ascent = Math.max(strut.baseline(), half);
        if (ascent > state.lineAscent) {
            state.lineAscent = ascent;
            for (Map.Entry<LayoutNode, Double> entry : state.lineAtomicAscents.entrySet()) {
                Position previous = state.childPositions.get(entry.getKey());
                state.childPositions.put(entry.getKey(), new Position(state.cursorX + ascent - entry.getValue(), previous.y));
            }
        }
        state.lineDescent = Math.max(state.lineDescent, Math.max(strut.lineHeight - strut.baseline(), half));
        state.columnWidth = state.lineAscent + state.lineDescent;
        double x = state.cursorX + state.lineAscent - half;
        double y = state.cursorY + state.lineHeight;
        state.lineAtomicAscents.put(child, half);
        state.childPositions.put(child, new Position(x, y));
        if (state.target == child) {
            state.targetX = x;
            state.targetY = y;
            state.foundTarget = true;
        }
        state.maxLineWidth = Math.max(state.maxLineWidth, state.cursorX + state.columnWidth);
        state.lineHeight += size.height();
        state.maxColumnHeight = Math.max(state.maxColumnHeight, y + size.height());
        state.previousFlowWasBlock = false;
    }

    private static void resetVerticalLine(FlowState state) {
        state.lineHeight = state.columnWidth = 0;
        state.lineAscent = state.lineDescent = 0;
        state.lineAtomicAscents.clear();
    }

    private static boolean usesBaselineAlignment(LayoutNode element) {
        return element != null && element.getComputedStyle().alignToBaseline;
    }

    private static void includeLineStrut(LayoutNode owner, FlowState state) {
        if (owner == null || state.lineStrutIncluded) return;
        InlineContent text = owner.inlineContent();
        double ascent = text.baseline();
        includeBaselineMetrics(state, ascent, Math.max(0, text.lineHeight - ascent));
        state.lineStrutIncluded = true;
    }

    private static void includeBaselineMetrics(FlowState state, double ascent, double descent) {
        double previousAscent = state.lineAscent;
        state.lineAscent = Math.max(state.lineAscent, Math.max(0, ascent));
        state.lineDescent = Math.max(state.lineDescent, Math.max(0, descent));
        state.lineHeight = Math.max(state.lineHeight, state.lineAscent + state.lineDescent);
        if (state.lineAscent <= previousAscent) return;
        for (java.util.Map.Entry<LayoutNode, Double> entry : state.lineAtomicAscents.entrySet()) {
            Position existing = state.childPositions.get(entry.getKey());
            if (existing == null) continue;
            state.childPositions.put(entry.getKey(), new Position(
                    existing.x,
                    state.cursorY + state.lineAscent - entry.getValue()
            ));
        }
        if (state.lineTextRunAscents.isEmpty()) return;
        // Records are immutable: rebuild the already-placed runs of this line
        // with their baseline re-aligned to the grown line ascent.
        IdentityHashMap<TextRunLayout, Double> shiftedRuns = new IdentityHashMap<TextRunLayout, Double>();
        for (java.util.Map.Entry<TextRunLayout, Double> entry : state.lineTextRunAscents.entrySet()) {
            TextRunLayout shifted = entry.getKey().withY(state.cursorY + Math.max(0, state.lineAscent - entry.getValue()));
            int index = indexOfIdentity(state.textRuns, entry.getKey());
            if (index >= 0) state.textRuns.set(index, shifted);
            shiftedRuns.put(shifted, entry.getValue());
        }
        state.lineTextRunAscents.clear();
        state.lineTextRunAscents.putAll(shiftedRuns);
    }

    private static int indexOfIdentity(List<TextRunLayout> runs, TextRunLayout target) {
        for (int i = 0; i < runs.size(); i++) {
            if (runs.get(i) == target) return i;
        }
        return -1;
    }

    private static double atomicInlineBaseline(LayoutNode element, Box box, Size outerSize) {
        FlowStyle style = element.getComputedStyle();
        if ("inline-block".equals(style.display) && !element.children().isEmpty()
                && style.overflowY() == Overflow.VISIBLE) {
            LayoutNode last = element.children().get(element.children().size() - 1);
            if (isInlineLevel(last.getComputedStyle().display) && last.getComputedStyle().isInFlow()) {
                double descent = element.inlineContent().lineHeight - element.inlineContent().baseline();
                return outerSize.height() - box.getMarginBottom() - box.getBorderBottom() - box.getPaddingBottom() - descent;
            }
        }
        if (style.isGridDisplay() || style.isFlexDisplay() && !element.children().isEmpty()) {
            Size border = new Size(outerSize.width() - box.getMarginHorizontal(), outerSize.height() - box.getMarginVertical());
            return box.getMarginTop() + Layout.baseline(element, border, false, true);
        }
        boolean textControl = isTextBaselineControl(element);
        if (isReplacedLikeElement(element) && !textControl) {
            return Math.max(0, outerSize.height());
        }
        InlineContent text = element.inlineContent();
        if (textControl || text.content != null && !InlineContent.blank(text.content)) {
            double contentHeight = Math.max(0,
                    outerSize.height() - box.getMarginVertical() - box.getBorderVertical() - box.getPaddingVertical());
            double crossOffset = 0;
            // A button centers its text within a taller minimum-height box;
            // anchoring its baseline at the top adds spurious descent to the parent line.
            if ((textControl && element.centerBaseline())
                    || (Layout.isFlexDisplay(element.getComputedStyle().display)
                    && FlexLayout.of(element).flexDirection.contains("row")
                    && FlexLayout.of(element).alignItems.is("center"))) {
                crossOffset = Math.max(0, (contentHeight - text.lineHeight) / 2.0d);
            }
            double baseline = box.getMarginTop() + box.getBorderTop() + box.getPaddingTop()
                    + crossOffset + text.baseline();
            return Math.max(0, Math.min(outerSize.height(), baseline));
        }
        return Math.max(0, outerSize.height());
    }

    private static boolean isTextBaselineControl(LayoutNode element) {
        return element != null && element.baselineControl();
    }

    private static void prepareLine(FlowState state, double minimum, double height) {
        for (; ; ) {
            FloatLayout.Span span = FloatLayout.span(state.floats, state.cursorY, Math.max(height, state.lineHeight), state.lineLimit);
            double used = state.cursorX - state.lineStart;
            if (span.left() + used + state.pendingSpace + minimum <= span.right() + 0.000001) {
                shiftLine(state, span.left());
                return;
            }
            if (state.lineHeight > 0 || used > 0) {
                commitLineBreak(state);
            } else if (Double.isFinite(span.nextY())) {
                state.cursorY = span.nextY();
            } else {
                shiftLine(state, span.left());
                return;
            }
        }
    }

    private static void shiftLine(FlowState state, double left) {
        double delta = left - state.lineStart;
        if (delta == 0) return;
        state.lineStart = left;
        state.cursorX += delta;
        for (LayoutNode child : state.lineChildren) {
            Position position = state.childPositions.get(child);
            if (position != null) state.childPositions.put(child, new Position(position.x + delta, position.y));
        }
        for (int i = state.firstLineRun; i < state.textRuns.size(); i++) {
            TextRunLayout run = state.textRuns.get(i);
            TextRunLayout shifted = run.withX(run.x() + delta);
            state.textRuns.set(i, shifted);
            Double ascent = state.lineTextRunAscents.remove(run);
            if (ascent != null) state.lineTextRunAscents.put(shifted, ascent);
        }
    }

    private static void placeTextAroundFloats(LayoutNode textOwner, InlineRun node, InlineContent text, FlowState state) {
        boolean collapse = text.whiteSpace.collapses();
        double height = Math.max(0.000001, text.lineHeight);
        String content = text.content;
        if (content.startsWith("\n")) state.pendingSpace = 0;
        int start = 0;
        while (start < content.length()) {
            if (collapse && state.cursorX <= state.lineStart && content.charAt(start) == ' ') {
                start++;
                continue;
            }
            prepareLine(state, text.minimum(content, start), height);
            consumePendingSpace(state);
            if (collapse && state.cursorX <= state.lineStart && content.charAt(start) == ' ') {
                start++;
                continue;
            }
            FloatLayout.Span span = FloatLayout.span(state.floats, state.cursorY, Math.max(height, state.lineHeight), state.lineLimit);
            InlineContent.LineBreak line = text.first(content, start, Math.max(0, span.right() - state.cursorX));
            String lineText = content.substring(start, line.end());
            if (collapse && line.next() < content.length()) lineText = lineText.replaceFirst("\\s+$", "");
            double width = text.width(lineText);
            double ascent = text.renderedBaseline();
            includeBaselineMetrics(state, ascent, Math.max(0, text.lineHeight - ascent));
            TextRunLayout run = new TextRunLayout(node, textOwner, text, state.cursorX,
                    state.cursorY + Math.max(0, state.lineAscent - ascent), java.util.Arrays.asList(lineText), width, width, false, start);
            state.textRuns.add(run);
            state.lineTextRunAscents.put(run, ascent);
            state.cursorX += width;
            state.lineHeight = Math.max(state.lineHeight, height);
            state.previousFlowWasBlock = false;
            if (line.next() <= start) break;
            start = line.next();
            if (start < content.length() || content.endsWith("\n")) commitLineBreak(state);
            else if (collapse && content.endsWith(" ") && !lineText.endsWith(" ")) state.pendingSpace = text.width(" ");
        }
    }

    private static void placeFloat(LayoutNode element, FlowState state) {
        Box box = Box.of(element);
        Size size = Sizing.isNaturalMeasurementContext()
                ? Sizing.natural(element).add(new Size(box.getMarginHorizontal(), box.getMarginVertical())) : box.size();
        boolean left = "left".equals(element.getComputedStyle().cssFloat);
        double y = clearY(state.floats, element.getComputedStyle().clear,
                Math.max(state.previousBlockTop, state.cursorY));
        for (FloatLayout.Exclusion earlier : state.floats) y = Math.max(y, earlier.top());
        double width = state.lineLimit > 0 ? state.lineLimit : Sizing.isNaturalMeasurementContext() && left ? Double.POSITIVE_INFINITY : size.width();
        double x;
        for (; ; ) {
            FloatLayout.Span span = FloatLayout.span(state.floats, y, Math.max(0.000001, size.height()), width);
            double used = y == state.cursorY ? state.cursorX - state.lineStart : 0;
            if (size.width() + used <= span.right() - span.left() + 0.000001
                    || !Double.isFinite(span.nextY()) && used == 0) {
                x = left ? span.left() : span.right() - size.width();
                break;
            }
            double nextLine = used > 0 ? y + Math.max(0.000001, state.lineHeight) : Double.POSITIVE_INFINITY;
            y = Math.min(nextLine, span.nextY());
        }
        state.floats.add(new FloatLayout.Exclusion(left, x, x + size.width(), y, y + size.height()));
        state.childPositions.put(element, new Position(x, y));
        state.maxLineWidth = Math.max(state.maxLineWidth, x + size.width());
        if (y == state.cursorY) {
            FloatLayout.Span span = FloatLayout.span(state.floats, y, Math.max(0.000001, state.lineHeight), width);
            boolean rtl = state.lineAlignmentOwner != null && state.lineAlignmentOwner.getComputedStyle().reversedAxis(true);
            shiftLine(state, rtl ? width - span.right() : span.left());
        }
    }

    private static double clearY(List<FloatLayout.Exclusion> floats, String clear, double top) {
        if ("none".equals(clear)) return top;
        for (FloatLayout.Exclusion box : floats) {
            if ("both".equals(clear) || (box.leftSide() ? "left".equals(clear) : "right".equals(clear))) {
                top = Math.max(top, box.bottom());
            }
        }
        return top;
    }

    // A block's first and last in-flow margins can escape through an open
    // content edge. Keep them in sibling spacing, outside the parent's height.
    private static boolean openEdge(LayoutNode owner, boolean top) {
        FlowStyle style = owner.getComputedStyle();
        if (wrapsBlocks(owner)) return true;
        if (!"block".equals(style.display) || FloatFlow.isolates(owner) || !style.inlineAxis(true)) return false;
        Box box = Box.of(owner);
        if (top) return box.getBorderTop() == 0 && box.getPaddingTop() == 0;
        return box.getBorderBottom() == 0 && box.getPaddingBottom() == 0 && style.height.auto()
                && style.minHeight.resolveOr(0, 0) == 0;
    }

    // NaN denotes a closed edge. Stop at an independent, definite box and
    // skip empty blocks whose two margins adjoin the same edge.
    private static double adjoiningMargin(LayoutNode owner, boolean top) {
        if (owner.children().isEmpty() || !openEdge(owner, top)) return Double.NaN;
        List<Object> children = owner.inlineChildren();
        double margin = 0;
        for (int i = 0; i < children.size(); i++) {
            Object entry = children.get(top ? i : children.size() - 1 - i);
            if (!(entry instanceof LayoutNode)) return Double.NaN;
            LayoutNode child = (LayoutNode) entry;
            FlowStyle style = child.getComputedStyle();
            if (!style.isInFlow() || FloatFlow.floats(child)) continue;
            if (isInlineLevel(style.display) && !wrapsBlocks(child) || !"none".equals(style.clear)) return Double.NaN;
            Box box = Box.of(child);
            margin = collapseAdjacentMargins(margin, top ? box.getMarginTop() : box.getMarginBottom());
            if (!openEdge(child, top)) return margin;
            if (!child.children().isEmpty()) {
                double nested = adjoiningMargin(child, top);
                return Double.isNaN(nested) ? margin : collapseAdjacentMargins(margin, nested);
            }
            if (style.height.resolveOr(0, 0) != 0 || child.hasIntrinsicSize() || !child.textContent().isEmpty()
                    || !openEdge(child, !top)) return margin;
            margin = collapseAdjacentMargins(margin, top ? box.getMarginBottom() : box.getMarginTop());
        }
        return margin;
    }

    private static double outerMargin(LayoutNode node, boolean top) {
        Box box = Box.of(node);
        double margin = top ? box.getMarginTop() : box.getMarginBottom();
        double nested = adjoiningMargin(node, top);
        return Double.isNaN(nested) ? margin : collapseAdjacentMargins(margin, nested);
    }

    private static void placeBlock(LayoutNode owner, LayoutNode childElement, FlowState state) {
        if (state.cursorX > state.lineStart || state.lineHeight > 0) {
            commitLineBreak(state);
            state.previousFlowWasBlock = false;
        } else {
            shiftLine(state, 0);
        }

        Box childBox = Box.of(childElement);
        double top = outerMargin(childElement, true);
        double bottom = outerMargin(childElement, false);
        double previousMargin = state.previousFlowWasBlock ? state.previousBlockMarginBottom : 0;
        double spacing = collapseAdjacentMargins(previousMargin, top) - previousMargin;
        if (spacing != 0 && state.cursorY == 0 && !Double.isNaN(adjoiningMargin(owner, true))) spacing = 0;
        double blockY = state.cursorY + spacing - childBox.getMarginTop();
        double borderTop = blockY + childBox.getMarginTop();
        blockY += clearY(state.floats, childElement.getComputedStyle().clear, borderTop) - borderTop;

        boolean isolated = FloatFlow.isolates(childElement);
        double baseX = 0;
        double available = state.lineLimit;
        FloatInput input = NO_FLOATS;
        if (state.floatAware && !state.floats.isEmpty() && state.lineLimit > 0) {
            if (isolated) {
                Size minimum = Sizing.unconstrainedNatural(childElement, true);
                double required = minimum.width();
                FlowStyle style = childElement.getComputedStyle();
                if (style.width.auto() && Sizing.fillsAvailableBlockWidth(childElement)) {
                    double edges = childBox.getBorderHorizontal() + childBox.getPaddingHorizontal();
                    double limit = style.minWidth.resolveOr(0, state.lineLimit);
                    required = childElement.usesOuterSizeLimits() ? Math.max(edges, limit) : edges + limit;
                }
                double needed = required + childBox.getMarginHorizontal();
                for (; ; ) {
                    FloatLayout.Span span = FloatLayout.span(state.floats, blockY + childBox.getMarginTop(),
                            Math.max(0.000001, minimum.height()), state.lineLimit);
                    if (style.aspectRatio != null && style.aspectRatio > 0 && style.width.auto() && style.height.auto()
                            && Double.isFinite(span.nextY())) {
                        double proposedHeight = (span.right() - span.left() - childBox.getMarginHorizontal()) / style.aspectRatio;
                        double y = blockY + childBox.getMarginTop();
                        FloatLayout.Span full = FloatLayout.span(state.floats, y, proposedHeight, state.lineLimit);
                        if (full.left() > span.left() || full.right() < span.right()) {
                            blockY = span.nextY() - childBox.getMarginTop();
                            continue;
                        }
                    }
                    if (needed <= span.right() - span.left() || !Double.isFinite(span.nextY())) {
                        baseX = span.left();
                        available = Math.max(0, span.right() - baseX);
                        if (Double.isFinite(span.nextY()))
                            input = new FloatInput(java.util.Collections.emptyList(), available);
                        break;
                    }
                    blockY = span.nextY() - childBox.getMarginTop();
                }
            } else {
                double dx = childBox.getMarginLeft() + childBox.offset("left");
                double dy = blockY + childBox.getMarginTop() + childBox.offset("top");
                input = new FloatInput(translateFloats(state.floats, -dx, -dy), null);
            }
        }
        IdentityHashMap<LayoutNode, FloatInput> active = FLOAT_INPUTS.get();
        FloatInput previous = active.put(childElement, input);
        if (input != NO_FLOATS) state.floatInputs.put(childElement, input);
        Size blockSize;
        try {
            if (Sizing.isNaturalMeasurementContext()) {
                Size naturalSize = measureNaturalBlockSize(childElement, childBox, state.lineLimit);
                blockSize = new Size(
                        naturalSize.width() + childBox.getMarginHorizontal(),
                        naturalSize.height() + childBox.getMarginVertical()
                );
            } else {
                childElement.updateFloatExclusions(input.exclusions());
                blockSize = childBox.size();
            }
            if (!isolated && state.floatAware && containsFloats(childElement)) {
                double width = Math.max(0.000001, blockSize.width() - childBox.getMarginHorizontal()
                        - childBox.getBorderHorizontal() - childBox.getPaddingHorizontal());
                FlowResult result = getOrComputeFlowLayout(childElement, width);
                double dx = childBox.getMarginLeft() + childBox.offset("left");
                double dy = blockY + childBox.getMarginTop() + childBox.offset("top");
                state.floats.addAll(translateFloats(result.localFloats(), dx, dy));
            }
        } finally {
            if (previous == null) active.remove(childElement);
            else active.put(childElement, previous);
        }
        boolean hasHorizontalAutoMargin = childBox.isMarginAuto("left") || childBox.isMarginAuto("right");
        HorizontalBlockMargins horizontalMargins = hasHorizontalAutoMargin
                ? resolveHorizontalBlockMargins(childBox, available)
                : new HorizontalBlockMargins(childBox.getMarginLeft(), childBox.getMarginRight());
        double blockOuterWidth = hasHorizontalAutoMargin
                ? horizontalMargins.left() + childBox.elementSize().width() + horizontalMargins.right()
                : blockSize.width();
        FlowStyle blockStyle = wrapsBlocks(owner) && owner.parent() != null ? owner.parent().getComputedStyle() : owner.getComputedStyle();
        if (blockStyle.reversedAxis(true)
                && !hasHorizontalAutoMargin && available > 0 && !childElement.getComputedStyle().width.auto())
            baseX += available - blockOuterWidth;
        state.childPositions.put(childElement, new Position(baseX + horizontalMargins.left() - childBox.getMarginLeft(), blockY));
        if (state.target != null && childElement == state.target) {
            state.targetX = baseX + horizontalMargins.left() - childBox.getMarginLeft();
            state.targetY = blockY;
            state.foundTarget = true;
            return;
        }

        state.cursorY = blockY + blockSize.height() + bottom - childBox.getMarginBottom();
        state.maxLineWidth = Math.max(state.maxLineWidth, baseX + blockOuterWidth);
        state.previousBlockTop = blockY;
        // A self-collapsing empty block leaves the preceding margin adjoining
        // the parent's bottom edge, including when it only contains positioned boxes.
        boolean empty = blockSize.height() == 0 && top == 0 && bottom == 0 && openEdge(childElement, true)
                && openEdge(childElement, false) && "none".equals(childElement.getComputedStyle().clear);
        state.previousBlockMarginBottom = empty ? previousMargin : bottom;
        state.previousFlowWasBlock = true;
    }

    private static List<FloatLayout.Exclusion> translateFloats(List<FloatLayout.Exclusion> boxes, double x, double y) {
        return boxes.stream().map(box -> box.translate(x, y)).collect(java.util.stream.Collectors.toList());
    }

    private static Size measureNaturalBlockSize(LayoutNode childElement, Box childBox, double containingBlockWidth) {
        if (containingBlockWidth <= 0 || !Sizing.hasNaturalWidthConstraint(childElement)) {
            return Sizing.natural(childElement);
        }

        double availableOuterWidth = Math.max(0, containingBlockWidth - childBox.getMarginHorizontal());
        double availableContentWidth = Math.max(0, availableOuterWidth
                - childBox.getBorderHorizontal()
                - childBox.getPaddingHorizontal());
        if (childElement.parent() != null && FloatFlow.floats(childElement.parent())) {
            FlowStyle style = childElement.getComputedStyle();
            double decoration = style.isBorderBox() ? childBox.getBorderHorizontal() + childBox.getPaddingHorizontal() : 0;
            Double min = style.minWidth.resolve(containingBlockWidth);
            Double max = style.maxWidth.resolve(containingBlockWidth);
            if (max != null) availableContentWidth = Math.min(availableContentWidth, max - decoration);
            if (min != null) availableContentWidth = Math.max(availableContentWidth, min - decoration);
        }
        return Sizing.naturalAtContentWidth(childElement, availableContentWidth);
    }

    private static HorizontalBlockMargins resolveHorizontalBlockMargins(Box childBox, double containingBlockWidth) {
        if (childBox == null) return new HorizontalBlockMargins(0, 0);

        double left = childBox.getMarginLeft();
        double right = childBox.getMarginRight();
        boolean leftAuto = childBox.isMarginAuto("left");
        boolean rightAuto = childBox.isMarginAuto("right");
        if (!leftAuto && !rightAuto) return new HorizontalBlockMargins(left, right);
        if (containingBlockWidth <= 0) return new HorizontalBlockMargins(left, right);

        double remaining = containingBlockWidth
                - childBox.elementSize().width()
                - (leftAuto ? 0 : left)
                - (rightAuto ? 0 : right);
        remaining = Math.max(0, remaining);

        if (leftAuto && rightAuto) {
            double split = remaining / 2.0;
            return new HorizontalBlockMargins(split, split);
        }
        if (leftAuto) {
            return new HorizontalBlockMargins(remaining, right);
        }
        return new HorizontalBlockMargins(left, remaining);
    }

    private static void alignFloatLine(FlowState state) {
        if (state.lineAlignmentOwner == null || state.lineHeight <= 0) return;
        FloatLayout.Span span = FloatLayout.span(state.floats, state.cursorY, state.lineHeight, state.lineLimit);
        InlineContent text = state.lineAlignmentOwner.inlineContent();
        double dx = text.alignedX(span.right() - span.left(), state.cursorX - state.lineStart);
        shiftLine(state, state.lineStart + dx);
    }

    private static void commitLineBreak(FlowState state) {
        state.maxLineWidth = Math.max(state.maxLineWidth, state.cursorX);
        alignFloatLine(state);
        state.cursorY += state.lineHeight;
        state.cursorX = 0;
        state.pendingSpace = 0;
        state.lineStart = 0;
        state.firstLineRun = state.textRuns.size();
        state.lineChildren.clear();
        state.lineHeight = 0;
        state.lineAscent = 0;
        state.lineDescent = 0;
        state.lineStrutIncluded = false;
        state.lineAtomicAscents.clear();
        state.lineTextRunAscents.clear();
    }

    private static boolean isInlineLevel(String display) {
        String value = normalizeDisplay(display);
        return "inline".equals(value) || "inline-block".equals(value) || "inline-flex".equals(value) || "inline-grid".equals(value);
    }

    private static String normalizeDisplay(String display) {
        return display == null ? "" : display.trim().toLowerCase();
    }

    private static boolean shouldFragmentInlineElement(LayoutNode element) {
        if (element == null) return false;
        FlowStyle style = element.getComputedStyle();
        String display = normalizeDisplay(style.display);
        if (!"inline".equals(display)) return false;
        if (isReplacedLikeElement(element)) return false;
        return containsFragmentableInlineContent(element);
    }

    private static boolean containsFragmentableInlineContent(LayoutNode element) {
        if (hasRenderableInlineText(element)) {
            return true;
        }
        for (Object child : element.inlineChildren()) {
            if (child instanceof InlineRun) {
                InlineRun textNode = (InlineRun) child;
                if (!normalizeInlineTextFragment(textNode.getTextContent(), element.inlineContent().whiteSpace).isEmpty()) {
                    return true;
                }
                continue;
            }
            if (!(child instanceof LayoutNode)) continue;
            LayoutNode childElement = (LayoutNode) child;
            FlowStyle childStyle = childElement.getComputedStyle();
            if (!Layout.isInFlow(childStyle)) continue;
            if (!isInlineLevel(childStyle.display)) return false;
            if (isAtomicInlineElement(childElement)) return false;
            if (containsFragmentableInlineContent(childElement)) return true;
        }
        return false;
    }

    private static boolean hasRenderableInlineText(LayoutNode element) {
        if (element == null) return false;
        if (element.textContent() != null && !normalizeInlineTextFragment(element.textContent(), element.inlineContent().whiteSpace).isEmpty()) {
            return true;
        }
        for (Object child : element.inlineChildren()) {
            if (child instanceof InlineRun
                    && !normalizeInlineTextFragment(((InlineRun) child).getTextContent(), element.inlineContent().whiteSpace).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAtomicInlineElement(LayoutNode element) {
        if (element == null) return true;
        FlowStyle style = element.getComputedStyle();
        String display = normalizeDisplay(style.display);
        if (!"inline".equals(display)) return true;
        if (isReplacedLikeElement(element)) return true;
        for (Object child : element.inlineChildren()) {
            if (child instanceof InlineRun) continue;
            if (!(child instanceof LayoutNode)) continue;
            LayoutNode childElement = (LayoutNode) child;
            FlowStyle childStyle = childElement.getComputedStyle();
            if (!Layout.isInFlow(childStyle)) continue;
            if (!isInlineLevel(childStyle.display)) return true;
            if (isAtomicInlineElement(childElement)) return true;
        }
        return false;
    }

    private static boolean isReplacedLikeElement(LayoutNode element) {
        return Layout.isReplacedElement(element);
    }

    /**
     * An inline element can be folded into an ancestor text run only when it
     * contributes text styling alone. CSS box decorations belong to the
     * inline box itself; suppressing that box drops its padding, border,
     * background and hit area instead of producing the browser's inline box.
     */
    private static boolean requiresIndependentInlinePaint(LayoutNode element) {
        return element != null && element.atomicInline();
    }

    private static final class FlowState {
        private final ArrayList<TextRunLayout> textRuns = new ArrayList<>();
        private final IdentityHashMap<LayoutNode, Position> childPositions = new IdentityHashMap<>();
        private final IdentityHashMap<LayoutNode, Double> lineAtomicAscents = new IdentityHashMap<>();
        private final IdentityHashMap<TextRunLayout, Double> lineTextRunAscents = new IdentityHashMap<>();
        private final ArrayList<LayoutNode> lineChildren = new ArrayList<>();
        private final ArrayList<FloatLayout.Exclusion> floats = new ArrayList<>();
        private final IdentityHashMap<LayoutNode, FloatInput> floatInputs = new IdentityHashMap<>();
        private boolean floatAware;
        private LayoutNode lineAlignmentOwner;
        private double lineStart;
        private int firstLineRun;
        private double previousBlockTop;
        private double lineLimit;
        private double textLineLimit;
        private double columnWidth, maxColumnHeight;
        private LayoutNode target;
        private double cursorX = 0;
        private double pendingSpace;
        private Map<LayoutNode, Double> inlineEnds = java.util.Collections.emptyMap();
        private double cursorY = 0;
        private double lineHeight = 0;
        private double lineAscent = 0;
        private double lineDescent = 0;
        private boolean lineStrutIncluded = false;
        private double maxLineWidth = 0;
        private double targetX = 0;
        private double targetY = 0;
        private boolean foundTarget = false;
        private double previousBlockMarginBottom = 0;
        private boolean previousFlowWasBlock = false;

        private FlowState(double lineLimit, LayoutNode target) {
            reset(lineLimit, target);
        }

        private void reset(double lineLimit, LayoutNode target) {
            // Text needs to distinguish an empty box from a max-content measurement.
            this.textLineLimit = Math.max(0, lineLimit);
            this.lineLimit = Double.isFinite(lineLimit) ? textLineLimit : 0;
            this.columnWidth = 0;
            this.maxColumnHeight = 0;
            this.target = target;
            this.cursorX = 0;
            this.pendingSpace = 0;
            this.lineStart = 0;
            this.firstLineRun = 0;
            this.floatAware = false;
            this.previousBlockTop = 0;
            this.cursorY = 0;
            this.lineHeight = 0;
            this.lineAscent = 0;
            this.lineDescent = 0;
            this.lineStrutIncluded = false;
            this.maxLineWidth = 0;
            this.targetX = 0;
            this.targetY = 0;
            this.foundTarget = false;
            this.previousBlockMarginBottom = 0;
            this.previousFlowWasBlock = false;
        }
    }

    private static final class FlowMetrics {
        final double targetX;
        final double targetY;
        final Size contentSize;

        private FlowMetrics(double targetX, double targetY, Size contentSize) {
            this.targetX = targetX;
            this.targetY = targetY;
            this.contentSize = contentSize;
        }

        public double targetX() {
            return targetX;
        }

        public double targetY() {
            return targetY;
        }

        public Size contentSize() {
            return contentSize;
        }

    }

    private static final class FlowResult {
        final FlowMetrics metrics;
        final IdentityHashMap<LayoutNode, Position> childPositions;
        final List<TextRunLayout> textRuns;
        final Map<LayoutNode, Double> inlineEnds;
        final IdentityHashMap<LayoutNode, FloatInput> floatInputs;
        final List<FloatLayout.Exclusion> localFloats;

        private FlowResult(FlowMetrics metrics, IdentityHashMap<LayoutNode, Position> childPositions,
                           List<TextRunLayout> textRuns, Map<LayoutNode, Double> inlineEnds,
                           IdentityHashMap<LayoutNode, FloatInput> floatInputs,
                           List<FloatLayout.Exclusion> localFloats) {
            this.metrics = metrics;
            this.childPositions = childPositions;
            this.textRuns = java.util.Collections.unmodifiableList(textRuns);
            this.inlineEnds = inlineEnds;
            this.floatInputs = floatInputs;
            this.localFloats = localFloats;
        }

        public FlowMetrics metrics() {
            return metrics;
        }

        public IdentityHashMap<LayoutNode, Position> childPositions() {
            return childPositions;
        }

        public List<TextRunLayout> textRuns() {
            return textRuns;
        }

        public IdentityHashMap<LayoutNode, FloatInput> floatInputs() {
            return floatInputs;
        }

        public List<FloatLayout.Exclusion> localFloats() {
            return localFloats;
        }

    }

    private static final class FloatInput {
        final List<FloatLayout.Exclusion> exclusions;
        final Double avoidanceWidth;

        private FloatInput(List<FloatLayout.Exclusion> exclusions, Double avoidanceWidth) {
            this.exclusions = exclusions;
            this.avoidanceWidth = avoidanceWidth;
        }

        public List<FloatLayout.Exclusion> exclusions() {
            return exclusions;
        }

        public Double avoidanceWidth() {
            return avoidanceWidth;
        }

    }

    private static final class HorizontalBlockMargins {
        final double left;
        final double right;

        private HorizontalBlockMargins(double left, double right) {
            this.left = left;
            this.right = right;
        }

        public double left() {
            return left;
        }

        public double right() {
            return right;
        }

    }
}
