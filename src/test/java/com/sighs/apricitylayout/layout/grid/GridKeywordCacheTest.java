package com.sighs.apricitylayout.layout.grid;


import com.sighs.apricitylayout.api.style.Alignment;
import com.sighs.apricitylayout.api.style.Display;
import com.sighs.apricitylayout.api.style.GridStyle;
import com.sighs.apricitylayout.api.style.GridTemplate;
import com.sighs.apricitylayout.api.style.LayoutStyle;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.tree.TreeState;
import org.junit.jupiter.api.Test;

import static com.sighs.apricitylayout.api.style.GridTemplate.AxisTemplate.tracks;
import static com.sighs.apricitylayout.api.style.GridTemplate.GridTrack.fixed;
import static com.sighs.apricitylayout.api.style.Length.px;
import static org.junit.jupiter.api.Assertions.*;

class GridKeywordCacheTest {
    @Test
    void changesToEachKeywordInvalidateTheCacheButTrackSizesDoNot() {
        TreeState<String> tree = new TreeState<>();
        LayoutNode grid = tree.createNode("grid");
        LayoutStyle.Builder style = LayoutStyle.builder().display(Display.GRID)
                .alignContent(Alignment.START).justifyContent(Alignment.START)
                .alignItems(Alignment.START).justifyItems(Alignment.START);
        tree.setStyle(grid, style.build());
        GridLayout cached = GridLayout.of(grid);
        assertSame(cached, GridLayout.of(grid));
        assertTrue(cached.gridAutoFlow.is("row"));
        assertEquals("start", cached.justifyItems.value());
        LayoutStyle[] changes = {
                style.gridAutoFlow(GridStyle.AutoFlow.COLUMN_DENSE).build(),
                style.alignContent(Alignment.END).build(),
                style.justifyContent(Alignment.END).build(),
                style.alignItems(Alignment.END).build(),
                style.justifyItems(Alignment.END).build()
        };
        for (LayoutStyle next : changes) {
            tree.setStyle(grid, next);
            GridLayout current = GridLayout.of(grid);
            assertNotSame(cached, current);
            assertSame(current, GridLayout.of(grid));
            cached = current;
        }
        GridTemplate template = GridTemplate.builder().columns(tracks(fixed(px(30)))).build();
        tree.setStyle(grid, style.template(template).build());
        assertSame(cached, GridLayout.of(grid));
    }
}
