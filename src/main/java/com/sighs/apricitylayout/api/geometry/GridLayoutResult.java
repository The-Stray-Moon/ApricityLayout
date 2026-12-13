package com.sighs.apricitylayout.api.geometry;


import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class GridLayoutResult {
    private final List<Double> columnSizes, rowSizes;

    public GridLayoutResult(List<Double> columns, List<Double> rows) {
        columnSizes = Collections.unmodifiableList(new ArrayList<Double>(columns));
        rowSizes = Collections.unmodifiableList(new ArrayList<Double>(rows));
    }

    public List<Double> columnSizes() {
        return columnSizes;
    }

    public List<Double> rowSizes() {
        return rowSizes;
    }
}
