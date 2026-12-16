package com.sighs.apricitylayout.api.style;

import com.sighs.apricitylayout.api.scroll.ScrollbarStyle;
import com.sighs.apricitylayout.api.geometry.Borders;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Insets;


import java.util.Objects;
import java.util.function.Supplier;

public final class LayoutStyle {
    private static final LayoutStyle DEFAULT = builder().build();
    private final GridTemplate template;
    private final Double aspectRatio;
    private final boolean contentBasis;
    private final boolean automaticMinHeight;
    private final Alignment alignContent;
    private final Alignment justifyContent;
    private final Alignment alignItems;
    private final Alignment alignSelf;
    private final Alignment justifyItems;
    private final Alignment justifySelf;
    private final boolean alignToBaseline;
    private final GridStyle.AutoFlow gridAutoFlow;
    private final Supplier<BoxEdges> edgeProvider;
    private final Display display;
    private final PositionType position;
    private final FloatType floatType;
    private final ClearType clearType;
    private final Length width, height, minWidth, maxWidth, minHeight, maxHeight;
    private final Insets inset;
    private final FlexStyle flex;
    private final GridStyle grid;
    private final TableStyle table;
    private final ScrollbarStyle scrollbar;
    private final Overflow overflowX, overflowY;
    private final Direction direction;
    private final WritingMode writingMode;
    private final BoxSizing boxSizing;
    private BoxEdges edges;
    private LayoutStyle(Builder b) {
        template = b.template;
        aspectRatio = b.aspectRatio;
        contentBasis = b.contentBasis;
        scrollbar = b.scrollbar;
        overflowX = b.overflowX.pairedWith(b.overflowY);
        overflowY = b.overflowY.pairedWith(b.overflowX);
        automaticMinHeight = b.automaticMinHeight == null ? overflowY == Overflow.VISIBLE : b.automaticMinHeight;
        alignContent = b.alignContent;
        justifyContent = b.justifyContent;
        alignItems = b.alignItems;
        alignSelf = b.alignSelf;
        justifyItems = b.justifyItems;
        justifySelf = b.justifySelf;
        alignToBaseline = b.alignToBaseline;
        gridAutoFlow = b.gridAutoFlow;

        display = b.display;
        position = b.position;
        floatType = b.floatType;
        clearType = b.clearType;
        width = b.width;
        height = b.height;
        minWidth = b.minWidth;
        maxWidth = b.maxWidth;
        minHeight = b.minHeight;
        maxHeight = b.maxHeight;
        edgeProvider = b.edgeProvider;
        if (edgeProvider == null) edges = new BoxEdges(b.margin, b.padding, b.border);
        inset = b.inset;
        flex = b.flex;
        grid = b.grid;
        table = b.table;
        direction = b.direction;
        writingMode = b.writingMode;
        boxSizing = b.boxSizing;
    }

    public static LayoutStyle defaults() {
        return DEFAULT;
    }

    public static Builder builder() {
        return new Builder();
    }

    private BoxEdges edges() {
        if (edges == null) edges = edgeProvider.get();
        return edges;
    }

    public GridTemplate template() {
        return template;
    }

    public Double aspectRatio() {
        return aspectRatio;
    }

    public boolean contentBasis() {
        return contentBasis;
    }

    public boolean automaticMinHeight() {
        return automaticMinHeight;
    }

    public Alignment alignContent() {
        return alignContent;
    }

    public Alignment justifyContent() {
        return justifyContent;
    }

    public Alignment alignItems() {
        return alignItems;
    }

    public Alignment alignSelf() {
        return alignSelf;
    }

    public Alignment justifyItems() {
        return justifyItems;
    }

    public Alignment justifySelf() {
        return justifySelf;
    }

    public boolean alignToBaseline() {
        return alignToBaseline;
    }

    public GridStyle.AutoFlow gridAutoFlow() {
        return gridAutoFlow;
    }

    public Display display() {
        return display;
    }

    public PositionType position() {
        return position;
    }

    public FloatType floatType() {
        return floatType;
    }

    public ClearType clearType() {
        return clearType;
    }

    public Length width() {
        return width;
    }

    public Length height() {
        return height;
    }

    public Length minWidth() {
        return minWidth;
    }

    public Length maxWidth() {
        return maxWidth;
    }

    public Length minHeight() {
        return minHeight;
    }

    public Length maxHeight() {
        return maxHeight;
    }

    public Edges margin() {
        return edges().margin;
    }

    public Edges padding() {
        return edges().padding;
    }

    public Borders border() {
        return edges().border;
    }

    public Insets inset() {
        return inset;
    }

    public FlexStyle flex() {
        return flex;
    }

    public GridStyle grid() {
        return grid;
    }

    public TableStyle table() {
        return table;
    }

    public ScrollbarStyle scrollbar() { return scrollbar; }

    public Overflow overflowX() {
        return overflowX;
    }

    public Overflow overflowY() {
        return overflowY;
    }

    public Direction direction() {
        return direction;
    }

    public WritingMode writingMode() {
        return writingMode;
    }

    public BoxSizing boxSizing() {
        return boxSizing;
    }

    /**
     * Some hosts can only resolve percentage edges once the containing box is assigned.
     */
    public static final class BoxEdges {
        final Edges margin, padding;
        final Borders border;

        public BoxEdges(Edges margin, Edges padding, Borders border) {
            this.margin = margin;
            this.padding = padding;
            this.border = border;
        }
    }

    public static final class Builder {
        private Display display = Display.BLOCK;
        private PositionType position = PositionType.STATIC;
        private FloatType floatType = FloatType.NONE;
        private ClearType clearType = ClearType.NONE;
        private Length width = Length.auto(), height = Length.auto(), minWidth = Length.auto(), maxWidth = Length.auto(), minHeight = Length.auto(), maxHeight = Length.auto();
        private Supplier<BoxEdges> edgeProvider;
        private Edges margin = Edges.zero(), padding = Edges.zero();
        private Borders border = Borders.none();
        private Insets inset = Insets.auto();
        private FlexStyle flex = FlexStyle.defaults();
        private GridStyle grid = GridStyle.defaults();
        private TableStyle table = TableStyle.defaults();
        private ScrollbarStyle scrollbar = ScrollbarStyle.OVERLAY;
        private Overflow overflowX = Overflow.VISIBLE, overflowY = Overflow.VISIBLE;
        private Direction direction = Direction.LTR;
        private WritingMode writingMode = WritingMode.HORIZONTAL_TB;
        private BoxSizing boxSizing = BoxSizing.CONTENT_BOX;
        private GridTemplate template = GridTemplate.EMPTY;
        private Double aspectRatio = null;
        private Boolean automaticMinHeight;
        private boolean contentBasis = false;
        private Alignment alignContent = null;
        private Alignment justifyContent = null;
        private Alignment alignItems = null;
        private Alignment alignSelf = Alignment.AUTO;
        private Alignment justifyItems = Alignment.STRETCH;
        private Alignment justifySelf = Alignment.AUTO;
        private boolean alignToBaseline = true;
        private GridStyle.AutoFlow gridAutoFlow = GridStyle.AutoFlow.ROW;

        public Builder boxEdges(Supplier<BoxEdges> provider) {
            edgeProvider = provider;
            return this;
        }

        public Builder display(Display v) {
            display = v;
            return this;
        }

        public Builder position(PositionType v) {
            position = v;
            return this;
        }

        public Builder floatType(FloatType v) {
            floatType = v;
            return this;
        }

        public Builder clearType(ClearType v) {
            clearType = v;
            return this;
        }

        public Builder width(Length v) {
            width = v;
            return this;
        }

        public Builder height(Length v) {
            height = v;
            return this;
        }

        public Builder minWidth(Length v) {
            minWidth = v;
            return this;
        }

        public Builder maxWidth(Length v) {
            maxWidth = v;
            return this;
        }

        public Builder minHeight(Length v) {
            minHeight = v;
            return this;
        }

        public Builder maxHeight(Length v) {
            maxHeight = v;
            return this;
        }

        public Builder margin(Edges v) {
            margin = v;
            return this;
        }

        public Builder padding(Edges v) {
            padding = v;
            return this;
        }

        public Builder border(Borders v) {
            border = v;
            return this;
        }

        public Builder inset(Insets v) {
            inset = v;
            return this;
        }

        public Builder flex(FlexStyle v) {
            flex = v;
            return this;
        }

        public Builder grid(GridStyle v) {
            grid = v;
            return this;
        }

        public Builder table(TableStyle v) {
            table = v;
            return this;
        }

        public Builder scrollbar(ScrollbarStyle value) {
            scrollbar = java.util.Objects.requireNonNull(value);
            return this;
        }

        public Builder overflowX(Overflow v) {
            overflowX = v;
            return this;
        }

        public Builder overflowY(Overflow v) {
            overflowY = v;
            return this;
        }

        public Builder direction(Direction v) {
            direction = v;
            return this;
        }

        public Builder writingMode(WritingMode v) {
            writingMode = v;
            return this;
        }

        public Builder boxSizing(BoxSizing v) {
            boxSizing = v;
            return this;
        }

        public Builder template(GridTemplate value) {
            template = Objects.requireNonNull(value);
            return this;
        }

        public Builder aspectRatio(Double value) {
            aspectRatio = value;
            return this;
        }

        public Builder automaticMinHeight(boolean value) {
            automaticMinHeight = value;
            return this;
        }

        public Builder contentBasis(boolean value) {
            contentBasis = value;
            return this;
        }

        public Builder alignContent(Alignment value) {
            alignContent = value;
            return this;
        }

        public Builder justifyContent(Alignment value) {
            justifyContent = value;
            return this;
        }

        public Builder alignItems(Alignment value) {
            alignItems = value;
            return this;
        }

        public Builder alignSelf(Alignment value) {
            alignSelf = value;
            return this;
        }

        public Builder justifyItems(Alignment value) {
            justifyItems = value;
            return this;
        }

        public Builder justifySelf(Alignment value) {
            justifySelf = value;
            return this;
        }

        public Builder alignToBaseline(boolean value) {
            alignToBaseline = value;
            return this;
        }

        public Builder gridAutoFlow(GridStyle.AutoFlow value) {
            gridAutoFlow = value;
            return this;
        }

        public LayoutStyle build() {
            return new LayoutStyle(this);
        }
    }
}
