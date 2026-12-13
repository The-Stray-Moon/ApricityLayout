package com.sighs.apricitylayout.api.style;


import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class GridStyle {
    private final List<TrackSize> columns, rows;
    private final Length columnGap, rowGap;
    private final Alignment justifyContent;
    private final Alignment alignContent;

    private GridStyle(Builder b) {
        columns = Collections.unmodifiableList(new ArrayList<TrackSize>(b.columns));
        rows = Collections.unmodifiableList(new ArrayList<TrackSize>(b.rows));
        columnGap = b.columnGap;
        rowGap = b.rowGap;
        justifyContent = b.justifyContent;
        alignContent = b.alignContent;
    }

    public static GridStyle defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public List<TrackSize> columns() {
        return columns;
    }

    public List<TrackSize> rows() {
        return rows;
    }

    public Length columnGap() {
        return columnGap;
    }

    public Length rowGap() {
        return rowGap;
    }

    public Alignment justifyContent() {
        return justifyContent;
    }

    public Alignment alignContent() {
        return alignContent;
    }

    public static final class Builder {
        private final List<TrackSize> columns = new ArrayList<TrackSize>();
        private final List<TrackSize> rows = new ArrayList<TrackSize>();
        private Length columnGap = Length.px(0), rowGap = Length.px(0);
        private Alignment justifyContent = Alignment.START;
        private Alignment alignContent = Alignment.STRETCH;

        public Builder columns(List<TrackSize> v) {
            columns.clear();
            columns.addAll(v);
            return this;
        }

        public Builder rows(List<TrackSize> v) {
            rows.clear();
            rows.addAll(v);
            return this;
        }

        public Builder columnGap(Length v) {
            columnGap = v;
            return this;
        }

        public Builder rowGap(Length v) {
            rowGap = v;
            return this;
        }

        public Builder justifyContent(Alignment v) {
            justifyContent = v;
            return this;
        }

        public Builder alignContent(Alignment v) {
            alignContent = v;
            return this;
        }

        public GridStyle build() {
            return new GridStyle(this);
        }
    }

    public enum AutoFlow {
        ROW, COLUMN, ROW_DENSE, COLUMN_DENSE
    }

    public static final class TrackSize {
        private final Kind kind;
        private final double value;

        private TrackSize(Kind kind, double value) {
            this.kind = kind;
            this.value = value;
        }

        public static TrackSize auto() {
            return new TrackSize(Kind.AUTO, 0);
        }

        public static TrackSize px(double value) {
            return new TrackSize(Kind.PX, value);
        }

        public static TrackSize percent(double value) {
            return new TrackSize(Kind.PERCENT, value);
        }

        public static TrackSize fr(double value) {
            return new TrackSize(Kind.FR, value);
        }

        public Kind kind() {
            return kind;
        }

        public double value() {
            return value;
        }

        public enum Kind {AUTO, PX, PERCENT, FR}
    }
}
