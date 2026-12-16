package com.sighs.apricitylayout.layout.grid;

import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.style.GridTemplate.AxisTemplate;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.sighs.apricitylayout.api.style.GridTemplate.AxisTemplate.tracks;
import static com.sighs.apricitylayout.api.style.GridTemplate.GridTrack.fixed;
import static com.sighs.apricitylayout.api.style.Length.px;
import static org.junit.jupiter.api.Assertions.*;

class GridAxisTest {
    @Test void autoRepeatReservesFixedRepeatsAndGapsOnBothSides() {
        AxisTemplate fixed = tracks(fixed(px(10)));
        AxisTemplate unit = AxisTemplate.builder()
                .lineNames(Collections.singletonList("cell")).track(fixed(px(40))).build();
        AxisTemplate rows = AxisTemplate.builder()
                .repeat(2, fixed).autoRepeat(false, unit).track(fixed(px(10)))
                .lineNames(Collections.singletonList("finish")).build();

        GridAxis withGap = GridAxis.expand(rows, 120, 10, false);
        GridAxis withoutGap = GridAxis.expand(rows, 120, 0, false);
        assertEquals(4, withGap.explicit);
        assertEquals(Collections.singletonList(2), withGap.names.get("cell"));
        assertEquals(Collections.singletonList(4), withGap.names.get("finish"));
        assertEquals(5, withoutGap.explicit);
        assertEquals(Arrays.asList(2, 3), withoutGap.names.get("cell"));
        assertEquals(Collections.singletonList(5), withoutGap.names.get("finish"));
        assertEquals(5, GridAxis.expand(rows, 120, 10, true).explicit);
        assertEquals(4, GridAxis.expand(rows, Double.NaN, 10, false).explicit);
    }

    @Test void structuredAutoRepeatExpandsNamesAndFreshAutoFitState() {
        AxisTemplate pattern = AxisTemplate.builder()
                .lineNames(Collections.singletonList("item-start"))
                .track(fixed(px(40)))
                .lineNames(Collections.singletonList("item-end")).build();
        AxisTemplate columns = AxisTemplate.builder()
                .lineNames(Collections.singletonList("start")).autoRepeat(true, pattern)
                .lineNames(Collections.singletonList("end")).build();
        GridAxis small = GridAxis.expand(columns, 100, 10, false);
        GridAxis large = GridAxis.expand(columns, 200, 10, false);
        assertEquals(2, small.tracks.size());
        assertEquals(4, large.tracks.size());
        assertEquals(Arrays.asList(0, 1), small.names.get("item-start"));
        assertEquals(Arrays.asList(1, 2, 3, 4), large.names.get("item-end"));
        assertEquals(Collections.singletonList(2), small.names.get("end"));
        assertEquals(Collections.singletonList(4), large.names.get("end"));
        assertEquals(2, small.autoFit.cardinality());
        assertEquals(4, large.autoFit.cardinality());
        small.tracks.clear();
        small.names.clear();
        small.autoFit.clear();
        GridAxis again = GridAxis.expand(columns, 100, 10, false);
        assertEquals(2, again.tracks.size());
        assertEquals(Arrays.asList(0, 1), again.names.get("item-start"));
        assertEquals(2, again.autoFit.cardinality());
    }

    @Test void structuredSubgridNamesRespectSpanAndKeepRepeatedOrder() {
        AxisTemplate names = AxisTemplate.subgridBuilder()
                .lineNames(Collections.singletonList("before"))
                .autoRepeat(false, AxisTemplate.subgridBuilder()
                        .lineNames(Arrays.asList("group", "shared")).build())
                .lineNames(Collections.singletonList("after")).build();
        GridAxis parent = new GridAxis();
        parent.name("shared", 2);
        parent.name("shared", 4);
        parent.name("shared", 5);
        GridAxis axis = GridAxis.subgrid(names, parent, 1, 3);
        assertEquals(Arrays.asList(0), axis.names.get("before"));
        assertEquals(Arrays.asList(1, 2), axis.names.get("group"));
        assertEquals(Arrays.asList(1, 2, 3), axis.names.get("shared"));
        assertEquals(Arrays.asList(3), axis.names.get("after"));
        GridAxis shorter = GridAxis.subgrid(names, parent, 1, 1);
        assertEquals(Arrays.asList(1), shorter.names.get("after"));
    }

    @Test void subgridReservesFixedGroupsAndOnlyRepeatsWholePatterns() {
        AxisTemplate unit = AxisTemplate.subgridBuilder()
                .lineNames(Collections.singletonList("cell")).lineNames(Collections.emptyList()).build();
        AxisTemplate last = AxisTemplate.subgridBuilder().lineNames(Collections.singletonList("last")).build();
        AxisTemplate rows = AxisTemplate.subgridBuilder().autoRepeat(false, unit).repeat(2, last).build();
        GridAxis names = GridAxis.subgrid(rows, new GridAxis(), 0, 6);
        assertEquals(Arrays.asList(0, 2), names.names.get("cell"));
        assertEquals(Arrays.asList(4, 5), names.names.get("last"));
        GridAxis shortSpan = GridAxis.subgrid(rows, new GridAxis(), 0, 1);
        assertFalse(shortSpan.names.containsKey("cell"));
        assertEquals(Arrays.asList(0, 1), shortSpan.names.get("last"));
    }

    @Test void maximumTrackCountStillHasATerminalLine() {
        AxisTemplate unit = tracks(fixed(px(1)));
        AxisTemplate columns = AxisTemplate.builder().repeat(Integer.MAX_VALUE, unit)
                .lineNames(Collections.singletonList("end")).build();
        GridAxis axis = GridAxis.expand(columns, 100, 0, false);
        assertEquals(GridTemplate.MAX_TRACKS, axis.explicit);
        assertEquals(Collections.singletonList(GridTemplate.MAX_TRACKS), axis.names.get("end"));
    }

    @Test void adjacentRepeatBoundariesShareOneNamedLineAndIgnoreLaterBuilderChanges() {
        List<String> names = new ArrayList<>(Collections.singletonList("edge"));
        AxisTemplate.Builder unit = AxisTemplate.builder().lineNames(names).track(fixed(px(20))).lineNames(names);
        AxisTemplate columns = AxisTemplate.builder().repeat(3, unit.build()).build();
        names.clear();
        unit.track(fixed(px(10)));
        GridAxis axis = GridAxis.expand(columns, 60, 0, false);
        assertEquals(3, axis.explicit);
        assertEquals(Arrays.asList(0, 1, 2, 3), axis.names.get("edge"));
    }
}
