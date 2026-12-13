package com.sighs.apricitylayout.layout;


import com.sighs.apricitylayout.api.content.InlineContent.InlineRun;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.measure.MeasureMode;
import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.TableStyle;
import com.sighs.apricitylayout.layout.block.FloatFlow;
import com.sighs.apricitylayout.layout.block.NormalFlow;
import com.sighs.apricitylayout.layout.positioned.Positioning;
import com.sighs.apricitylayout.layout.table.TableLayout;
import com.sighs.apricitylayout.measure.LayoutMeasureCache;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.Dimension;
import com.sighs.apricitylayout.value.FlowStyle;

import java.text.BreakIterator;
import java.util.*;

public final class Sizing {
    private Sizing() {}

    // Finite max-content bound for fixed-layout tables with an indefinite percentage width.
    private static final double TABLE_MAX_CONTENT_WIDTH = 1_000_000d;

    private static final ThreadLocal<Set<LayoutNode>> RESOLVING = ThreadLocal.withInitial(HashSet::new);
    private static final ThreadLocal<Integer> NATURAL_MEASURE_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Map<LayoutNode, Double>> NATURAL_CONTENT_WIDTHS = ThreadLocal.withInitial(
            IdentityHashMap::new
    );
    private static final ThreadLocal<Integer> MIN_CONTENT_DEPTH = ThreadLocal.withInitial(() -> 0);
    public static double resolveLength(Dimension value, double basis, double fallback) {
        return value.resolveOr(fallback, basis);
    }

    public static Size of(LayoutNode element) {
        Size cache = element.size.get();
        if (cache != null) return cache;

        Set<LayoutNode> resolving = RESOLVING.get();
        boolean firstVisit = resolving.add(element);
        try {
            return computeSize(element, firstVisit);
        } finally {
            if (firstVisit) {
                resolving.remove(element);
                if (resolving.isEmpty()) {
                    RESOLVING.remove();
                }
            }
        }
    }

    public static boolean isMinContentMeasurementContext() {
        return MIN_CONTENT_DEPTH.get() > 0;
    }

    public static Size minContent(LayoutNode element) {
        int depth = MIN_CONTENT_DEPTH.get();
        MIN_CONTENT_DEPTH.set(depth + 1);
        try {
            return measureNatural(element, LayoutMeasureCache.SIZE_NATURAL, Double.NaN);
        } finally {
            if (depth == 0) MIN_CONTENT_DEPTH.remove();
            else MIN_CONTENT_DEPTH.set(depth);
        }
    }

    /** Measure children without applying the flex item's own preferred size. */
    public static Size flexContentContribution(LayoutNode item, boolean vertical) {
        int depth = NATURAL_MEASURE_DEPTH.get();
        int minDepth = MIN_CONTENT_DEPTH.get();
        NATURAL_MEASURE_DEPTH.set(depth + 1);
        if (!vertical) MIN_CONTENT_DEPTH.set(minDepth + 1);
        try {
            return getContentSize(item);
        } finally {
            if (depth == 0) NATURAL_MEASURE_DEPTH.remove();
            else NATURAL_MEASURE_DEPTH.set(depth);
            if (minDepth == 0) MIN_CONTENT_DEPTH.remove();
            else MIN_CONTENT_DEPTH.set(minDepth);
        }
    }

    public static Size natural(LayoutNode element) {
        Double contextWidth = getNaturalMeasurementWidthContext(element);
        return measureNatural(element, LayoutMeasureCache.SIZE_NATURAL,
                contextWidth == null ? Double.NaN : contextWidth);
    }

    public static Size naturalAtContentWidth(LayoutNode element, double contentWidth) {
        if (element == null) return Size.ZERO;
        double constrainedWidth = Math.max(0, contentWidth);
        Map<LayoutNode, Double> constraints = NATURAL_CONTENT_WIDTHS.get();
        boolean hadPrevious = constraints.containsKey(element);
        Double previous = constraints.put(element, constrainedWidth);
        try {
            return measureNatural(element, LayoutMeasureCache.SIZE_NATURAL_CONSTRAINED, constrainedWidth);
        } finally {
            if (hadPrevious) constraints.put(element, previous);
            else constraints.remove(element);
            if (constraints.isEmpty()) NATURAL_CONTENT_WIDTHS.remove();
        }
    }

    public static Size unconstrainedNatural(LayoutNode element, boolean minimum) {
        Map<LayoutNode, Double> previous = NATURAL_CONTENT_WIDTHS.get();
        NATURAL_CONTENT_WIDTHS.remove();
        try {
            return minimum ? minContent(element) : natural(element);
        } finally {
            if (previous.isEmpty()) NATURAL_CONTENT_WIDTHS.remove();
            else NATURAL_CONTENT_WIDTHS.set(previous);
        }
    }

    private static Size measureNatural(LayoutNode element, int cacheMode, double availableWidth) {
        if (element == null) return Size.ZERO;
        LayoutMeasureCache.begin();
        try {
            return measureNaturalCached(element, cacheMode, availableWidth);
        } finally {
            LayoutMeasureCache.end();
        }
    }

    private static Size measureNaturalCached(LayoutNode element, int cacheMode, double availableWidth) {
        double heightBasis = naturalHeightBasis(element);
        Size cached = LayoutMeasureCache.getSize(cacheMode, element, availableWidth, heightBasis, true);
        if (cached != null) return cached;
        int depth = NATURAL_MEASURE_DEPTH.get();
        NATURAL_MEASURE_DEPTH.set(depth + 1);
        try {
            // With no constraints these are exactly the key and mode just missed above.
            boolean naturalCacheMiss = cacheMode == LayoutMeasureCache.SIZE_NATURAL
                    && Double.isNaN(availableWidth) && NATURAL_CONTENT_WIDTHS.get().isEmpty();
            Size result = computeSize(element, false, naturalCacheMiss);
            LayoutMeasureCache.putSize(cacheMode, element, availableWidth, heightBasis, true, result);
            return result;
        } finally {
            int next = NATURAL_MEASURE_DEPTH.get() - 1;
            if (next <= 0) {
                NATURAL_MEASURE_DEPTH.remove();
            } else {
                NATURAL_MEASURE_DEPTH.set(next);
            }
        }
    }

    public static boolean isNaturalMeasurementContext() {
        return NATURAL_MEASURE_DEPTH.get() > 0;
    }

    public static boolean hasNaturalWidthConstraint(LayoutNode element) {
        if (element == null) return false;
        Map<LayoutNode, Double> constraints = NATURAL_CONTENT_WIDTHS.get();
        if (constraints.isEmpty()) return false;
        LayoutNode current = element;
        while (current != null) {
            if (constraints.containsKey(current)) return true;
            current = current.parent();
        }
        return false;
    }

    public static Double getNaturalContentWidthConstraint(LayoutNode element) {
        if (element == null) return null;
        return NATURAL_CONTENT_WIDTHS.get().get(element);
    }

    public static Double getNaturalMeasurementWidthContext(LayoutNode element) {
        Map<LayoutNode, Double> constraints = NATURAL_CONTENT_WIDTHS.get();
        if (constraints.isEmpty()) return null;
        LayoutNode current = element;
        while (current != null) {
            Double width = constraints.get(current);
            if (width != null) return width;
            current = current.parent();
        }
        return null;
    }

    public static boolean isResolving(LayoutNode element) {
        return element != null && RESOLVING.get().contains(element);
    }

    private static Size computeSize(LayoutNode element, boolean allowFlexAdjustments) {
        return computeSize(element, allowFlexAdjustments, false);
    }

    private static Size computeSize(LayoutNode element, boolean allowFlexAdjustments, boolean naturalCacheMiss) {
        boolean intrinsicMeasurement = isNaturalMeasurementContext();
        Size cache = intrinsicMeasurement ? null : element.size.get();
        if (cache != null) return cache;
        if (intrinsicMeasurement && !allowFlexAdjustments && !naturalCacheMiss) {
            Size naturalCache = getNaturalMeasurementCache(element);
            if (naturalCache != null) return naturalCache;
        }

        MeasurementScope.recordMeasurement();
        FlowStyle style = element.getComputedStyle();

        if ("none".equals(style.display)) {
            return Size.ZERO;
        }

        Size assignedSize = Layout.resolveAssignedSize(element);
        if (assignedSize != null) {
            element.size.set(assignedSize);
            return assignedSize;
        }
        boolean isText = element.textControl() || ((!element.textContent().isEmpty() || hasDirectTextNodeChildren(element))
                && element.children().isEmpty());
        Size contentSize = element.intrinsic(isText && (element.textControl() || !NormalFlow.hasFloatExclusions(element)));
        boolean floating = !intrinsicMeasurement && FloatFlow.floats(element);
        // Delay in-flow child layout until the float's shrink-to-fit width is known.
        boolean shrinkFloat = floating && style.width.auto() && !hasIntrinsicSize(element) && !"table".equals(style.display);
        // Flex allocation may change the containing block. Avoid publishing child
        // sizes during this first pass, before their parent's width is known.
        if (contentSize == null && !intrinsicMeasurement && "block".equals(style.display)
                && !element.children().isEmpty() && element.parent() != null && style.isInFlow()
                && element.parent().getComputedStyle().isFlexDisplay()) {
            contentSize = flexContentContribution(element, true);
        }
        if (contentSize == null) contentSize = shrinkFloat ? Size.ZERO : getContentSize(element);
        Box box = Box.of(element);
        double horizontalBox = box.getBorderHorizontal() + box.getPaddingHorizontal();
        double verticalBox = box.getBorderVertical() + box.getPaddingVertical();

        boolean borderBox = style.isBorderBox();
        // CSS 2.1 §10.3.1/§10.6.1: width/height do not apply to non-replaced in-flow
        // inline boxes. The same exemption covers min/max-width/height ("do not apply
        // to non-replaced inline elements"), and aspect-ratio does not apply to inline
        // boxes either (CSS Sizing 4: "all elements except inline boxes and internal
        // ruby or table boxes"), so all six are neutralised to auto together.
        // Inline-blocks remain sized boxes and keep the normal sizing path.
        boolean unsizedInline = "inline".equals(style.display) && !isReplacedInline(element)
                && Layout.usedDisplay(element) == Display.INLINE;
        // TableLayout cells are measured at their assigned column width; authored widths constrain columns.
        Dimension widthLength = unsizedInline || (intrinsicMeasurement && "table-cell".equals(style.display))
                ? Dimension.AUTO : style.widthLength();
        Dimension heightLength = unsizedInline ? Dimension.AUTO : style.heightLength();
        Dimension minWidthLength = unsizedInline ? Dimension.AUTO : style.minWidthLength();
        Dimension maxWidthLength = unsizedInline ? Dimension.AUTO : style.maxWidthLength();
        Dimension minHeightLength = unsizedInline ? Dimension.AUTO : style.minHeightLength();
        Dimension maxHeightLength = unsizedInline ? Dimension.AUTO : style.maxHeightLength();
        boolean fixedPositioned = "fixed".equals(style.position);
        boolean absolutePositioned = "absolute".equals(style.position) || fixedPositioned;
        double contentWidth = contentSize.width();
        double contentHeight = contentSize.height();
        Double cachedParentWidth = absolutePositioned ? getContainingBlockPaddingBoxWidth(element) : null;
        Double explicitParentWidth = absolutePositioned && cachedParentWidth == null
                ? getExplicitContainingBlockPaddingBoxWidth(element) : null;
        Double cachedParentHeight = absolutePositioned
                ? getContainingBlockPaddingBoxHeight(element)
                : getCachedContainingBlockContentHeight(element, intrinsicMeasurement);
        boolean measuringGridItem = intrinsicMeasurement && element.parent() != null
                && element.parent().getComputedStyle().isGridDisplay();
        Double explicitParentHeight = absolutePositioned
                ? cachedParentHeight != null ? cachedParentHeight : getExplicitContainingBlockPaddingBoxHeight(element)
                : measuringGridItem ? null : getExplicitContainingBlockHeight(element);
        Double definiteParentWidth = cachedParentWidth != null ? cachedParentWidth : explicitParentWidth;
        double parentWidth = absolutePositioned && definiteParentWidth != null ? definiteParentWidth : getScaleWidth(element);
        Double definiteParentHeight = cachedParentHeight != null ? cachedParentHeight : explicitParentHeight;
        double parentHeight = definiteParentHeight != null ? definiteParentHeight : 0;
        // CSS Sizing §5.2：固有（max-content/min-content）测量期间，如果百分比宽度的包含块尺寸本身
        // 是由内容决定的，这个百分比就是"不定"的，要按 auto 处理。否则 `.dropdown`（flex 项、
        // width:auto）里的 `.dropdown-label{width:100%}` 会把 100% 解析成 flex 容器的已用内容宽
        // 521.72，使 `.dropdown` 的 max-content 宽从 200 涨到 521.72，flex 换行行判定于是每行只放得下
        // 一个下拉框（Chromium 在同样标记下每行放两个）。
        boolean indefiniteWidthBasis = intrinsicMeasurement
                && getNaturalMeasurementWidthContext(element) == null
                && element.parent() != null
                && (element.parent().getComputedStyle().isGridDisplay() || !hasDefiniteAutoResolvedWidthInternal(element.parent()));
        boolean percentWidthIndefinite = indefiniteWidthBasis && widthLength.dependsOnPercentage();
        if (percentWidthIndefinite && fixedPercentageTable(style) && !isMinContentMeasurementContext()) {
            contentWidth = Math.max(0, TABLE_MAX_CONTENT_WIDTH - horizontalBox);
        }
        if (indefiniteWidthBasis && maxWidthLength.dependsOnPercentage()) maxWidthLength = Dimension.AUTO;
        if (indefiniteWidthBasis && minWidthLength.isPercent()) minWidthLength = Dimension.AUTO;
        boolean unsetWidth = percentWidthIndefinite || widthLength.resolve(parentWidth) == null;
        boolean unsetHeight = heightLength.resolve(parentHeight) == null;
        // width:auto on a block-level box still resolves to the containing block width, so the
        // used width is definite; an aspect-ratio height may be derived from it.
        boolean widthDefinite = !unsetWidth;
        boolean flexMainHeightAssigned = false;
        boolean flexCrossHeightStretched = false;
        Double naturalWidthConstraint = NATURAL_CONTENT_WIDTHS.get().get(element);
        boolean hasLeft = isInsetSet(style.left);
        boolean hasRight = isInsetSet(style.right);
        boolean hasTop = isInsetSet(style.top);
        boolean hasBottom = isInsetSet(style.bottom);
        boolean insetResolvedHeight = false;

        if (absolutePositioned && unsetWidth && !hasIntrinsicSize(element) && hasLeft && hasRight
                && stretchesBetweenInsets(element, true)) {
            double left = resolveLength(style.left, parentWidth, 0);
            double right = resolveLength(style.right, parentWidth, 0);
            contentWidth = Math.max(0, parentWidth - left - right - horizontalBox - box.getMarginHorizontal());
            widthDefinite = true;
        }
        if (absolutePositioned && unsetWidth && !(hasLeft && hasRight)
                && isText && !(element.textControl()) && !intrinsicMeasurement) {
            InlineContent text = element.inlineContent();
            double available = parentWidth - horizontalBox - box.getMarginHorizontal();
            if (hasLeft) available -= resolveLength(style.left, parentWidth, 0);
            if (hasRight) available -= resolveLength(style.right, parentWidth, 0);
            double preferred = text.wrap(0).width();
            double minimum = preferred;
            if (text.whiteSpace.allowsSoftWrap()) {
                minimum = 0;
                BreakIterator breaks = BreakIterator.getLineInstance(Locale.ROOT);
                breaks.setText(text.content);
                int start = breaks.first();
                for (int end = breaks.next(); end != BreakIterator.DONE; start = end, end = breaks.next()) {
                    minimum = Math.max(minimum, text.width(text.content.substring(start, end).replaceFirst("\\s+$", "")));
                }
            }
            contentWidth = Math.min(preferred, Math.max(minimum, available));
            if (unsetHeight) contentHeight = text.wrap(contentWidth).height(text.lineHeight);
        }
        if (absolutePositioned && unsetHeight && !hasIntrinsicSize(element)
                && hasTop && hasBottom && definiteParentHeight != null && stretchesBetweenInsets(element, false)) {
            double top = resolveLength(style.top, parentHeight, 0);
            double bottom = resolveLength(style.bottom, parentHeight, 0);
            contentHeight = Math.max(0, parentHeight - top - bottom - verticalBox - box.getMarginVertical());
            insetResolvedHeight = true;
        }

        Double floatAvoidanceWidth = !intrinsicMeasurement ? NormalFlow.floatAvoidanceWidth(element) : null;
        if (shrinkFloat) {
            double available = Math.max(0, parentWidth - horizontalBox - box.getMarginHorizontal());
            double minimum = Sizing.unconstrainedNatural(element, true).width() - horizontalBox;
            double preferred = Sizing.unconstrainedNatural(element, false).width() - horizontalBox;
            contentWidth = Math.max(0, Math.min(preferred, Math.max(minimum, available)));
            if (unsetHeight) contentHeight = Math.max(0, naturalAtContentWidth(element, contentWidth).height() - verticalBox);
            widthDefinite = true;
        }
        if (unsetWidth && (!intrinsicMeasurement || hasNaturalWidthConstraint(element)) && shouldFillAvailableBlockWidth(element, style)
                && !Layout.usesContentBasedAutoWidth(element, allowFlexAdjustments)) {
            double availableOuterWidth = Math.max(0, (floatAvoidanceWidth == null ? parentWidth : floatAvoidanceWidth) - box.getMarginHorizontal());
            contentWidth = Math.max(0, availableOuterWidth - horizontalBox);
            widthDefinite = true;
        }

        if (naturalWidthConstraint != null && "table".equals(style.display)) {
            contentWidth = naturalWidthConstraint;
            widthDefinite = true;
        } else if (!unsetWidth) {
            double resolved = widthLength.resolveOr(contentWidth, parentWidth);
            contentWidth = borderBox ? Math.max(0, resolved - horizontalBox) : Math.max(0, resolved);
        } else {
            if (naturalWidthConstraint != null) {
                contentWidth = Math.max(0, naturalWidthConstraint);
                widthDefinite = true;
            }
        }
        if (!unsetHeight && (!heightLength.isPercent() || definiteParentHeight != null)) {
            double resolved = heightLength.resolveOr(contentHeight, parentHeight);
            double specifiedHeight = borderBox ? Math.max(0, resolved - verticalBox) : Math.max(0, resolved);
            contentHeight = "table-cell".equals(style.display) ? Math.max(contentHeight, specifiedHeight) : specifiedHeight;
        }

        LayoutNode parent = element.parent();
        if (unsetHeight && !intrinsicMeasurement && !style.inlineAxis(true) && parent != null
                && !parent.getComputedStyle().inlineAxis(true) && style.isInFlow() && !FloatFlow.floats(element)
                && !parent.getComputedStyle().isFlexDisplay() && !parent.getComputedStyle().isGridDisplay()
                && !hasIntrinsicSize(element) && "block".equals(style.display) && definiteParentHeight != null) {
            contentHeight = Math.max(0, parentHeight - box.getMarginVertical() - verticalBox);
        }
        if (unsizedInline && isText && !intrinsicMeasurement && element.inlineContent().whiteSpace.collapses()) {
            String value = element.textContent();
            if (!value.isEmpty() && Character.isWhitespace(value.charAt(value.length() - 1))) {
                contentWidth = Math.max(contentWidth, NormalFlow.inlineEndWidth(element));
            }
        }
        if (unsizedInline && NormalFlow.wrapsBlocks(element)) {
            contentWidth = contentHeight == 0 ? 0 : parentWidth;
        }
        Double aspectRatio = style.aspectRatio;
        if (aspectRatio != null && aspectRatio > 0) {
            if (widthDefinite && unsetHeight) {
                contentHeight = aspectHeightFromWidth(contentWidth, aspectRatio, borderBox, horizontalBox, verticalBox);
            } else if (unsetWidth && !unsetHeight) {
                contentWidth = aspectWidthFromHeight(contentHeight, aspectRatio, borderBox, horizontalBox, verticalBox);
            }
        }

        LayoutConstraints limits = intrinsicMeasurement ? null : element.constraints();
        if (limits != null) {
            contentWidth = Math.max(0, limits.constrainWidth(contentWidth + horizontalBox) - horizontalBox);
            if (limits.widthMode() == MeasureMode.EXACTLY) widthDefinite = true;
        }
        Layout.ItemSize itemSize = Layout.resolveItemSize(element, box,
                contentWidth, contentHeight, unsetWidth, unsetHeight,
                horizontalBox, verticalBox, explicitParentHeight, allowFlexAdjustments);
        contentWidth = itemSize.contentWidth();
        contentHeight = itemSize.contentHeight();
        flexMainHeightAssigned = itemSize.mainSizeAssigned();
        flexCrossHeightStretched = itemSize.crossSizeStretched();

        boolean parentAssignsColumnMainSize = itemSize.verticalMainAxis();
        // An aspect-ratio item in a column flex container takes its width from the container's
        // cross axis, which makes the used height definite through the ratio.
        if (aspectRatio != null && aspectRatio > 0 && parentAssignsColumnMainSize
                && unsetHeight && !flexMainHeightAssigned) {
            contentHeight = aspectHeightFromWidth(contentWidth, aspectRatio, borderBox, horizontalBox, verticalBox);
        }
        if (unsetHeight && !insetResolvedHeight && !flexMainHeightAssigned && !flexCrossHeightStretched
                && !parentAssignsColumnMainSize
                && (!intrinsicMeasurement || naturalWidthConstraint != null)
                && !(element.textControl())) {
            contentHeight = Layout.autoContentHeightAtWidth(element, contentWidth, contentHeight);
        }

        boolean outerLimits = element.usesOuterSizeLimits();
        double widthAdjustment = outerLimits ? horizontalBox : 0;
        double heightAdjustment = outerLimits ? verticalBox : 0;
        double constrainedContentWidth = clampContentExtent(contentWidth, widthAdjustment, minWidthLength, maxWidthLength, parentWidth, true);
        double constrainedContentHeight = clampContentExtent(contentHeight, heightAdjustment, minHeightLength, maxHeightLength, parentHeight, definiteParentHeight != null);
        if (!unsizedInline && aspectRatio != null && aspectRatio > 0) {
            if (unsetWidth && unsetHeight && !widthDefinite && hasIntrinsicSize(element)
                    && !flexMainHeightAssigned && !flexCrossHeightStretched) {
                // Transfer a limiting dimension through the intrinsic ratio before flex sizing.
                if (constrainedContentHeight != contentHeight) {
                    double width = aspectWidthFromHeight(constrainedContentHeight, aspectRatio, borderBox, horizontalBox, verticalBox);
                    constrainedContentWidth = clampContentExtent(width, widthAdjustment, minWidthLength, maxWidthLength, parentWidth, true);
                } else if (constrainedContentWidth != contentWidth) {
                    double height = aspectHeightFromWidth(constrainedContentWidth, aspectRatio, borderBox, horizontalBox, verticalBox);
                    constrainedContentHeight = clampContentExtent(height, heightAdjustment, minHeightLength, maxHeightLength, parentHeight, definiteParentHeight != null);
                }
            } else if (widthDefinite && unsetHeight && !flexCrossHeightStretched) {
                constrainedContentHeight = aspectHeightFromWidth(
                        constrainedContentWidth, aspectRatio, borderBox, horizontalBox, verticalBox);
                constrainedContentHeight = clampContentExtent(constrainedContentHeight, heightAdjustment, minHeightLength, maxHeightLength, parentHeight, definiteParentHeight != null);
            } else if (unsetWidth && !unsetHeight && !(parentAssignsColumnMainSize && Layout.stretchesAutoWidth(element))) {
                constrainedContentWidth = aspectWidthFromHeight(
                        constrainedContentHeight, aspectRatio, borderBox, horizontalBox, verticalBox);
                constrainedContentWidth = clampContentExtent(constrainedContentWidth, widthAdjustment, minWidthLength, maxWidthLength, parentWidth, true);
            }
        }
        contentWidth = constrainedContentWidth;
        contentHeight = constrainedContentHeight;
        if (isText && unsetHeight && !element.textControl() && !element.hasIntrinsicSize()
                && !flexMainHeightAssigned && !flexCrossHeightStretched && element.parent() != null
                && FloatFlow.floats(element.parent()) && (!intrinsicMeasurement || naturalWidthConstraint != null)) {
            InlineContent text = element.inlineContent();
            double measured = text.wrap(Math.max(0.000001, contentWidth)).height(text.lineHeight);
            contentHeight = clampContentExtent(measured, heightAdjustment, minHeightLength, maxHeightLength,
                    parentHeight, definiteParentHeight != null);
        }
        if (!shrinkFloat && (floating || floatAvoidanceWidth != null || NormalFlow.hasFloatExclusions(element))
                && unsetHeight && !hasIntrinsicSize(element) && aspectRatio == null && !"table".equals(style.display)) {
            double measuredHeight = style.isGridDisplay() || style.isFlexDisplay() ? contentHeight
                    : NormalFlow.contentAtWidth(element, contentWidth).height();
            contentHeight = clampContentExtent(measuredHeight, heightAdjustment, minHeightLength, maxHeightLength,
                    parentHeight, definiteParentHeight != null);
        }
        Size tableContent = Layout.constrainedContentSize(element, contentWidth);
        if (tableContent != null) {
            contentWidth = tableContent.width();
            contentHeight = Math.max(tableContent.height(), unsetHeight
                    ? clampContentExtent(tableContent.height(), heightAdjustment, minHeightLength, maxHeightLength,
                    parentHeight, definiteParentHeight != null) : contentHeight);
        }
        if (absolutePositioned && unsetWidth && !(hasLeft && hasRight) && unsetHeight
                && !insetResolvedHeight && isText && !(element.textControl()) && !intrinsicMeasurement) {
            InlineContent text = element.inlineContent();
            contentHeight = clampContentExtent(text.wrap(contentWidth).height(text.lineHeight), heightAdjustment,
                    minHeightLength, maxHeightLength, parentHeight, definiteParentHeight != null);
        }

        double totalWidth = contentWidth + horizontalBox;
        double totalHeight = contentHeight + verticalBox;

        if (limits != null) {
            totalWidth = limits.constrainWidth(totalWidth);
            totalHeight = limits.constrainHeight(totalHeight);
        }
        Size resultSize = new Size(totalWidth, totalHeight);
        if (!intrinsicMeasurement) {
            element.size.set(resultSize);
        }
        return resultSize;
    }

    private static double aspectHeightFromWidth(double contentWidth, double ratio, boolean borderBox,
                                                double horizontalBox, double verticalBox) {
        double ratioWidth = borderBox ? contentWidth + horizontalBox : contentWidth;
        double ratioHeight = ratioWidth / ratio;
        return Math.max(0, borderBox ? ratioHeight - verticalBox : ratioHeight);
    }

    private static double aspectWidthFromHeight(double contentHeight, double ratio, boolean borderBox,
                                                double horizontalBox, double verticalBox) {
        double ratioHeight = borderBox ? contentHeight + verticalBox : contentHeight;
        double ratioWidth = ratioHeight * ratio;
        return Math.max(0, borderBox ? ratioWidth - horizontalBox : ratioWidth);
    }

    private static double clampContentExtent(double contentExtent, double boxExtent,
                                             Dimension minValue, Dimension maxValue, double percentBasis,
                                             boolean allowPercentResolution) {
        double result = contentExtent;
        // CSS2.1 §10.4/§10.7：min/max 冲突时 min 胜出——先钳 max 再钳 min。
        if (!maxValue.isPercent() || allowPercentResolution) {
            Double maxTotal = maxValue.resolve(percentBasis);
            if (maxTotal != null) result = Math.min(result, Math.max(0, maxTotal - boxExtent));
        }
        if (!minValue.isPercent() || allowPercentResolution) {
            Double minTotal = minValue.resolve(percentBasis);
            if (minTotal != null) result = Math.max(result, Math.max(0, minTotal - boxExtent));
        }
        return Math.max(0, result);
    }

    private static boolean isInsetSet(Dimension value) {
        return !value.auto();
    }

    private static boolean hasDirectTextNodeChildren(LayoutNode element) {
        if (element == null) return false;
        // 索引循环：该判定在自然测量路径逐帧高频调用，for-each 的迭代器分配
        // 在 JFR 里累计约 22MB。
        // 纯空白文本节点（white-space 折叠模式下会在行首/行尾被移除）不算文本内容，
        // 否则只含换行缩进的容器会被测成一行高。
        List<Object> children = element.inlineChildren();
        Boolean preLike = null;
        for (int i = 0; i < children.size(); i++) {
            if (!(children.get(i) instanceof InlineRun)) continue;
            InlineRun textNode = (InlineRun) children.get(i);
            String content = textNode.getTextContent();
            if (content.isEmpty()) continue;
            if (preLike == null) {
                preLike = !element.inlineContent().whiteSpace.collapses();
            }
            if (preLike || !InlineContent.blank(content)) return true;
        }
        return false;
    }

    public static Size getContentSize(LayoutNode element) {
        return Layout.computeContentSize(element);
    }

    public static Size box(LayoutNode element) {
        return Box.of(element).size();
    }

    public static double getScaleWidth(LayoutNode element) {
        if (element == null) return 0;
        if (!element.getComputedStyle().isInFlow()) {
            Double width = getContainingBlockPaddingBoxWidth(element);
            if (width != null) return width;
        }

        Map<LayoutNode, Double> constraints = NATURAL_CONTENT_WIDTHS.get();
        LayoutNode[] route = element.route();
        if (!constraints.isEmpty()) {
            for (LayoutNode current : route) {
                Double constrainedWidth = constraints.get(current);
                if (constrainedWidth != null) return Math.max(0, constrainedWidth);
            }
        }

        // The recursive implementation recalculated the entire ancestor chain
        // once for tryResolveLength() and again for resolveLength(). The route
        // is already cached by the renderer, so resolve ancestors once from
        // the root while retaining the nearest usable containing block.
        LayoutConstraints limits = route[route.length - 1].constraints();
        double scaleWidth = limits == null || limits.widthMode() == MeasureMode.UNDEFINED
                ? element.viewportWidth() : limits.width();
        for (int index = route.length - 1; index > 0; index--) {
            LayoutNode current = route[index];
            if (NormalFlow.wrapsBlocks(current)) continue;
            Size cachedSize = current.size.get();
            if (cachedSize != null) {
                scaleWidth = Box.of(current).innerSize().width();
            } else {
                FlowStyle currentStyle = current.getComputedStyle();
                double containingWidth = scaleWidth;
                Double resolved = currentStyle.widthLength().resolve(scaleWidth);
                if (resolved != null) {
                    double resolvedWidth = resolved;
                    if (currentStyle.isBorderBox()) {
                        Box currentBox = Box.of(current);
                        resolvedWidth -= currentBox.getBorderHorizontal() + currentBox.getPaddingHorizontal();
                    }
                    scaleWidth = Math.max(0, resolvedWidth);
                } else {
                    // width:auto 且这一层还没有可用的已用尺寸：它是撑满上层的块，它的内容盒要在
                    // 上层内容盒基础上再让出它自己的 padding/border。否则更近的子级会按上层内容盒
                    // 排版——实测 .detail-cover 因此在部分 pass 按 383.33 而不是 351.33 算宽，
                    // 16:9 高度多出 18px，整张详情卡可见地偏高。
                    Box currentBox = Box.of(current);
                    // Children can be measured before their parent's used size is available.
                    // Use the same margin-adjusted width as the final block sizing pass.
                    double margin = shouldFillAvailableBlockWidth(current, currentStyle)
                            ? currentBox.getMarginHorizontal() : 0;
                    scaleWidth = Math.max(0, scaleWidth
                            - margin - currentBox.getBorderHorizontal() - currentBox.getPaddingHorizontal());
                }
                scaleWidth = clampScaleWidth(current, currentStyle, scaleWidth, containingWidth);
            }
        }
        return scaleWidth;
    }

    /**
     * CSS 2.1 §10.4：已用宽度受 min-/max-width 钳制。{@link #getScaleWidth} 在这里推导的是"祖先
     * 自身还没有可用的已用尺寸时"的包含块宽度；不钳制的话 {@code width:100%;max-width:1240px} 的
     * 祖先贡献的是未钳制的百分数（1458.43−40 = 1418.43，而不是 1200），于是同一次 pass 里量出来的
     * 子级宽了 218px，带 aspect-ratio 的内容（16:9 的 .detail-cover）跟着算高 ~70px，
     * `.container` 的已用高度因此在 821.05 与 750.22 之间摇摆。
     */
    private static double clampScaleWidth(LayoutNode element, FlowStyle style, double contentWidth, double containingWidth) {
        double result = contentWidth;
        Box box = Box.of(element);
        boolean borderBox = style.isBorderBox();
        double boxExtent = box.getBorderHorizontal() + box.getPaddingHorizontal();
        Dimension maxLength = style.maxWidthLength();
        Double maxValue = maxLength.numberValue();
        if (maxValue != null && (!maxLength.isPercent() || containingWidth > 0)) {
            double max = maxLength.resolveOr(maxValue, containingWidth);
            result = Math.min(result, Math.max(0, borderBox ? max - boxExtent : max));
        }
        Dimension minLength = style.minWidthLength();
        Double minValue = minLength.numberValue();
        if (minValue != null && (!minLength.isPercent() || containingWidth > 0)) {
            double min = minLength.resolveOr(minValue, containingWidth);
            result = Math.max(result, Math.max(0, borderBox ? min - boxExtent : min));
        }
        return Math.max(0, result);
    }

    private static double naturalHeightBasis(LayoutNode element) {
        if (!element.getComputedStyle().dependsOnParentHeight()) return Double.NaN;
        Double height = getCachedContainingBlockContentHeight(element, true);
        return height == null ? Double.NaN : height;
    }

    private static Size getNaturalMeasurementCache(LayoutNode element) {
        Map<LayoutNode, Double> constraints = NATURAL_CONTENT_WIDTHS.get();
        Double availableWidth = getNaturalMeasurementWidthContext(element);
        int cacheMode = constraints.containsKey(element)
                ? LayoutMeasureCache.SIZE_NATURAL_CONSTRAINED
                : LayoutMeasureCache.SIZE_NATURAL;
        return LayoutMeasureCache.getSize(
                cacheMode,
                element,
                availableWidth == null ? Double.NaN : availableWidth,
                naturalHeightBasis(element),
                true
        );
    }

    public static double getScaleHeight(LayoutNode element) {
        if (element == null) return 0;
        if (!element.getComputedStyle().isInFlow()) {
            Double height = getContainingBlockPaddingBoxHeight(element);
            if (height != null) return height;
        }

        // Resolve from the root towards the nearest ancestor so percentage
        // heights use the same containing-block chain without recursive calls.
        LayoutNode[] route = element.route();
        LayoutConstraints limits = route[route.length - 1].constraints();
        double scaleHeight = limits == null || limits.heightMode() == MeasureMode.UNDEFINED
                ? element.viewportHeight() : limits.height();
        double nearestScaleHeight = scaleHeight;
        for (int index = route.length - 1; index > 0; index--) {
            LayoutNode current = route[index];
            Size cachedSize = current.size.get();
            boolean hasUsableSize = false;
            if (cachedSize != null) {
                double innerHeight = Box.of(current).innerSize().height();
                if (innerHeight > 0) {
                    scaleHeight = innerHeight;
                    hasUsableSize = true;
                }
            }

            if (!hasUsableSize) {
                FlowStyle currentStyle = current.getComputedStyle();
                Double resolved = currentStyle.heightLength().resolve(scaleHeight);
                if (resolved != null) {
                    double resolvedHeight = resolved;
                    if (currentStyle.isBorderBox()) {
                        Box currentBox = Box.of(current);
                        resolvedHeight -= currentBox.getBorderVertical() + currentBox.getPaddingVertical();
                    }
                    scaleHeight = Math.max(0, resolvedHeight);
                    hasUsableSize = true;
                }
            }

            if (hasUsableSize) nearestScaleHeight = scaleHeight;
        }
        return nearestScaleHeight;
    }

    public static Double getExplicitContainingBlockHeight(LayoutNode element) {
        LayoutNode parent = element.parent();
        while (parent != null && NormalFlow.wrapsBlocks(parent)) parent = parent.parent();
        if (parent == null) return Math.max(0, element.viewportHeight());

        Double parentOwnHeight = resolveOwnExplicitContentHeight(parent);
        if (parentOwnHeight == null) return null;
        return Math.max(0, parentOwnHeight);
    }

    private static Double containingBlockPaddingBoxExtent(LayoutNode element, boolean horizontal, boolean explicit) {
        LayoutNode cb = Positioning.findContainingBlock(element);
        if (cb == null) {
            Size viewport = element.viewport();
            return Math.max(0, horizontal ? viewport.width() : viewport.height());
        }
        if (isResolving(cb) && cb.size.get() == null && !explicit) return null;
        Layout.ContainingArea gridArea = Layout.containingArea(element, cb);
        if (!isNaturalMeasurementContext()) element.absoluteGridArea = gridArea;
        if (gridArea != null) return horizontal ? gridArea.width() : gridArea.height();
        Box cbBox = Box.of(cb);
        if (explicit) {
            Double content = horizontal ? resolveOwnExplicitContentWidth(cb) : resolveOwnExplicitContentHeight(cb);
            if (content == null) return null;
            return Math.max(0, content + (horizontal ? cbBox.getPaddingHorizontal() : cbBox.getPaddingVertical()));
        }
        Size cbSize = cb.size.get();
        if (cbSize == null) {
            if (isResolving(cb)) return null;
            cbSize = Sizing.of(cb);
        }
        return Math.max(0, horizontal
                ? cbSize.width() - cbBox.getBorderHorizontal()
                : cbSize.height() - cbBox.getBorderVertical());
    }

    public static Double getContainingBlockPaddingBoxHeight(LayoutNode element) {
        return containingBlockPaddingBoxExtent(element, false, false);
    }

    public static boolean indefiniteColumnHeight(LayoutNode parent) {
        FlowStyle style = parent.getComputedStyle();
        if (!style.isFlexDisplay() || !style.inlineAxis(true) || !style.flexDirection.startsWith("column")
                || !style.height.auto() || style.aspectRatio != null || hasInsetResolvedSize(parent, false)) return false;
        LayoutNode outer = parent.parent();
        if (outer == null) return parent.constraints() == null || parent.constraints().heightMode() != MeasureMode.EXACTLY;
        return !outer.getComputedStyle().isFlexDisplay() && !outer.getComputedStyle().isGridDisplay();
    }

    private static Double getCachedContainingBlockContentHeight(LayoutNode element, boolean intrinsic) {
        LayoutNode parent = element.parent();
        while (parent != null && NormalFlow.wrapsBlocks(parent)) parent = parent.parent();
        if (parent == null) return Math.max(0, element.viewportHeight());
        // Grid items resolve percentages against their area. During track sizing
        // that area is still unknown, even if the grid already has a used height.
        if (intrinsic && parent.getComputedStyle().isGridDisplay()) return null;
        Size parentSize = parent.size.get();
        if (parentSize == null) return null;
        if (Layout.indefiniteFlexHeight(parent) || indefiniteColumnHeight(parent)) return null;
        Box parentBox = Box.of(parent);
        return Math.max(0, parentSize.height() - parentBox.getBorderVertical() - parentBox.getPaddingVertical());
    }

    public static Double getContainingBlockPaddingBoxWidth(LayoutNode element) {
        return containingBlockPaddingBoxExtent(element, true, false);
    }

    /**
     * 样式/动画阶段使用的非强制变体：containing block 尺寸已缓存时直接返回，
     * 尚未布局过时返回 null，绝不触发 {@link #of} 的整树布局计算。
     */
    public static Double getCachedContainingBlockPaddingBoxHeight(LayoutNode element) {
        return cachedContainingBlockPaddingBoxExtent(element, false);
    }

    public static Double getCachedContainingBlockPaddingBoxWidth(LayoutNode element) {
        return cachedContainingBlockPaddingBoxExtent(element, true);
    }

    private static Double cachedContainingBlockPaddingBoxExtent(LayoutNode element, boolean horizontal) {
        LayoutNode cb = Positioning.findContainingBlock(element);
        if (cb == null) {
            Size viewport = element.viewport();
            return Math.max(0, horizontal ? viewport.width() : viewport.height());
        }
        Size cbSize = cb.size.get();
        if (cbSize == null) return null;
        if (cb.getComputedStyle().isGridDisplay() && "absolute".equals(element.getComputedStyle().position)) {
            Layout.ContainingArea area = element.absoluteGridArea;
            if (element.size.get() == null || area == null) return null;
            return horizontal ? area.width() : area.height();
        }
        Box cbBox = Box.of(cb);
        return Math.max(0, horizontal
                ? cbSize.width() - cbBox.getBorderHorizontal()
                : cbSize.height() - cbBox.getBorderVertical());
    }

    private static Double getExplicitContainingBlockPaddingBoxWidth(LayoutNode element) {
        return containingBlockPaddingBoxExtent(element, true, true);
    }

    private static Double getExplicitContainingBlockPaddingBoxHeight(LayoutNode element) {
        return containingBlockPaddingBoxExtent(element, false, true);
    }

    public static Double resolveOwnExplicitContentHeight(LayoutNode element) {
        if (element == null) return null;
        LayoutNode renderer = element;
        long memoDep = renderer.layoutDependency();
        if (renderer.explicitHeightMemoDep == memoDep) {
            double memo = renderer.explicitHeightMemoValue;
            return Double.isNaN(memo) ? null : memo;
        }
        Double result = resolveOwnExplicitContentHeightUncached(element);
        renderer.explicitHeightMemoDep = memoDep;
        renderer.explicitHeightMemoValue = result == null ? Double.NaN : result;
        return result;
    }

    private static Double resolveOwnExplicitContentHeightUncached(LayoutNode element) {
        FlowStyle style = element.getComputedStyle();

        Double containingBlockHeight = element.parent() == null
                ? Double.valueOf(Math.max(0, element.viewportHeight()))
                : style.isInFlow() ? getExplicitContainingBlockHeight(element)
                : getExplicitContainingBlockPaddingBoxHeight(element);
        Dimension heightLength = style.heightLength();
        if (!style.inlineAxis(true) && heightLength.auto()) {
            LayoutNode parent = element.parent();
            if (parent == null && element.constraints() != null && element.constraints().heightMode() == MeasureMode.EXACTLY)
                return Math.max(0, element.constraints().height() - Box.of(element).getPaddingVertical() - Box.of(element).getBorderVertical());
            if (parent != null && !parent.getComputedStyle().inlineAxis(true) && "block".equals(style.display)
                    && style.isInFlow() && !FloatFlow.floats(element) && containingBlockHeight != null
                    && !parent.getComputedStyle().isFlexDisplay() && !parent.getComputedStyle().isGridDisplay()) {
                Box box = Box.of(element);
                return Math.max(0, containingBlockHeight - box.getMarginVertical() - box.getBorderVertical() - box.getPaddingVertical());
            }
        }
        Double resolvedHeight = heightLength.resolve(containingBlockHeight == null ? 0 : containingBlockHeight);
        if (resolvedHeight != null) {
            if (!heightLength.isPercent() || containingBlockHeight != null) {
                double contentHeight = resolvedHeight;
                Box box = Box.of(element);
                if (style.isBorderBox()) {
                    contentHeight -= box.getBorderVertical() + box.getPaddingVertical();
                }
                double parentHeight = containingBlockHeight == null ? 0 : containingBlockHeight;
                return clampContentExtent(contentHeight, box.getBorderVertical() + box.getPaddingVertical(),
                        style.minHeightLength(), style.maxHeightLength(), parentHeight, containingBlockHeight != null);
            }
        }

        Double aspectRatio = style.aspectRatio;
        if (aspectRatio != null && aspectRatio > 0) {
            Double widthBasis = resolveOwnExplicitContentWidth(element);
            if (widthBasis != null) {
                return Math.max(0, widthBasis / aspectRatio);
            }
        }
        return null;
    }

    private static Double resolveOwnExplicitContentWidth(LayoutNode element) {
        if (element == null) return null;
        FlowStyle style = element.getComputedStyle();
        Double containingBlockWidth = element.parent() == null ? element.viewportWidth() : getScaleWidth(element);
        Dimension widthLength = style.widthLength();
        Double resolvedWidth = widthLength.resolve(containingBlockWidth == null ? 0 : containingBlockWidth);
        if (resolvedWidth != null) {
            if (!widthLength.isPercent() || containingBlockWidth != null) {
                Box box = Box.of(element);
                double horizontalBox = box.getBorderHorizontal() + box.getPaddingHorizontal();
                double parentWidth = element.parent() == null ? element.viewportWidth() : getScaleWidth(element);
                double contentWidth = style.isBorderBox() ? Math.max(0, resolvedWidth - horizontalBox) : resolvedWidth;
                return clampContentExtent(contentWidth, horizontalBox, style.minWidthLength(), style.maxWidthLength(), parentWidth, true);
            }
        }
        return null;
    }

    private static boolean fixedPercentageTable(FlowStyle style) {
        return "table".equals(style.display) && style.style.table().layout() == TableStyle.Layout.FIXED
                && style.width.dependsOnPercentage();
    }

    public static boolean usesTableWidthBound(LayoutNode item, double width) {
        if (width < TABLE_MAX_CONTENT_WIDTH || item == null || item.getComputedStyle().hasFlexBasis) return false;
        return includesPercentageTable(item);
    }

    private static boolean includesPercentageTable(LayoutNode node) {
        FlowStyle style = node.getComputedStyle();
        if (fixedPercentageTable(style)) return true;
        if (!style.width.auto()) return false;
        for (LayoutNode child : node.children()) {
            if (child.getComputedStyle().isInFlow() && includesPercentageTable(child)) return true;
        }
        return false;
    }

    /**
     * 有确定固有尺寸的替换元素——正是 {@link #computeSize} 里那几个自己提供 contentSize 的类。
     *
     * <p>CSS 2.1 §10.3.4 与 §10.3.8：这类元素的 {@code width/height:auto} 取固有尺寸，
     * 既不撑满包含块，也不被 left/right（或 inset）拉伸。浏览器里的 {@code <iframe>} 正是
     * 如此：不加宽度就是 300×150，写 {@code inset:0} 也不会被撑开。</p>
     */
    public static boolean hasIntrinsicSize(LayoutNode element) {
        return element.hasIntrinsicSize();
    }

    private static boolean isReplacedInline(LayoutNode element) {
        if (element.textControl() || hasIntrinsicSize(element)) return true;
        return Layout.isReplacedElement(element);
    }

    /**
     * Public form of {@link #shouldFillAvailableBlockWidth} for the flex layout.
     */
    public static boolean fillsAvailableBlockWidth(LayoutNode element) {
        return element != null && shouldFillAvailableBlockWidth(element, element.getComputedStyle());
    }

    /**
     * CSS 2.1 §10.3.7/§10.3.8：绝对/固定定位、且该轴两侧 inset 都是数值时，{@code auto} 尺寸由包含块
     * 解析出来，是**确定值**——{@code position:fixed; inset:0} 的宽度就是视口宽。
     *
     * <p>{@link #fillsAvailableBlockWidth} 回答的是"块级在流内撑满父级"，对这类元素返回 false；
     * 只拿它判断"容器是不是内容自适应"会把明明有剩余空间的容器当成收缩包裹，
     * {@code justify-content} 于是不生效（实测 {@code position:fixed;inset:0;display:flex;
     * justify-content:center} 里的子项贴在内容盒左边而不是居中）。</p>
     */
    private static boolean stretchesBetweenInsets(LayoutNode element, boolean horizontal) {
        FlowStyle style = element.getComputedStyle();
        if ("table".equals(style.display)) return false;
        LayoutNode block = Positioning.findContainingBlock(element);
        boolean inline = block == null ? horizontal : block.getComputedStyle().inlineAxis(horizontal);
        String align = inline ? style.justifySelf : style.alignSelf;
        return "auto".equals(align) || "normal".equals(align) || "stretch".equals(align);
    }

    public static boolean hasInsetResolvedSize(LayoutNode element, boolean horizontal) {
        if (element == null) return false;
        FlowStyle style = element.getComputedStyle();
        String position = style.position == null ? "static" : style.position.trim().toLowerCase(Locale.ROOT);
        if (!"absolute".equals(position) && !"fixed".equals(position)) return false;
        return isInsetSet(horizontal ? style.left : style.top)
                && isInsetSet(horizontal ? style.right : style.bottom) && stretchesBetweenInsets(element, horizontal);
    }

    private static boolean shouldFillAvailableBlockWidth(LayoutNode element, FlowStyle style) {
        if (element == null || style == null) return false;
        if (element.parent() == null) return !element.hasIntrinsicSize();
        if (!style.inlineAxis(true) || !element.parent().getComputedStyle().inlineAxis(true)) return false;
        if (!Layout.isInFlow(style) || FloatFlow.floats(element)) return false;
        // CSS 2.1 §10.3.4：块级替换元素的 width:auto 取固有宽度，不撑满包含块。
        // 浏览器里 <iframe style="display:block"> 不加宽度就是 300px 宽，这里对齐它。
        if (hasIntrinsicSize(element)) return false;
        String position = style.position == null ? "static" : style.position.trim().toLowerCase(Locale.ROOT);
        if ("absolute".equals(position) || "fixed".equals(position)) {
            return false;
        }
        LayoutNode parent = element.parent();
        if (parent != null) {
            FlowStyle parentStyle = parent.getComputedStyle();
            if (parentStyle.isFlexDisplay()) return false;
            if (isAutoWidthPositionedContainer(parent, parentStyle)) {
                // An auto-width positioned container is first measured from the
                // intrinsic contributions of its children. During that pass the
                // children must remain content-sized. Once the container has a
                // used width, normal block children resolve width:auto against it.
                return parent.size.get() != null && !isResolving(parent);
            }
        }
        String display = style.display == null ? "" : style.display.trim().toLowerCase(Locale.ROOT);
        if (style.style.display().isTableStructure() || "table-cell".equals(display)) return false;
        if ("inline".equals(display)
                || "inline-block".equals(display)
                || "inline-flex".equals(display)
                || "inline-grid".equals(display)) {
            return false;
        }
        return !Layout.isFlexDisplay(element.parent().getComputedStyle().display);
    }

    private static boolean isAutoWidthPositionedContainer(LayoutNode element, FlowStyle style) {
        if (element == null || style == null) return false;
        String position = style.position == null ? "static" : style.position.trim().toLowerCase(Locale.ROOT);
        if (!"absolute".equals(position) && !"fixed".equals(position)) return false;
        return style.widthLength().resolve(getScaleWidth(element)) == null;
    }

    public static boolean hasDefiniteAutoResolvedWidth(LayoutNode element) {
        return hasDefiniteAutoResolvedWidthInternal(element);
    }

    /**
     * 行向 flex 容器是否已经能把主轴尺寸分给子项。
     *
     * <p>{@link #hasDefiniteAutoResolvedWidth} 只覆盖"显式宽度 / 块级撑满 / 列向拉伸"三种情况，
     * 行向 flex 里 {@code width:auto} 的容器不在其中——它的宽度由外层 flex 行分配，同样是确定的。
     * 少了这一条，这种容器里 {@code flex:1 1 auto} 的子项永远拿不到分配值，停在内容宽：
     * rewind_screen 的 .tree-head 宽 232，里面的 .tree-title 却是 0 宽。</p>
     */
    public static boolean hasDefiniteMainSizeForFlexItems(LayoutNode parent) {
        if (parent == null) return false;
        if (hasDefiniteAutoResolvedWidthInternal(parent)) return true;
        if (isNaturalMeasurementContext()) return false;
        Size used = parent.size.get();
        return used != null && used.width() > 0;
    }

    private static boolean hasDefiniteAutoResolvedWidthInternal(LayoutNode element) {
        if (element == null) return false;
        if (resolveOwnExplicitContentWidth(element) != null) return true;
        if (element.parent() == null) return true;

        LayoutNode parent = element.parent();
        if (!Layout.isFlexDisplay(parent.getComputedStyle().display)
                && shouldFillAvailableBlockWidth(element, element.getComputedStyle())) {
            return true;
        }

        return Layout.stretchesAutoWidth(element);
    }
}
