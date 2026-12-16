package com.sighs.apricitylayout.layout.grid;


import com.sighs.apricitylayout.api.style.Length;
import com.sighs.apricitylayout.api.style.LengthContext;
import com.sighs.apricitylayout.tree.LayoutNode;
import com.sighs.apricitylayout.tree.TreeState;

import java.util.ArrayList;
import java.util.List;

import static com.sighs.apricitylayout.api.style.GridTemplate.*;

public final class TrackSizing {
    private static final double EPSILON = 0.000001;
    private TrackSizing() {}

    public static void distributeExtraSpace(double[] values, double[] caps, List<Integer> candidates, double extra) {
        List<Integer> active = new ArrayList<>(candidates);
        while (extra > EPSILON && !active.isEmpty()) {
            double share = extra / active.size(), spent = 0;
            for (int i : active) {
                double add = Math.max(0, Math.min(share, caps[i] - values[i]));
                values[i] += add;
                spent += add;
            }
            extra -= spent;
            active.removeIf(i -> caps[i] - values[i] <= EPSILON);
            if (spent <= EPSILON) break;
        }
    }

    public static double sumTrackSizes(double[] values, int start, int span) {
        double total = 0;
        for (int i = start; i < Math.min(values.length, start + span); i++) {
            total += values[i];
        }
        return total;
    }

    static Double resolve(Length length, double basis) {
        if (length.pixels()) return length.number();
        if (length.isPercent()) return basis * (length.number() / 100d);
        LayoutNode node = TreeState.active();
        return length.resolve(node == null ? new LengthContext(basis, 16, 16, 0, 0) : node.context(basis));
    }

    static double fixed(TrackBreadth track, double basis) {
        if (track.kind() != TrackSizingKind.LENGTH || (!Double.isFinite(basis) && track.length().dependsOnPercentage()))
            return Double.NaN;
        Double value = resolve(track.length(), Double.isFinite(basis) ? basis : 0);
        return value == null || !Double.isFinite(value) ? Double.NaN : Math.max(0, value);
    }

    static int repeatCount(AxisTemplate template, double available, double gap, boolean minimum) {
        if (template.autoRepeat == null || !Double.isFinite(available)) return 1;
        AxisTemplate unit = template.autoRepeat.pattern;
        // Charge a gap per track, then restore the single missing outer gap.
        double room = available + gap - repeatSize(template, available) - gap * template.fixedCount;
        double size = Math.max(1, repeatSize(unit, available)) + gap * unit.fixedCount;
        double fit = room / size;
        return Math.max(1, Math.min(MAX_TRACKS, (int) (minimum ? Math.ceil(fit) : Math.floor(fit))));
    }

    private static double repeatSize(AxisTemplate template, double basis) {
        double sum = 0;
        for (AxisTemplate.Part part : template.parts) {
            if (part.track != null) {
                double min = fixed(part.track.min, basis), max = fixed(part.track.max, basis);
                sum += Double.isFinite(max) ? Math.max(Double.isFinite(min) ? min : 0, max)
                        : Double.isFinite(min) ? Math.max(1, min) : 1;
            } else if (part.pattern != null && part != template.autoRepeat) {
                sum += part.count * repeatSize(part.pattern, basis);
            }
        }
        return sum;
    }
}
