package com.sighs.apricitylayout.api.style;


public enum Display {
    NONE, BLOCK, INLINE_BLOCK, FLOW_ROOT, INLINE, FLEX, INLINE_FLEX, GRID, INLINE_GRID, TABLE, TABLE_HEADER_GROUP, TABLE_FOOTER_GROUP, TABLE_ROW_GROUP, TABLE_ROW, TABLE_CELL;

    public boolean isTableStructure() {
        return this == TABLE || this == TABLE_ROW || this == TABLE_ROW_GROUP
                || this == TABLE_HEADER_GROUP || this == TABLE_FOOTER_GROUP;
    }
}
