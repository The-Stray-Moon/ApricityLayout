package com.sighs.apricitylayout.layout.flex;


import com.sighs.apricitylayout.api.content.InlineContent.InlineRun;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineLayoutResult.DirectTextLayout;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.measure.MeasureMode;
import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.layout.block.FloatFlow;
import com.sighs.apricitylayout.measure.LayoutMeasureCache;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.Dimension;
import com.sighs.apricitylayout.value.FlowStyle;

import java.util.*;
import java.util.function.IntFunction;

public final class FlexLayout {
    /**
     * 正在计算换行行高的容器集合，用来切断
     * {@code closeWrappedRowLine → Sizing.box → Sizing.of → resolveItemUsedSize → resolveWrappedLineCrossSize}
     * 这条环。
     */
    private static final ThreadLocal<Set<LayoutNode>> WRAPPED_LINE_CROSS_SIZE_IN_PROGRESS =
            ThreadLocal.withInitial(HashSet::new);
    public final KeywordValue flexDirection;
    public final KeywordValue flexWrap;
    public final KeywordValue alignContent;
    public final KeywordValue justifyContent;
    public final KeywordValue alignItems;
    private final boolean mainReversed;
    private final boolean crossReversed;
    private final FlowStyle sourceStyle;

    private FlexLayout(FlowStyle style) {
        sourceStyle = style;
        flexDirection = new KeywordValue(physicalDirection(style));
        boolean horizontalMain = flexDirection.contains("row");
        mainReversed = style.reversedAxis(horizontalMain) ^ flexDirection.contains("reverse");
        crossReversed = style.reversedAxis(!horizontalMain) ^ "wrap-reverse".equals(style.flexWrap);
        flexWrap = new KeywordValue(style.flexWrap);
        alignContent = new KeywordValue(style.alignContent);
        justifyContent = new KeywordValue(style.justifyContent);
        alignItems = new KeywordValue(style.alignItems);
    }

    private static String physicalDirection(FlowStyle style) {
        if (style.inlineAxis(true)) return style.flexDirection;
        boolean row = style.flexDirection.startsWith("row");
        boolean reversed = style.flexDirection.endsWith("reverse");
        if (row) return reversed ? "column-reverse" : "column";
        return reversed ? "row-reverse" : "row";
    }

    public static FlexLayout of(LayoutNode element) {
        FlowStyle style = element.getComputedStyle();
        FlexLayout cached = element.flexCache;
        if (cached != null && cached.sourceStyle == style) {
            return cached;
        }
        FlexLayout flex = new FlexLayout(style);
        element.flexCache = flex;
        return flex;
    }

    /**
     * wrap 与 wrap-reverse 都会触发换行，二者的交叉轴方向相反（见 crossReversed）。
     */
    public static boolean flexWraps(FlexLayout flex) {
        return flex != null && (flex.flexWrap.is("wrap") || flex.flexWrap.is("wrap-reverse"));
    }

    /**
     * Cross size of the wrapped flex line that contains {@code item}.
     *
     * <p>A stretch item in a wrapping row takes the cross size of its line (CSS Flexbox §9.4), and
     * that line size is derived from the items' hypothetical cross sizes. Using the container's
     * own used height instead would make the container's content size depend on a value that this
     * item itself produced, which is what a re-layout would then keep growing.</p>
     */
    public static double resolveWrappedLineCrossSize(LayoutNode item, LayoutNode parent) {
        if (item == null || parent == null) return 0;
        // 行高的计算本身要读项的天然/已用尺寸，而读已用尺寸又会回到这里（closeWrappedRowLine
        // → Sizing.box → Sizing.of → resolveItemUsedSize → 本方法）。重入时返回 -1 表示
        // "这一趟拿不到"，调用方应保持项自己的内容高，不能退回容器内容高。
        Set<LayoutNode> inProgress = WRAPPED_LINE_CROSS_SIZE_IN_PROGRESS.get();
        if (!inProgress.add(parent)) return -1;
        try {
            List<WrappedRowLine> lines = buildWrappedRowLines(parent, sortItemsByOrder(getFlowItems(parent.children())),
                    resolveWrappedRowAvailableWidth(parent));
            double extra = 0;
            FlexLayout flex = of(parent);
            if (parent.size.get() != null && !Sizing.isNaturalMeasurementContext()) {
                double free = Box.of(parent).innerSize().height() - resolveRowGap(parent) * Math.max(0, lines.size() - 1);
                for (WrappedRowLine line : lines) free -= line.lineHeight();
                extra = computeAlignContentOffset(flex, free, lines.size()).extraPerLine;
            }
            for (WrappedRowLine line : lines) {
                if (line.items().contains(item)) return line.lineHeight() + extra;
            }
            return 0;
        } finally {
            inProgress.remove(parent);
            if (inProgress.isEmpty()) WRAPPED_LINE_CROSS_SIZE_IN_PROGRESS.remove();
        }
    }

    /**
     * order：参与主轴的稳定排序，默认 0，非法值回退 0。
     * 匿名文本项没有元素，恒为 0。
     */
    public static int resolveOrder(LayoutNode child) {
        if (child == null) return 0;
        return child.getComputedStyle().order;
    }

    /**
     * 稳定排序参与方（保持 itemIndex 不变，主尺寸数组仍按 DOM 顺序索引）。
     */
    private static List<FlexParticipant> sortParticipantsByOrder(List<FlexParticipant> participants) {
        ArrayList<FlexParticipant> sorted = new ArrayList<>(participants);
        sorted.sort(Comparator.comparingInt(participant -> resolveOrder(participant.element())));
        return sorted;
    }

    private static List<LayoutNode> sortItemsByOrder(List<LayoutNode> items) {
        ArrayList<LayoutNode> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparingInt(FlexLayout::resolveOrder));
        return sorted;
    }

    public static Position computeChildPosition(LayoutNode element, LayoutNode parent, List<LayoutNode> siblings) {
        Box parentBox = Box.of(parent);
        Position position = getOrComputeLayout(parent).positions().get(element);
        if (position == null) position = new Position(parentBox.offset("left"), parentBox.offset("top"));
        return position;
    }

    public static Size computeContentSize(LayoutNode element) {
        FlexLayout flex = FlexLayout.of(element);
        boolean flexColumn = flex.flexDirection.contains("column");
        boolean wrappedRow = flexWraps(flex) && !flexColumn;
        // 与 getOrComputeLayout 同一判定：column wrap 只在主轴高 definite 时启用。
        boolean columnWrapActive = flexWraps(flex) && flexColumn
                && resolveWrappedColumnAvailableHeight(element) > 0;
        double availableHeight = columnWrapActive ? resolveWrappedColumnAvailableHeight(element) : Double.NaN;
        boolean natural = Sizing.isNaturalMeasurementContext();
        double availableWidth = wrappedRow
                ? resolveWrappedRowAvailableWidth(element)
                : naturalWidthCacheKey(element, natural);
        Size cached = LayoutMeasureCache.getSize(LayoutMeasureCache.CONTENT_FLEX, element, availableWidth, availableHeight, natural);
        if (cached != null) return cached;
        MeasurementScope.recordMeasurement();
        List<LayoutNode> flowItems = getFlowItems(element.children());
        if (wrappedRow) {
            Size result = computeWrappedRowContentSize(element, flowItems, availableWidth);
            LayoutMeasureCache.putSize(LayoutMeasureCache.CONTENT_FLEX, element, availableWidth, availableHeight, natural, result);
            return result;
        }
        if (columnWrapActive) {
            Size result = computeWrappedColumnContentSize(element, flowItems, availableHeight);
            LayoutMeasureCache.putSize(LayoutMeasureCache.CONTENT_FLEX, element, availableWidth, availableHeight, natural, result);
            return result;
        }
        // Wrapped layouts build their own line participants.
        List<FlexParticipant> participants = buildParticipants(element, flowItems);
        double gap = resolveMainAxisGap(element);
        double totalWidth = 0;
        double totalHeight = 0;
        // 基线共享组只包含 computed align-self 为 baseline 的项（CSS Flexbox §8.4），
        // 组内行高 = maxAscent + maxDescent（见 computeBaselineMetrics）；组外项按自身高度计入。
        List<FlexParticipant> baselineGroup = flex.sourceStyle.flexDirection.startsWith("row")
                ? baselineGroupOf(participants, flex) : Collections.emptyList();

        for (FlexParticipant participant : participants) {
            Size size = participant.size();
            if (flexColumn) {
                if (!baselineGroup.contains(participant)) totalWidth = Math.max(totalWidth, size.width());
                LayoutNode item = participant.element();
                if (item != null && (item.getComputedStyle().hasFlexBasis || item.hasIntrinsicSize())
                        && Sizing.indefiniteColumnHeight(element)) {
                    double base = resolveFlexBaseMainSize(item, element, true, size.height());
                    totalHeight += Math.max(resolveMinMainSize(item, true, base), Math.min(resolveMaxMainSize(item, true), base));
                } else {
                    totalHeight += size.height();
                }
            } else {
                if (!baselineGroup.contains(participant)) totalHeight = Math.max(totalHeight, size.height());
                LayoutNode item = participant.element();
                totalWidth += natural && item != null && item.getComputedStyle().hasFlexBasis
                        ? boundIntrinsicRowWidth(element, item, size.width()) : size.width();
            }
        }
        if (!baselineGroup.isEmpty()) {
            BaselineMetrics metrics = computeBaselineMetrics(baselineGroup, flexColumn);
            if (flexColumn) totalWidth = Math.max(totalWidth, metrics.ascent + metrics.descent);
            else totalHeight = Math.max(totalHeight, metrics.ascent + metrics.descent);
        }
        if (participants.size() > 1) {
            if (flexColumn) totalHeight += gap * (participants.size() - 1);
            else totalWidth += gap * (participants.size() - 1);
        }
        // The intrinsic inline extent excludes cyclic percentages. Once it is known,
        // a vertical row can wrap into additional columns without growing that extent.
        if (flexColumn && flexWraps(flex) && flex.sourceStyle.inlineAxis(false)
                && flex.sourceStyle.columnGap.dependsOnPercentage() && totalHeight > 0) {
            totalWidth = computeWrappedColumnContentSize(element, flowItems, totalHeight).width();
        }
        Size result = new Size(totalWidth, totalHeight);
        LayoutMeasureCache.putSize(LayoutMeasureCache.CONTENT_FLEX, element, availableWidth, Double.NaN, natural, result);
        return result;
    }

    public static List<DirectTextLayout> computeDirectTextLayouts(LayoutNode parent) {
        if (parent == null) return java.util.Collections.emptyList();
        if (!parent.getComputedStyle().isFlexDisplay()) return java.util.Collections.emptyList();
        return getOrComputeLayout(parent).directTextLayouts();
    }

    private static FlexLayoutResult getOrComputeLayout(LayoutNode parent) {
        if (parent == null) return FlexLayoutResult.EMPTY;
        FlexLayout flex = FlexLayout.of(parent);
        Box parentBox = Box.of(parent);
        boolean wrappedRow = flexWraps(flex) && flex.flexDirection.contains("row");
        // Column wrapping requires a definite height. Single-line placement still
        // depends on the used height when a parent redistributes space.
        boolean wrappedColumn = flexWraps(flex) && flex.flexDirection.contains("column");
        double availableHeight = wrappedColumn ? resolveWrappedColumnAvailableHeight(parent) : Double.NaN;
        boolean columnWrapActive = availableHeight > 0;
        if (!columnWrapActive) availableHeight = Double.NaN;
        boolean natural = Sizing.isNaturalMeasurementContext();
        double availableWidth;
        if (wrappedRow) {
            availableWidth = resolveWrappedRowAvailableWidth(parent);
        } else {
            availableWidth = naturalWidthCacheKey(parent, natural);
            if (Double.isNaN(availableWidth)) {
                // 非自然测量下这个 key 恒为 NaN，于是本容器第一次算出的 flex 布局（含
                // justify-content 偏移）会一直命中，即使它的已用尺寸随后从"撑满包含块"
                // 收缩成内容宽度。把已用内容宽度并入 key，尺寸定型后即可重算布局。
                availableWidth = parentBox.innerSize().width();
            }
        }
        double heightKey = !natural && !columnWrapActive ? parentBox.innerSize().height() : availableHeight;
        FlexLayoutResult cached = (FlexLayoutResult) LayoutMeasureCache.getObject(LayoutMeasureCache.LAYOUT_FLEX, parent, availableWidth, heightKey, natural);
        if (cached != null) return cached;
        MeasurementScope.recordMeasurement();

        List<LayoutNode> flowItems = getFlowItems(parent.children());
        // Avoid building participants twice for wrapped layouts.
        List<FlexParticipant> participants = null;
        if (!(wrappedRow || columnWrapActive) || flowItems.isEmpty()) {
            participants = sortParticipantsByOrder(buildParticipants(parent, flowItems));
            if (participants.isEmpty()) {
                LayoutMeasureCache.putObject(LayoutMeasureCache.LAYOUT_FLEX, parent, availableWidth, heightKey, natural, FlexLayoutResult.EMPTY);
                return FlexLayoutResult.EMPTY;
            }
        }
        FlexLayoutResult result = wrappedRow
                ? computeWrappedRowLayout(parent, parentBox, flowItems, availableWidth)
                : columnWrapActive
                ? computeWrappedColumnLayout(parent, parentBox, flowItems, availableHeight)
                : computeSingleLineLayout(parent, parentBox, flex, flowItems, participants);
        LayoutMeasureCache.putObject(LayoutMeasureCache.LAYOUT_FLEX, parent, availableWidth, heightKey, natural, result);
        return result;
    }

    private static FlexLayoutResult computeSingleLineLayout(LayoutNode parent, Box parentBox, FlexLayout flex, List<LayoutNode> flowItems,
                                                            List<FlexParticipant> participants) {
        Size parentContentSize = parentBox.innerSize();
        double gap = resolveMainAxisGap(parent);
        boolean columnMainAxis = flex.flexDirection.contains("column");
        boolean mainReversed = flex.mainReversed;
        boolean crossReversed = flex.crossReversed;
        double[] itemMainSizes = computeAssignedMainSizes(parent, flowItems);
        double totalMain = 0;
        for (FlexParticipant participant : participants) {
            double mainSize = participantMainSize(participant, itemMainSizes, columnMainAxis);
            totalMain += mainSize;
        }
        if (participants.size() > 1) {
            totalMain += gap * (participants.size() - 1);
        }

        double availableMain = resolveAvailableMainSize(parent, parentBox, flex);
        double offsetTotal = availableMain - totalMain;
        // 内容自适应（主轴 auto 且不撑满包含块）的容器没有正剩余空间。测量早期它的已用尺寸
        // 可能还是"撑满包含块"的旧值，那会让 justify-content 把整行子项推到容器之外。
        if (offsetTotal > 0 && isShrinkToFitMainAxis(parent, columnMainAxis)) {
            offsetTotal = 0;
        }
        double cursorX = parentBox.offset("left");
        double cursorY = parentBox.offset("top");
        double autoMarginShare = resolveMainAxisAutoMarginShare(participants, columnMainAxis, offsetTotal);
        double justifyOffsetTotal = autoMarginShare > 0 ? 0 : offsetTotal;
        // 反转主轴时只需在最终位置上镜像：行内 justify-content 的 packing 方向
        // 随整行一起翻转，flex-start/flex-end 的语义已由镜像正确表达，无需交换。
        FlexLayoutOffset flexOffset = computeJustifyContentOffset(effectiveJustifyContent(flex), justifyOffsetTotal, participants.size(), 0);
        if (columnMainAxis) {
            cursorY += flexOffset.offsetStart;
        } else {
            cursorX += flexOffset.offsetStart;
        }

        List<FlexParticipant> baselineGroup = flex.sourceStyle.flexDirection.startsWith("row")
                ? baselineGroupOf(participants, flex) : Collections.emptyList();
        boolean baselineLine = !baselineGroup.isEmpty();
        BaselineMetrics baselineMetrics = baselineLine ? computeBaselineMetrics(baselineGroup, columnMainAxis) : null;

        IdentityHashMap<LayoutNode, Position> positions = new IdentityHashMap<>();
        ArrayList<DirectTextLayout> layouts = new ArrayList<>();
        for (int i = 0; i < participants.size(); i++) {
            FlexParticipant participant = participants.get(i);
            double mainSize = participantMainSize(participant, itemMainSizes, columnMainAxis);
            if (columnMainAxis) {
                cursorY += mainAxisAutoMarginBefore(participant, true, autoMarginShare);
            } else {
                cursorX += mainAxisAutoMarginBefore(participant, false, autoMarginShare);
            }
            if (participant.element() != null) {
                LayoutNode child = participant.element();
                // Use the flex item's measured outer size from this layout pass.
                // Re-measuring here can observe a different resolving context,
                // causing a generated flex item to use a line-height-sized cross
                // box for alignment but paint with its declared height.
                Size childSize = participant.size();
                double childX = cursorX;
                double childY = cursorY;
                double availableCross = columnMainAxis
                        ? parentContentSize.width()
                        : parentContentSize.height();
                double usedCross = columnMainAxis
                        ? childSize.width()
                        : childSize.height();
                double crossOffset = resolveCrossAxisOffset(child, parent, availableCross, usedCross);
                if (baselineLine && baselineGroup.contains(participant) && !hasCrossAxisAutoMargin(child, columnMainAxis)) {
                    double baseline = baselineFromCrossStart(participant);
                    boolean last = flex.alignItems.is("last baseline");
                    crossOffset = last ? availableCross - baselineMetrics.descent - baseline
                            : baselineMetrics.ascent - baseline;
                }
                if (crossReversed) {
                    // wrap-reverse：在“cross-start 在上”的坐标系里算好偏移后整体镜像。
                    crossOffset = availableCross - usedCross - crossOffset;
                }
                if (columnMainAxis) childX += crossOffset;
                else childY += crossOffset;
                if (mainReversed) {
                    double mirrored = mirrorMainPosition(columnMainAxis ? parentBox.offset("top") : parentBox.offset("left"),
                            availableMain, mainSize, columnMainAxis ? childY : childX);
                    if (columnMainAxis) childY = mirrored;
                    else childX = mirrored;
                }
                positions.put(child, new Position(childX, childY));
            }
            if (participant.text() != null) {
                double crossOffset = 0;
                double availableCross = columnMainAxis
                        ? parentContentSize.width()
                        : parentContentSize.height();
                double usedCross = columnMainAxis
                        ? participant.size().width()
                        : participant.size().height();
                boolean textInBaselineGroup = baselineLine && baselineGroup.contains(participant);
                if (textInBaselineGroup) {
                    double baseline = baselineFromCrossStart(participant);
                    crossOffset = crossReversed
                            ? Math.max(0, availableCross - baselineMetrics.descent - baseline)
                            : Math.max(0, baselineMetrics.ascent - baseline);
                } else {
                    crossOffset = resolveCrossOffset(flex, availableCross, usedCross);
                }
                if (crossReversed && !textInBaselineGroup) {
                    crossOffset = availableCross - usedCross - crossOffset;
                }
                Position textPos = columnMainAxis
                        ? new Position(cursorX + crossOffset, cursorY)
                        : new Position(cursorX, cursorY + crossOffset);
                if (mainReversed) {
                    double mirrored = mirrorMainPosition(columnMainAxis ? parentBox.offset("top") : parentBox.offset("left"),
                            availableMain, mainSize, columnMainAxis ? textPos.y : textPos.x);
                    textPos = columnMainAxis
                            ? new Position(textPos.x, mirrored)
                            : new Position(mirrored, textPos.y);
                }
                layouts.add(new DirectTextLayout(participant.text(), textPos, participant.wrapped()));
            }
            if (columnMainAxis) {
                cursorY += mainSize + mainAxisAutoMarginAfter(participant, true, autoMarginShare);
            } else {
                cursorX += mainSize + mainAxisAutoMarginAfter(participant, false, autoMarginShare);
            }
            if (i + 1 < participants.size()) {
                if (columnMainAxis) {
                    cursorY += gap + flexOffset.offsetInterval;
                } else {
                    cursorX += gap + flexOffset.offsetInterval;
                }
            }
        }
        return new FlexLayoutResult(positions, new ArrayList<>(layouts));
    }

    /**
     * 主轴反转：把“从主轴起点算起”的逻辑位置镜像为物理位置。
     */
    private static double mirrorMainPosition(double contentStart, double availableMain, double mainSize, double logicalMain) {
        return contentStart + availableMain - mainSize - (logicalMain - contentStart);
    }

    private static FlexLayoutResult computeWrappedRowLayout(LayoutNode parent, Box parentBox, List<LayoutNode> flowItems, double availableWidth) {
        IdentityHashMap<LayoutNode, Position> positions = new IdentityHashMap<>();
        double rowGap = resolveRowGap(parent);
        FlexLayout flex = FlexLayout.of(parent);
        boolean mainReversed = flex.mainReversed;
        boolean crossReversed = flex.crossReversed;
        double availableCross = parentBox.innerSize().height();
        List<WrappedRowLine> lines = buildWrappedRowLines(parent, sortItemsByOrder(flowItems), availableWidth);
        if (lines.isEmpty()) return new FlexLayoutResult(positions, java.util.Collections.emptyList());

        // align-content 只对多行容器生效：行间分配交叉轴剩余空间。
        double totalLinesCross = 0;
        for (WrappedRowLine line : lines) {
            totalLinesCross += line.lineHeight();
        }
        if (lines.size() > 1) {
            totalLinesCross += rowGap * (lines.size() - 1);
        }
        AlignContentOffset alignOffset = computeAlignContentOffset(flex, availableCross - totalLinesCross, lines.size());

        ArrayList<DirectTextLayout> layouts = new ArrayList<>();
        double cursorY = alignOffset.offsetStart;
        for (int i = 0; i < lines.size(); i++) {
            WrappedRowLine line = lines.get(i);
            double lineHeight = line.lineHeight() + alignOffset.extraPerLine;
            ArrayList<FlexParticipant> lineParticipants = new ArrayList<>();
            double usedMain = Math.max(0, line.participants().size() - 1) * line.columnGap();
            for (FlexParticipant participant : line.participants()) {
                Size used = participant.element() == null ? participant.size() : participantSize(parent, participant.element());
                lineParticipants.add(new FlexParticipant(participant.element(), participant.text(), used,
                        participant.itemIndex(), participant.wrapped()));
                usedMain += used.width();
            }
            double freeSpace = Math.max(0, Math.min(availableWidth, wrappedLineOwnContentWidth(parent)) - usedMain);
            double share = resolveMainAxisAutoMarginShare(lineParticipants, false, freeSpace);
            FlexLayoutOffset lineOffset = computeJustifyContentOffset(
                    effectiveJustifyContent(flex), share > 0 ? 0 : freeSpace, lineParticipants.size(), 0);
            double cursorX = lineOffset.offsetStart;
            for (int index = 0; index < lineParticipants.size(); index++) {
                FlexParticipant participant = lineParticipants.get(index);
                cursorX += mainAxisAutoMarginBefore(participant, false, share);
                LayoutNode item = participant.element();
                Size itemSize = participant.size();
                if (item != null) {
                    // 交叉轴在“行顶在上”的坐标系内求解。基线共享组成员：项顶 =
                    // 行共享基线 - 项基线；其余项按 align-items/align-self/自动外边距。
                    double offsetY;
                    if (line.hasBaselineGroup() && isBaselineAlignedItem(item, parent) && !hasCrossAxisAutoMargin(item, false)) {
                        offsetY = Math.max(0, line.baselineAscent()
                                - baselineFromCrossStart(new FlexParticipant(item, null, itemSize, 0, null)));
                    } else {
                        offsetY = resolveWrappedRowCrossAxisOffset(item, lineHeight, itemSize.height(), parent);
                    }
                    double logicalY = cursorY + offsetY;
                    double physicalX = parentBox.offset("left") + cursorX;
                    double physicalY = parentBox.offset("top") + (crossReversed
                            // wrap-reverse：整行连同行内对齐一起在容器交叉轴内镜像。
                            ? availableCross - itemSize.height() - logicalY
                            : logicalY);
                    if (mainReversed) {
                        // row-reverse：行内主轴位置镜像（justify-content 随行翻转）。
                        physicalX = parentBox.offset("left") + availableWidth - itemSize.width() - cursorX;
                    }
                    positions.put(item, new Position(physicalX, physicalY));
                } else if (participant.text() != null) {
                    double usedCross = itemSize.height();
                    double crossOffset = line.hasBaselineGroup() && isBaselineKeyword(flex.alignItems.value)
                            ? Math.max(0, line.baselineAscent() - baselineFromCrossStart(participant))
                            : resolveCrossOffset(flex, lineHeight, usedCross);
                    double physicalX = parentBox.offset("left") + cursorX;
                    if (mainReversed) {
                        physicalX = parentBox.offset("left")
                                + availableWidth - itemSize.width() - cursorX;
                    }
                    double logicalY = cursorY + crossOffset;
                    double physicalY = parentBox.offset("top") + (crossReversed
                            ? availableCross - usedCross - logicalY : logicalY);
                    layouts.add(new DirectTextLayout(participant.text(),
                            new Position(physicalX, physicalY), participant.wrapped()));
                }
                cursorX += itemSize.width() + mainAxisAutoMarginAfter(participant, false, share);
                if (index + 1 < lineParticipants.size()) {
                    cursorX += line.columnGap() + lineOffset.offsetInterval;
                }
            }
            cursorY += lineHeight + rowGap + (i + 1 < lines.size() ? alignOffset.offsetInterval : 0);
        }
        return new FlexLayoutResult(positions, new ArrayList<>(layouts));
    }

    public static List<LayoutNode> getFlowItems(List<LayoutNode> siblings) {
        // 快路径：全部在流（常见情形）时直接返回原列表，所有调用方只读。
        // 布局逐帧多次过滤，新 ArrayList 的底层数组 JFR 归因约 24MB。
        int size = siblings.size();
        boolean allInFlow = true;
        for (int i = 0; i < size; i++) {
            if (!siblings.get(i).getComputedStyle().isInFlow()) {
                allInFlow = false;
                break;
            }
        }
        if (allInFlow) return siblings;
        List<LayoutNode> flowItems = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            LayoutNode sibling = siblings.get(i);
            if (!sibling.getComputedStyle().isInFlow()) continue;
            flowItems.add(sibling);
        }
        return flowItems;
    }

    public static double resolveMainAxisGap(LayoutNode parent) {
        if (parent == null) return 0;
        return resolveGap(parent, FlexLayout.of(parent).flexDirection.contains("column"));
    }

    private static double resolveAvailableMainSize(LayoutNode parent, Box parentBox, FlexLayout flex) {
        if (parent == null || parentBox == null || flex == null) return 0;
        Size parentContentSize = parentBox.innerSize();
        return Math.max(0, flex.flexDirection.contains("column")
                ? parentContentSize.height()
                : parentContentSize.width());
    }

    public static boolean shouldStretchCrossAxis(LayoutNode child, LayoutNode parent) {
        if (child == null || parent == null) return false;
        FlexLayout flex = FlexLayout.of(parent);
        FlowStyle childStyle = child.getComputedStyle();
        String alignSelf = childStyle.alignSelf == null ? "auto" : childStyle.alignSelf.trim().toLowerCase();
        String effective = ("unset".equals(alignSelf) || "auto".equals(alignSelf)) ? flex.alignItems.value : alignSelf;
        if (!"stretch".equals(effective) && !"normal".equals(effective)) return false;
        Box childBox = Box.of(child);
        boolean hasCrossAxisAutoMargin = flex.flexDirection.contains("column")
                ? childBox.isMarginAuto("left") || childBox.isMarginAuto("right")
                : childBox.isMarginAuto("top") || childBox.isMarginAuto("bottom");
        // CSS Flexbox: an auto margin on either cross-axis side absorbs the
        // free space and makes align-self (including stretch) inapplicable.
        if (hasCrossAxisAutoMargin) return false;
        Double aspectRatio = childStyle.aspectRatio;
        if (aspectRatio != null && aspectRatio > 0 && !child.hasIntrinsicSize()) {
            if (flex.flexDirection.contains("column") && childStyle.heightLength().hasNumber()) return false;
            if (!flex.flexDirection.contains("column") && childStyle.widthLength().hasNumber()) return false;
        }
        return flex.flexDirection.contains("column")
                ? !childStyle.widthLength().hasNumber()
                : !childStyle.heightLength().hasNumber();
    }

    public static double resolveFlexGrow(LayoutNode child) {
        if (child == null) return 0;
        FlowStyle style = child.getComputedStyle();
        Double parsed = style.flexGrow;
        return parsed == null ? 0 : Math.max(0, parsed);
    }

    public static double resolveFlexShrink(LayoutNode child) {
        if (child == null) return 1;
        FlowStyle style = child.getComputedStyle();
        Double parsed = style.flexShrink;
        return parsed == null ? 1 : Math.max(0, parsed);
    }

    public static Layout.ItemSize resolveItemUsedSize(LayoutNode element, Box box,
                                               double contentWidth, double contentHeight,
                                               boolean widthAuto, boolean heightAuto,
                                               double horizontalBox, double verticalBox,
                                               Double explicitParentHeight,
                                               boolean allowMainAxisAdjustment) {
        LayoutNode parent = element.parent();
        FlexLayout flex = FlexLayout.of(parent);
        boolean parentResolving = Sizing.isResolving(parent);
        boolean mainSizeAssigned = false;
        boolean crossSizeStretched = false;

        if (allowMainAxisAdjustment) {
            Size parentContentSize = parentResolving ? Size.ZERO : Box.of(parent).innerSize();
            if (!parentResolving && flexWraps(flex) && flex.flexDirection.contains("column")
                    && resolveWrappedColumnAvailableHeight(parent) > 0) {
                Size outer = columnAllocation(parent, parentContentSize).get(element);
                if (outer != null) {
                    if (widthAuto && shouldStretchCrossAxis(element, parent))
                        contentWidth = Math.max(0, outer.width() - box.getMarginHorizontal() - horizontalBox);
                    contentHeight = Math.max(0, outer.height() - box.getMarginVertical() - verticalBox);
                    return new Layout.ItemSize(contentWidth, contentHeight, true, false, true);
                }
            }
            if (flex.flexDirection.contains("column") && widthAuto && shouldStretchCrossAxis(element, parent)) {
                double parentCrossWidth = parentContentSize.width() > 0
                        ? parentContentSize.width() : Sizing.getScaleWidth(element);
                contentWidth = Math.max(0, parentCrossWidth - box.getMarginHorizontal() - horizontalBox);
            } else if (flex.flexDirection.contains("row") && heightAuto && shouldStretchCrossAxis(element, parent)
                    && (!parentResolving || explicitParentHeight != null)) {
                // A wrapping row sizes its items against the cross size of their own line. The
                // container's height is derived from those lines, so reading it back here would
                // feed the previous layout's result into this one and let it grow on every pass.
                double parentCrossHeight = flexWraps(flex)
                        ? resolveWrappedLineCrossSize(element, parent)
                        : parentContentSize.height();
                if (parentCrossHeight <= 0) {
                    parentCrossHeight = parentContentSize.height() > 0
                            ? parentContentSize.height()
                            : explicitParentHeight != null ? explicitParentHeight : Sizing.getScaleHeight(element);
                }
                contentHeight = Math.max(0, parentCrossHeight - box.getMarginVertical() - verticalBox);
                crossSizeStretched = true;
            }

            if (!parentResolving && flex.flexDirection.contains("column")) {
                double outer = resolveAssignedMainSize(element, parent,
                        contentHeight + verticalBox + box.getMarginVertical());
                contentHeight = Math.max(0, outer - box.getMarginVertical() - verticalBox);
                mainSizeAssigned = true;
            } else if (!parentResolving && flex.flexDirection.contains("row")
                    && Sizing.hasDefiniteMainSizeForFlexItems(parent)) {
                double previousWidth = contentWidth;
                double outer = resolveAssignedMainSize(element, parent,
                        contentWidth + horizontalBox + box.getMarginHorizontal());
                contentWidth = Math.max(0, outer - box.getMarginHorizontal() - horizontalBox);
                if (heightAuto && !shouldStretchCrossAxis(element, parent)
                        && Math.abs(contentWidth - previousWidth) > 0.0001d) {
                    Size constrained = Sizing.naturalAtContentWidth(element, contentWidth);
                    contentHeight = Math.max(0, constrained.height() - verticalBox);
                }
            }
        }

        // 交叉轴拉伸读的是容器的“已用”尺寸。单行容器没问题（行高就是最高那个项的自身高，
        // 回灌给较矮的项是幂等的，LayoutPositionTest 正是依赖这一点）；换行容器不行：行高由
        // 项的天然高决定，项的天然高又取容器已用高，两者互相喂结果——rewind_screen 的
        // .tree-head 天然高因此稳定在 37 而不是内容高 18，整张卡片高 19。
        if (!parentResolving && !(flexWraps(flex) && Sizing.isNaturalMeasurementContext())
                && shouldStretchCrossAxis(element, parent)) {
            Size parentInner = Box.of(parent).innerSize();
            if (flex.flexDirection.contains("column")) {
                contentWidth = Math.max(0, parentInner.width() - box.getMarginHorizontal() - horizontalBox);
            } else {
                // 多行容器里项拉伸的是"自己所在那一行"的交叉轴尺寸（CSS Flexbox §9.4），
                // 不是容器内容高：用容器内容高会把第一行的项撑到整卡片高（.tree-head 37 而非 18）。
                if (flexWraps(flex)) {
                    double lineCrossHeight = resolveWrappedLineCrossSize(element, parent);
                    if (lineCrossHeight > 0) {
                        contentHeight = Math.max(0, lineCrossHeight - box.getMarginVertical() - verticalBox);
                        crossSizeStretched = true;
                    } else if (lineCrossHeight == 0) {
                        // 所属行还没算出来：退回项自身的 hypothetical 交叉尺寸。容器内容高是所有行之和，
                        // 拿它当单行高度会让 .tree-meta 这类"独占一行"的项高出一整卡。
                        double ownHeight = Sizing.natural(element).height() + box.getMarginVertical();
                        contentHeight = Math.max(0, ownHeight - box.getMarginVertical() - verticalBox);
                        crossSizeStretched = true;
                    }
                } else {
                    contentHeight = Math.max(0, parentInner.height() - box.getMarginVertical() - verticalBox);
                    crossSizeStretched = true;
                }
            }
        }
        return new Layout.ItemSize(contentWidth, contentHeight, mainSizeAssigned, crossSizeStretched,
                flex.flexDirection.contains("column"));
    }

    public static double autoContentHeightAtWidth(LayoutNode element, double width, double fallback) {
        FlexLayout flex = of(element);
        if (flex.flexDirection.contains("row") && !flex.flexWrap.is("wrap")) {
            return computeRowCrossSizeAtMainSize(element, width);
        }
        if (flex.flexDirection.contains("column") && !columnWrapActive(element, flex)) {
            return computeColumnMainSizeAtCrossSize(element, width);
        }
        return fallback;
    }

    private static boolean columnWrapActive(LayoutNode parent, FlexLayout flex) {
        return flexWraps(flex) && flex.flexDirection.contains("column")
                && resolveWrappedColumnAvailableHeight(parent) > 0;
    }

    public static boolean usesContentBasedAutoWidth(LayoutNode element, boolean allowAssignment) {
        return shouldUseContentBasedAutoWidthInNaturalFlexMeasurement(element, allowAssignment)
                || shouldUseContentBasedAutoWidthForWrappedFlex(element);
    }

    private static boolean shouldUseContentBasedAutoWidthInNaturalFlexMeasurement(LayoutNode element, boolean allowFlexAdjustments) {
        if (element == null || allowFlexAdjustments || !Sizing.isNaturalMeasurementContext()) return false;
        LayoutNode current = element;
        while (current != null) {
            LayoutNode parent = current.parent();
            if (parent == null) {
                return false;
            }
            if (Layout.isFlexDisplay(parent.getComputedStyle().display) && FlexLayout.of(parent).flexDirection.contains("row")) {
                return true;
            }
            current = parent;
        }
        return false;
    }

    private static boolean shouldUseContentBasedAutoWidthForWrappedFlex(LayoutNode element) {
        if (element == null) return false;
        FlowStyle style = element.getComputedStyle();
        return "inline-flex".equalsIgnoreCase(style.display) && FlexLayout.of(element).flexDirection.contains("row")
                && FlexLayout.flexWraps(FlexLayout.of(element))
                && !style.widthLength().hasNumber();
    }

    public static double resolveAssignedMainSize(LayoutNode child, LayoutNode parent, double naturalOuterMainSize) {
        if (child == null || parent == null) return naturalOuterMainSize;
        List<LayoutNode> flowItems = getFlowItems(parent.children());
        int index = indexOfIdentity(flowItems, child);
        if (index < 0) return naturalOuterMainSize;
        return computeAssignedMainSizes(parent, flowItems)[index];
    }

    private static double[] computeAssignedMainSizes(LayoutNode parent, List<LayoutNode> items) {
        boolean natural = Sizing.isNaturalMeasurementContext();
        Size available = Box.of(parent).innerSize();
        AssignedMainSizes cached = (AssignedMainSizes) LayoutMeasureCache.getObject(
                LayoutMeasureCache.FLEX_ASSIGNED_MAIN_SIZES, parent, available.width(), available.height(), natural);
        if (cached != null && cached.matches(items)) return cached.values().clone();

        FlexLayout flex = FlexLayout.of(parent);
        double availableMain = flex.flexDirection.contains("column") ? available.height() : available.width();
        double[] assigned = computeAssignedMainSizes(parent, items, availableMain, flex);

        LayoutMeasureCache.putObject(LayoutMeasureCache.FLEX_ASSIGNED_MAIN_SIZES, parent, available.width(),
                available.height(), natural, new AssignedMainSizes(items, assigned.clone()));
        return assigned;
    }

    private static double[] computeAssignedMainSizes(LayoutNode parent, List<LayoutNode> items,
                                                     double availableMain, FlexLayout flex) {
        // 换行容器的行是独立的格式化上下文：剩余空间只在行内分配。整容器一次性分配会让
        // 分属不同行的项互相挤压——rewind_screen 的 .tree-card 里 flex:1 1 auto 的 .tree-head
        // 因此被 flex:1 0 100% 的 .tree-meta 挤成 0 宽（浏览器里它独占第一行剩余空间，232px）。
        if (flexWraps(flex) && flex.flexDirection.contains("row")) {
            return computeWrappedRowAssignedMainSizes(parent, items, availableMain, flex);
        }
        double gap = resolveMainAxisGap(parent);
        double[] assigned = new double[items.size()];
        double[] minMainSizes = new double[items.size()];
        double[] maxMainSizes = new double[items.size()];
        double[] baseMainSizes = new double[items.size()];
        double totalBase = items.size() > 1 ? gap * (items.size() - 1) : 0;
        double totalGrow = 0;
        double[] growFactors = new double[items.size()];
        double[] shrinkFactors = new double[items.size()];

        for (int i = 0; i < items.size(); i++) {
            LayoutNode item = items.get(i);
            Box itemBox = Box.of(item);
            Size naturalElementSize = measureNaturalFlexItem(parent, item, flex);
            Size naturalItemSize = new Size(
                    naturalElementSize.width() + itemBox.getMarginHorizontal(),
                    naturalElementSize.height() + itemBox.getMarginVertical()
            );
            boolean columnMainAxis = flex.flexDirection.contains("column");
            double naturalOuterMainSize = columnMainAxis ? naturalItemSize.height() : naturalItemSize.width();
            double base = resolveFlexBaseMainSize(item, parent, columnMainAxis, naturalOuterMainSize);
            baseMainSizes[i] = base;
            minMainSizes[i] = resolveMinMainSize(item, columnMainAxis, base);
            maxMainSizes[i] = resolveMaxMainSize(item, columnMainAxis);
            // §9.2.3 hypothetical main size：分配前先按 min/max 钳制（冲突时 min 胜出），
            // totalBase 累加钳制值——§9.9.1 用 hypothetical 之和与容器比较决定 grow/shrink。
            assigned[i] = Math.max(minMainSizes[i], Math.min(maxMainSizes[i], base));
            totalBase += assigned[i];
            double grow = resolveFlexGrow(item);
            growFactors[i] = grow;
            totalGrow += grow;
            shrinkFactors[i] = Math.max(0, resolveFlexShrink(item));
        }

        double remaining = availableMain - totalBase;
        if (remaining > 0 && isShrinkToFitMainAxis(parent, flex.flexDirection.contains("column"))) {
            remaining = 0;
        }
        if (remaining > 0 && totalGrow > 0) {
            growFromBasis(assigned, baseMainSizes, minMainSizes, maxMainSizes, growFactors, remaining);
        } else if (remaining < 0) {
            // §9.9：max-clamped 项（base > max）在收缩分配中冻结在 max，不再参与
            // 收缩——把它们的 shrink 因子置 0，shrinkToFit 会将其冻结在
            // assigned（即 hypothetical = max）处，缺额全部由其余项承担。
            for (int i = 0; i < items.size(); i++) {
                if (baseMainSizes[i] > maxMainSizes[i]) shrinkFactors[i] = 0;
            }
            shrinkToFit(assigned, minMainSizes, shrinkFactors, -remaining,
                    flex.flexDirection.contains("column") ? null : items::get);
        }

        return assigned;
    }

    /**
     * 换行行的主轴尺寸分配：先按 §9.3 分行，再对每一行独立跑 §9.7 的 grow/shrink
     * （行宽是容器内容宽，不是各行已用宽之和）。返回数组仍按传入的 {@code items} 顺序索引。
     */
    private static double[] computeWrappedRowAssignedMainSizes(LayoutNode parent, List<LayoutNode> items,
                                                               double availableMain, FlexLayout flex) {
        double gap = resolveMainAxisGap(parent);
        double[] assigned = new double[items.size()];
        boolean shrinkToFit = isShrinkToFitMainAxis(parent, false);

        for (WrappedRowLine line : buildWrappedRowLines(parent, sortItemsByOrder(items), availableMain)) {
            List<FlexParticipant> lineItems = line.participants();
            int size = lineItems.size();
            double[] base = new double[size];
            double[] min = new double[size];
            double[] max = new double[size];
            double[] grow = new double[size];
            double[] shrink = new double[size];
            double[] lineAssigned = new double[size];
            double totalBase = size > 1 ? gap * (size - 1) : 0;
            double totalGrow = 0;

            for (int index = 0; index < size; index++) {
                FlexParticipant participant = lineItems.get(index);
                LayoutNode item = participant.element();
                double naturalOuterMainSize = participant.size().width();
                base[index] = item == null ? naturalOuterMainSize
                        : resolveFlexBaseMainSize(item, parent, false, naturalOuterMainSize);
                min[index] = item == null ? base[index] : resolveMinMainSize(item, false, base[index]);
                max[index] = item == null ? base[index] : resolveMaxMainSize(item, false);
                lineAssigned[index] = Math.max(min[index], Math.min(max[index], base[index]));
                totalBase += lineAssigned[index];
                grow[index] = item == null ? 0 : resolveFlexGrow(item);
                totalGrow += grow[index];
                shrink[index] = item == null ? 0 : Math.max(0, resolveFlexShrink(item));
            }

            double remaining = availableMain - totalBase;
            if (remaining > 0 && shrinkToFit) remaining = 0;
            if (remaining > 0 && totalGrow > 0) {
                growFromBasis(lineAssigned, base, min, max, grow, remaining);
            } else if (remaining < 0) {
                for (int index = 0; index < size; index++) {
                    if (base[index] > max[index]) shrink[index] = 0;
                }
                shrinkToFit(lineAssigned, min, shrink, -remaining, i -> lineItems.get(i).element());
            }

            for (int index = 0; index < size; index++) {
                int target = indexOfIdentity(items, lineItems.get(index).element());
                if (target >= 0) assigned[target] = lineAssigned[index];
            }
        }

        return assigned;
    }

    private static Size measureNaturalFlexItem(LayoutNode parent, LayoutNode item, FlexLayout flex) {
        if (parent == null || item == null || flex == null || !flex.flexDirection.contains("column")
                || !flex.sourceStyle.inlineAxis(true)
                || columnWrapActive(parent, flex)) {
            return Sizing.natural(item);
        }

        Double naturalWidth = Sizing.getNaturalMeasurementWidthContext(parent);
        double parentContentWidth = naturalWidth != null
                ? Sizing.innerWidth(parent, naturalWidth)
                : Box.of(parent).innerSize().width();
        if (parentContentWidth <= 0) return Sizing.natural(item);

        return measureColumnItemAtCrossWidth(parent, item, parentContentWidth);
    }

    private static Size measureColumnItemAtCrossWidth(LayoutNode parent, LayoutNode item, double availableCross) {
        double constrainedCross = Math.max(0, availableCross);
        Box box = Box.of(item);
        FlowStyle style = item.getComputedStyle();
        double horizontalBox = box.getBorderHorizontal() + box.getPaddingHorizontal();
        double availableContent = Math.max(0, constrainedCross - box.getMarginHorizontal() - horizontalBox);
        Double explicitWidth = style.widthLength().resolve(constrainedCross);
        double targetContentWidth;
        if (explicitWidth != null) {
            targetContentWidth = Math.max(0, explicitWidth - (style.isBorderBox() ? horizontalBox : 0));
        } else if (shouldStretchCrossAxis(item, parent)) {
            targetContentWidth = availableContent;
        } else {
            Size natural = Sizing.natural(item);
            double naturalContent = Math.max(0, natural.width() - horizontalBox);
            if (!style.minWidthLength().hasNumber() && !style.maxWidthLength().hasNumber()
                    && availableContent + 0.0001d >= naturalContent) return natural;
            targetContentWidth = Math.min(naturalContent, availableContent);
        }
        targetContentWidth = Sizing.clampContentExtent(targetContentWidth,
                item.usesOuterSizeLimits() ? horizontalBox : 0,
                style.minWidthLength(), style.maxWidthLength(), constrainedCross, true);
        return Sizing.naturalAtContentWidth(item, targetContentWidth);
    }

    private static double computeColumnMainSizeAtCrossSize(LayoutNode parent, double availableCross) {
        double width = Math.max(0, availableCross);
        List<FlexParticipant> participants = buildParticipants(parent, getFlowItems(parent.children()), width);
        double height = 0;
        for (FlexParticipant participant : participants) {
            LayoutNode item = participant.element();
            if (item == null) {
                height += participant.size().height();
            } else {
                Size measured = measureColumnItemAtCrossWidth(parent, item, width);
                double base = resolveFlexBaseMainSize(item, parent, true,
                        measured.height() + Box.of(item).getMarginVertical());
                height += Math.max(resolveMinMainSize(item, true, base), Math.min(resolveMaxMainSize(item, true), base));
            }
        }
        return height + resolveMainAxisGap(parent) * Math.max(0, participants.size() - 1);
    }

    public static double computeRowCrossSizeAtMainSize(LayoutNode parent, double availableMain) {
        if (parent == null) return 0;
        FlexLayout flex = FlexLayout.of(parent);
        if (!flex.flexDirection.contains("row")) return 0;
        if (flexWraps(flex)) {
            // 换行容器（wrap/wrap-reverse）的自动交叉尺寸是换行后的内容高。
            List<LayoutNode> items = getFlowItems(parent.children());
            return computeWrappedRowContentSize(parent, items, Math.max(0, availableMain)).height();
        }

        List<LayoutNode> items = getFlowItems(parent.children());
        // Direct text in a flex container becomes an anonymous flex item. It
        // remains a participant when generated elements are present, so its
        // line box must contribute to the automatic cross size alongside
        // concrete child boxes. 此处处于父容器 resolve 期间，匿名文本的换行
        // 宽度由 override 显式给定（resolveDirectTextWrapWidth 的守卫 2 会返回无限宽），
        // 否则定宽 auto 高容器的内容高仍按单行文本计算。
        double crossSize = 0;
        for (FlexParticipant participant : buildParticipants(parent, items, Math.max(0, availableMain))) {
            if (participant.element() == null) {
                crossSize = Math.max(crossSize, participant.size().height());
            }
        }
        if (items.isEmpty()) return crossSize;
        double[] assigned = computeAssignedMainSizes(parent, items, Math.max(0, availableMain), flex);
        for (int i = 0; i < items.size(); i++) {
            LayoutNode item = items.get(i);
            Box box = Box.of(item);
            double borderBoxWidth = Math.max(0, assigned[i] - box.getMarginHorizontal());
            FlowStyle style = item.getComputedStyle();
            if (item.hasIntrinsicSize() && style.aspectRatio != null && style.aspectRatio > 0 && style.height.auto()) {
                double decoration = style.isBorderBox() ? 0 : box.getBorderHorizontal() + box.getPaddingHorizontal();
                double height = Math.max(0, borderBoxWidth - decoration) / style.aspectRatio;
                height = Math.max(style.minHeight.resolveOr(0, 0), Math.min(style.maxHeight.resolveOr(height, 0), height));
                if (!style.isBorderBox()) height += box.getBorderVertical() + box.getPaddingVertical();
                crossSize = Math.max(crossSize, height + box.getMarginVertical());
                continue;
            }
            Size natural = Sizing.natural(item);
            Size constrained;
            if (borderBoxWidth + 0.0001d >= natural.width()) {
                // The item did not shrink below its max-content contribution.
                // Re-wrapping at an arithmetically equivalent width can turn
                // an exact-fit glyph run into two lines through FP roundoff.
                constrained = natural;
            } else {
                double contentWidth = Math.max(0,
                        borderBoxWidth - box.getBorderHorizontal() - box.getPaddingHorizontal());
                constrained = Sizing.naturalAtContentWidth(item, contentWidth);
            }
            crossSize = Math.max(crossSize, constrained.height() + box.getMarginVertical());
        }
        return crossSize;
    }

    private static double resolveFlexBaseMainSize(LayoutNode item, LayoutNode parent, boolean columnMainAxis, double naturalOuterMainSize) {
        if (item == null) return Math.max(0, naturalOuterMainSize);
        FlowStyle style = item.getComputedStyle();
        if (!style.hasFlexBasis || columnMainAxis && style.flexBasisLength().dependsOnPercentage()
                && Sizing.indefiniteColumnHeight(parent)) {
            return Math.max(0, naturalOuterMainSize);
        }

        Box box = Box.of(item);
        // flex-basis 的百分比基准是 flex 容器的内容盒（CSS Flexbox §7.2.3）。
        // Sizing.getScaleWidth/Height(元素) 返回的正是该元素的包含块尺寸，所以这里必须
        // 传 item 而不是 parent——传 parent 拿到的是容器的包含块（祖父），百分比会整体
        // 偏大：rewind_screen 的 .tree-card 里 flex:1 0 100% 的 .tree-meta 因此按
        // 1068px（.tree-chart 宽）而不是 310px（卡片内容宽）排版。
        double percentBasis = columnMainAxis ? Sizing.getScaleHeight(item) : Sizing.getScaleWidth(item);
        Double resolved = style.flexBasisLength().resolve(percentBasis);
        // flex-basis: content（及任何不可解析关键字）按规范取内容尺寸——
        // 与 auto 一样落回自然尺寸，不能塌缩成 0（仅盒装饰尺寸）。
        if (resolved == null) return Math.max(0, naturalOuterMainSize);
        double outer = box.isBorderBox()
                ? resolved
                : resolved + (columnMainAxis
                ? box.getBorderVertical() + box.getPaddingVertical()
                : box.getBorderHorizontal() + box.getPaddingHorizontal());
        outer += columnMainAxis ? box.getMarginVertical() : box.getMarginHorizontal();
        return Math.max(0, outer);
    }

    /**
     * 项的主轴最大外尺寸（含 margin），无显式 max 时返回 +∞。
     * 口径与 Sizing.clampContentExtent 一致：max-width/max-height 一律按
     * border-box 总量解释（不看 box-sizing）——这是引擎 used size 的既有语义，
     * 分配层沿用同一解释可避免"分配按 content-box、事后钳按 border-box"
     * 造成的双钳缝隙。max-content 等未支持关键字按无上限处理。
     */
    private static double resolveMaxMainSize(LayoutNode item, boolean columnMainAxis) {
        if (item == null) return Double.POSITIVE_INFINITY;
        FlowStyle style = item.getComputedStyle();
        Dimension maxLength = columnMainAxis ? style.maxHeightLength() : style.maxWidthLength();
        Double parsedMax = maxLength.numberValue();
        if (parsedMax == null) return Double.POSITIVE_INFINITY;
        if (columnMainAxis && maxLength.dependsOnPercentage() && Sizing.indefiniteColumnHeight(item.parent())) {
            return Double.POSITIVE_INFINITY;
        }
        double basis = columnMainAxis ? Sizing.getScaleHeight(item) : Sizing.getScaleWidth(item);
        double resolved = maxLength.resolveOr(parsedMax, basis);
        Box box = Box.of(item);
        if (!item.usesOuterSizeLimits()) {
            resolved += columnMainAxis ? box.getPaddingVertical() + box.getBorderVertical()
                    : box.getPaddingHorizontal() + box.getBorderHorizontal();
        }
        double total = resolved + (columnMainAxis ? box.getMarginVertical() : box.getMarginHorizontal());
        return Math.max(0, total);
    }

    private static double resolveMinMainSize(LayoutNode item, boolean columnMainAxis, double naturalOuterMainSize) {
        if (item == null) return Math.max(0, naturalOuterMainSize);

        FlowStyle style = item.getComputedStyle();
        Dimension minLength = columnMainAxis ? style.minHeightLength() : style.minWidthLength();
        Double parsedMin = minLength.numberValue();
        if (parsedMin == null || columnMainAxis && minLength.dependsOnPercentage()
                && Sizing.indefiniteColumnHeight(item.parent())) {
            Box box = Box.of(item);
            LayoutNode parent = item.parent();
            boolean contentMinimum = columnMainAxis ? style.style.automaticMinHeight() || style.overflowY() == Overflow.CLIP
                    : style.overflowX() == Overflow.VISIBLE || style.overflowX() == Overflow.CLIP;
            // Bound hosts use an explicit flex basis as the minimum for a column item.
            if (columnMainAxis && contentMinimum && item.hasLayoutSource() && style.hasFlexBasis
                    && !item.children().isEmpty()) return Math.max(0, naturalOuterMainSize);
            if (contentMinimum && item.hasIntrinsicSize() && style.aspectRatio != null && style.aspectRatio > 0) {
                return replacedMinimum(item, columnMainAxis);
            }
            boolean frozenBasis = style.hasFlexBasis && resolveFlexGrow(item) == 0 && resolveFlexShrink(item) == 0
                    && flexWraps(of(parent)) && !Sizing.hasDefiniteAutoResolvedWidth(parent);
            if (!frozenBasis && contentMinimum && !item.children().isEmpty() && "block".equals(style.display)) {
                Dimension preferred = columnMainAxis ? style.height : style.width;
                double margin = columnMainAxis ? box.getMarginVertical() : box.getMarginHorizontal();
                double limit = resolveMaxMainSize(item, columnMainAxis);
                if (preferred.auto()) {
                    double size = columnMainAxis ? Sizing.natural(item).height() : Sizing.minContent(item).width();
                    return Math.min(limit, size + margin);
                }
                double decoration = columnMainAxis ? box.getBorderVertical() + box.getPaddingVertical()
                        : box.getBorderHorizontal() + box.getPaddingHorizontal();
                Size content = Sizing.flexContentContribution(item, columnMainAxis);
                double contribution = (columnMainAxis ? content.height() : content.width()) + decoration;
                double basis = columnMainAxis ? Sizing.getScaleHeight(item) : Sizing.getScaleWidth(item);
                double specified = preferred.resolveOr(Double.POSITIVE_INFINITY, basis) + (style.isBorderBox() ? 0 : decoration);
                return Math.min(limit, Math.min(specified, contribution) + margin);
            }
            if (columnMainAxis && contentMinimum && style.isGridDisplay()) {
                return Sizing.natural(item).height() + box.getMarginVertical();
            }
            if (columnMainAxis && contentMinimum
                    && (!item.children().isEmpty() || item.hasIntrinsicSize() || !item.textContent().isEmpty())) {
                return Math.max(0, naturalOuterMainSize);
            }
            if (item.children().isEmpty() && !item.hasIntrinsicSize() && item.textContent().isEmpty()) {
                return columnMainAxis ? box.getBorderVertical() + box.getPaddingVertical() + box.getMarginVertical()
                        : box.getBorderHorizontal() + box.getPaddingHorizontal() + box.getMarginHorizontal();
            }
            boolean definiteMain = parent == null || (columnMainAxis
                    ? parent.getComputedStyle().heightLength().hasNumber()
                    : Sizing.hasDefiniteAutoResolvedWidth(parent));
            boolean parentWraps = parent != null && flexWraps(FlexLayout.of(parent));
            boolean flexible = definiteMain && (resolveFlexShrink(item) > 0 || resolveFlexGrow(item) > 0
                    || style.hasFlexBasis);
            if (flexible && !parentWraps) {
                return Math.max(0, columnMainAxis
                        ? box.getBorderVertical() + box.getPaddingVertical() + box.getMarginVertical()
                        : box.getBorderHorizontal() + box.getPaddingHorizontal() + box.getMarginHorizontal());
            }
            return Math.max(0, naturalOuterMainSize);
        }

        double basis = columnMainAxis ? Sizing.getScaleHeight(item) : Sizing.getScaleWidth(item);
        double resolved = minLength.resolveOr(parsedMin, basis);
        Box box = Box.of(item);
        boolean borderBox = style.isBorderBox();

        double total = borderBox
                ? resolved
                : resolved + (columnMainAxis ? box.getBorderVertical() + box.getPaddingVertical()
                : box.getBorderHorizontal() + box.getPaddingHorizontal());

        total += columnMainAxis ? box.getMarginVertical() : box.getMarginHorizontal();
        return Math.max(0, total);
    }

    private static double replacedMinimum(LayoutNode item, boolean column) {
        FlowStyle style = item.getComputedStyle();
        Box box = Box.of(item);
        Size intrinsic = item.intrinsic(false);
        double crossBasis = column ? Sizing.getScaleWidth(item) : Sizing.getScaleHeight(item);
        Dimension crossLength = column ? style.width : style.height;
        double cross = crossLength.resolveOr(column ? intrinsic.width() : intrinsic.height(), crossBasis);
        LayoutNode parent = item.parent();
        if (shouldStretchCrossAxis(item, parent) && !flexWraps(of(parent))) {
            if (column && (Sizing.hasDefiniteAutoResolvedWidth(parent) || parent.size.get() != null)) {
                cross = Math.max(0, crossBasis - box.getMarginHorizontal() - box.getBorderHorizontal() - box.getPaddingHorizontal());
            } else if (!column && Sizing.resolveOwnExplicitContentHeight(parent) != null) {
                cross = Math.max(0, crossBasis - box.getMarginVertical() - box.getBorderVertical() - box.getPaddingVertical());
            }
        }
        double min = (column ? style.minWidth : style.minHeight).resolveOr(0, crossBasis);
        double max = (column ? style.maxWidth : style.maxHeight).resolveOr(Double.POSITIVE_INFINITY, crossBasis);
        double transferred = Math.max(min, Math.min(cross, max)) * (column ? 1 / style.aspectRatio : style.aspectRatio);
        double mainBasis = column ? Sizing.getScaleHeight(item) : Sizing.getScaleWidth(item);
        double preferred = (column ? style.height : style.width).resolveOr(Double.POSITIVE_INFINITY, mainBasis);
        double decoration = column ? box.getBorderVertical() + box.getPaddingVertical()
                : box.getBorderHorizontal() + box.getPaddingHorizontal();
        double main = Math.min(preferred + (style.isBorderBox() ? 0 : decoration), transferred + decoration);
        return Math.min(resolveMaxMainSize(item, column), main + (column ? box.getMarginVertical() : box.getMarginHorizontal()));
    }

    private static double boundIntrinsicRowWidth(LayoutNode parent, LayoutNode item, double contribution) {
        boolean canGrow = resolveFlexGrow(item) > 0;
        boolean canShrink = resolveFlexShrink(item) > 0;
        if (canGrow && canShrink) return contribution;
        double hypothetical = hypotheticalOuterMainSize(item, parent);
        if (!canGrow) {
            // A frozen item still contributes its content minimum to a wrapping row.
            double minimum = flexWraps(of(parent)) ? resolveMinMainSize(item, false, contribution) : 0;
            contribution = Math.min(contribution, Math.max(minimum, hypothetical));
        }
        if (!canShrink) contribution = Math.max(contribution, hypothetical);
        return contribution;
    }

    private static Size computeWrappedRowContentSize(LayoutNode element, List<LayoutNode> items, double availableWidth) {
        double rowGap = resolveRowGap(element);
        double totalHeight = 0;
        double maxWidth = 0;
        if (Sizing.isMinContentMeasurementContext()) {
            for (FlexParticipant participant : naturalRowParticipants(element, items, availableWidth)) {
                LayoutNode item = participant.element();
                double contribution = participant.size().width();
                if (item != null) {
                    Box box = Box.of(item);
                    if (!item.children().isEmpty() && item.getComputedStyle().width.hasNumber()) {
                        double minContent = Sizing.flexContentContribution(item, false).width() + box.getMarginHorizontal()
                                + box.getPaddingHorizontal() + box.getBorderHorizontal();
                        contribution = Math.max(contribution, minContent);
                    }
                    contribution = boundIntrinsicRowWidth(element, item, contribution);
                }
                maxWidth = Math.max(maxWidth, contribution);
                totalHeight += participant.size().height();
            }
            return new Size(maxWidth, totalHeight + rowGap * Math.max(0, items.size() - 1));
        }
        List<WrappedRowLine> lines = buildWrappedRowLines(element, sortItemsByOrder(items), availableWidth);
        for (int i = 0; i < lines.size(); i++) {
            WrappedRowLine line = lines.get(i);
            maxWidth = Math.max(maxWidth, line.lineWidth());
            totalHeight += line.lineHeight();
            if (i + 1 < lines.size()) {
                totalHeight += rowGap;
            }
        }

        return new Size(maxWidth, totalHeight);
    }

    /**
     * column wrap 布局（镜像 computeWrappedRowLayout 旋转 90°）：列沿主轴（垂直）
     * 装填，超高切列；列间（交叉轴，水平）由 align-content 分配，列内由
     * justify-content 垂直分配。与 row wrap 保持同款 MVP 取舍：不做列内
     * grow/shrink、单列也应用 align-content、匿名文本项不进 wrapped 布局。
     */
    private static FlexLayoutResult computeWrappedColumnLayout(LayoutNode parent, Box parentBox, List<LayoutNode> flowItems, double availableHeight) {
        IdentityHashMap<LayoutNode, Position> positions = new IdentityHashMap<>();
        double columnGap = resolveColumnGap(parent);
        FlexLayout flex = FlexLayout.of(parent);
        boolean mainReversed = flex.mainReversed;
        boolean crossReversed = flex.crossReversed;
        double availableCross = parentBox.innerSize().width();
        List<WrappedColumnLine> lines = buildWrappedColumnLines(parent, sortItemsByOrder(flowItems), availableHeight);
        if (lines.isEmpty()) return new FlexLayoutResult(positions, java.util.Collections.emptyList());

        // align-content 只对多列容器生效：列间分配交叉轴剩余空间。
        double totalLinesCross = 0;
        for (WrappedColumnLine line : lines) {
            totalLinesCross += line.columnWidth();
        }
        if (lines.size() > 1) {
            totalLinesCross += columnGap * (lines.size() - 1);
        }
        AlignContentOffset alignOffset = computeAlignContentOffset(flex, availableCross - totalLinesCross, lines.size());

        double cursorX = alignOffset.offsetStart;
        for (int i = 0; i < lines.size(); i++) {
            WrappedColumnLine line = lines.get(i);
            double columnWidth = line.columnWidth() + alignOffset.extraPerLine;
            double used = line.rowGap() * (line.items().size() - 1);
            int margins = 0;
            for (LayoutNode item : line.items()) {
                used += Sizing.box(item).height();
                Box box = Box.of(item);
                if (box.isMarginAuto("top")) margins++;
                if (box.isMarginAuto("bottom")) margins++;
            }
            double freeSpace = Math.max(0, Math.min(availableHeight, wrappedLineOwnContentHeight(parent)) - used);
            double share = margins == 0 ? 0 : freeSpace / margins;
            FlexLayoutOffset lineOffset = computeJustifyContentOffset(
                    effectiveJustifyContent(flex), share > 0 ? 0 : freeSpace, line.items().size(), 0);
            double cursorY = lineOffset.offsetStart;
            for (int index = 0; index < line.items().size(); index++) {
                LayoutNode item = line.items().get(index);
                if (Box.of(item).isMarginAuto(mainReversed ? "bottom" : "top")) cursorY += share;
                Size itemSize = Sizing.box(item);
                // 交叉轴在“列左缘在左”的坐标系内求解；column 方向 baseline 按规范
                // 退化为 flex-start，无基线组，一律按 align-items/align-self/auto margin。
                double offsetX = resolveCrossAxisOffset(item, parent, columnWidth, itemSize.width());
                double logicalX = cursorX + offsetX;
                double physicalX = parentBox.offset("left") + (crossReversed
                        // wrap-reverse：整列连同列内对齐一起在容器交叉轴内镜像。
                        ? availableCross - itemSize.width() - logicalX
                        : logicalX);
                double physicalY = parentBox.offset("top") + cursorY;
                if (mainReversed) {
                    // column-reverse：列内主轴位置镜像（justify-content 随列翻转）。
                    physicalY = parentBox.offset("top") + availableHeight - itemSize.height() - cursorY;
                }
                positions.put(item, new Position(physicalX, physicalY));
                cursorY += itemSize.height();
                if (Box.of(item).isMarginAuto(mainReversed ? "top" : "bottom")) cursorY += share;
                if (index + 1 < line.items().size()) {
                    cursorY += line.rowGap() + lineOffset.offsetInterval;
                }
            }
            cursorX += columnWidth + columnGap + (i + 1 < lines.size() ? alignOffset.offsetInterval : 0);
        }
        return new FlexLayoutResult(positions, java.util.Collections.emptyList());
    }

    private static Size computeWrappedColumnContentSize(LayoutNode element, List<LayoutNode> items, double availableHeight) {
        double columnGap = resolveColumnGap(element);
        double totalWidth = 0;
        double maxHeight = 0;
        List<WrappedColumnLine> lines = buildWrappedColumnLines(element, sortItemsByOrder(items), availableHeight);
        for (int i = 0; i < lines.size(); i++) {
            WrappedColumnLine line = lines.get(i);
            totalWidth += line.columnWidth();
            maxHeight = Math.max(maxHeight, line.lineHeight());
            if (i + 1 < lines.size()) {
                totalWidth += columnGap;
            }
        }
        return new Size(totalWidth, maxHeight);
    }

    // An inset-sized column has a definite main size even with height:auto.
    // Group by hypothetical heights before distributing each column's free space.
    @SuppressWarnings("unchecked")
    private static Map<LayoutNode, Size> columnAllocation(LayoutNode parent, Size available) {
        Object cached = LayoutMeasureCache.getObject(LayoutMeasureCache.FLEX_COLUMNS, parent,
                available.width(), available.height(), false);
        if (cached != null) return (Map<LayoutNode, Size>) cached;
        FlexLayout flex = of(parent);
        List<LayoutNode> items = sortItemsByOrder(getFlowItems(parent.children()));
        List<WrappedColumnLine> lines = buildWrappedColumnLines(parent, items, available.height());
        double free = available.width() - resolveColumnGap(parent) * Math.max(0, lines.size() - 1);
        for (WrappedColumnLine line : lines) free -= line.columnWidth();
        double stretch = computeAlignContentOffset(flex, free, lines.size()).extraPerLine;
        Map<LayoutNode, Size> sizes = new IdentityHashMap<>();
        for (WrappedColumnLine line : lines) {
            double[] heights = computeAssignedMainSizes(parent, line.items(), available.height(), flex);
            for (int i = 0; i < heights.length; i++)
                sizes.put(line.items().get(i), new Size(line.columnWidth() + stretch, heights[i]));
        }
        LayoutMeasureCache.putObject(LayoutMeasureCache.FLEX_COLUMNS, parent,
                available.width(), available.height(), false, sizes);
        return sizes;
    }

    private static List<WrappedColumnLine> buildWrappedColumnLines(LayoutNode parent, List<LayoutNode> items, double availableHeight) {
        ArrayList<WrappedColumnLine> lines = new ArrayList<>();
        if (parent == null || items == null || items.isEmpty()) return lines;

        FlowStyle style = parent.getComputedStyle();
        double rowGap = style.inlineAxis(false) ? Math.max(0, style.columnGap.resolveOr(0, availableHeight))
                : resolveRowGap(parent);
        ArrayList<LayoutNode> currentItems = new ArrayList<>();
        double lineHeight = 0;

        for (LayoutNode item : items) {
            double itemHeight = hypotheticalOuterMainSize(item, parent);
            double nextHeight = currentItems.isEmpty() ? itemHeight : lineHeight + rowGap + itemHeight;

            if (!currentItems.isEmpty() && availableHeight > 0 && nextHeight > availableHeight) {
                lines.add(closeWrappedColumnLine(currentItems, lineHeight, rowGap));
                currentItems.clear();
                lineHeight = 0;
                nextHeight = itemHeight;
            }

            currentItems.add(item);
            lineHeight = nextHeight;
        }

        if (!currentItems.isEmpty()) {
            lines.add(closeWrappedColumnLine(currentItems, lineHeight, rowGap));
        }
        return lines;
    }

    /**
     * 列的交叉轴尺寸 = 列内最大项宽。column 方向 baseline 按规范退化为
     * flex-start（项的 inline 轴与交叉轴平行），不需要基线组。
     */
    private static WrappedColumnLine closeWrappedColumnLine(List<LayoutNode> items, double lineHeight, double rowGap) {
        double columnWidth = 0;
        for (LayoutNode item : items) {
            double width = Sizing.natural(item).width() + Box.of(item).getMarginHorizontal();
            columnWidth = Math.max(columnWidth, width);
        }
        return new WrappedColumnLine(new ArrayList<>(items), lineHeight, columnWidth, rowGap);
    }

    /**
     * column wrap 容器的主轴可用高度。与 resolveWrappedRowAvailableWidth 的关键
     * 不对称：height auto 时返回 0（不换行）——块级盒 auto 高是内容驱动的
     * indefinite 尺寸，浏览器里 auto 高的 column wrap 容器就是单列不换行，
     * 不能像宽度那样回落 containing block。
     */
    private static double resolveWrappedColumnAvailableHeight(LayoutNode parent) {
        if (parent == null) return 0;
        if (parent.size.get() != null && !Sizing.isNaturalMeasurementContext()
                && !Sizing.indefiniteColumnHeight(parent))
            return Box.of(parent).innerSize().height();

        FlowStyle style = parent.getComputedStyle();
        Box box = Box.of(parent);
        Dimension heightLength = style.heightLength();
        Double declaredHeight = heightLength.numberValue();
        if (declaredHeight == null) return Sizing.innerHeight(parent, style.maxHeight.resolveOr(0, Sizing.getScaleHeight(parent)));
        // 百分比高度在父高非 definite 时不可解析，同样视为 auto（不换行）。
        if (heightLength.isPercent()) {
            LayoutNode grandParent = parent.parent();
            if (grandParent == null || !grandParent.getComputedStyle().heightLength().hasNumber()) {
                return 0;
            }
        }
        double resolvedHeight = heightLength.resolveOr(declaredHeight, Sizing.getScaleHeight(parent));
        if (box.isBorderBox()) {
            resolvedHeight -= box.getBorderVertical() + box.getPaddingVertical();
        }
        return Sizing.innerHeight(parent, resolvedHeight);
    }

    private static List<WrappedRowLine> buildWrappedRowLines(LayoutNode parent, List<LayoutNode> items) {
        return buildWrappedRowLines(parent, items, resolveWrappedRowAvailableWidth(parent));
    }

    /**
     * 项在主轴上的外部 hypothetical main size（CSS Flexbox §9.2.3）：
     * flex base size 按 min/max 钳制（冲突时 min 胜出），含 margin。
     * 与 {@link #computeAssignedMainSizes} 里分配用的口径保持一致。
     */
    private static double hypotheticalOuterMainSize(LayoutNode item, LayoutNode parent) {
        if (item == null) return 0;
        FlexLayout flex = parent == null ? FlexLayout.of(item) : FlexLayout.of(parent);
        boolean columnMainAxis = flex.flexDirection.contains("column");
        Box box = Box.of(item);
        Size naturalElementSize = measureNaturalFlexItem(parent, item, flex);
        double naturalOuter = columnMainAxis
                ? naturalElementSize.height() + box.getMarginVertical()
                : naturalElementSize.width() + box.getMarginHorizontal();
        double base = resolveFlexBaseMainSize(item, parent, columnMainAxis, naturalOuter);
        double min = resolveMinMainSize(item, columnMainAxis, base);
        double max = resolveMaxMainSize(item, columnMainAxis);
        return Math.max(min, Math.min(max, base));
    }

    private static List<FlexParticipant> naturalRowParticipants(LayoutNode parent, List<LayoutNode> items, double width) {
        ArrayList<FlexParticipant> participants = new ArrayList<>();
        boolean hasText = false;
        for (Object node : parent.inlineChildren()) {
            if (node instanceof LayoutNode) {
                LayoutNode item = (LayoutNode) node;
                int index = indexOfIdentity(items, item);
                if (index < 0) continue;
                Box box = Box.of(item);
                Size size = Sizing.natural(item);
                participants.add(new FlexParticipant(item, null,
                        new Size(size.width() + box.getMarginHorizontal(), size.height() + box.getMarginVertical()), index, null));
            } else if (node instanceof InlineRun) {
                InlineRun textNode = (InlineRun) node;
                FlexParticipant text = buildDirectTextParticipant(parent, textNode.getTextContent(), width);
                if (text != null) {
                    participants.add(text);
                    hasText = true;
                }
            }
        }
        if (!hasText && parent.textContent() != null && !InlineContent.blank(parent.textContent())) {
            FlexParticipant text = buildDirectTextParticipant(parent, parent.textContent(), width);
            if (text != null) participants.add(text);
        }
        return sortParticipantsByOrder(participants);
    }

    private static List<WrappedRowLine> buildWrappedRowLines(LayoutNode parent, List<LayoutNode> items, double availableWidth) {
        ArrayList<WrappedRowLine> lines = new ArrayList<>();
        if (parent == null || items == null) return lines;
        double columnGap = resolveColumnGap(parent);
        ArrayList<FlexParticipant> currentItems = new ArrayList<>();
        double lineWidth = 0;
        for (FlexParticipant participant : naturalRowParticipants(parent, items, availableWidth)) {
            double itemWidth = participant.element() == null ? participant.size().width()
                    : hypotheticalOuterMainSize(participant.element(), parent);
            double nextWidth = currentItems.isEmpty() ? itemWidth : lineWidth + columnGap + itemWidth;
            if (!currentItems.isEmpty() && availableWidth > 0 && nextWidth > availableWidth) {
                lines.add(closeWrappedRowLine(parent, currentItems, lineWidth, columnGap));
                currentItems.clear();
                nextWidth = itemWidth;
            }
            currentItems.add(participant);
            lineWidth = nextWidth;
        }
        if (!currentItems.isEmpty()) lines.add(closeWrappedRowLine(parent, currentItems, lineWidth, columnGap));
        return lines;
    }

    private static WrappedRowLine closeWrappedRowLine(LayoutNode parent, List<FlexParticipant> participants, double lineWidth, double columnGap) {
        double maxAscent = 0, maxDescent = 0, maxOther = 0;
        boolean hasBaselineGroup = false;
        ArrayList<LayoutNode> items = new ArrayList<>();
        FlexLayout flex = FlexLayout.of(parent);
        for (FlexParticipant participant : participants) {
            LayoutNode item = participant.element();
            if (item != null) items.add(item);
            double height = participant.size().height();
            boolean baseline = item == null ? isBaselineKeyword(flex.alignItems.value)
                    : isBaselineAlignedItem(item, parent) && !hasCrossAxisAutoMargin(item, false);
            if (baseline) {
                hasBaselineGroup = true;
                double ascent = baselineFromCrossStart(participant);
                maxAscent = Math.max(maxAscent, Math.max(0, ascent));
                maxDescent = Math.max(maxDescent, Math.max(0, height - ascent));
            } else {
                maxOther = Math.max(maxOther, height);
            }
        }
        return new WrappedRowLine(new ArrayList<>(items), new ArrayList<>(participants), lineWidth,
                Math.max(maxOther, maxAscent + maxDescent), columnGap, hasBaselineGroup, maxAscent);
    }

    /**
     * computed align-self（auto/unset 继承容器 align-items）是否为 baseline。
     */
    private static boolean isBaselineAlignedItem(LayoutNode item, LayoutNode parent) {
        if (item == null || parent == null) return false;
        return isBaselineKeyword(resolveCrossAxisAlignValue(item, parent));
    }

    /**
     * flexbox 场景下 `first baseline`/`last baseline` 与 `baseline` 等价
     * （CSS Align §6.7：单行内容的首末基线相同；flex 项不区分首末）。
     */
    private static boolean isBaselineKeyword(String align) {
        if (align == null) return false;
        String value = align.trim().toLowerCase(Locale.ROOT);
        return "baseline".equals(value) || "first baseline".equals(value) || "last baseline".equals(value);
    }

    /**
     * 换行容器的自身内容盒宽度；容器宽度未知时返回 {@link Double#POSITIVE_INFINITY}。
     *
     * <p>width:auto 的换行容器可能是被父级 flex/grid 收缩到内容宽度的项（例如 .hud-bar
     * 是 .page-head 的 flex 项）。那时"包含块宽度"远大于容器本身，行内 justify-content
     * 会按它算剩余空间，把整行子项推到容器之外。这里按容器自身内容宽度收紧。</p>
     */
    private static double wrappedLineOwnContentWidth(LayoutNode parent) {
        if (parent == null) return Double.POSITIVE_INFINITY;
        Size ownSize = parent.size.get();
        if (ownSize == null || ownSize.width() <= 0) return Double.POSITIVE_INFINITY;
        return Math.max(0, Box.of(parent).innerSize().width());
    }

    private static double wrappedLineOwnContentHeight(LayoutNode parent) {
        if (parent == null) return Double.POSITIVE_INFINITY;
        Size ownSize = parent.size.get();
        if (ownSize == null || ownSize.height() <= 0) return Double.POSITIVE_INFINITY;
        return Math.max(0, Box.of(parent).innerSize().height());
    }

    private static double resolveWrappedRowAvailableWidth(LayoutNode parent) {
        if (parent == null) return 0;
        if (parent.size.get() != null && !Sizing.isNaturalMeasurementContext()) return Box.of(parent).innerSize().width();

        FlowStyle style = parent.getComputedStyle();
        Box box = Box.of(parent);
        Dimension widthLength = style.widthLength();
        Double declaredWidth = widthLength.numberValue();
        if (declaredWidth != null) {
            double resolvedWidth = widthLength.resolveOr(declaredWidth, Sizing.getScaleWidth(parent));
            if (box.isBorderBox()) {
                resolvedWidth -= box.getBorderHorizontal() + box.getPaddingHorizontal();
            }
            return Sizing.innerWidth(parent, resolvedWidth);
        }

        Double assigned = Sizing.getNaturalContentWidthConstraint(parent);
        if (assigned != null) return Sizing.innerWidth(parent, assigned);
        if ("inline-flex".equalsIgnoreCase(style.display) || Sizing.isNaturalMeasurementContext()
                && !Sizing.fillsAvailableBlockWidth(parent)) {
            return Double.POSITIVE_INFINITY;
        }

        double containingBlockWidth = Sizing.getScaleWidth(parent);
        double autoContentWidth = containingBlockWidth
                - box.getMarginHorizontal()
                - box.getBorderHorizontal()
                - box.getPaddingHorizontal();
        return Sizing.innerWidth(parent, Math.min(autoContentWidth, style.maxWidth.resolveOr(autoContentWidth, containingBlockWidth)));
    }

    private static double naturalWidthCacheKey(LayoutNode element, boolean natural) {
        if (!natural) return Double.NaN;
        Double width = Sizing.getNaturalMeasurementWidthContext(element);
        return width == null ? Double.NaN : width;
    }

    private static double resolveWrappedRowCrossAxisOffset(LayoutNode child, double lineHeight, double itemHeight, LayoutNode parent) {
        if (child == null || parent == null) return 0;
        return resolveCrossAxisOffset(child, parent, lineHeight, itemHeight);
    }

    public static String resolveCrossAxisAlignValue(LayoutNode child, LayoutNode parent) {
        if (parent == null) return "stretch";
        FlexLayout flex = FlexLayout.of(parent);
        if (child == null) return flex.alignItems.value;
        FlowStyle childStyle = child.getComputedStyle();
        String alignSelf = childStyle.alignSelf == null ? "auto" : childStyle.alignSelf.trim().toLowerCase();
        return ("unset".equals(alignSelf) || "auto".equals(alignSelf)) ? flex.alignItems.value : alignSelf;
    }

    private static double resolveColumnGap(LayoutNode parent) {
        return resolveGap(parent, false);
    }

    private static double resolveRowGap(LayoutNode parent) {
        return resolveGap(parent, true);
    }

    private static double resolveGap(LayoutNode parent, boolean rowAxis) {
        if (parent == null) return 0;
        FlowStyle style = parent.getComputedStyle();
        Dimension raw = style.inlineAxis(!rowAxis) ? style.columnGap : style.rowGap;
        double basis = 0;
        if (raw.dependsOnPercentage()) {
            // Only an inline-axis gap can use the final auto height as its basis.
            if (rowAxis && style.inlineAxis(false) && !Sizing.isNaturalMeasurementContext() && parent.size.get() != null) {
                basis = Box.of(parent).innerSize().height();
            } else if (rowAxis) {
                Double height = Sizing.resolveOwnExplicitContentHeight(parent);
                if (height != null) basis = height;
            } else if (style.widthLength().hasNumber() || Sizing.fillsAvailableBlockWidth(parent)) {
                basis = resolveWrappedRowAvailableWidth(parent);
            }
        }
        return Math.max(0, Sizing.resolveLength(raw, basis, 0));
    }

    private static double resolveCrossOffset(FlexLayout flex, double availableCross, double usedCross) {
        return alignmentOffset(flex.alignItems.value(), availableCross - usedCross);
    }

    private static double resolveCrossAxisOffset(LayoutNode child, LayoutNode parent,
                                                 double availableCross, double usedCross) {
        if (child == null || parent == null) return 0;
        FlexLayout flex = FlexLayout.of(parent);
        Box box = Box.of(child);
        boolean column = flex.flexDirection.contains("column");
        boolean beforeAuto = box.isMarginAuto(column ? "left" : "top");
        boolean afterAuto = box.isMarginAuto(column ? "right" : "bottom");
        double freeSpace = availableCross - usedCross;
        if (beforeAuto || afterAuto) {
            if (freeSpace <= 0) return 0;
            if (beforeAuto && afterAuto) return freeSpace / 2;
            return beforeAuto != flex.crossReversed ? freeSpace : 0;
        }
        return alignmentOffset(resolveCrossAxisAlignValue(child, parent), freeSpace);
    }

    private static String alignmentKeyword(String raw, double freeSpace) {
        if (raw.startsWith("safe ") && freeSpace < 0) return "start";
        return raw.startsWith("safe ") || raw.startsWith("unsafe ") ? raw.substring(raw.indexOf(' ') + 1) : raw;
    }

    private static double alignmentOffset(String raw, double freeSpace) {
        switch (Align.normalize(alignmentKeyword(raw, freeSpace), Align.STRETCH)) {
            case CENTER:
                return freeSpace / 2;
            case END:
                return freeSpace;
            default:
                return 0;
        }
    }

    /**
     * 基线共享组成员判定（CSS Flexbox §8.4）：只有 computed align-self 为
     * baseline 的项参与基线对齐——即项自身 align-self 为 baseline，或未声明时
     * 继承容器 align-items: baseline。匿名文本项没有 align-self，跟随容器。
     */
    private static boolean participatesInBaselineGroup(FlexParticipant participant, FlexLayout flex) {
        boolean containerBaseline = flex != null && isBaselineKeyword(flex.alignItems.value);
        LayoutNode element = participant == null ? null : participant.element();
        if (element == null) return containerBaseline;
        String alignSelf = element.getComputedStyle().alignSelf;
        if (alignSelf != null) {
            String value = alignSelf.trim();
            if (!value.isEmpty() && !"auto".equalsIgnoreCase(value) && !"unset".equalsIgnoreCase(value)) {
                return isBaselineKeyword(value);
            }
        }
        return containerBaseline;
    }

    private static List<FlexParticipant> baselineGroupOf(List<FlexParticipant> participants, FlexLayout flex) {
        ArrayList<FlexParticipant> group = new ArrayList<>();
        if (participants == null) return group;
        for (FlexParticipant participant : participants) {
            if (participatesInBaselineGroup(participant, flex)) group.add(participant);
        }
        return group;
    }

    /**
     * 组的基线尺寸模型：ascent = 距 cross-start 最远的基线，descent = 距
     * cross-end 最远的部分，组占用 = ascent + descent。该和恒不小于组内最大项高。
     */
    private static BaselineMetrics computeBaselineMetrics(List<FlexParticipant> participants, boolean column) {
        double maxAscent = 0;
        double maxDescent = 0;
        if (participants == null) return new BaselineMetrics(0, 0);
        for (FlexParticipant participant : participants) {
            double baseline = baselineFromCrossStart(participant);
            double height = column ? participant.size().width() : participant.size().height();
            maxAscent = Math.max(maxAscent, Math.max(0, baseline));
            maxDescent = Math.max(maxDescent, Math.max(0, height - baseline));
        }
        return new BaselineMetrics(maxAscent, maxDescent);
    }

    /**
     * 项基线到其 cross-start 边（含外边距）的距离。没有可判定基线的项
     * （空元素、图片等）使用 margin-box 底边，即基线 = 项高。
     */
    private static double baselineFromCrossStart(FlexParticipant participant) {
        if (participant == null) return 0;
        if (participant.element() != null) {
            LayoutNode element = participant.element();
            LayoutNode parent = element.parent();
            FlowStyle style = parent.getComputedStyle();
            boolean horizontal = style.inlineAxis(true);
            boolean last = "last baseline".equals(style.alignItems);
            Box box = Box.of(element);
            Size size = new Size(participant.size().width() - box.getMarginHorizontal(),
                    participant.size().height() - box.getMarginVertical());
            double start = horizontal ? box.getMarginTop() : style.reversedAxis(true) ? box.getMarginRight() : box.getMarginLeft();
            return start + Layout.baseline(element, size, last, horizontal);
        }
        InlineContent text = participant.text();
        return text == null ? 0 : text.baseline();
    }

    public static double baseline(LayoutNode parent, Size size, boolean last) {
        FlowStyle style = parent.getComputedStyle();
        boolean horizontal = style.inlineAxis(true);
        boolean row = style.flexDirection.startsWith("row");
        boolean reverse = style.flexDirection.endsWith("reverse");
        boolean reverseLines = "wrap-reverse".equals(style.flexWrap);
        double extent = horizontal ? size.height() : size.width();
        Box box = Box.of(parent);
        boolean rl = !horizontal && style.reversedAxis(true);
        double start = box.offset(horizontal ? "top" : rl ? "right" : "left");
        double end = extent - box.offset(horizontal ? "bottom" : rl ? "left" : "right");
        List<LayoutNode> items = sortItemsByOrder(getFlowItems(parent.children()));
        if (items.isEmpty()) return horizontal ? extent : extent / 2;
        double lineSize = end - start;
        if (flexWraps(of(parent))) {
            boolean finalLine = last ^ reverseLines;
            if (horizontal == row) {
                double width = size.width() - box.getBorderHorizontal() - box.getPaddingHorizontal();
                List<WrappedRowLine> lines = buildWrappedRowLines(parent, items, width);
                WrappedRowLine line = lines.get(finalLine ? lines.size() - 1 : 0);
                items = line.items();
                lineSize = row ? line.lineHeight() : line.lineWidth();
            } else {
                double height = size.height() - box.getBorderVertical() - box.getPaddingVertical();
                List<WrappedColumnLine> lines = buildWrappedColumnLines(parent, items, height);
                WrappedColumnLine line = lines.get(finalLine ? lines.size() - 1 : 0);
                items = line.items();
                lineSize = row ? line.columnWidth() : line.lineHeight();
            }
            if (row ? last : reverse) start = end - lineSize;
        }
        if (items.isEmpty()) return horizontal ? extent : extent / 2;
        LayoutNode chosen = items.get(last ^ reverse ? items.size() - 1 : 0);
        if (row) {
            for (LayoutNode child : items) {
                if (isBaselineAlignedItem(child, parent) && !hasCrossAxisAutoMargin(child, !horizontal)) {
                    chosen = child;
                    break;
                }
            }
        }
        Size natural = Sizing.natural(chosen);
        Box child = Box.of(chosen);
        double block = horizontal ? natural.height() : natural.width();
        double margin = horizontal ? child.getMarginTop() : rl ? child.getMarginRight() : child.getMarginLeft();
        double outer = block + (horizontal ? child.getMarginVertical() : child.getMarginHorizontal());
        if (!row && last) start += lineSize - outer;
        if (row && !shouldStretchCrossAxis(chosen, parent)) {
            double offset = resolveCrossAxisOffset(chosen, parent, lineSize, outer);
            if ("last baseline".equals(resolveCrossAxisAlignValue(chosen, parent))) offset = lineSize - outer;
            start += reverseLines ? lineSize - outer - offset : offset;
        }
        return start + margin + Layout.baseline(chosen, natural, last, horizontal);
    }

    private static boolean hasCrossAxisAutoMargin(LayoutNode child, boolean columnMainAxis) {
        if (child == null) return false;
        Box box = Box.of(child);
        return columnMainAxis
                ? box.isMarginAuto("left") || box.isMarginAuto("right")
                : box.isMarginAuto("top") || box.isMarginAuto("bottom");
    }

    /**
     * 主轴尺寸是否由内容决定：width/height 为 auto，且（行主轴）不撑满包含块。
     * 这种容器的大小就等于子项之和，不存在可分派的正剩余空间。
     */
    private static boolean isShrinkToFitMainAxis(LayoutNode parent, boolean columnAxis) {
        if (parent == null) return false;
        LayoutConstraints constraints = parent.constraints();
        if (constraints != null && (columnAxis ? constraints.heightMode() : constraints.widthMode()) == MeasureMode.EXACTLY)
            return false;
        FlowStyle style = parent.getComputedStyle();
        Dimension mainAxisLength = columnAxis ? style.heightLength() : style.widthLength();
        if (mainAxisLength.resolve(0) != null) return false;
        Dimension minimum = columnAxis ? style.minHeight : style.minWidth;
        if (minimum.hasNumber() && minimum.numberValue() > 0) return false;
        // 主轴尺寸由两侧 inset 解析出来的绝对/固定定位容器（position:fixed;inset:0）同样是确定值，
        // 剩余空间可以分配：justify-content 必须生效。
        if (Sizing.hasInsetResolvedSize(parent, !columnAxis)) return false;
        if (parent.size.get() != null && !Sizing.isNaturalMeasurementContext()
                && (flexWraps(of(parent)) || !columnAxis && FloatFlow.floats(parent))) return false;
        // 父级是 flex/grid 时，本容器的主轴尺寸由父级分配（交叉轴拉伸、flex 分配或网格轨道），
        // 已用尺寸就是那个确定值——它当然可能有剩余空间，不能当成内容自适应。
        LayoutNode hosting = parent.parent();
        if (hosting != null) {
            FlowStyle hostingStyle = hosting.getComputedStyle();
            if (hostingStyle.isFlexDisplay() || hostingStyle.isGridDisplay()) return false;
        }
        return columnAxis || !Sizing.fillsAvailableBlockWidth(parent);
    }

    private static double resolveMainAxisAutoMarginShare(List<FlexParticipant> participants, boolean columnMainAxis, double freeSpace) {
        if (participants == null || participants.isEmpty() || freeSpace <= 0) return 0;
        int autoMarginCount = 0;
        for (FlexParticipant participant : participants) {
            autoMarginCount += countMainAxisAutoMargins(participant, columnMainAxis);
        }
        return autoMarginCount <= 0 ? 0 : freeSpace / autoMarginCount;
    }

    private static int countMainAxisAutoMargins(FlexParticipant participant, boolean columnMainAxis) {
        LayoutNode element = participant == null ? null : participant.element();
        if (element == null) return 0;
        Box box = Box.of(element);
        int count = 0;
        if (box.isMarginAuto(columnMainAxis ? "top" : "left")) count++;
        if (box.isMarginAuto(columnMainAxis ? "bottom" : "right")) count++;
        return count;
    }

    private static double mainAxisAutoMarginBefore(FlexParticipant participant, boolean columnMainAxis, double autoMarginShare) {
        if (autoMarginShare <= 0 || participant == null || participant.element() == null) return 0;
        Box box = Box.of(participant.element());
        boolean reversed = of(participant.element().parent()).mainReversed;
        return box.isMarginAuto(columnMainAxis ? reversed ? "bottom" : "top" : reversed ? "right" : "left") ? autoMarginShare : 0;
    }

    private static double mainAxisAutoMarginAfter(FlexParticipant participant, boolean columnMainAxis, double autoMarginShare) {
        if (autoMarginShare <= 0 || participant == null || participant.element() == null) return 0;
        Box box = Box.of(participant.element());
        boolean reversed = of(participant.element().parent()).mainReversed;
        return box.isMarginAuto(columnMainAxis ? reversed ? "top" : "bottom" : reversed ? "left" : "right") ? autoMarginShare : 0;
    }

    private static double participantMainSize(FlexParticipant participant, double[] itemMainSizes, boolean columnMainAxis) {
        if (participant == null) return 0;
        LayoutNode element = participant.element();
        if (element == null) return participant.mainSize(columnMainAxis);
        int index = participant.itemIndex();
        if (index < 0 || index >= itemMainSizes.length) return participant.mainSize(columnMainAxis);
        return itemMainSizes[index];
    }

    private static int indexOfIdentity(List<LayoutNode> items, LayoutNode target) {
        if (items == null || target == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) == target) return i;
        }
        return -1;
    }

    private static List<FlexParticipant> buildParticipants(LayoutNode parent, List<LayoutNode> flowItems) {
        return buildParticipants(parent, flowItems, resolveDirectTextWrapWidth(parent));
    }

    private static List<FlexParticipant> buildParticipants(LayoutNode parent, List<LayoutNode> flowItems,
                                                           double wrapWidth) {
        ArrayList<FlexParticipant> participants = new ArrayList<>();
        if (parent == null) return participants;
        int flowIndex = 0;
        boolean hasTextParticipant = false;
        // 索引循环 + 手扫替代 stream：布局逐帧调用，for-each 迭代器与
        // stream().noneMatch 的分配在 JFR 里累计约 20MB。
        List<Object> childNodes = parent.inlineChildren();
        for (int i = 0; i < childNodes.size(); i++) {
            Object child = childNodes.get(i);
            if (child instanceof LayoutNode) {
                LayoutNode childElement = (LayoutNode) child;
                if (flowIndex >= flowItems.size() || flowItems.get(flowIndex) != childElement) continue;
                participants.add(new FlexParticipant(childElement, null, participantSize(parent, childElement), flowIndex, null));
                flowIndex++;
                continue;
            }
            if (child instanceof InlineRun) {
                InlineRun textNode = (InlineRun) child;
                FlexParticipant textParticipant = buildDirectTextParticipant(parent, textNode.getTextContent(), wrapWidth);
                if (textParticipant != null) {
                    participants.add(textParticipant);
                    hasTextParticipant = true;
                }
            }
        }
        // setTextContent stores direct text on innerText until a concrete text
        // node is needed. Generated boxes must not make that anonymous flex item
        // disappear during the host's initial intrinsic-size pass.
        if (!hasTextParticipant
                && parent.textContent() != null && !InlineContent.blank(parent.textContent())) {
            FlexParticipant textParticipant = buildDirectTextParticipant(parent, parent.textContent(), wrapWidth);
            if (textParticipant != null) participants.add(textParticipant);
        }
        return participants;
    }

    /**
     * 匿名文本项的软换行宽度推导（守卫顺序对应各调用语境）：
     * 1) 自然测量：仅 naturalAtContentWidth 的定宽测量语境返回该宽度——
     * 无约束自然测量 = max-content = 不换行（否则文本按容器宽折行、容器内容宽
     * 又被折行后文本影响，形成循环）；
     * 2) 父容器正在 resolve 自身尺寸时不换行，主轴和交叉轴测量通过 override 给定宽度；
     * 3) 其余（父已解析）按容器内容宽换行。
     * MVP 偏差：混排时文本按容器全宽换行（浏览器是 shrink 后按实际分得宽度
     * 折行）；多个匿名项各自按容器全宽折行、彼此不感知。
     */
    private static double resolveDirectTextWrapWidth(LayoutNode parent) {
        if (parent == null) return Double.POSITIVE_INFINITY;
        if (Sizing.isNaturalMeasurementContext()) {
            Double contextWidth = Sizing.getNaturalMeasurementWidthContext(parent);
            return contextWidth == null ? Double.POSITIVE_INFINITY : Sizing.innerWidth(parent, contextWidth);
        }
        if (Sizing.isResolving(parent)) return Double.POSITIVE_INFINITY;
        return Math.max(0, Box.of(parent).innerSize().width());
    }

    /**
     * 构建匿名文本参与方；空白内容返回 null。whiteSpace: nowrap 由 InlineContent.wrap 自行拦截。
     */
    private static FlexParticipant buildDirectTextParticipant(LayoutNode parent, String rawContent, double wrapWidth) {
        InlineContent text = Layout.directText(parent, rawContent);
        if (text == null) return null;
        InlineContent.WrappedText wrapped = text.wrapAtWidth(wrapWidth);
        if (wrapWidth > 0 && Double.isFinite(wrapWidth) && wrapped.lines().size() > 1) {
            // 精确贴合守卫（与上方 re-wrap FP roundoff 注释同源）：折行的逐码点
            // 累加宽与整段测量存在字距/浮点微差，shrink-to-fit 容器的可用宽又
            // 恰好等于文本 max-content 宽时会把恰好放得下的整段错折成两行。
            // max-content 宽若真的放得下（≤ wrapWidth + 容差）则保持不折行。
            InlineContent.WrappedText unwrapped = text.wrap(0);
            if (unwrapped.width() <= wrapWidth + 0.5) wrapped = unwrapped;
        }
        text.size = new Size(wrapped.width(), text.measuredHeight(wrapped));
        return new FlexParticipant(null, text, text.size, -1, wrapped);
    }

    private static Size participantSize(LayoutNode parent, LayoutNode child) {
        if (child == null) return Size.ZERO;
        if (!Sizing.isNaturalMeasurementContext() && !Sizing.isResolving(parent)) return Sizing.box(child);
        Box box = Box.of(child);
        Size naturalSize = Sizing.natural(child);
        return new Size(
                naturalSize.width() + box.getMarginHorizontal(),
                naturalSize.height() + box.getMarginVertical()
        );
    }

    /**
     * justify-content 的 start/end/left/right/normal 归一化（CSS Align §6.1/§8.2）：
     * start/end 等价 flex-start/flex-end；normal 等价 flex-start 的打包行为；
     * left/right 是物理方向——row 主轴（LTR，与 inline 轴平行）时 right→flex-end、
     * left→flex-start；column 主轴时 inline 轴与主轴不平行，二者都退化为 flex-start。
     */
    private static KeywordValue effectiveJustifyContent(FlexLayout flex) {
        String raw = flex.justifyContent.value;
        if (raw == null) return flex.justifyContent;
        boolean reversed = flex.flexDirection.contains("reverse");
        boolean horizontalInline = flex.sourceStyle.flexDirection.startsWith("row");
        switch (raw) {
            case "start": return new KeywordValue(reversed ? "flex-end" : "flex-start");
            case "end": return new KeywordValue(reversed ? "flex-start" : "flex-end");
            case "left": return new KeywordValue((horizontalInline ? flex.mainReversed : reversed) ? "flex-end" : "flex-start");
            case "right": return new KeywordValue((horizontalInline ? !flex.mainReversed : reversed) ? "flex-end" : "flex-start");
            default: return flex.justifyContent;
        }
    }

    private static FlexLayoutOffset computeJustifyContentOffset(KeywordValue justifyContent,
                                                                double offsetTotal, int siblingsCount, int index) {
        justifyContent = new KeywordValue(alignmentKeyword(justifyContent.value, offsetTotal));
        double offsetStart = 0, offsetInterval = 0;
        if (offsetTotal < 0
                && (justifyContent.is("space-around")
                || justifyContent.is("space-evenly")
                || justifyContent.is("space-between"))) {
            return new FlexLayoutOffset(0, 0);
        }

        if (justifyContent.is("center")) {
            offsetStart = offsetTotal / 2;
        } else if (justifyContent.is("flex-end")) {
            offsetStart = offsetTotal;
        } else if (justifyContent.is("space-around")) {
            offsetStart = (offsetTotal / siblingsCount) / 2;
            offsetInterval = offsetTotal / siblingsCount;
        } else if (justifyContent.is("space-evenly")) {
            offsetStart = offsetTotal / (siblingsCount + 1);
            offsetInterval = offsetStart;
        } else if (justifyContent.is("space-between")) {
            offsetStart = 0;
            offsetInterval = offsetTotal / Math.max(1, siblingsCount - 1);
        }

        return new FlexLayoutOffset(offsetStart, offsetInterval);
    }

    /**
     * align-content 的交叉轴分配，语义镜像 computeJustifyContentOffset。
     * freeCross<=0 时按 flex-start 处理（无剩余空间可分配）；stretch 把剩余
     * 空间均分给每行的行高。
     */
    private static AlignContentOffset computeAlignContentOffset(FlexLayout flex, double freeCross, int lineCount) {
        KeywordValue alignContent = new KeywordValue(alignmentKeyword(flex.alignContent.value, freeCross));
        double offsetStart = 0, offsetInterval = 0, extraPerLine = 0;
        int count = Math.max(1, lineCount);
        if (alignContent.is("center")) {
            offsetStart = freeCross / 2;
        } else if (alignContent.is("flex-end") || alignContent.is(flex.flexWrap.is("wrap-reverse") ? "start" : "end")) {
            offsetStart = freeCross;
        } else if (freeCross <= 0) {
            return new AlignContentOffset(0, 0, 0);
        } else if (alignContent.is("space-around")) {
            offsetStart = (freeCross / count) / 2;
            offsetInterval = freeCross / count;
        } else if (alignContent.is("space-evenly")) {
            offsetStart = freeCross / (count + 1);
            offsetInterval = offsetStart;
        } else if (alignContent.is("space-between")) {
            offsetStart = 0;
            offsetInterval = freeCross / Math.max(1, count - 1);
        } else if (alignContent.is("stretch") || alignContent.is("normal")) {
            // CSS Flexbox §8.3：flex 容器的 align-content: normal 行为同 stretch。
            extraPerLine = freeCross / count;
        }
        return new AlignContentOffset(offsetStart, offsetInterval, extraPerLine);
    }

    /**
     * flex 关键字值（flex-direction/flex-wrap/align-content/justify-content/align-items）
     * 统一封装。方向类用 contains（row/column/reverse），其余用 is 精确匹配。
     */
    public static final class KeywordValue {
        public final String value;

        private KeywordValue(String value) {
            this.value = value;
        }

        public boolean is(String keyword) {
            return keyword.equals(value);
        }

        public boolean contains(String part) {
            return value != null && value.contains(part);
        }

        public String value() {
            return value;
        }
    }

    private static final class FlexParticipant {
        final LayoutNode element;
        final InlineContent text;
        final Size size;
        final int itemIndex;
        final InlineContent.WrappedText wrapped;

        private FlexParticipant(LayoutNode element, InlineContent text, Size size, int itemIndex, InlineContent.WrappedText wrapped) {
            this.element = element;
            this.text = text;
            this.size = size;
            this.itemIndex = itemIndex;
            this.wrapped = wrapped;
        }

        public LayoutNode element() {
            return element;
        }

        public InlineContent text() {
            return text;
        }

        public Size size() {
            return size;
        }

        public int itemIndex() {
            return itemIndex;
        }

        public InlineContent.WrappedText wrapped() {
            return wrapped;
        }

        private double mainSize(boolean columnMainAxis) {
            if (size == null) return 0;
            return columnMainAxis ? size.height() : size.width();
        }
    }

    private static final class FlexLayoutResult {
        private static final FlexLayoutResult EMPTY = new FlexLayoutResult(new IdentityHashMap<>(), java.util.Collections.emptyList());
        final IdentityHashMap<LayoutNode, Position> positions;
        final List<DirectTextLayout> directTextLayouts;

        private FlexLayoutResult(IdentityHashMap<LayoutNode, Position> positions,
                                 List<DirectTextLayout> directTextLayouts) {
            this.positions = positions;
            this.directTextLayouts = directTextLayouts;
        }

        public IdentityHashMap<LayoutNode, Position> positions() {
            return positions;
        }

        public List<DirectTextLayout> directTextLayouts() {
            return directTextLayouts;
        }
    }

    private static final class AssignedMainSizes {
        final List<LayoutNode> items;
        final double[] values;

        private AssignedMainSizes(List<LayoutNode> items, double[] values) {
            this.items = items;
            this.values = values;
        }

        public List<LayoutNode> items() {
            return items;
        }

        public double[] values() {
            return values;
        }

        private boolean matches(List<LayoutNode> current) {
            if (items == current) return true;
            if (items == null || current == null || items.size() != current.size()) return false;
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i) != current.get(i)) return false;
            }
            return true;
        }
    }

    private static final class FlexLayoutOffset {
        final double offsetStart;
        final double offsetInterval;

        private FlexLayoutOffset(double offsetStart, double offsetInterval) {
            this.offsetStart = offsetStart;
            this.offsetInterval = offsetInterval;
        }

        public double offsetStart() {
            return offsetStart;
        }

        public double offsetInterval() {
            return offsetInterval;
        }

    }

    private static final class AlignContentOffset {
        final double offsetStart;
        final double offsetInterval;
        final double extraPerLine;

        private AlignContentOffset(double offsetStart, double offsetInterval, double extraPerLine) {
            this.offsetStart = offsetStart;
            this.offsetInterval = offsetInterval;
            this.extraPerLine = extraPerLine;
        }

        public double offsetStart() {
            return offsetStart;
        }

        public double offsetInterval() {
            return offsetInterval;
        }

        public double extraPerLine() {
            return extraPerLine;
        }

    }

    private static final class BaselineMetrics {
        final double ascent;
        final double descent;

        private BaselineMetrics(double ascent, double descent) {
            this.ascent = ascent;
            this.descent = descent;
        }

        public double ascent() {
            return ascent;
        }

        public double descent() {
            return descent;
        }

    }

    private static final class WrappedRowLine {
        final List<LayoutNode> items;
        final List<FlexParticipant> participants;
        final double lineWidth;
        final double lineHeight;
        final double columnGap;
        final boolean hasBaselineGroup;
        final double baselineAscent;

        private WrappedRowLine(List<LayoutNode> items, List<FlexParticipant> participants,
                               double lineWidth, double lineHeight, double columnGap,
                               boolean hasBaselineGroup, double baselineAscent) {
            this.items = items;
            this.participants = participants;
            this.lineWidth = lineWidth;
            this.lineHeight = lineHeight;
            this.columnGap = columnGap;
            this.hasBaselineGroup = hasBaselineGroup;
            this.baselineAscent = baselineAscent;
        }

        public List<LayoutNode> items() {
            return items;
        }

        public List<FlexParticipant> participants() {
            return participants;
        }

        public double lineWidth() {
            return lineWidth;
        }

        public double lineHeight() {
            return lineHeight;
        }

        public double columnGap() {
            return columnGap;
        }

        public boolean hasBaselineGroup() {
            return hasBaselineGroup;
        }

        public double baselineAscent() {
            return baselineAscent;
        }

    }

    private static final class WrappedColumnLine {
        final List<LayoutNode> items;
        final double lineHeight;
        final double columnWidth;
        final double rowGap;

        private WrappedColumnLine(List<LayoutNode> items, double lineHeight, double columnWidth, double rowGap) {
            this.items = items;
            this.lineHeight = lineHeight;
            this.columnWidth = columnWidth;
            this.rowGap = rowGap;
        }

        public List<LayoutNode> items() {
            return items;
        }

        public double lineHeight() {
            return lineHeight;
        }

        public double columnWidth() {
            return columnWidth;
        }

        public double rowGap() {
            return rowGap;
        }

    }

    /**
     * 增长分配（CSS Flexbox §9.9）：按比例把剩余空间分给未冻结项；达到
     * max 的项冻结在该值并把多余空间重分给兄弟，直到收敛或全部冻结。
     * 权重是 grow 因子本身（与 shrink 的 scaled flex factor 不同）；
     * 全部冻结后的剩余空间由 justify-content/auto margin 处理。
     */
    private static void growFromBasis(double[] sizes, double[] base, double[] min, double[] max,
                                      double[] factors, double remaining) {
        // The hypothetical sizes choose grow/shrink. Unfrozen items share space from their bases.
        double[] unfrozen = factors.clone();
        for (int i = 0; i < sizes.length; i++) {
            if (factors[i] <= 0 || base[i] > sizes[i]) {
                unfrozen[i] = 0;
            } else {
                remaining += sizes[i] - base[i];
                sizes[i] = base[i];
            }
        }
        double initial = remaining;
        while (remaining > 0) {
            double sum = 0;
            for (double factor : unfrozen) sum += factor;
            if (sum == 0) break;
            double unit = Math.min(initial, remaining / sum);
            boolean clamped = false;
            for (int i = 0; i < sizes.length; i++) {
                if (unfrozen[i] > 0 && base[i] + unit * unfrozen[i] < min[i]) {
                    sizes[i] = min[i];
                    remaining -= min[i] - base[i];
                    unfrozen[i] = 0;
                    clamped = true;
                }
            }
            if (!clamped) {
                distributeGrowth(sizes, max, unfrozen, unit * sum);
                break;
            }
        }
    }

    public static void growToFill(double[] assigned, double[] maxMainSizes, double[] growFactors, double freeSpace) {
        if (assigned == null || maxMainSizes == null || growFactors == null || freeSpace <= 0) return;
        double factorSum = 0;
        for (double factor : growFactors) factorSum += factor;
        distributeGrowth(assigned, maxMainSizes, growFactors, freeSpace * Math.min(1, factorSum));
    }

    private static void distributeGrowth(double[] assigned, double[] maxMainSizes, double[] growFactors, double remainingFree) {
        boolean[] frozen = new boolean[assigned.length];

        while (remainingFree > 0.01d) {
            double totalGrow = 0;
            for (int i = 0; i < assigned.length; i++) {
                if (frozen[i] || growFactors[i] <= 0) continue;
                if (assigned[i] >= maxMainSizes[i]) {
                    frozen[i] = true;
                    continue;
                }
                totalGrow += growFactors[i];
            }

            if (totalGrow <= 0) {
                break;
            }

            double consumed = 0;
            for (int i = 0; i < assigned.length; i++) {
                if (frozen[i] || growFactors[i] <= 0) continue;
                double room = maxMainSizes[i] - assigned[i];
                if (room <= 0) {
                    frozen[i] = true;
                    continue;
                }

                double share = remainingFree * (growFactors[i] / totalGrow);
                if (share >= room) {
                    assigned[i] = maxMainSizes[i];
                    consumed += room;
                    frozen[i] = true;
                } else {
                    assigned[i] += share;
                    consumed += share;
                }
            }

            if (consumed <= 0.01d) {
                break;
            }
            remainingFree -= consumed;
        }
    }

    public static void shrinkToFit(double[] assigned, double[] minMainSizes, double[] shrinkFactors, double deficit) {
        shrinkToFit(assigned, minMainSizes, shrinkFactors, deficit, null);
    }

    private static void shrinkToFit(double[] assigned, double[] minMainSizes, double[] shrinkFactors,
                                    double deficit, IntFunction<LayoutNode> rowItem) {
        if (assigned == null || minMainSizes == null || shrinkFactors == null || deficit <= 0) return;
        boolean[] frozen = new boolean[assigned.length];
        double factorSum = 0;
        for (double factor : shrinkFactors) factorSum += factor;
        double remainingDeficit = deficit * Math.min(1, factorSum);

        while (remainingDeficit > 0.01d) {
            boolean clamped = false;
            double totalWeight = 0;
            for (int i = 0; i < assigned.length; i++) {
                if (frozen[i]) continue;
                double availableShrink = Math.max(0, assigned[i] - minMainSizes[i]);
                if (availableShrink <= 0 || shrinkFactors[i] <= 0) {
                    frozen[i] = true;
                    continue;
                }
                totalWeight += shrinkFactors[i] * Math.max(0, assigned[i]);
            }

            if (totalWeight <= 0) {
                break;
            }

            double consumed = 0;
            for (int i = 0; i < assigned.length; i++) {
                if (frozen[i]) continue;
                double availableShrink = assigned[i] - minMainSizes[i];
                double weight = shrinkFactors[i] * Math.max(0, assigned[i]);
                double cut = remainingDeficit * (weight / totalWeight);
                // Chromium distributes the finite stand-in for an unbounded table width
                // with single-precision multiplication and division before subtraction.
                if (rowItem != null && Sizing.usesTableWidthBound(rowItem.apply(i), assigned[i])
                        && remainingDeficit * weight < Float.MAX_VALUE && totalWeight < Float.MAX_VALUE) {
                    cut = (float) (remainingDeficit * weight) / (float) totalWeight;
                }
                if (cut >= availableShrink) {
                    clamped = true;
                    assigned[i] = minMainSizes[i];
                    consumed += availableShrink;
                    frozen[i] = true;
                } else {
                    assigned[i] -= cut;
                    consumed += cut;
                }
            }

            if (!clamped || consumed <= 0.01d) {
                break;
            }
            remainingDeficit -= consumed;
        }
    }
}
