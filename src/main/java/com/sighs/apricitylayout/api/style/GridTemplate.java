package com.sighs.apricitylayout.api.style;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Structured grid tracks, named lines and implicit track patterns supplied by the host.
 */
public final class GridTemplate {
    public static final int MAX_TRACKS = 10_000;
    public static final TrackBreadth AUTO = new TrackBreadth(TrackSizingKind.AUTO, null, 0);
    public static final GridTrack AUTO_TRACK = new GridTrack(AUTO, AUTO, null);
    public static final GridLine AUTO_LINE = new GridLine(false, 0, null, true);
    private static final List<GridTrack> AUTO_TRACKS = Collections.singletonList(AUTO_TRACK);
    static final GridTemplate EMPTY = builder().build();

    private final AxisTemplate columns, rows;
    private final List<GridTrack> autoColumns, autoRows;
    private final GridLine columnStart, columnEnd, rowStart, rowEnd;
    private final Map<String, int[]> areas;
    private final int areaRows, areaColumns;

    private GridTemplate(Builder builder) {
        columns = builder.columns;
        rows = builder.rows;
        autoColumns = immutableTracks(builder.autoColumns);
        autoRows = immutableTracks(builder.autoRows);
        columnStart = builder.columnStart;
        columnEnd = builder.columnEnd;
        rowStart = builder.rowStart;
        rowEnd = builder.rowEnd;
        areas = copyAreas(builder.areas);
        if (builder.areaRows < 0 || builder.areaColumns < 0)
            throw new IllegalArgumentException("grid area dimensions must not be negative");
        areaRows = builder.areaRows;
        areaColumns = builder.areaColumns;
        for (int[] area : areas.values()) {
            if (area[0] < 0 || area[1] < 0 || area[2] <= area[0] || area[3] <= area[1]
                    || area[2] > areaRows || area[3] > areaColumns)
                throw new IllegalArgumentException("grid area coordinates must fit within the supplied dimensions");
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    public AxisTemplate axis(boolean horizontal) {
        return horizontal ? columns : rows;
    }

    public boolean subgrid(boolean horizontal) {
        return axis(horizontal).subgrid;
    }

    public Map<String, int[]> areas() {
        return copyAreas(areas);
    }

    public int areaRows() {
        return areaRows;
    }

    public int areaColumns() {
        return areaColumns;
    }

    public List<GridTrack> implicit(boolean horizontal) {
        return horizontal ? autoColumns : autoRows;
    }

    public GridLine line(boolean horizontal, boolean end) {
        if (horizontal) return end ? columnEnd : columnStart;
        return end ? rowEnd : rowStart;
    }

    public enum TrackSizingKind {LENGTH, AUTO, MIN, MAX, FR}

    private static List<GridTrack> immutableTracks(List<GridTrack> tracks) {
        if (tracks.isEmpty() || (tracks.size() == 1 && tracks.get(0) == AUTO_TRACK)) return AUTO_TRACKS;
        List<GridTrack> copy = new ArrayList<>(tracks.size());
        for (GridTrack track : tracks) copy.add(Objects.requireNonNull(track));
        return Collections.unmodifiableList(copy);
    }

    private static Map<String, int[]> copyAreas(Map<String, int[]> source) {
        if (source.isEmpty()) return Collections.emptyMap();
        Map<String, int[]> copy = new LinkedHashMap<>();
        source.forEach((name, cells) -> {
            if (name == null || cells == null || cells.length != 4)
                throw new IllegalArgumentException("grid areas require a name and four coordinates");
            copy.put(name, cells.clone());
        });
        return Collections.unmodifiableMap(copy);
    }

    public static final class Builder {
        private AxisTemplate columns = AxisTemplate.EMPTY, rows = AxisTemplate.EMPTY;
        private List<GridTrack> autoColumns = AUTO_TRACKS, autoRows = AUTO_TRACKS;
        private GridLine columnStart = AUTO_LINE, columnEnd = AUTO_LINE;
        private GridLine rowStart = AUTO_LINE, rowEnd = AUTO_LINE;
        private Map<String, int[]> areas = Collections.emptyMap();
        private int areaRows, areaColumns;

        public Builder columns(AxisTemplate value) {
            columns = Objects.requireNonNull(value);
            return this;
        }

        public Builder rows(AxisTemplate value) {
            rows = Objects.requireNonNull(value);
            return this;
        }

        public Builder autoColumns(List<GridTrack> value) {
            autoColumns = value;
            return this;
        }

        public Builder autoRows(List<GridTrack> value) {
            autoRows = value;
            return this;
        }

        public Builder columnLines(GridLine start, GridLine end) {
            columnStart = Objects.requireNonNull(start);
            columnEnd = Objects.requireNonNull(end);
            return this;
        }

        public Builder rowLines(GridLine start, GridLine end) {
            rowStart = Objects.requireNonNull(start);
            rowEnd = Objects.requireNonNull(end);
            return this;
        }

        /** Each rectangle contains zero-based start row, start column, exclusive end row and end column. */
        public Builder areas(Map<String, int[]> value, int rows, int columns) {
            areas = value;
            areaRows = rows;
            areaColumns = columns;
            return this;
        }

        public GridTemplate build() {
            return new GridTemplate(this);
        }
    }

    /**
     * Immutable parsed track-list data. Repeated patterns are expanded for each
     * layout pass because auto-repeat depends on the current available size.
     */
    public static final class AxisTemplate {
        private static final AxisTemplate EMPTY = new AxisTemplate(new Builder(false));
        public final boolean subgrid;
        public final List<Part> parts;
        public final Part autoRepeat;
        /** Non-automatic tracks, or line groups on a subgrid, including fixed repetitions. */
        public final int fixedCount;

        private AxisTemplate(Builder builder) {
            subgrid = builder.subgrid;
            parts = Collections.unmodifiableList(new ArrayList<>(builder.parts));
            autoRepeat = builder.autoRepeat;
            fixedCount = builder.fixedCount;
        }

        public static Builder builder() {
            return new Builder(false);
        }

        public static Builder subgridBuilder() {
            return new Builder(true);
        }

        public static AxisTemplate tracks(GridTrack... tracks) {
            Builder axis = builder();
            for (GridTrack track : tracks) axis.track(track);
            return axis.build();
        }

        /** Exactly one of track, names or pattern is present. An automatic pattern has count zero. */
        public static final class Part {
            public final GridTrack track;
            public final List<String> names;
            public final AxisTemplate pattern;
            public final int count;
            public final boolean fit;

            private Part(GridTrack track, List<String> names, AxisTemplate pattern, int count, boolean fit) {
                this.track = track;
                this.names = names;
                this.pattern = pattern;
                this.count = count;
                this.fit = fit;
            }
        }

        public static final class Builder {
            private final boolean subgrid;
            private final List<Part> parts = new ArrayList<>();
            private Part autoRepeat;
            private int fixedCount;

            private Builder(boolean subgrid) {
                this.subgrid = subgrid;
            }

            public Builder track(GridTrack track) {
                if (subgrid) throw new IllegalArgumentException("subgrid tracks come from the parent");
                parts.add(new Part(Objects.requireNonNull(track), null, null, 1, false));
                fixedCount++;
                return this;
            }

            /** An empty group still occupies one line in a subgrid. */
            public Builder lineNames(List<String> names) {
                List<String> copy = new ArrayList<>(names.size());
                for (String name : names) copy.add(Objects.requireNonNull(name));
                parts.add(new Part(null, Collections.unmodifiableList(copy), null, 1, false));
                if (subgrid) fixedCount++;
                return this;
            }

            public Builder repeat(int count, AxisTemplate pattern) {
                if (count < 1) throw new IllegalArgumentException("repeat count must be positive");
                checkPattern(pattern);
                parts.add(new Part(null, null, pattern, count, false));
                fixedCount = (int) Math.min(MAX_TRACKS + 1L, fixedCount + (long) count * pattern.fixedCount);
                return this;
            }

            /** Use true for auto-fit, or false for auto-fill. Subgrids repeat line groups only. */
            public Builder autoRepeat(boolean fit, AxisTemplate pattern) {
                if (autoRepeat != null) throw new IllegalArgumentException("only one auto-repeat is allowed");
                if (subgrid && fit) throw new IllegalArgumentException("subgrids cannot collapse tracks");
                checkPattern(pattern);
                autoRepeat = new Part(null, null, pattern, 0, fit);
                parts.add(autoRepeat);
                return this;
            }

            private void checkPattern(AxisTemplate pattern) {
                if (pattern.subgrid != subgrid) throw new IllegalArgumentException("repeat pattern must match the axis");
                if (pattern.fixedCount == 0) throw new IllegalArgumentException("empty repeat pattern");
                for (Part part : pattern.parts) {
                    if (part.pattern != null) throw new IllegalArgumentException("repeat patterns must be flat");
                }
            }

            public AxisTemplate build() {
                return !subgrid && parts.isEmpty() ? EMPTY : new AxisTemplate(this);
            }
        }
    }

    public static final class TrackBreadth {
        private final TrackSizingKind kind;
        private final Length length;
        private final double weight;

        public TrackBreadth(TrackSizingKind kind, Length length, double weight) {
            this.kind = kind;
            this.length = length;
            this.weight = weight;
        }

        public TrackSizingKind kind() {
            return kind;
        }

        public Length length() {
            return length;
        }

        public double weight() {
            return weight;
        }
    }

    public static final class GridTrack {
        public final TrackBreadth min;
        public final TrackBreadth max;
        private final Length fit;

        public GridTrack(TrackBreadth min, TrackBreadth max, Length fit) {
            this.min = min;
            this.max = max;
            this.fit = fit;
        }

        public static GridTrack fixed(Length length) {
            TrackBreadth size = new TrackBreadth(TrackSizingKind.LENGTH, Objects.requireNonNull(length), 0);
            return new GridTrack(size, size, null);
        }

        public static GridTrack fr(double weight) {
            return new GridTrack(AUTO, new TrackBreadth(TrackSizingKind.FR, null, weight), null);
        }

        public TrackBreadth min() {
            return min;
        }

        public TrackBreadth max() {
            return max;
        }

        public Length fit() {
            return fit;
        }

        public double weight() {
            return max.kind == TrackSizingKind.FR ? max.weight : 0;
        }

        public boolean autoMinimum() {
            return min.kind == TrackSizingKind.AUTO;
        }
    }

    public static final class GridLine {
        private final boolean span;
        private final int number;
        private final String name;
        private final boolean auto;

        public GridLine(boolean span, int number, String name, boolean auto) {
            this.span = span;
            this.number = number;
            this.name = name;
            this.auto = auto;
        }

        public boolean span() {
            return span;
        }

        public int number() {
            return number;
        }

        public String name() {
            return name;
        }

        public boolean auto() {
            return auto;
        }

    }
}
