package com.sighs.apricitylayout.api.style;


import com.sighs.apricitylayout.api.style.GridStyle.TrackSize;
import com.sighs.apricitylayout.layout.grid.TrackSizing;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Structured grid tracks, named lines and implicit track patterns supplied by the host.
 */
public class GridTemplate {
    public static final int MAX_TRACKS = 10_000;
    public static final TrackBreadth AUTO = new TrackBreadth(TrackSizingKind.AUTO, null, 0);
    public static final GridTrack AUTO_TRACK = new GridTrack(AUTO, AUTO, null);

    private final GridStyle grid;

    public GridTemplate(GridStyle grid) {
        this.grid = grid;
    }

    /**
     * Number of copies that fit after non-repeating tracks and gaps have been reserved.
     */
    protected static int repeatCount(GridAxis rest, GridAxis repeated, double available, double gap, boolean minimum) {
        return TrackSizing.repeatCount(rest, repeated, available, gap, minimum);
    }

    public GridAxis axis(boolean horizontal, double available, double gap, boolean minimum) {
        GridAxis axis = new GridAxis();
        for (TrackSize t : horizontal ? grid.columns() : grid.rows()) {
            TrackBreadth value;
            switch (t.kind()) {
                case FR:
                    value = new TrackBreadth(TrackSizingKind.FR, null, t.value());
                    break;
                case PX:
                case PERCENT:
                    boolean percent = t.kind() == TrackSize.Kind.PERCENT;
                    value = new TrackBreadth(TrackSizingKind.LENGTH,
                            percent ? Length.percent(t.value()) : Length.px(t.value()), 0);
                    break;
                default:
                    value = AUTO;
            }
            axis.tracks.add(new GridTrack(t.kind() == TrackSize.Kind.FR ? AUTO : value, value, null));
        }
        axis.explicit = axis.tracks.size();
        return axis;
    }

    public boolean subgrid(boolean horizontal) {
        return false;
    }

    public void subgridNames(boolean horizontal, int span, GridAxis axis) {
    }

    public Map<String, int[]> areas() {
        return Collections.emptyMap();
    }

    public int areaRows() {
        return 0;
    }

    public int areaColumns() {
        return 0;
    }

    public List<GridTrack> implicit(boolean horizontal) {
        return Collections.singletonList(AUTO_TRACK);
    }

    public GridLine line(boolean horizontal, boolean end) {
        return new GridLine(false, 0, null, true);
    }

    public enum TrackSizingKind {LENGTH, AUTO, MIN, MAX, FR}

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

    public static class GridAxis {
        public final List<GridTrack> tracks = new ArrayList<>();
        public final BitSet autoFit = new BitSet();
        public final Map<String, List<Integer>> names = new LinkedHashMap<>();
        public int explicit;
        public boolean fallbackSubgrid;

        public void name(String name, int line) {
            names.computeIfAbsent(name, ignored -> new ArrayList<>()).add(line);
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
