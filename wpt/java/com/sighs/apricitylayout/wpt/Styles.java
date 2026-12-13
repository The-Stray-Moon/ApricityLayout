package com.sighs.apricitylayout.wpt;

import com.sighs.apricitylayout.api.geometry.Borders;
import com.sighs.apricitylayout.api.geometry.Edges;
import com.sighs.apricitylayout.api.geometry.Insets;
import com.sighs.apricitylayout.api.style.*;
import com.sighs.apricitylayout.api.style.GridTemplate.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Styles {
    private static final Pattern LENGTH = Pattern.compile("(-?(?:\\d+\\.?\\d*|\\.\\d+)(?:e[+-]?\\d+)?)(px|%)");
    private static final Pattern TRACK = Pattern.compile("minmax\\([^()]+\\)|[^\\s()]+");
    private final Map<String, String> values;

    Styles(Fixture.Node node) {
        values = new LinkedHashMap<>(node.style);
    }

    Styles(Fixture.Node node, List<Fixture.Node> nodes) {
        this(node);
        // Feed inline replaced elements to AL before the parent's blockification step.
        if ("img".equals(node.tag) && node.parent >= 0 && !values.containsKey("display")) {
            String parent = nodes.get(node.parent).style.get("display");
            if ("flex".equals(parent) || "grid".equals(parent) || "inline-flex".equals(parent) || "inline-grid".equals(parent))
                values.put("display", "inline");
        }
    }

    static <T extends Enum<T>> T keyword(Class<T> type, String value) {
        try {
            return Enum.valueOf(type, value.replace('-', '_').replace(' ', '_').toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new Fixture.Unsupported(type.getSimpleName() + "=" + value);
        }
    }

    private String take(String key, String fallback) {
        String value = values.remove(key);
        return value == null ? fallback : value;
    }

    LayoutStyle resized(Fixture.Node node) {
        values.put("width", "37px".equals(values.get("width")) ? "53px" : "37px");
        values.put("height", "19px".equals(values.get("height")) ? "31px" : "19px");
        return build(node);
    }

    private static Length length(String value) {
        if ("auto".equals(value) || "none".equals(value)) return Length.auto();
        Matcher literal = LENGTH.matcher(value);
        if (literal.matches()) {
            double n = Double.parseDouble(literal.group(1));
            return literal.group(2).equals("%") ? Length.percent(n) : Length.px(n);
        }
        if (value.startsWith("calc(") && value.endsWith(")")) {
            String[] parts = value.substring(5, value.length() - 1).split(" ");
            if (parts.length == 3 && ("+".equals(parts[1]) || "-".equals(parts[1]))) {
                LengthExpression a = LengthExpression.of(length(parts[0]));
                LengthExpression b = LengthExpression.of(length(parts[2]));
                return Length.calc("+".equals(parts[1]) ? a.add(b) : a.subtract(b));
            }
        }
        throw new Fixture.Unsupported("length=" + value);
    }

    private Length size(String name) {
        return length(take(name, "auto"));
    }

    private Length edge(String family, String side) {
        String key = family + "-" + side + (family.equals("border") ? "-width" : "");
        return length(take(key, "0px"));
    }

    private Edges edges(String family) {
        return new Edges(edge(family, "top"), edge(family, "right"), edge(family, "bottom"), edge(family, "left"));
    }

    LayoutStyle build(Fixture.Node node) {
        LayoutStyle.Builder b = LayoutStyle.builder()
                .display(keyword(Display.class, take("display", "block")))
                .position(keyword(PositionType.class, take("position", "static")))
                .boxSizing(keyword(BoxSizing.class, take("box-sizing", "content-box")))
                .floatType(keyword(FloatType.class, take("float", "none")))
                .clearType(keyword(ClearType.class, take("clear", "none")))
                .writingMode(keyword(WritingMode.class, take("writing-mode", "horizontal-tb")))
                .direction(keyword(Direction.class, take("direction", "ltr")))
                .overflowX(keyword(Overflow.class, take("overflow-x", "visible")))
                .overflowY(keyword(Overflow.class, take("overflow-y", "visible")))
                .width(size("width")).height(size("height"))
                .minWidth(size("min-width")).minHeight(size("min-height"))
                .maxWidth(size("max-width")).maxHeight(size("max-height"))
                .inset(new Insets(size("top"), size("right"), size("bottom"), size("left")))
                .margin(edges("margin")).padding(edges("padding")).border(new Borders(edges("border")))
                .table(new TableStyle(keyword(TableStyle.Layout.class, take("table-layout", "auto")), node.colSpan, node.rowSpan));
        String ratio = values.remove("aspect-ratio");
        if (node.intrinsic != null && (ratio == null || ratio.startsWith("auto "))) {
            b.aspectRatio(node.intrinsic[0] / node.intrinsic[1]);
        } else if (ratio != null) {
            String[] pair = ratio.split(" / ");
            if (pair.length != 2 || ratio.contains("auto") || Double.parseDouble(pair[1]) == 0)
                throw new Fixture.Unsupported("aspect-ratio=" + ratio);
            b.aspectRatio(Double.parseDouble(pair[0]) / Double.parseDouble(pair[1]));
        }
        String basis = take("flex-basis", "auto");
        Length rowGap = length(take("row-gap", "0px"));
        Length columnGap = length(take("column-gap", "0px"));
        b.contentBasis("content".equals(basis)).flex(FlexStyle.builder()
                .direction(keyword(FlexStyle.Direction.class, take("flex-direction", "row")))
                .wrap(keyword(FlexStyle.Wrap.class, take("flex-wrap", "nowrap")))
                .order(Integer.parseInt(take("order", "0")))
                .grow(Double.parseDouble(take("flex-grow", "0"))).shrink(Double.parseDouble(take("flex-shrink", "1")))
                .basis("content".equals(basis) ? Length.auto() : length(basis))
                .rowGap(rowGap).columnGap(columnGap).build());
        b.alignItems(keyword(Alignment.class, take("align-items", "normal")))
                .alignSelf(keyword(Alignment.class, take("align-self", node.middle ? "center" : "auto")))
                .alignContent(keyword(Alignment.class, take("align-content", "normal")))
                .justifyContent(keyword(Alignment.class, take("justify-content", "normal")))
                .justifyItems(keyword(Alignment.class, take("justify-items", "normal")))
                .justifySelf(keyword(Alignment.class, take("justify-self", "auto")));
        GridStyle grid = GridStyle.builder().rowGap(rowGap).columnGap(columnGap).build();
        b.grid(grid).gridAutoFlow(keyword(GridStyle.AutoFlow.class, take("grid-auto-flow", "row")));
        if (!values.isEmpty()) b.template(template(grid));
        if (!values.isEmpty()) throw new Fixture.Unsupported("unmapped properties " + values.keySet());
        return b.build();
    }

    private GridTemplate template(GridStyle grid) {
        List<GridTrack> columns = tracks(take("grid-template-columns", ""));
        List<GridTrack> rows = tracks(take("grid-template-rows", ""));
        List<GridTrack> autoColumns = tracks(take("grid-auto-columns", "auto"));
        List<GridTrack> autoRows = tracks(take("grid-auto-rows", "auto"));
        GridLine colStart = line(take("grid-column-start", "auto"));
        GridLine colEnd = line(take("grid-column-end", "auto"));
        GridLine rowStart = line(take("grid-row-start", "auto"));
        GridLine rowEnd = line(take("grid-row-end", "auto"));
        return new GridTemplate(grid) {
            @Override public GridAxis axis(boolean horizontal, double available, double gap, boolean minimum) {
                GridAxis axis = new GridAxis();
                axis.tracks.addAll(horizontal ? columns : rows);
                axis.explicit = axis.tracks.size();
                return axis;
            }

            @Override public List<GridTrack> implicit(boolean horizontal) {
                return horizontal ? autoColumns : autoRows;
            }

            @Override public GridLine line(boolean horizontal, boolean end) {
                if (horizontal) return end ? colEnd : colStart;
                return end ? rowEnd : rowStart;
            }
        };
    }

    private static GridLine line(String s) {
        if ("auto".equals(s)) return new GridLine(false, 0, null, true);
        if (!s.matches("(span )?-?\\d+")) throw new Fixture.Unsupported("grid line=" + s);
        return new GridLine(s.startsWith("span "), Integer.parseInt(s.replace("span ", "")), null, false);
    }

    private static TrackBreadth breadth(String s) {
        if ("auto".equals(s)) return GridTemplate.AUTO;
        if ("min-content".equals(s)) return new TrackBreadth(TrackSizingKind.MIN, null, 0);
        if ("max-content".equals(s)) return new TrackBreadth(TrackSizingKind.MAX, null, 0);
        if (s.endsWith("fr")) return new TrackBreadth(TrackSizingKind.FR, null, Double.parseDouble(s.substring(0, s.length() - 2)));
        return new TrackBreadth(TrackSizingKind.LENGTH, length(s), 0);
    }

    private static List<GridTrack> tracks(String s) {
        if (s.contains("[") || s.contains("subgrid") || s.contains("auto-fit") || s.contains("auto-fill"))
            throw new Fixture.Unsupported("grid tracks=" + s);
        List<GridTrack> result = new ArrayList<>();
        Matcher repeated = Pattern.compile("repeat\\((\\d+),\\s*(.+)\\)").matcher(s);
        if (repeated.matches() && !repeated.group(2).contains("repeat(")) {
            int count = Integer.parseInt(repeated.group(1));
            List<GridTrack> pattern = tracks(repeated.group(2));
            if (count <= 0 || (long) count * pattern.size() > GridTemplate.MAX_TRACKS)
                throw new Fixture.Unsupported("grid repetition=" + count);
            for (int i = 0; i < count; i++) result.addAll(pattern);
            return result;
        }
        Matcher matcher = TRACK.matcher(s);
        int cursor = 0;
        while (matcher.find()) {
            if (!s.substring(cursor, matcher.start()).trim().isEmpty()) throw new Fixture.Unsupported("grid tracks=" + s);
            String track = matcher.group();
            if (track.startsWith("minmax(")) {
                String[] pair = track.substring(7, track.length() - 1).split(",\\s*");
                result.add(new GridTrack(breadth(pair[0]), breadth(pair[1]), null));
            } else {
                TrackBreadth size = breadth(track);
                result.add(new GridTrack(size.kind() == TrackSizingKind.FR ? GridTemplate.AUTO : size, size, null));
            }
            cursor = matcher.end();
        }
        if (cursor != s.length()) throw new Fixture.Unsupported("grid tracks=" + s);
        return result;
    }
}
