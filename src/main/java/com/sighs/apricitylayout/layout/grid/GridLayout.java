package com.sighs.apricitylayout.layout.grid;


import com.sighs.apricitylayout.api.content.InlineContent.InlineRun;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.GridLayoutResult;
import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.content.InlineLayoutResult.DirectTextLayout;
import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricitylayout.api.style.Overflow;
import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.layout.flex.FlexLayout;
import com.sighs.apricitylayout.measure.LayoutMeasureCache;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.Dimension;
import com.sighs.apricitylayout.value.FlowStyle;

import java.util.*;

import static com.sighs.apricitylayout.api.style.GridTemplate.*;
import static com.sighs.apricitylayout.layout.grid.TrackSizing.distributeExtraSpace;
import static com.sighs.apricitylayout.layout.grid.TrackSizing.sumTrackSizes;

/**
 * 位置和尺寸共享同一次布局结果，避免两条计算路径使用不同的轨道。
 */
public final class GridLayout {
    private static final double EPSILON = 0.000001;
    private static final KeywordValue ROW = new KeywordValue("row");
    private static final KeywordValue STRETCH = new KeywordValue("stretch");
    private static final ThreadLocal<Set<LayoutNode>> LAYOUT_IN_PROGRESS = ThreadLocal.withInitial(
            () -> Collections.newSetFromMap(new IdentityHashMap<>()));
    private static final ThreadLocal<Map<LayoutNode, GridNode>> ACTIVE_SUBGRIDS = new ThreadLocal<>();
    public final KeywordValue gridAutoFlow;
    public final KeywordValue alignContent;
    public final KeywordValue justifyContent;
    public final KeywordValue alignItems;
    public final KeywordValue justifyItems;

    private GridLayout(FlowStyle style) {
        gridAutoFlow = new KeywordValue(style.gridAutoFlow);
        alignContent = new KeywordValue(style.alignContent);
        justifyContent = new KeywordValue(style.justifyContent);
        alignItems = new KeywordValue(style.alignItems);
        justifyItems = new KeywordValue(style.justifyItems);
    }

    public static GridLayout of(LayoutNode element) {
        FlowStyle style = element.getComputedStyle();
        GridLayout cached = element.gridCache;
        if (cached != null
                && keywordEquals(cached.gridAutoFlow, style.gridAutoFlow)
                && keywordEquals(cached.alignContent, style.alignContent)
                && keywordEquals(cached.justifyContent, style.justifyContent)
                && keywordEquals(cached.alignItems, style.alignItems)
                && keywordEquals(cached.justifyItems, style.justifyItems)) {
            return cached;
        }
        GridLayout grid = new GridLayout(style);
        element.gridCache = grid;
        return grid;
    }

    private static boolean keywordEquals(KeywordValue keyword, String value) {
        return Objects.equals(keyword.value, value);
    }

    public static Position computeChildPosition(LayoutNode element, LayoutNode parent, List<LayoutNode> siblings) {
        GridItemLayout entry = getOrComputeLayout(parent).items.get(element);
        Box box = Box.of(parent);
        return entry == null ? new Position(box.offset("left"), box.offset("top")) : entry.position;
    }

    public static Size resolveAssignedSize(LayoutNode element) {
        LayoutNode parent = element == null ? null : element.parent();
        if (parent == null || !parent.getComputedStyle().isGridDisplay() || LAYOUT_IN_PROGRESS.get().contains(parent))
            return null;
        GridItemLayout entry = getOrComputeLayout(parent).items.get(element);
        return entry == null ? null : entry.size;
    }

    public static Size computeContentSize(LayoutNode element) {
        return getOrComputeLayout(element).content;
    }

    public static List<DirectTextLayout> computeDirectTextLayouts(LayoutNode element) {
        if (element == null || !element.getComputedStyle().isGridDisplay()) return java.util.Collections.emptyList();
        return getOrComputeLayout(element).text;
    }

    public static GridLayoutResult details(LayoutNode node) {
        if (!node.getComputedStyle().isGridDisplay()) throw new IllegalArgumentException("Expected a grid");
        GridPass pass = node.result().isVisible() ? getOrComputeLayout(node) : GridPass.EMPTY;
        return new GridLayoutResult(trackSizes(pass.columns), trackSizes(pass.rows));
    }

    private static List<Double> trackSizes(GridAxis axis) {
        List<Double> values = new ArrayList<>();
        if (axis != null && axis.sizes != null) for (double size : axis.sizes) values.add(size);
        return values;
    }

    private static GridPass getOrComputeLayout(LayoutNode parent) {
        if (parent == null) return GridPass.EMPTY;
        Map<LayoutNode, GridNode> active = ACTIVE_SUBGRIDS.get();
        GridNode node = active == null ? null : active.get(parent);
        if (node != null) return measureSubgrid(node);
        Set<LayoutNode> resolving = LAYOUT_IN_PROGRESS.get();
        if (!resolving.add(parent)) return GridPass.EMPTY;
        try {
            if (isSubgrid(parent) && !resolving.contains(parent.parent())) {
                GridItemLayout item = getOrComputeLayout(parent.parent()).items.get(parent);
                if (item != null && item.subgrid != null) {
                    Map<LayoutNode, GridNode> nested = new IdentityHashMap<>();
                    registerSubgrids(item.subgrid, nested);
                    ACTIVE_SUBGRIDS.set(nested);
                    Object previous = LayoutMeasureCache.setContext(item.subgrid);
                    try {
                        return finishLayout(item.subgrid);
                    } finally {
                        LayoutMeasureCache.setContext(previous);
                        if (active == null) ACTIVE_SUBGRIDS.remove();
                        else ACTIVE_SUBGRIDS.set(active);
                    }
                }
            }
            boolean natural = Sizing.isNaturalMeasurementContext();
            boolean horizontal = parent.getComputedStyle().inlineAxis(true);
            double width, height;
            if (!natural && parent.size.get() != null) {
                // Track percentages follow the final allocation, including flex shrink
                // and opposing insets. Columns run on the logical inline axis.
                Size inner = Box.of(parent).innerSize();
                width = horizontal ? inner.width() : inner.height();
                height = horizontal ? inner.height() : inner.width();
            } else {
                width = resolveAvailableSize(parent, horizontal);
                height = resolveAvailableSize(parent, !horizontal);
            }
            GridPass cached = (GridPass) LayoutMeasureCache.getObject(LayoutMeasureCache.LAYOUT_GRID, parent, width, height, natural);
            if (cached != null) return cached;
            MeasurementScope.recordMeasurement();
            GridPass result = computeGridLayout(parent, width, height);
            LayoutMeasureCache.putObject(LayoutMeasureCache.LAYOUT_GRID, parent, width, height, natural, result);
            return result;
        } finally {
            resolving.remove(parent);
            if (resolving.isEmpty()) LAYOUT_IN_PROGRESS.remove();
        }
    }

    private static double resolveAvailableSize(LayoutNode parent, boolean horizontal) {
        FlowStyle style = parent.getComputedStyle();
        Box box = Box.of(parent);
        Dimension length = horizontal ? style.widthLength() : style.heightLength();
        double extent = horizontal ? box.getBorderHorizontal() + box.getPaddingHorizontal()
                : box.getBorderVertical() + box.getPaddingVertical();
        Double definiteHeight = Sizing.getExplicitContainingBlockHeight(parent);
        double basis = horizontal ? Sizing.getScaleWidth(parent) : definiteHeight == null ? Double.NaN : definiteHeight;
        Double declared = !horizontal && length.isPercent() && !Double.isFinite(basis) ? null : length.resolve(Double.isFinite(basis) ? basis : 0);
        if (declared != null) return Math.max(0, declared - (style.isBorderBox() ? extent : 0) - parent.gutter(!horizontal));
        if (horizontal) {
            Double constraint = Sizing.getNaturalContentWidthConstraint(parent);
            if (constraint != null) return Sizing.innerWidth(parent, constraint);
            if (!style.inlineAxis(true) || Sizing.isNaturalMeasurementContext() || "inline-grid".equals(style.display)) return Double.NaN;
            Size assigned = resolveAssignedSize(parent);
            if (assigned != null) return Sizing.innerWidth(parent, assigned.width() - extent);
            return Sizing.innerWidth(parent, basis - extent - box.getMarginHorizontal());
        }
        return Double.NaN;
    }

    private static Integer resolveLine(GridAxis axis, GridLine line, boolean end) {
        if (line.auto() || line.span()) return null;
        int n = line.number();
        if (line.name() == null) return n > 0 ? n - 1 : axis.explicit + n + 1;
        List<Integer> named = axis.names.get(line.name() + (end ? "-end" : "-start"));
        if (n == 1 && named != null && !named.isEmpty()) return named.get(0);
        named = axis.names.getOrDefault(line.name(), java.util.Collections.emptyList());
        List<Integer> unique = named.stream().distinct().sorted().collect(java.util.stream.Collectors.toList());
        if (n > 0) return n <= unique.size() ? unique.get(n - 1) : axis.explicit + n - unique.size();
        return -n <= unique.size() ? unique.get(unique.size() + n) : n + unique.size();
    }

    private static int namedSpan(GridAxis axis, int anchor, GridLine line, boolean backwards) {
        int count = Math.max(1, line.number()), cursor = anchor;
        Set<Integer> names = new java.util.HashSet<>(axis.names.getOrDefault(line.name(), java.util.Collections.emptyList()));
        int steps = 0;
        while (count > 0 && steps++ < MAX_TRACKS) {
            cursor += backwards ? -1 : 1;
            if (line.name() == null || names.contains(cursor) || cursor < 0 || cursor > axis.explicit) count--;
        }
        return Math.max(1, Math.abs(cursor - anchor));
    }

    private static GridRange resolveItemRange(GridAxis axis, GridLine startRaw, GridLine endRaw) {
        GridRange range = resolveUnclampedRange(axis, startRaw, endRaw);
        if (!axis.subgrid()) return range;
        if (range.start == null) return new GridRange(null, Math.min(axis.explicit, range.span));
        int start = Math.max(0, Math.min(axis.explicit - 1, range.start));
        int end = Math.max(start + 1, Math.min(axis.explicit, range.start + range.span));
        return new GridRange(start, end - start);
    }

    private static GridRange resolveUnclampedRange(GridAxis axis, GridLine startRaw, GridLine endRaw) {
        GridLine start = startRaw, end = endRaw;
        if (start.span() && end.span()) end = new GridLine(false, 0, null, true);
        Integer a = resolveLine(axis, start, false), b = resolveLine(axis, end, true);
        if (a != null && b != null)
            return new GridRange(Math.min(a, b), Math.min(MAX_TRACKS, Math.max(1, Math.abs(b - a))));
        if (a != null) return new GridRange(a, end.span() ? namedSpan(axis, a, end, false) : 1);
        if (b != null) {
            int span = start.span() ? namedSpan(axis, b, start, true) : 1;
            return new GridRange(b - span, span);
        }
        return new GridRange(null, Math.max(1, start.span() ? start.number() : end.span() ? end.number() : 1));
    }

    private static List<GridParticipant> buildParticipants(LayoutNode parent, GridAxis columns, GridAxis rows) {
        List<GridParticipant> items = new ArrayList<>();
        boolean hasText = false;
        for (Object node : parent.inlineChildren()) {
            if (node instanceof LayoutNode) {
                LayoutNode element = (LayoutNode) node;
                FlowStyle style = element.getComputedStyle();
                if (!style.isInFlow() || "none".equals(style.display)) continue;
                items.add(new GridParticipant(element, null, resolveItemRange(columns, style.gridColumnStart, style.gridColumnEnd), resolveItemRange(rows, style.gridRowStart, style.gridRowEnd)));
            } else if (node instanceof InlineRun) {
                InlineRun textNode = (InlineRun) node;
                InlineContent text = Layout.directText(parent, textNode.getTextContent());
                if (text != null) {
                    items.add(new GridParticipant(null, text, new GridRange(null, 1), new GridRange(null, 1)));
                    hasText = true;
                }
            }
        }
        if (!hasText && parent.textContent() != null && !InlineContent.blank(parent.textContent())) {
            InlineContent text = Layout.directText(parent, parent.textContent());
            if (text != null)
                items.add(new GridParticipant(null, text, new GridRange(null, 1), new GridRange(null, 1)));
        }
        items.sort(Comparator.comparingInt(GridParticipant::order));
        return items;
    }

    private static void applyTemplateAreas(FlowStyle style, GridAxis columns, GridAxis rows) {
        GridTemplate template = style.template;
        Map<String, int[]> areas = template.areas();
        if (areas == null) return;
        if (template.areaRows() > 0) {
            while (!columns.subgrid() && columns.tracks.size() < Math.min(MAX_TRACKS, template.areaColumns())) {
                columns.tracks.add(AUTO_TRACK);
            }
            while (!rows.subgrid() && rows.tracks.size() < Math.min(MAX_TRACKS, template.areaRows())) {
                rows.tracks.add(AUTO_TRACK);
            }
        }
        columns.explicit = columns.tracks.size();
        rows.explicit = rows.tracks.size();
        areas.forEach((name, a) -> {
            rows.name(name + "-start", a[0]);
            rows.name(name + "-end", a[2]);
            columns.name(name + "-start", a[1]);
            columns.name(name + "-end", a[3]);
        });
    }

    private static void placeItems(List<GridParticipant> items, GridAxis columns, GridAxis rows, FlowStyle style, GridLayout grid) {
        KeywordValue autoFlow = resolveKeyword(grid.gridAutoFlow, ROW);
        boolean columnFlow = autoFlow.contains("column"), dense = autoFlow.contains("dense");
        GridAxis minorAxis = columnFlow ? rows : columns, majorAxis = columnFlow ? columns : rows;
        int beforeMinor = 0, beforeMajor = 0, minorCount = minorAxis.explicit, majorCount = majorAxis.explicit;
        for (GridParticipant item : items) {
            GridRange minor = columnFlow ? item.rowPlacement : item.columnPlacement, major = columnFlow ? item.columnPlacement : item.rowPlacement;
            beforeMinor = Math.max(beforeMinor, minor.start == null ? 0 : -minor.start);
            beforeMajor = Math.max(beforeMajor, major.start == null ? 0 : -major.start);
            minorCount = Math.max(minorCount, minor.start == null ? minor.span : minor.start + minor.span);
            majorCount = Math.max(majorCount, major.start == null ? 0 : major.start + major.span);
        }
        minorAxis.extend(beforeMinor, items.isEmpty() ? minorCount : Math.max(1, minorCount), minorAxis.implicit(columnFlow ? style.gridAutoRows : style.gridAutoColumns));
        majorAxis.extend(beforeMajor, majorCount, majorAxis.implicit(columnFlow ? style.gridAutoColumns : style.gridAutoRows));
        minorCount = Math.max(1, minorAxis.tracks.size());
        Occupancy occupied = new Occupancy();
        Set<GridParticipant> placed = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<Integer, Integer> lockedCursor = new LinkedHashMap<>();
        // 显式项先占格，其次放置固定行/列的项，最后推进自动放置游标。
        for (int phase = 0; phase < 3; phase++) {
            int cursorMajor = 0, cursorMinor = 0;
            for (GridParticipant item : items) {
                if (placed.contains(item)) continue;
                GridRange minor = columnFlow ? item.rowPlacement : item.columnPlacement, major = columnFlow ? item.columnPlacement : item.rowPlacement;
                boolean fixedMinor = minor.start != null, fixedMajor = major.start != null;
                if (phase == 0 && !(fixedMinor && fixedMajor) || phase == 1 && !fixedMajor) continue;
                int majorLimit = majorAxis.subgrid() ? majorAxis.explicit : MAX_TRACKS;
                int minorLimit = minorAxis.subgrid() ? minorAxis.explicit : MAX_TRACKS;
                int minorSpan = Math.min(minorCount, minor.span), majorSpan = Math.min(majorLimit, major.span);
                int majorPosition = fixedMajor ? Math.max(0, Math.min(MAX_TRACKS - majorSpan, major.start + majorAxis.origin)) : dense ? 0 : cursorMajor;
                int minorPosition = fixedMinor ? Math.max(0, Math.min(minorCount - minorSpan, minor.start + minorAxis.origin)) : dense || fixedMajor ? 0 : cursorMinor;
                if (phase == 1 && !dense && !fixedMinor) minorPosition = lockedCursor.getOrDefault(majorPosition, 0);
                if (fixedMajor) minorCount = Math.min(minorLimit, Math.max(minorCount, minorPosition + minorSpan));
                if (phase == 2 && fixedMinor && !dense && minorPosition < cursorMinor) majorPosition++;
                if (!(fixedMinor && fixedMajor)) {
                    while (!occupied.fits(majorPosition, minorPosition, majorSpan, minorSpan, minorCount)) {
                        if (!fixedMinor) minorPosition++;
                        if (fixedMinor || minorPosition + minorSpan > minorCount) {
                            if (fixedMajor) {
                                minorCount = Math.min(minorLimit, minorPosition + minorSpan);
                            } else {
                                minorPosition = fixedMinor ? minorPosition : 0;
                                majorPosition++;
                            }
                        }
                        if (majorPosition + majorSpan > MAX_TRACKS || fixedMajor && minorPosition + minorSpan > minorLimit) {
                            majorPosition = Math.min(majorPosition, MAX_TRACKS - majorSpan);
                            minorPosition = Math.min(minorPosition, minorCount - minorSpan);
                            break;
                        }
                    }
                }
                occupied.mark(majorPosition, minorPosition, majorSpan, minorSpan);
                item.column = columnFlow ? Math.min(majorPosition, majorLimit - majorSpan) : minorPosition;
                item.row = columnFlow ? minorPosition : Math.min(majorPosition, majorLimit - majorSpan);
                item.columnSpan = columnFlow ? majorSpan : minorSpan;
                item.rowSpan = columnFlow ? minorSpan : majorSpan;
                placed.add(item);
                if (phase == 1) lockedCursor.put(majorPosition, minorPosition + minorSpan);
                if (phase == 2 && !dense) {
                    cursorMajor = majorPosition;
                    cursorMinor = minorPosition + minorSpan;
                    if (cursorMinor >= minorCount) {
                        cursorMajor++;
                        cursorMinor = 0;
                    }
                }
                majorCount = Math.max(majorCount, majorPosition + majorSpan - majorAxis.origin);
            }
        }
        if (!items.isEmpty())
            appendImplicitTracks(minorAxis, minorCount, minorAxis.implicit(columnFlow ? style.gridAutoRows : style.gridAutoColumns));
        appendImplicitTracks(majorAxis, majorCount + majorAxis.origin, majorAxis.implicit(columnFlow ? style.gridAutoColumns : style.gridAutoRows));
        collapseEmptyAutoFitTracks(columns, items, true);
        collapseEmptyAutoFitTracks(rows, items, false);
    }

    private static void appendImplicitTracks(GridAxis axis, int count, List<GridTrack> implicit) {
        if (axis.subgrid()) return;
        while (axis.tracks.size() < Math.min(MAX_TRACKS, count))
            axis.tracks.add(implicit.get(Math.floorMod(axis.tracks.size() - axis.origin - axis.explicit, implicit.size())));
        axis.collapsed = new boolean[axis.tracks.size()];
    }

    private static void collapseEmptyAutoFitTracks(GridAxis axis, List<GridParticipant> items, boolean horizontal) {
        for (int i = axis.autoFit.nextSetBit(0); i >= 0; i = axis.autoFit.nextSetBit(i + 1)) {
            int index = i + axis.origin;
            if (index >= axis.collapsed.length) continue;
            axis.collapsed[index] = true;
            for (GridParticipant item : items) {
                int start = horizontal ? item.column : item.row, span = horizontal ? item.columnSpan : item.rowSpan;
                if (index >= start && index < start + span) {
                    axis.collapsed[index] = false;
                    break;
                }
            }
        }
    }

    private static double resolveGap(Dimension raw, double basis) {
        Double value = raw.resolve(Double.isFinite(basis) ? basis : 0);
        return value == null || !Double.isFinite(value) ? 0 : Math.max(0, value);
    }

    private static double sumGaps(GridAxis axis, int start, int span, double gap) {
        double total = 0;
        for (int i = start + 1; i < Math.min(axis.tracks.size(), start + span); i++)
            if (!axis.collapsed[i - 1] && !axis.collapsed[i]) total += gap;
        return total;
    }

    private static double measureContribution(GridParticipant item, boolean horizontal, boolean minimum, GridAxis columns) {
        if (item.fixedContribution != null) return item.fixedContribution;
        return Math.max(0, item.contributionExtra + (horizontal ? 0 : item.baselineShim) + measureItemContribution(item, horizontal, minimum,
                item.measurementColumns == null ? columns : item.measurementColumns));
    }

    private static double measureItemContribution(GridParticipant item, boolean horizontal, boolean minimum, GridAxis columns) {
        if (item.element == null) {
            if (horizontal)
                return minimum ? item.text.minWidth() : item.text.wrap(0).width();
            return item.text.measuredHeight(item.text.wrapAtWidth(columns.span(item.column, item.columnSpan)));
        }
        LayoutNode element = item.element;
        Box box = Box.of(element);
        if (!item.owner.element.getComputedStyle().inlineAxis(true)) {
            Size natural = Sizing.natural(element);
            return horizontal ? natural.height() + box.getMarginVertical() : natural.width() + box.getMarginHorizontal();
        }
        Size size;
        FlowStyle style = element.getComputedStyle();
        boolean replaced = element.hasIntrinsicSize() && style.aspectRatio != null && style.aspectRatio > 0;
        if (horizontal && replaced && style.width.auto()) {
            Double transferred = transferredImageWidth(item, style, box);
            if (transferred != null) return transferred + box.getMarginHorizontal();
        }
        if (horizontal) size = minimum ? Sizing.minContent(element) : Sizing.natural(element);
        else if (replaced && style.width.auto() && !resolveItemAlignment(item.owner.grid, style, true).is("stretch")) {
            size = Sizing.natural(element);
        } else {
            double area = columns.span(item.column, item.columnSpan);
            double decoration = box.getBorderHorizontal() + box.getPaddingHorizontal();
            double width = area - box.getMarginHorizontal();
            // Text wraps at the item's own width. Replaced elements still need the full
            // grid area as the reference for their percentage width and aspect ratio.
            if (element.hasInlineContent() && !element.hasIntrinsicSize() && element.children().isEmpty()) {
                Double explicit = style.widthLength().resolve(area);
                if (explicit != null) width = explicit + (style.isBorderBox() ? 0 : decoration);
                width = clampItemSize(element, width, area, true);
            }
            size = Sizing.naturalAtContentWidth(element, Math.max(0, width - decoration));
        }
        return Math.max(0, horizontal ? size.width() + box.getMarginHorizontal() : size.height() + box.getMarginVertical());
    }

    // An auto column can take its contribution from a definite row even before row sizing.
    private static Double transferredImageWidth(GridParticipant item, FlowStyle style, Box box) {
        GridAxis rows = item.owner.rows;
        double decoration = box.getPaddingVertical() + box.getBorderVertical();
        double area, height;
        if (style.height.dependsOnPercentage() && rows.sizes != null) {
            area = rows.span(item.row, item.rowSpan);
            height = style.height.resolveOr(0, area) + (style.isBorderBox() ? 0 : decoration);
        } else {
            if (!style.height.auto() || item.rowSpan != 1 || item.row >= rows.tracks.size()
                    || !resolveItemAlignment(item.owner.grid, style, false).is("stretch")
                    || box.isMarginAuto("top") || box.isMarginAuto("bottom")) return null;
            area = TrackSizing.fixed(rows.tracks.get(item.row).max, Double.NaN);
            if (!Double.isFinite(area)) return null;
            height = Math.max(decoration, area - box.getMarginVertical());
        }
        double border = clampItemSize(item.element, height, area, false);
        double horizontal = box.getBorderHorizontal() + box.getPaddingHorizontal();
        return style.isBorderBox() ? Math.max(horizontal, border * style.aspectRatio)
                : Math.max(0, border - decoration) * style.aspectRatio + horizontal;
    }

    private static double resolveAutomaticMinimum(GridParticipant item, GridAxis axis, boolean horizontal, double minimum) {
        if (item.element == null) return minimum;
        FlowStyle style = item.element.getComputedStyle();
        boolean physicalX = item.owner.element.getComputedStyle().inlineAxis(horizontal);
        Overflow overflow = physicalX ? style.overflowX() : style.overflowY();
        // clip is non-scrollable and retains the content-based minimum.
        if (overflow != Overflow.VISIBLE && overflow != Overflow.CLIP) return 0;
        int start = horizontal ? item.column : item.row, span = horizontal ? item.columnSpan : item.rowSpan;
        boolean auto = false, flexible = false;
        for (int i = start; i < Math.min(axis.tracks.size(), start + span); i++) {
            auto |= axis.tracks.get(i).autoMinimum();
            flexible |= axis.tracks.get(i).weight() > 0;
        }
        Dimension min = physicalX ? style.minWidthLength() : style.minHeightLength();
        Dimension preferred = physicalX ? style.widthLength() : style.heightLength();
        if (!preferred.isPercent() && preferred.resolve(0) != null) return span > 1 && flexible ? 0 : minimum;
        Double explicit = min.resolve(0);
        if (explicit != null) return Math.max(0, explicit);
        if (!auto || span > 1 && flexible) return 0;
        // A fixed maximum caps the automatic minimum, down to the item's box decorations.
        if (span == 1 && start < axis.tracks.size()) {
            double cap = TrackSizing.fixed(axis.tracks.get(start).max, Double.NaN);
            if (Double.isFinite(cap)) {
                Box box = Box.of(item.element);
                double edges = physicalX ? box.getPaddingHorizontal() + box.getBorderHorizontal()
                        : box.getPaddingVertical() + box.getBorderVertical();
                return Math.max(edges, Math.min(minimum, cap));
            }
        }
        return minimum;
    }

    private static double findFractionSize(GridAxis axis, double[] sizes, double space, int start, int span) {
        List<Integer> active = new ArrayList<>();
        double remaining = space;
        for (int i = start; i < Math.min(sizes.length, start + span); i++) {
            if (!axis.collapsed[i] && axis.tracks.get(i).weight() > 0) active.add(i);
            else remaining -= sizes[i];
        }
        double fraction = 0;
        while (!active.isEmpty()) {
            double weight = 0;
            for (int i : active) weight += axis.tracks.get(i).weight();
            fraction = Math.max(0, remaining / Math.max(1, weight));
            final double candidate = fraction;
            List<Integer> frozen = active.stream()
                    .filter(i -> sizes[i] > candidate * axis.tracks.get(i).weight() + EPSILON).collect(java.util.stream.Collectors.toList());
            if (frozen.isEmpty()) break;
            for (int i : frozen) {
                remaining -= sizes[i];
                active.remove(Integer.valueOf(i));
            }
        }
        return fraction;
    }

    private static void computeTrackSizes(GridAxis axis, List<GridParticipant> items, double available, double gap,
                                          boolean horizontal, GridAxis columns, KeywordValue alignment) {
        int count = axis.tracks.size();
        double[] base = new double[count], limit = new double[count], intrinsic = new double[count];
        double[] infinite = new double[count];
        Arrays.fill(infinite, Double.POSITIVE_INFINITY);
        for (int i = 0; i < count; i++) {
            GridTrack track = axis.tracks.get(i);
            double min = TrackSizing.fixed(track.min, available), max = TrackSizing.fixed(track.max, available);
            base[i] = Double.isFinite(min) ? min : 0;
            limit[i] = Double.isFinite(max) ? Math.max(base[i], max) : Double.POSITIVE_INFINITY;
            intrinsic[i] = base[i];
            if (axis.collapsed[i]) base[i] = limit[i] = intrinsic[i] = 0;
        }
        List<GridParticipant> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparingInt(i -> horizontal ? i.columnSpan : i.rowSpan));
        for (GridParticipant item : sorted) {
            int start = horizontal ? item.column : item.row, span = horizontal ? item.columnSpan : item.rowSpan;
            double min = measureContribution(item, horizontal, true, columns), max = measureContribution(item, horizontal, false, columns);
            double auto = resolveAutomaticMinimum(item, axis, horizontal, min), internal = sumGaps(axis, start, span, gap);
            // An item spanning flexible tracks distributes extra space only to those tracks,
            // even in phases that would otherwise consider only max-content tracks.
            boolean spansFlexibleTracks = false;
            for (int i = start; span > 1 && i < Math.min(count, start + span); i++) {
                if (!axis.collapsed[i] && axis.tracks.get(i).weight() > 0) spansFlexibleTracks = true;
            }
            for (int phase = 0; phase < 4; phase++) {
                boolean minimumPhase = phase < 2, maximumContribution = phase % 2 == 1;
                if (phase == 2) for (int i = 0; i < count; i++) intrinsic[i] = Math.max(intrinsic[i], base[i]);
                List<Integer> candidates = new ArrayList<>();
                double desired = 0;
                for (int i = start; i < Math.min(count, start + span); i++) {
                    if (axis.collapsed[i]) continue;
                    GridTrack t = axis.tracks.get(i);
                    if (minimumPhase && !Double.isFinite(TrackSizing.fixed(t.min, available))
                            && (!maximumContribution || t.min.kind() == TrackSizingKind.MAX)) {
                        candidates.add(i);
                        desired = Math.max(desired, maximumContribution ? max : t.min.kind() == TrackSizingKind.AUTO ? auto : min);
                    } else if (!minimumPhase && !Double.isFinite(TrackSizing.fixed(t.max, available))
                            && (!maximumContribution || t.max.kind() != TrackSizingKind.MIN)) {
                        candidates.add(i);
                        desired = Math.max(desired, maximumContribution ? max : min);
                    }
                }
                double[] target = minimumPhase ? base : intrinsic;
                if (spansFlexibleTracks) {
                    double fraction = findFractionSize(axis, target, desired - internal, start, span);
                    for (int i : candidates) {
                        target[i] = Math.max(target[i], fraction * axis.tracks.get(i).weight());
                    }
                } else {
                    distributeExtraSpace(target, minimumPhase ? limit : infinite, candidates,
                            Math.max(0, desired - internal - sumTrackSizes(target, start, span)));
                    if (minimumPhase) distributeExtraSpace(target, infinite, candidates,
                            Math.max(0, desired - internal - sumTrackSizes(target, start, span)));
                }
            }
        }
        for (int i = 0; i < count; i++) {
            GridTrack t = axis.tracks.get(i);
            if (!Double.isFinite(limit[i])) {
                limit[i] = t.max.kind() == TrackSizingKind.FR ? Double.POSITIVE_INFINITY : Math.max(base[i], intrinsic[i]);
                if (t.fit() != null) {
                    Double cap = TrackSizing.resolve(t.fit(), Double.isFinite(available) ? available : 0);
                    if (cap != null) limit[i] = Math.max(base[i], Math.min(limit[i], cap));
                }
            }
        }
        double space = Double.isFinite(available) ? Math.max(0, available - sumGaps(axis, 0, count, gap)) : Double.NaN;
        List<Integer> grow = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (axis.tracks.get(i).max.kind() != TrackSizingKind.FR && !axis.collapsed[i]) grow.add(i);
        }
        if (Double.isFinite(space))
            distributeExtraSpace(base, limit, grow, Math.max(0, space - sumTrackSizes(base, 0, count)));
        else for (int i : grow) base[i] = Math.max(base[i], limit[i]);
        List<Integer> flexible = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (axis.tracks.get(i).weight() > 0 && !axis.collapsed[i]) flexible.add(i);
        }
        double factor = 0;
        if (Double.isFinite(space)) {
            factor = findFractionSize(axis, base, space, 0, count);
        } else {
            for (int i : flexible) factor = Math.max(factor, base[i] / Math.max(1, axis.tracks.get(i).weight()));
            for (GridParticipant item : sorted) {
                int start = horizontal ? item.column : item.row, span = horizontal ? item.columnSpan : item.rowSpan;
                double desired = measureContribution(item, horizontal, false, columns) - sumGaps(axis, start, span, gap);
                factor = Math.max(factor, findFractionSize(axis, base, desired, start, span));
            }
        }
        for (int i : flexible) {
            base[i] = Math.max(base[i], factor * axis.tracks.get(i).weight());
        }
        KeywordValue align = resolveKeyword(alignment, STRETCH);
        if (Double.isFinite(space) && (align.is("stretch") || align.is("normal"))) {
            List<Integer> autos = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                if (axis.tracks.get(i).max.kind() == TrackSizingKind.AUTO && !axis.collapsed[i]) autos.add(i);
            }
            distributeExtraSpace(base, infinite, autos, Math.max(0, space - sumTrackSizes(base, 0, count)));
        }
        axis.sizes = base;
        positionTracks(axis, available, gap, alignment);
    }

    private static KeywordValue resolveKeyword(KeywordValue keyword, KeywordValue fallback) {
        String raw = keyword.value();
        if (raw == null || raw.trim().isEmpty()) return fallback;
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        switch (normalized) {
            case "auto":
            case "unset":
            case "initial":
                return fallback;
            default:
                return normalized.equals(raw) ? keyword : new KeywordValue(normalized);
        }
    }

    private static double resolveAlignmentOffset(KeywordValue alignment, double free) {
        String raw = alignment.value();
        if (raw.startsWith("safe ") && free < 0) return 0;
        KeywordValue value = alignment.contains("safe ")
                ? new KeywordValue(raw.replace("unsafe ", "").replace("safe ", "")) : alignment;
        if (value.is("center")) return free / 2;
        if (value.is("end") || value.is("flex-end") || value.is("self-end") || value.is("right")) return free;
        return 0;
    }

    private static void positionTracks(GridAxis axis, double available, double gap, KeywordValue alignment) {
        axis.gap = gap;
        int count = axis.sizes.length, visible = 0;
        for (boolean collapsed : axis.collapsed) {
            if (!collapsed) visible++;
        }
        double total = sumTrackSizes(axis.sizes, 0, count) + sumGaps(axis, 0, count, gap);
        double free = Double.isFinite(available) ? available - total : 0;
        KeywordValue align = resolveKeyword(alignment, STRETCH);
        double offset = resolveAlignmentOffset(align, free), extra = 0;
        if (free > 0 && visible > 0) {
            switch (align.value()) {
                case "space-between": {
                    if (visible > 1) extra = free / (visible - 1);
                    break;
                }
                case "space-around": {
                    extra = free / visible;
                    offset = extra / 2;
                    break;
                }
                case "space-evenly": {
                    extra = free / (visible + 1);
                    offset = extra;
                    break;
                }
                default: {
                    break;
                }
            }
        } else if (align.is("space-around") || align.is("space-evenly")) offset = Math.max(0, free) / 2;
        axis.starts = new double[count];
        axis.ends = new double[count];
        double cursor = offset;
        boolean seen = false;
        for (int i = 0; i < count; i++) {
            if (i > 0 && !axis.collapsed[i - 1] && !axis.collapsed[i]) cursor += gap;
            if (!axis.collapsed[i] && seen) cursor += extra;
            axis.starts[i] = cursor;
            cursor += axis.sizes[i];
            axis.ends[i] = cursor;
            if (!axis.collapsed[i]) seen = true;
        }
        axis.extent = cursor;
    }

    private static double clampItemSize(LayoutNode element, double borderSize, double area, boolean horizontal) {
        FlowStyle style = element.getComputedStyle();
        Box elementBox = Box.of(element);
        double boxExtent = horizontal ? elementBox.getBorderHorizontal() + elementBox.getPaddingHorizontal() : elementBox.getBorderVertical() + elementBox.getPaddingVertical();
        Double min = (horizontal ? style.minWidthLength() : style.minHeightLength()).resolve(area);
        Double max = (horizontal ? style.maxWidthLength() : style.maxHeightLength()).resolve(area);
        if (max != null)
            borderSize = Math.min(borderSize, Math.max(boxExtent, max + (style.isBorderBox() ? 0 : boxExtent)));
        if (min != null) borderSize = Math.max(borderSize, min + (style.isBorderBox() ? 0 : boxExtent));
        return Math.max(boxExtent, borderSize);
    }

    private static boolean hasAutoMargin(FlowStyle style, boolean horizontal, boolean end) {
        Edges m = style.style.margin();
        return (horizontal ? end ? m.right() : m.left() : end ? m.bottom() : m.top()).isAuto();
    }

    private static KeywordValue resolveItemAlignment(GridLayout grid, FlowStyle item, boolean horizontal) {
        KeywordValue fallback = resolveKeyword(horizontal ? grid.justifyItems : grid.alignItems, STRETCH);
        return resolveKeyword(new KeywordValue(horizontal ? item.justifySelf : item.alignSelf), fallback);
    }

    private static Size resolveItemUsedSize(GridParticipant item, GridLayout grid, GridAxis columns, GridAxis rows) {
        boolean horizontal = item.owner.element.getComputedStyle().inlineAxis(true);
        double inline = columns.span(item.column, item.columnSpan);
        double block = rows.span(item.row, item.rowSpan);
        double areaWidth = horizontal ? inline : block;
        double areaHeight = horizontal ? block : inline;
        if (item.element == null) {
            item.wrapped = item.text.wrapAtWidth(areaWidth);
            item.text.size = new Size(item.wrapped.width(), item.text.measuredHeight(item.wrapped));
            return item.text.size;
        }
        LayoutNode element = item.element;
        FlowStyle style = element.getComputedStyle();
        Box box = Box.of(element);
        double boxHorizontal = box.getBorderHorizontal() + box.getPaddingHorizontal();
        double boxVertical = box.getBorderVertical() + box.getPaddingVertical();
        if (item.subgrid != null && item.subgrid.columns.subgrid() && item.subgrid.rows.subgrid()) {
            return new Size(Math.max(boxHorizontal, areaWidth - box.getMarginHorizontal()),
                    Math.max(boxVertical, areaHeight - box.getMarginVertical()));
        }
        KeywordValue horizontalAlignment = resolveItemAlignment(grid, style, horizontal);
        KeywordValue verticalAlignment = resolveItemAlignment(grid, style, !horizontal);
        Double explicitWidth = style.widthLength().resolve(areaWidth);
        Double explicitHeight = style.heightLength().resolve(areaHeight);
        boolean stretchWidth = (horizontalAlignment.is("normal") || horizontalAlignment.is("stretch"))
                && !hasAutoMargin(style, true, false) && !hasAutoMargin(style, true, true);
        boolean stretchHeight = (verticalAlignment.is("normal") || verticalAlignment.is("stretch"))
                && !hasAutoMargin(style, false, false) && !hasAutoMargin(style, false, true);
        Double aspectRatio = style.aspectRatio;
        boolean replaced = Sizing.hasIntrinsicSize(element);
        Size naturalSize = Sizing.natural(element);
        if (replaced) {
            if (horizontalAlignment.is("normal")) stretchWidth = false;
            if (verticalAlignment.is("normal")) stretchHeight = false;
            if (aspectRatio == null && naturalSize.height() > boxVertical && naturalSize.width() > boxHorizontal)
                aspectRatio = (naturalSize.width() - boxHorizontal) / (naturalSize.height() - boxVertical);
        }
        if (aspectRatio != null && verticalAlignment.is("normal")) stretchHeight = false;
        double width;
        if (explicitWidth != null) {
            width = explicitWidth + (style.isBorderBox() ? 0 : boxHorizontal);
        } else {
            double availableWidth = Math.max(boxHorizontal, areaWidth - box.getMarginHorizontal());
            Double transferred = horizontal && replaced && style.aspectRatio != null && style.aspectRatio > 0
                    ? transferredImageWidth(item, style, box) : null;
            double minimum = transferred != null ? transferred : Sizing.minContent(element).width();
            width = stretchWidth ? availableWidth : transferred != null ? transferred
                    : replaced ? naturalSize.width() : Math.min(naturalSize.width(), availableWidth);
            width = Math.max(width, resolveAutomaticMinimum(item, horizontal ? columns : rows, horizontal, minimum));
        }
        width = item.subgrid != null && item.subgrid.columns.subgrid()
                ? Math.max(boxHorizontal, areaWidth - box.getMarginHorizontal()) : clampItemSize(element, width, areaWidth, true);
        Size measuredSize = Sizing.naturalAtContentWidth(element, Math.max(0, width - boxHorizontal));
        double height;
        if (explicitHeight != null) {
            height = explicitHeight + (style.isBorderBox() ? 0 : boxVertical);
        } else {
            height = stretchHeight ? Math.max(boxVertical, areaHeight - box.getMarginVertical()) : measuredSize.height();
        }
        if (aspectRatio != null && aspectRatio > 0) {
            if (explicitHeight == null && !(stretchWidth && stretchHeight)) {
                height = style.isBorderBox() ? width / aspectRatio : (width - boxHorizontal) / aspectRatio + boxVertical;
            } else if (explicitWidth == null && !stretchWidth && explicitHeight != null) {
                width = style.isBorderBox() ? height * aspectRatio : (height - boxVertical) * aspectRatio + boxHorizontal;
            }
        }
        if (explicitHeight == null)
            height = Math.max(height, resolveAutomaticMinimum(item, horizontal ? rows : columns, !horizontal, measuredSize.height()));
        return new Size(item.subgrid != null && item.subgrid.columns.subgrid()
                ? Math.max(boxHorizontal, areaWidth - box.getMarginHorizontal()) : clampItemSize(element, width, areaWidth, true),
                item.subgrid != null && item.subgrid.rows.subgrid()
                        ? Math.max(boxVertical, areaHeight - box.getMarginVertical()) : clampItemSize(element, height, areaHeight, false));
    }

    private static double resolveItemAlignmentOffset(GridParticipant item, GridLayout grid, double extent, double size, boolean horizontal) {
        if (item.subgrid != null && (horizontal ? item.subgrid.columns : item.subgrid.rows).subgrid()) return 0;
        if (item.element == null)
            return resolveAlignmentOffset(resolveKeyword(horizontal ? grid.justifyItems : grid.alignItems, STRETCH), extent - size);
        FlowStyle style = item.element.getComputedStyle();
        Box box = Box.of(item.element);
        boolean physicalX = item.owner.element.getComputedStyle().inlineAxis(horizontal);
        double margins = physicalX ? box.getMarginHorizontal() : box.getMarginVertical();
        double free = extent - size - margins;
        boolean start = hasAutoMargin(style, physicalX, false), end = hasAutoMargin(style, physicalX, true);
        if (free > 0 && (start || end)) return start ? free / (end ? 2 : 1) : 0;
        return resolveAlignmentOffset(resolveItemAlignment(grid, style, horizontal), free);
    }

    private static double resolveItemBaseline(GridParticipant item, boolean last) {
        if (item.subgrid != null && !item.subgrid.items.isEmpty()) {
            GridNode child = item.subgrid;
            GridParticipant baseline = null;
            for (GridParticipant candidate : child.items) {
                int row = last ? candidate.row + candidate.rowSpan - 1 : candidate.row;
                int best = baseline == null ? 0 : last ? baseline.row + baseline.rowSpan - 1 : baseline.row;
                if (baseline == null || (last ? row > best : row < best)
                        || row == best && (last ? candidate.column >= baseline.column : candidate.column < baseline.column))
                    baseline = candidate;
            }
            baseline.used = resolveItemUsedSize(baseline, child.grid, child.columns, child.rows);
            double offset = child.rows.areaStart(baseline.row);
            KeywordValue alignment = baselineAlignment(baseline);
            if (alignment.contains("baseline")) offset += alignment.value().startsWith("last")
                    ? child.rows.span(baseline.row, baseline.rowSpan) - baseline.used.height() - baseline.baselineShift
                    : baseline.baselineShift;
            return Box.of(item.element).offset("top") + offset + resolveItemBaseline(baseline, last);
        }
        InlineContent text = item.text == null ? item.element.inlineContent() : item.text;
        if (text != null && text.content != null && !InlineContent.blank(text.content)) {
            Box box = item.element == null ? null : Box.of(item.element);
            double inset = box == null ? 0 : box.getMarginTop() + box.offset("top");
            double contentWidth = Math.max(EPSILON, item.used.width() - (box == null ? 0 : box.offset("left") + box.offset("right")));
            double preceding = last ? text.measuredHeight(item.wrapped == null ? text.wrapAtWidth(contentWidth) : item.wrapped) - text.lineHeight : 0;
            return inset + text.baseline() + Math.max(0, preceding);
        }
        if (item.element == null) return item.used.height();
        boolean horizontal = item.owner.element.getComputedStyle().inlineAxis(true);
        return Layout.baseline(item.element, item.used, last, horizontal);
    }

    public static double baseline(LayoutNode element, Size size, boolean last) {
        GridPass pass = getOrComputeLayout(element);
        FlowStyle style = element.getComputedStyle();
        boolean horizontal = style.inlineAxis(true);
        double extent = horizontal ? size.height() : size.width();
        GridParticipant target = last ? pass.lastBaseline : pass.firstBaseline;
        if (target == null) return horizontal ? extent : extent / 2;
        GridItemLayout item = pass.items.get(target.element);
        double offset = horizontal ? item.position.y : item.position.x;
        if (style.reversedAxis(!horizontal)) offset = extent - offset - item.size.width();
        return offset + resolveItemBaseline(target, last);
    }

    private static GridParticipant baselineItem(List<GridParticipant> items, boolean last) {
        GridParticipant selected = null;
        for (GridParticipant candidate : items) {
            if (candidate.element == null) continue;
            int row = last ? candidate.row + candidate.rowSpan : candidate.row;
            int best = selected == null ? 0 : last ? selected.row + selected.rowSpan : selected.row;
            if (selected == null || (last ? row > best : row < best)) {
                selected = candidate;
            } else if (row == best) {
                boolean aligned = baselineAlignment(candidate).contains("baseline");
                boolean preferred = baselineAlignment(selected).contains("baseline");
                if (aligned != preferred ? aligned : last ? candidate.column > selected.column : candidate.column < selected.column)
                    selected = candidate;
            }
        }
        return selected;
    }

    private static boolean isSubgrid(LayoutNode element) {
        if (element == null || element.parent() == null) return false;
        FlowStyle style = element.getComputedStyle();
        return style.isInFlow() && style.isGridDisplay() && element.parent().getComputedStyle().isGridDisplay()
                && (style.template.subgrid(true) || style.template.subgrid(false));
    }

    private static double edge(LayoutNode element, boolean horizontal, boolean end) {
        Box box = Box.of(element);
        return horizontal ? end ? box.getMarginRight() + box.offset("right") : box.getMarginLeft() + box.offset("left")
                : end ? box.getMarginBottom() + box.offset("bottom") : box.getMarginTop() + box.offset("top");
    }

    private static GridAxis subgridAxis(LayoutNode element, GridAxis parent, int start, int span, boolean horizontal) {
        GridAxis axis = new GridAxis();
        axis.parentAxis = parent;
        axis.parentStart = start;
        axis.explicit = span;
        axis.edgeStart = edge(element, horizontal, false);
        axis.edgeEnd = edge(element, horizontal, true);
        for (int i = 0; i < span; i++) axis.tracks.add(AUTO_TRACK);
        axis.collapsed = new boolean[span];
        parent.names.forEach((name, lines) -> {
            for (int line : lines) {
                int local = line + parent.origin - start;
                if (local >= 0 && local <= span) axis.name(name, local);
            }
        });
        FlowStyle style = element.getComputedStyle();
        style.template.subgridNames(horizontal, span, axis);
        refreshSubgridAxis(axis, horizontal ? style.columnGap : style.rowGap);
        return axis;
    }

    private static void refreshSubgridAxis(GridAxis axis, Dimension rawGap) {
        if (!axis.subgrid()) return;
        GridAxis parent = axis.parentAxis;
        int count = axis.explicit, start = axis.parentStart;
        boolean ready = parent.sizes != null;
        double area = ready ? parent.span(start, count) : 0;
        boolean normal = rawGap.auto();
        axis.gap = normal ? parent.gap : resolveGap(rawGap, area);
        axis.sizes = new double[count];
        axis.starts = new double[count];
        axis.ends = new double[count];
        for (int i = 0; i < count; i++) {
            double offset = ready ? parent.areaStart(start) : 0;
            double lo = ready ? parent.areaStart(start + i) - offset : 0;
            double hi = ready ? parent.areaEnd(start + i + 1) - offset : 0;
            double beforeGap = ready && i > 0 ? parent.areaStart(start + i) - parent.areaEnd(start + i) : parent.gap;
            double afterGap = ready && i + 1 < count ? parent.areaStart(start + i + 1) - parent.areaEnd(start + i + 1) : parent.gap;
            axis.starts[i] = lo - axis.edgeStart + (i == 0 ? axis.edgeStart : normal ? 0 : (axis.gap - beforeGap) / 2);
            axis.ends[i] = hi - axis.edgeStart - (i == count - 1 ? axis.edgeEnd : normal ? 0 : (axis.gap - afterGap) / 2);
            axis.sizes[i] = Math.max(0, axis.ends[i] - axis.starts[i]);
        }
        axis.extent = Math.max(0, area - axis.edgeStart - axis.edgeEnd);
    }

    private static GridNode prepareGrid(LayoutNode element, double width, double height, GridAxis columns, GridAxis rows) {
        FlowStyle style = element.getComputedStyle();
        if (columns == null) columns = templateAxis(element, width, true);
        if (rows == null) rows = templateAxis(element, height, false);
        columns.gap = columns.subgrid() ? columns.gap : resolveGap(style.columnGap, width);
        rows.gap = rows.subgrid() ? rows.gap : resolveGap(style.rowGap, height);
        GridNode node = new GridNode(element, width, height, columns, rows);
        prepareSubgrids(node);
        return node;
    }

    private static void prepareSubgrids(GridNode node) {
        for (GridParticipant item : node.items)
            if (isSubgrid(item.element)) {
                FlowStyle child = item.element.getComputedStyle();
                GridAxis subColumns = child.template.subgrid(true)
                        ? subgridAxis(item.element, node.columns, item.column, item.columnSpan, true) : null;
                GridAxis subRows = child.template.subgrid(false)
                        ? subgridAxis(item.element, node.rows, item.row, item.rowSpan, false) : null;
                item.subgrid = prepareGrid(item.element, Double.NaN, Double.NaN, subColumns, subRows);
            }
    }

    private static GridAxis templateAxis(LayoutNode element, double available, boolean horizontal) {
        FlowStyle style = element.getComputedStyle();
        boolean minimum = false;
        if (!Double.isFinite(available)) {
            Dimension max = horizontal ? style.maxWidthLength() : style.maxHeightLength();
            Dimension min = horizontal ? style.minWidthLength() : style.minHeightLength();
            Double bound = max.dependsOnPercentage() ? null : max.resolve(0);
            if (bound == null) {
                bound = min.dependsOnPercentage() ? null : min.resolve(0);
                minimum = bound != null;
            }
            if (bound != null) {
                Box box = Box.of(element);
                available = Math.max(0, bound - element.gutter(!style.inlineAxis(horizontal)) - (style.isBorderBox() ? horizontal
                        ? box.getBorderHorizontal() + box.getPaddingHorizontal()
                        : box.getBorderVertical() + box.getPaddingVertical() : 0));
            }
        }
        return new GridAxis(style.template.axis(horizontal, available,
                resolveGap(horizontal ? style.columnGap : style.rowGap, available), minimum));
    }

    private static void registerSubgrids(GridNode node, Map<LayoutNode, GridNode> nodes) {
        nodes.put(node.element, node);
        for (GridParticipant item : node.items) if (item.subgrid != null) registerSubgrids(item.subgrid, nodes);
    }

    private static List<GridParticipant> contributions(GridNode node, boolean horizontal) {
        List<GridParticipant> result = new ArrayList<>();
        for (GridParticipant item : node.items) {
            GridAxis inherited = item.subgrid == null ? null : horizontal ? item.subgrid.columns : item.subgrid.rows;
            if (inherited == null || !inherited.subgrid()) {
                item.measurementColumns = node.columns;
                result.add(item);
                continue;
            }
            List<GridParticipant> descendants = contributions(item.subgrid, horizontal);
            for (GridParticipant descendant : descendants) {
                int start = horizontal ? descendant.column : descendant.row;
                int span = horizontal ? descendant.columnSpan : descendant.rowSpan;
                GridParticipant proxy = new GridParticipant(descendant.element, descendant.text,
                        descendant.columnPlacement, descendant.rowPlacement);
                proxy.column = horizontal ? item.column + start : descendant.column;
                proxy.row = horizontal ? descendant.row : item.row + start;
                proxy.columnSpan = descendant.columnSpan;
                proxy.rowSpan = descendant.rowSpan;
                proxy.measurementColumns = descendant.measurementColumns;
                proxy.owner = descendant.owner;
                proxy.origin = descendant.origin == null ? descendant : descendant.origin;
                proxy.subgrid = descendant.subgrid;
                proxy.contributionStart = descendant.contributionStart;
                proxy.contributionExtra = descendant.contributionExtra;
                double halfGap = (inherited.gap - inherited.parentAxis.gap) / 2;
                proxy.contributionStart += start == 0 ? inherited.edgeStart : halfGap;
                proxy.contributionExtra += start == 0 ? inherited.edgeStart : halfGap;
                proxy.contributionExtra += start + span == inherited.explicit ? inherited.edgeEnd : halfGap;
                proxy.fixedContribution = descendant.fixedContribution == null ? null
                        : descendant.fixedContribution + proxy.contributionExtra - descendant.contributionExtra;
                result.add(proxy);
            }
            // Empty subgrids still contribute their edge box decorations.
            for (int end = 0; end < (inherited.explicit == 1 ? 1 : 2); end++) {
                GridParticipant edge = new GridParticipant(null, null, new GridRange(null, 1), new GridRange(null, 1));
                edge.column = item.column + (horizontal && end == 1 ? item.columnSpan - 1 : 0);
                edge.row = item.row + (!horizontal && end == 1 ? item.rowSpan - 1 : 0);
                edge.fixedContribution = inherited.explicit == 1 ? inherited.edgeStart + inherited.edgeEnd
                        : end == 0 ? inherited.edgeStart : inherited.edgeEnd;
                result.add(edge);
            }
        }
        return result;
    }

    private static void sizeColumns(GridNode node) {
        FlowStyle style = node.element.getComputedStyle();
        if (node.columns.subgrid()) refreshSubgridAxis(node.columns, style.columnGap);
        else computeTrackSizes(node.columns, contributions(node, true), node.width,
                resolveGap(style.columnGap, node.width), true, node.columns, node.grid.justifyContent);
        resolveIntrinsicTracks(node, true);
        for (GridParticipant item : node.items)
            if (item.subgrid != null) {
                GridNode child = item.subgrid;
                double area = node.columns.span(item.column, item.columnSpan);
                child.width = Math.max(0, area - edge(item.element, true, false) - edge(item.element, true, true));
                Double explicit = item.element.getComputedStyle().widthLength().resolve(area);
                if (explicit != null && !child.columns.subgrid()) {
                    Box box = Box.of(item.element);
                    child.width = Sizing.innerWidth(item.element, explicit - (item.element.getComputedStyle().isBorderBox()
                            ? box.getPaddingHorizontal() + box.getBorderHorizontal() : 0));
                }
                sizeColumns(child);
            }
    }

    private static void sizeRows(GridNode node) {
        FlowStyle style = node.element.getComputedStyle();
        for (GridParticipant item : node.items) if (item.subgrid != null) sizeRows(item.subgrid);
        if (node.rows.subgrid()) refreshSubgridAxis(node.rows, style.rowGap);
        else {
            List<GridParticipant> items = contributions(node, false);
            updateBaselineShifts(items, true);
            computeTrackSizes(node.rows, items, node.height,
                    resolveGap(style.rowGap, node.height), false, node.columns, node.grid.alignContent);
        }
        resolveIntrinsicTracks(node, false);
    }

    private static void resolveIntrinsicTracks(GridNode node, boolean horizontal) {
        GridAxis axis = horizontal ? node.columns : node.rows;
        if (axis.subgrid() || Double.isFinite(horizontal ? node.width : node.height)) return;
        FlowStyle style = node.element.getComputedStyle();
        Dimension rawGap = horizontal ? style.columnGap : style.rowGap;
        boolean tracks = axis.tracks.stream().anyMatch(t -> t.min.length() != null && t.min.length().dependsOnPercentage()
                || t.max.length() != null && t.max.length().dependsOnPercentage());
        double flexSum = axis.tracks.stream().mapToDouble(GridTrack::weight).sum();
        boolean fractional = flexSum > 0 && flexSum < 1;
        if (!tracks && !fractional && !rawGap.dependsOnPercentage()) return;
        axis.contentExtent = axis.extent;
        KeywordValue alignment = horizontal ? node.grid.justifyContent : node.grid.alignContent;
        if (tracks || fractional) {
            List<GridParticipant> items = contributions(node, horizontal);
            if (!horizontal) updateBaselineShifts(items, true);
            computeTrackSizes(axis, items, axis.contentExtent,
                    resolveGap(rawGap, axis.contentExtent), horizontal, node.columns, alignment);
        } else positionTracks(axis, Double.NaN, resolveGap(rawGap, axis.contentExtent), alignment);
    }

    private static GridPass measureSubgrid(GridNode node) {
        if (!node.sizing) {
            node.sizing = true;
            try {
                boolean intrinsicColumns = !node.columns.subgrid() && !Double.isFinite(node.width);
                if (node.columns.sizes == null || intrinsicColumns) sizeColumns(node);
                if (node.rows.sizes == null || intrinsicColumns) sizeRows(node);
            } finally {
                node.sizing = false;
            }
        }
        return new GridPass(new IdentityHashMap<>(), java.util.Collections.emptyList(), node.columns, node.rows,
                new Size(Math.max(0, node.columns.contentExtent()), Math.max(0, node.rows.contentExtent())));
    }

    private static GridPass computeGridLayout(LayoutNode parent, double width, double height) {
        GridNode node = prepareGrid(parent, width, height, null, null);
        Map<LayoutNode, GridNode> previous = ACTIVE_SUBGRIDS.get();
        Map<LayoutNode, GridNode> nodes = new IdentityHashMap<>();
        if (previous != null) nodes.putAll(previous);
        for (GridParticipant item : node.items) if (item.subgrid != null) registerSubgrids(item.subgrid, nodes);
        ACTIVE_SUBGRIDS.set(nodes);
        Object context = nodes.isEmpty() ? null : LayoutMeasureCache.setContext(node);
        try {
            sizeColumns(node);
            if (!nodes.isEmpty()) LayoutMeasureCache.setContext(new Object());
            sizeRows(node);
            if (!nodes.isEmpty()) LayoutMeasureCache.setContext(new Object());
            // Percentage heights become definite after row sizing. Revisit the affected
            // automatic columns once with their transferred inline contributions.
            for (GridParticipant item : node.items) {
                if (item.element == null || !item.element.hasIntrinsicSize()) continue;
                FlowStyle style = item.element.getComputedStyle();
                if (style.aspectRatio != null && style.width.auto() && style.height.dependsOnPercentage()) {
                    sizeColumns(node);
                    break;
                }
            }
            return finishLayout(node);
        } finally {
            if (!nodes.isEmpty()) LayoutMeasureCache.setContext(context);
            if (previous == null) ACTIVE_SUBGRIDS.remove();
            else ACTIVE_SUBGRIDS.set(previous);
        }
    }

    private static GridPass finishLayout(GridNode node) {
        LayoutNode parent = node.element;
        GridLayout grid = node.grid;
        GridAxis columns = node.columns, rows = node.rows;
        FlowStyle style = parent.getComputedStyle();
        refreshSubgridAxis(columns, style.columnGap);
        refreshSubgridAxis(rows, style.rowGap);
        List<GridParticipant> items = node.items;
        for (GridParticipant item : items)
            if (item.subgrid != null) {
                GridNode child = item.subgrid;
                double area = rows.span(item.row, item.rowSpan);
                FlowStyle childStyle = item.element.getComputedStyle();
                Double declared = childStyle.heightLength().resolve(area);
                KeywordValue alignment = resolveItemAlignment(grid, childStyle, false);
                if (!child.rows.subgrid() && (declared != null || alignment.is("normal") || alignment.is("stretch"))) {
                    Box childBox = Box.of(item.element);
                    child.height = declared == null ? Math.max(0, area - edge(item.element, false, false) - edge(item.element, false, true))
                            : Sizing.innerHeight(item.element, declared - (childStyle.isBorderBox() ? childBox.getBorderVertical() + childBox.getPaddingVertical() : 0));
                    sizeRows(child);
                }
            }
        if (!rows.subgrid()) {
            refreshDescendantRows(node);
            updateBaselineShifts(contributions(node, false), false);
        }
        Box box = Box.of(parent);
        IdentityHashMap<LayoutNode, GridItemLayout> result = new IdentityHashMap<>();
        List<DirectTextLayout> text = new ArrayList<>();
        boolean horizontal = style.inlineAxis(true);
        for (GridParticipant item : items) item.used = resolveItemUsedSize(item, grid, columns, rows);
        for (GridParticipant item : items) {
            double w = columns.span(item.column, item.columnSpan), h = rows.span(item.row, item.rowSpan);
            double inline = horizontal ? item.used.width() : item.used.height();
            double block = horizontal ? item.used.height() : item.used.width();
            double dx = resolveItemAlignmentOffset(item, grid, w, inline, true);
            double dy = resolveItemAlignmentOffset(item, grid, h, block, false);
            KeywordValue align = baselineAlignment(item);
            if (align.contains("baseline")) {
                dy = align.value().startsWith("last") ? h - block - item.baselineShift : item.baselineShift;
            }
            double columnStart = columns.areaStart(item.column);
            double rowStart = rows.areaStart(item.row);
            Box child = item.element == null ? null : Box.of(item.element);
            if (style.reversedAxis(horizontal)) {
                double width = Double.isFinite(node.width) ? node.width : columns.contentExtent();
                columnStart = width - columns.areaEnd(item.column + item.columnSpan);
                double margins = child == null ? 0 : horizontal ? child.getMarginHorizontal() : child.getMarginVertical();
                dx = w - inline - margins - dx;
            }
            if (style.reversedAxis(!horizontal)) {
                double height = Double.isFinite(node.height) ? node.height : rows.contentExtent();
                rowStart = height - rows.areaEnd(item.row + item.rowSpan);
                double margins = child == null ? 0 : horizontal ? child.getMarginVertical() : child.getMarginHorizontal();
                dy = h - block - margins - dy;
            }
            double areaX = box.offset("left") + (horizontal ? columnStart : rowStart);
            double areaY = box.offset("top") + (horizontal ? rowStart : columnStart);
            Position position = new Position(areaX + (horizontal ? dx : dy), areaY + (horizontal ? dy : dx));
            if (item.element != null) {
                Layout.ContainingArea area = new Layout.ContainingArea(areaX, areaY, horizontal ? w : h, horizontal ? h : w);
                result.put(item.element, new GridItemLayout(position, item.used, item.subgrid, area));
            } else text.add(new DirectTextLayout(item.text, position, item.wrapped));
        }
        double inline = Math.max(0, columns.contentExtent());
        double block = Math.max(0, rows.contentExtent());
        GridPass pass = new GridPass(result, text, columns, rows, horizontal ? new Size(inline, block) : new Size(block, inline));
        pass.firstBaseline = baselineItem(items, false);
        pass.lastBaseline = baselineItem(items, true);
        return pass;
    }

    private static KeywordValue baselineAlignment(GridParticipant item) {
        if (item.subgrid != null && item.subgrid.rows.subgrid()) return STRETCH;
        if (item.element == null) return resolveKeyword(item.owner.grid.alignItems, STRETCH);
        FlowStyle style = item.element.getComputedStyle();
        boolean blockX = item.owner.element.getComputedStyle().inlineAxis(false);
        if (hasAutoMargin(style, blockX, false) || hasAutoMargin(style, blockX, true)) return STRETCH;
        return resolveItemAlignment(item.owner.grid, style, false);
    }

    private static void refreshDescendantRows(GridNode node) {
        for (GridParticipant item : node.items)
            if (item.subgrid != null) {
                refreshSubgridAxis(item.subgrid.rows, item.element.getComputedStyle().rowGap);
                refreshDescendantRows(item.subgrid);
            }
    }

    private static void updateBaselineShifts(List<GridParticipant> items, boolean intrinsic) {
        Map<Integer, Double> groups = new LinkedHashMap<>();
        Map<GridParticipant, Double> metrics = new IdentityHashMap<>();
        for (GridParticipant item : items) {
            item.baselineShim = 0;
            GridParticipant original = item.origin == null ? item : item.origin;
            original.baselineShift = 0;
            if (item.fixedContribution != null) continue;
            KeywordValue align = baselineAlignment(item);
            if (!align.contains("baseline")) continue;
            // Auto-sized subgrid exports depend on their parent's intrinsic track sizing.
            if (intrinsic && item.subgrid != null && item.element.getComputedStyle().heightLength().resolve(0) == null)
                continue;
            GridNode owner = item.owner;
            if (intrinsic) {
                double width = owner.columns.span(original.column, original.columnSpan);
                double height = measureItemContribution(original, false, true, owner.columns);
                if (item.element != null) {
                    Box box = Box.of(item.element);
                    boolean horizontal = owner.element.getComputedStyle().inlineAxis(true);
                    double margin = horizontal ? box.getMarginHorizontal() : box.getMarginVertical();
                    width = clampItemSize(item.element, width - margin, width, horizontal);
                    height -= horizontal ? box.getMarginVertical() : box.getMarginHorizontal();
                }
                item.used = owner.element.getComputedStyle().inlineAxis(true) ? new Size(width, height) : new Size(height, width);
            } else item.used = resolveItemUsedSize(original, owner.grid, owner.columns, owner.rows);
            boolean last = align.value().startsWith("last");
            double baseline = resolveItemBaseline(item, last);
            double block = owner.element.getComputedStyle().inlineAxis(true) ? item.used.height() : item.used.width();
            double metric = last ? block - baseline + item.contributionExtra - item.contributionStart
                    : baseline + item.contributionStart;
            metrics.put(item, metric);
            int key = (last ? item.row + item.rowSpan - 1 : item.row) * 2 + (last ? 1 : 0);
            groups.merge(key, metric, Math::max);
        }
        for (Map.Entry<GridParticipant, Double> entry : metrics.entrySet()) {
            GridParticipant item = entry.getKey();
            boolean last = baselineAlignment(item).value().startsWith("last");
            int key = (last ? item.row + item.rowSpan - 1 : item.row) * 2 + (last ? 1 : 0);
            double shift = groups.get(key) - entry.getValue();
            (item.origin == null ? item : item.origin).baselineShift = shift;
            if (intrinsic) item.baselineShim = shift;
        }
    }

    /**
     * Absolute grid children use existing tracks and never create or occupy tracks.
     */
    public static Layout.ContainingArea absoluteArea(LayoutNode element, LayoutNode containingBlock) {
        if (containingBlock == null || !containingBlock.getComputedStyle().isGridDisplay()
                || !"absolute".equals(element.getComputedStyle().position)
                || LAYOUT_IN_PROGRESS.get().contains(containingBlock)) return null;
        Box box = Box.of(containingBlock);
        Size client = box.metrics().clientSize();
        GridPass result = getOrComputeLayout(containingBlock);
        if (result.columns == null) return null;
        FlowStyle grid = containingBlock.getComputedStyle();
        FlowStyle style = element.getComputedStyle();
        double[] x = resolveAbsoluteAxis(result, grid, style, true, client.width(),
                box.getPaddingLeft(), box.getPaddingRight());
        double[] y = resolveAbsoluteAxis(result, grid, style, false, client.height(),
                box.getPaddingTop(), box.getPaddingBottom());
        return new Layout.ContainingArea(box.getBorderLeft() + containingBlock.gutters().left() + x[0],
                box.getBorderTop() + containingBlock.gutters().top() + y[0], Math.max(0, x[1] - x[0]), Math.max(0, y[1] - y[0]));
    }

    private static double[] resolveAbsoluteAxis(GridPass pass, FlowStyle grid, FlowStyle item, boolean horizontal,
                                                double extent, double before, double after) {
        boolean columns = grid.inlineAxis(horizontal);
        boolean reversed = grid.reversedAxis(horizontal);
        GridAxis axis = columns ? pass.columns : pass.rows;
        GridLine start = columns ? item.gridColumnStart : item.gridRowStart;
        GridLine end = columns ? item.gridColumnEnd : item.gridRowEnd;
        Integer a = resolveLine(axis, start, false), b = resolveLine(axis, end, true);
        if (a != null && b != null) {
            if (a.equals(b)) b = a + 1;
            else if (a > b) {
                int swap = a;
                a = b;
                b = swap;
            }
        } else if (start.span() && b != null) a = b - namedSpan(axis, b, start, true);
        else if (end.span() && a != null) b = a + namedSpan(axis, a, end, false);

        // Auto and missing lines use the outer padding edges. Existing lines
        // are measured from the content edge, on opposite sides of a gutter.
        double paddingStart = reversed ? after : before;
        int count = axis.tracks.size();
        double lo = 0, hi = extent;
        if (a != null && a >= -axis.origin && a <= count - axis.origin)
            lo = paddingStart + axis.areaStart(a + axis.origin);
        if (b != null && b >= -axis.origin && b <= count - axis.origin) {
            int line = b + axis.origin;
            hi = paddingStart + (line == 0 ? axis.areaStart(0) : axis.areaEnd(line));
        }
        return reversed ? new double[]{extent - hi, extent - lo} : new double[]{lo, hi};
    }

    public static Layout.ContainingArea inFlowArea(LayoutNode element, LayoutNode parent) {
        GridItemLayout item = getOrComputeLayout(parent).items.get(element);
        return item == null ? null : item.area;
    }

    /**
     * GridLayout 自动放置和盒对齐关键字，与 FlexLayout 使用相同的取值接口。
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

    private static final class GridAxis extends GridTemplate.GridAxis {
        GridAxis() {}

        GridAxis(GridTemplate.GridAxis template) {
            tracks.addAll(template.tracks);
            autoFit.or(template.autoFit);
            template.names.forEach((name, lines) -> names.put(name, new ArrayList<>(lines)));
            explicit = template.explicit;
            fallbackSubgrid = template.fallbackSubgrid;
        }

        int origin;
        double[] sizes, starts, ends;
        boolean[] collapsed;
        double extent;
        double contentExtent = Double.NaN;
        GridAxis parentAxis;
        int parentStart;
        double edgeStart, edgeEnd, gap;

        boolean subgrid() {
            return parentAxis != null;
        }

        double contentExtent() {
            return Double.isNaN(contentExtent) ? extent : contentExtent;
        }

        List<GridTrack> implicit(List<GridTrack> raw) {
            return fallbackSubgrid ? java.util.Arrays.asList(AUTO_TRACK) : raw;
        }

        void extend(int before, int after, List<GridTrack> implicit) {
            if (subgrid()) return;
            origin = Math.min(MAX_TRACKS - 1, Math.max(0, before));
            int explicitSize = tracks.size();
            ArrayList<GridTrack> all = new ArrayList<>();
            for (int i = -origin; i < 0; i++) {
                all.add(implicit.get(Math.floorMod(i, implicit.size())));
            }
            all.addAll(tracks);
            int count = Math.min(MAX_TRACKS, Math.max(all.size(), origin + after));
            while (all.size() < count) {
                all.add(implicit.get(Math.floorMod(all.size() - origin - explicitSize, implicit.size())));
            }
            if (all.size() > MAX_TRACKS) all.subList(MAX_TRACKS, all.size()).clear();
            tracks.clear();
            tracks.addAll(all);
            collapsed = new boolean[tracks.size()];
        }

        double areaStart(int line) {
            return line < starts.length ? starts[Math.max(0, line)] : extent;
        }

        double areaEnd(int line) {
            return line > 0 ? ends[Math.min(ends.length, line) - 1] : 0;
        }

        double span(int start, int span) {
            return Math.max(0, areaEnd(start + span) - areaStart(start));
        }
    }

    private static final class GridRange {
        final Integer start;
        final int span;

        private GridRange(Integer start, int span) {
            this.start = start;
            this.span = span;
        }

        public Integer start() {
            return start;
        }

        public int span() {
            return span;
        }

    }

    private static final class GridParticipant {
        final LayoutNode element;
        final InlineContent text;
        final GridRange columnPlacement, rowPlacement;
        int column, row, columnSpan, rowSpan;
        Size used;
        InlineContent.WrappedText wrapped;
        GridNode subgrid, owner;
        GridParticipant origin;
        double baselineShift, baselineShim, contributionStart;
        GridAxis measurementColumns;
        double contributionExtra;
        Double fixedContribution;

        GridParticipant(LayoutNode element, InlineContent text, GridRange column, GridRange row) {
            this.element = element;
            this.text = text;
            this.columnPlacement = column;
            this.rowPlacement = row;
            columnSpan = column.span;
            rowSpan = row.span;
        }

        int order() {
            return element == null ? 0 : FlexLayout.resolveOrder(element);
        }
    }

    private static final class GridItemLayout {
        final Position position;
        final Size size;
        final GridNode subgrid;
        final Layout.ContainingArea area;

        private GridItemLayout(Position position, Size size, GridNode subgrid, Layout.ContainingArea area) {
            this.position = position;
            this.size = size;
            this.subgrid = subgrid;
            this.area = area;
        }

        public Position position() {
            return position;
        }

        public Size size() {
            return size;
        }

        public GridNode subgrid() {
            return subgrid;
        }

        public Layout.ContainingArea area() {
            return area;
        }

    }

    private static final class GridPass {
        GridParticipant firstBaseline, lastBaseline;
        static final GridPass EMPTY = new GridPass(new IdentityHashMap<>(), java.util.Collections.emptyList(), null, null, Size.ZERO);
        final IdentityHashMap<LayoutNode, GridItemLayout> items;
        final List<DirectTextLayout> text;
        final GridAxis columns;
        final GridAxis rows;
        final Size content;

        private GridPass(IdentityHashMap<LayoutNode, GridItemLayout> items, List<DirectTextLayout> text,
                         GridAxis columns, GridAxis rows, Size content) {
            this.items = items;
            this.text = text;
            this.columns = columns;
            this.rows = rows;
            this.content = content;
        }

        public IdentityHashMap<LayoutNode, GridItemLayout> items() {
            return items;
        }

        public List<DirectTextLayout> text() {
            return text;
        }

        public GridAxis columns() {
            return columns;
        }

        public GridAxis rows() {
            return rows;
        }

        public Size content() {
            return content;
        }
    }

    private static final class Occupancy {
        final Map<Integer, BitSet> lines = new LinkedHashMap<>();

        boolean fits(int major, int minor, int majorSpan, int minorSpan, int minorCount) {
            if (minor < 0 || minor + minorSpan > minorCount || major < 0 || major + majorSpan > MAX_TRACKS)
                return false;
            for (int i = major; i < major + majorSpan; i++) {
                BitSet occupied = lines.get(i);
                if (occupied == null) continue;
                int next = occupied.nextSetBit(minor);
                if (next >= 0 && next < minor + minorSpan) return false;
            }
            return true;
        }

        void mark(int major, int minor, int majorSpan, int minorSpan) {
            for (int i = major; i < Math.min(MAX_TRACKS, major + majorSpan); i++)
                lines.computeIfAbsent(i, ignored -> new BitSet()).set(minor, Math.min(MAX_TRACKS, minor + minorSpan));
        }
    }

    private static final class GridNode {
        final LayoutNode element;
        final GridLayout grid;
        final GridAxis columns, rows;
        final List<GridParticipant> items;
        double width, height;
        boolean sizing;

        GridNode(LayoutNode element, double width, double height, GridAxis columns, GridAxis rows) {
            this.element = element;
            this.grid = GridLayout.of(element);
            this.width = width;
            this.height = height;
            this.columns = columns;
            this.rows = rows;
            FlowStyle style = element.getComputedStyle();
            applyTemplateAreas(style, columns, rows);
            items = buildParticipants(element, columns, rows);
            placeItems(items, columns, rows, style, grid);
            for (GridParticipant item : items) item.owner = this;
        }
    }
}
