package com.sighs.apricitylayout.layout.table;


import com.sighs.apricitylayout.api.measure.MeasurementScope;
import com.sighs.apricitylayout.api.geometry.Position;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.api.style.TableStyle;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.layout.block.NormalFlow;
import com.sighs.apricitylayout.measure.LayoutMeasureCache;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.value.Dimension;
import com.sighs.apricitylayout.value.FlowStyle;

import java.util.*;

/**
 * Shared columns, spans and row-group geometry for automatic tables.
 */
public final class TableLayout {
    private static final ThreadLocal<Set<LayoutNode>> RESOLVING = ThreadLocal.withInitial(
            () -> Collections.newSetFromMap(new IdentityHashMap<>()));

    private static boolean isGroup(String display) {
        return "table-row-group".equals(display) || "table-header-group".equals(display)
                || "table-footer-group".equals(display);
    }

    public static LayoutNode owner(LayoutNode element) {
        if (element == null) return null;
        String display = element.getComputedStyle().display;
        if ("table".equals(display)) return element;
        if (!element.getComputedStyle().style.display().isTableStructure() && !"table-cell".equals(display))
            return null;
        for (LayoutNode current = element.parent(); current != null; current = current.parent()) {
            display = current.getComputedStyle().display;
            if ("table".equals(display)) return current;
            if (!isGroup(display) && !"table-row".equals(display)) return null;
        }
        return null;
    }

    public static Size resolveAssignedSize(LayoutNode element) {
        LayoutNode table = owner(element);
        if (table == null || table == element || RESOLVING.get().contains(table)) return null;
        Entry entry = layout(table, null).entries.get(element);
        return entry == null ? null : entry.size;
    }

    public static Position computeChildPosition(LayoutNode element, LayoutNode parent) {
        LayoutNode table = owner(parent);
        if (table == null || table == parent && anonymousCell(table))
            return NormalFlow.computeChildPosition(element, parent, parent.children());
        Entry entry = layout(table, null).entries.get(element);
        return entry == null ? Position.ZERO : entry.position;
    }

    public static Size computeContentSize(LayoutNode element) {
        LayoutNode table = owner(element);
        if (table == null || table == element && anonymousCell(table)) return NormalFlow.computeContentSize(element);
        Result result = layout(table, null);
        if (table == element) return result.content;
        Entry entry = result.entries.get(element);
        return entry == null ? Size.ZERO : entry.size;
    }

    private static boolean anonymousCell(LayoutNode table) {
        boolean hasContent = false;
        for (LayoutNode child : table.children()) {
            FlowStyle style = child.getComputedStyle();
            if (!style.isInFlow()) continue;
            if (style.display.startsWith("table-")) return false;
            hasContent = true;
        }
        return hasContent;
    }

    public static Size contentAtWidth(LayoutNode table, double width) {
        if (table.children().isEmpty() && !table.textContent().isEmpty()) {
            double height = table.inlineContent().measuredHeight(table.inlineContent().wrapAtWidth(width));
            return new Size(width, height);
        }
        if (anonymousCell(table)) return NormalFlow.contentAtWidth(table, width);
        return layout(table, width).content;
    }

    private static Result layout(LayoutNode table, Double forcedWidth) {
        Set<LayoutNode> resolving = RESOLVING.get();
        if (!resolving.add(table)) return Result.EMPTY;
        try {
            FlowStyle style = table.getComputedStyle();
            Box box = Box.of(table);
            double horizontal = box.getBorderHorizontal() + box.getPaddingHorizontal();
            double basis = Sizing.getScaleWidth(table);
            Double constraint = Sizing.getNaturalContentWidthConstraint(table);
            boolean natural = Sizing.isNaturalMeasurementContext();
            boolean minimum = Sizing.isMinContentMeasurementContext();
            Double explicit = natural && constraint == null && style.widthLength().dependsOnPercentage()
                    ? null : style.widthLength().resolve(basis);
            Size assigned = natural ? null : table.size.get();
            double available = Math.max(0, basis - horizontal - box.getMarginHorizontal());
            boolean definite = forcedWidth != null || constraint != null || assigned != null || explicit != null;
            double width = forcedWidth != null ? forcedWidth : Sizing.innerWidth(table, constraint != null ? constraint
                    : assigned != null ? assigned.width() - horizontal
                    : explicit != null ? explicit - (style.isBorderBox() ? horizontal : 0)
                    : natural ? Double.NaN : available);
            boolean vertical = !style.inlineAxis(true);
            if (vertical) {
                Double height = Sizing.resolveOwnExplicitContentHeight(table);
                definite = height != null || assigned != null;
                width = assigned != null ? box.innerSize().height()
                        : height != null ? height : Double.NaN;
            }
            if (minimum) width = 0;
            double block = assigned == null ? Double.NaN : vertical ? assigned.width() : assigned.height();
            int mode = definite ? LayoutMeasureCache.LAYOUT_TABLE : LayoutMeasureCache.LAYOUT_TABLE_AUTO;
            Result cached = (Result) LayoutMeasureCache.getObject(mode, table, width, block, natural);
            if (cached != null) return cached;
            MeasurementScope.recordMeasurement();
            Result result = compute(table, width, definite, block);
            LayoutMeasureCache.putObject(mode, table, width, block, natural, result);
            return result;
        } finally {
            resolving.remove(table);
            if (resolving.isEmpty()) RESOLVING.remove();
        }
    }

    private static Result compute(LayoutNode table, double available, boolean definite, double assignedBlock) {
        FlowStyle tableStyle = table.getComputedStyle();
        boolean vertical = !tableStyle.inlineAxis(true);
        List<Section> sections = sections(table);
        List<LayoutNode> rows = new ArrayList<>();
        List<Cell> cells = new ArrayList<>();
        int columnCount = 0;
        for (Section section : sections) {
            int first = rows.size();
            rows.addAll(section.rows);
            List<Integer> occupied = new ArrayList<>();
            for (int r = first; r < rows.size(); r++) {
                int column = 0;
                for (LayoutNode element : rows.get(r).children()) {
                    FlowStyle style = element.getComputedStyle();
                    if (!style.isInFlow() || !"table-cell".equals(style.display)) continue;
                    while (column < occupied.size() && occupied.get(column) > r) column++;
                    int colspan = span(element, "colspan", 1000);
                    int rowspan = span(element, "rowspan", 65534);
                    rowspan = rowspan == 0 ? rows.size() - r : Math.min(rowspan, rows.size() - r);
                    while (occupied.size() < column + colspan) occupied.add(0);
                    for (int c = column; c < column + colspan; c++)
                        occupied.set(c, Math.max(occupied.get(c), r + rowspan));
                    Size minSize = Sizing.unconstrainedNatural(element, true);
                    Size maxSize = Sizing.unconstrainedNatural(element, false);
                    double minimum = vertical ? minSize.height() : minSize.width();
                    double preferred = vertical ? maxSize.height() : maxSize.width();
                    Dimension length = vertical ? style.heightLength() : style.widthLength();
                    double percent = length.isPercent() ? Math.max(0, length.resolveOr(0, 1)) : -1;
                    Double specified = length.dependsOnPercentage() ? null : length.resolve(0);
                    if (specified != null) {
                        Box box = Box.of(element);
                        double decoration = vertical ? box.getPaddingVertical() + box.getBorderVertical()
                                : box.getPaddingHorizontal() + box.getBorderHorizontal();
                        preferred = Math.max(minimum, specified + (style.isBorderBox() ? 0 : decoration));
                    }
                    cells.add(new Cell(element, r, column, colspan, rowspan, minimum, preferred, percent, specified != null));
                    column += colspan;
                    columnCount = Math.max(columnCount, column);
                }
            }
        }
        TableColumns.Column[] columns = new TableColumns.Column[columnCount];
        for (int i = 0; i < columnCount; i++) columns[i] = new TableColumns.Column();
        for (Cell cell : cells) {
            columns[cell.column].active = true;
            if (cell.colspan == 1) TableColumns.encompass(columns[cell.column], cell.minimum,
                    cell.preferred, cell.percent, cell.constrained);
        }
        cells.stream().filter(c -> c.colspan > 1)
                .sorted(Comparator.comparingInt(Cell::colspan).thenComparingInt(Cell::column))
                .forEach(c -> TableColumns.span(columns, c.column, c.colspan, c.minimum, c.preferred, c.percent, c.constrained));
        TableColumns.clampPercentages(columns);
        double maximum = TableColumns.preferredWidth(columns);
        double target = !definite && Double.isFinite(available) ? Math.min(maximum, available) : available;
        double[] widths = TableColumns.distribute(columns, target, true);
        double[] xs = offsets(widths);
        double width = xs[columnCount];
        if (columnCount == 0 && definite && Double.isFinite(available)) width = Math.max(0, available);

        double[] heights = new double[rows.size()];
        boolean[] constrained = new boolean[rows.size()], starts = new boolean[rows.size()];
        for (int r = 0; r < rows.size(); r++) {
            FlowStyle row = rows.get(r).getComputedStyle();
            Dimension height = vertical ? row.width : row.height;
            Double specified = height.dependsOnPercentage() ? null : height.resolve(0);
            constrained[r] = specified != null;
            if (specified != null) heights[r] = Math.max(0, specified);
        }
        List<TallCell> tall = new ArrayList<>();
        for (Cell cell : cells) {
            Box box = Box.of(cell.element);
            FlowStyle style = cell.element.getComputedStyle();
            double height = vertical ? Sizing.natural(cell.element).width() : Sizing.naturalAtContentWidth(cell.element, Math.max(0,
                    xs[cell.column + cell.colspan] - xs[cell.column] - box.getPaddingHorizontal() - box.getBorderHorizontal())).height();
            if (vertical) {
                double edges = style.isBorderBox() ? 0 : box.getBorderHorizontal() + box.getPaddingHorizontal();
                height = Math.max(height, style.width.resolveOr(0, 0) + edges);
            }
            if (cell.rowspan == 1) {
                heights[cell.row] = Math.max(heights[cell.row], height);
                Dimension length = vertical ? style.width : style.height;
                constrained[cell.row] |= !length.dependsOnPercentage() && length.resolve(0) != null;
            } else {
                starts[cell.row] = true;
                tall.add(new TallCell(cell, height));
            }
        }
        tall.sort(Comparator.comparingInt((TallCell t) -> t.cell.row + t.cell.rowspan)
                .thenComparingInt(t -> t.cell.rowspan));
        for (TallCell t : tall)
            TableRows.distribute(heights, constrained, starts, t.cell.row, t.cell.rowspan, t.height);
        Box tableBox = Box.of(table);
        double blockEdges = vertical ? tableBox.getPaddingHorizontal() + tableBox.getBorderHorizontal()
                : tableBox.getPaddingVertical() + tableBox.getBorderVertical();
        Dimension minimum = vertical ? tableStyle.minWidth : tableStyle.minHeight;
        double gutter = table.gutter(!vertical);
        double minimumBlock = minimum.resolveOr(0, vertical ? Sizing.getScaleWidth(table) : Sizing.getScaleHeight(table))
                - (table.usesOuterSizeLimits() ? blockEdges : 0) - gutter;
        if (Double.isFinite(assignedBlock)) minimumBlock = Math.max(minimumBlock, assignedBlock - blockEdges - gutter);
        if (!rows.isEmpty() && minimumBlock > 0)
            TableRows.distribute(heights, constrained, starts, 0, rows.size(), minimumBlock);
        double[] ys = offsets(heights);
        double blockSize = ys[rows.size()];
        boolean reversed = tableStyle.reversedAxis(vertical);
        IdentityHashMap<LayoutNode, Entry> entries = new IdentityHashMap<>();
        for (Cell cell : cells) {
            double inline = xs[cell.column + cell.colspan] - xs[cell.column];
            double block = ys[cell.row + cell.rowspan] - ys[cell.row];
            double start = tableStyle.reversedAxis(!vertical) ? width - xs[cell.column] - inline : xs[cell.column];
            entries.put(cell.element, new Entry(vertical ? new Position(0, start) : new Position(start, 0),
                    vertical ? new Size(block, inline) : new Size(inline, block)));
        }
        int first = 0;
        for (Section section : sections) {
            int end = first + section.rows.size();
            double extent = ys[end] - ys[first];
            double offset = reversed ? blockSize - ys[end] : ys[first];
            double x = tableBox.offset("left") + (vertical ? offset : 0);
            double y = tableBox.offset("top") + (vertical ? 0 : offset);
            if (section.element != null) {
                entries.put(section.element, new Entry(new Position(x, y),
                        vertical ? new Size(extent, width) : new Size(width, extent)));
                x = y = 0;
            }
            for (int r = first; r < end; r++) {
                double pos = reversed ? ys[end] - ys[r + 1] : ys[r] - ys[first];
                entries.put(rows.get(r), new Entry(vertical ? new Position(x + pos, y) : new Position(x, y + pos),
                        vertical ? new Size(heights[r], width) : new Size(width, heights[r])));
            }
            first = end;
        }
        return new Result(entries, vertical ? new Size(blockSize, width) : new Size(width, blockSize));
    }

    private static double[] offsets(double[] sizes) {
        double[] result = new double[sizes.length + 1];
        for (int i = 0; i < sizes.length; i++) result[i + 1] = result[i] + sizes[i];
        return result;
    }

    private static List<Section> sections(LayoutNode table) {
        List<Section> result = new ArrayList<>();
        Section header = null, footer = null, direct = null;
        // shortcut: well-formed table structure only; add anonymous box repair with full CSS tables.
        for (LayoutNode child : table.children()) {
            FlowStyle style = child.getComputedStyle();
            if (!style.isInFlow()) continue;
            if (isGroup(style.display)) {
                direct = null;
                List<LayoutNode> rows = new ArrayList<>();
                for (LayoutNode row : child.children())
                    if (row.getComputedStyle().isInFlow()
                            && "table-row".equals(row.getComputedStyle().display)) rows.add(row);
                Section section = new Section(child, rows);
                if (header == null && "table-header-group".equals(style.display)) header = section;
                else if (footer == null && "table-footer-group".equals(style.display)) footer = section;
                else result.add(section);
            } else if ("table-row".equals(style.display)) {
                if (direct == null) {
                    direct = new Section(null, new ArrayList<>());
                    result.add(direct);
                }
                direct.rows.add(child);
            } else direct = null;
        }
        if (header != null) result.add(0, header);
        if (footer != null) result.add(footer);
        return result;
    }

    static int span(LayoutNode cell, String name, int limit) {
        TableStyle table = cell.style().table();
        return Math.min(limit, "colspan".equals(name) ? table.columnSpan() : table.rowSpan());
    }

    private static final class Entry {
        final Position position;
        final Size size;

        private Entry(Position position, Size size) {
            this.position = position;
            this.size = size;
        }

        public Position position() {
            return position;
        }

        public Size size() {
            return size;
        }

    }

    private static final class Section {
        final LayoutNode element;
        final List<LayoutNode> rows;

        private Section(LayoutNode element, List<LayoutNode> rows) {
            this.element = element;
            this.rows = rows;
        }

        public LayoutNode element() {
            return element;
        }

        public List<LayoutNode> rows() {
            return rows;
        }

    }

    private static final class Cell {
        final LayoutNode element;
        final int row;
        final int column;
        final int colspan;
        final int rowspan;
        final double minimum;
        final double preferred;
        final double percent;
        final boolean constrained;

        private Cell(LayoutNode element, int row, int column, int colspan, int rowspan,
                     double minimum, double preferred, double percent, boolean constrained) {
            this.element = element;
            this.row = row;
            this.column = column;
            this.colspan = colspan;
            this.rowspan = rowspan;
            this.minimum = minimum;
            this.preferred = preferred;
            this.percent = percent;
            this.constrained = constrained;
        }

        public LayoutNode element() {
            return element;
        }

        public int row() {
            return row;
        }

        public int column() {
            return column;
        }

        public int colspan() {
            return colspan;
        }

        public int rowspan() {
            return rowspan;
        }

        public double minimum() {
            return minimum;
        }

        public double preferred() {
            return preferred;
        }

        public double percent() {
            return percent;
        }

        public boolean constrained() {
            return constrained;
        }

    }

    private static final class TallCell {
        final Cell cell;
        final double height;

        private TallCell(Cell cell, double height) {
            this.cell = cell;
            this.height = height;
        }

        public Cell cell() {
            return cell;
        }

        public double height() {
            return height;
        }

    }

    private static final class Result {
        static final Result EMPTY = new Result(new IdentityHashMap<>(), Size.ZERO);
        final IdentityHashMap<LayoutNode, Entry> entries;
        final Size content;

        private Result(IdentityHashMap<LayoutNode, Entry> entries, Size content) {
            this.entries = entries;
            this.content = content;
        }

        public IdentityHashMap<LayoutNode, Entry> entries() {
            return entries;
        }

        public Size content() {
            return content;
        }
    }
}
