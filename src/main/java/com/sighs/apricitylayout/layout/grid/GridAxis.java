package com.sighs.apricitylayout.layout.grid;

import com.sighs.apricitylayout.api.style.GridTemplate.AxisTemplate;
import com.sighs.apricitylayout.api.style.GridTemplate.AxisTemplate.Part;
import com.sighs.apricitylayout.api.style.GridTemplate.GridTrack;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.sighs.apricitylayout.api.style.GridTemplate.AUTO_TRACK;
import static com.sighs.apricitylayout.api.style.GridTemplate.MAX_TRACKS;

/** Tracks, line positions and sizing state owned by one layout pass. */
final class GridAxis {
    final List<GridTrack> tracks = new ArrayList<>();
    final BitSet autoFit = new BitSet();
    final Map<String, List<Integer>> names = new LinkedHashMap<>();
    int explicit;
    boolean fallbackSubgrid;
    int origin;
    double[] sizes, starts, ends;
    boolean[] collapsed;
    double extent;
    double contentExtent = Double.NaN;
    GridAxis parentAxis;
    int parentStart;
    double edgeStart, edgeEnd, gap;

    static GridAxis expand(AxisTemplate template, double available, double gap, boolean minimum) {
        GridAxis axis = new GridAxis();
        axis.fallbackSubgrid = template.subgrid;
        if (!template.subgrid) {
            int copies = TrackSizing.repeatCount(template, available, gap, minimum);
            axis.appendTracks(template, copies);
            axis.explicit = axis.tracks.size();
        }
        return axis;
    }

    private void appendTracks(AxisTemplate template, int autoCount) {
        for (Part part : template.parts) {
            int start = tracks.size();
            if (part.names != null) {
                for (String name : part.names) name(name, start);
            } else if (part.track != null) {
                if (start < MAX_TRACKS) tracks.add(part.track);
            } else {
                int count = part == template.autoRepeat ? autoCount : part.count;
                for (int i = 0; i < count && tracks.size() < MAX_TRACKS; i++) {
                    appendTracks(part.pattern, 1);
                }
                if (part.fit) autoFit.set(start, tracks.size());
            }
        }
    }

    static GridAxis subgrid(AxisTemplate template, GridAxis parent, int start, int span) {
        GridAxis axis = new GridAxis();
        axis.parentAxis = parent;
        axis.parentStart = start;
        axis.explicit = span;
        for (int i = 0; i < span; i++) axis.tracks.add(AUTO_TRACK);
        axis.collapsed = new boolean[span];
        parent.names.forEach((name, lines) -> {
            for (int line : lines) {
                int local = line + parent.origin - start;
                if (local >= 0 && local <= span) axis.name(name, local);
            }
        });
        axis.addSubgridNames(template, span + 1);
        return axis;
    }

    private void addSubgridNames(AxisTemplate template, int lines) {
        int line = 0;
        for (Part part : template.parts) {
            if (line == lines) return;
            if (part.names != null) {
                for (String name : part.names) name(name, line);
                line++;
            } else {
                List<Part> groups = part.pattern.parts;
                int count = part == template.autoRepeat ? Math.max(0, lines - template.fixedCount) / groups.size() : part.count;
                for (int i = 0; i < count; i++) {
                    for (Part group : groups) {
                        if (line == lines) return;
                        for (String name : group.names) name(name, line);
                        line++;
                    }
                }
            }
        }
    }

    void name(String name, int line) {
        List<Integer> positions = names.computeIfAbsent(name, ignored -> new ArrayList<>());
        // Adjacent repeats share a boundary. Inherited and local names can arrive out of order.
        if (positions.isEmpty() || positions.get(positions.size() - 1) < line) {
            positions.add(line);
        } else {
            int index = Collections.binarySearch(positions, line);
            if (index < 0) positions.add(-index - 1, line);
        }
    }

    boolean subgrid() {
        return parentAxis != null;
    }

    double contentExtent() {
        return Double.isNaN(contentExtent) ? extent : contentExtent;
    }

    List<GridTrack> implicit(List<GridTrack> raw) {
        return fallbackSubgrid ? Collections.singletonList(AUTO_TRACK) : raw;
    }

    void extend(int before, int after, List<GridTrack> implicit) {
        if (subgrid()) return;
        origin = Math.min(MAX_TRACKS - 1, Math.max(0, before));
        int explicitSize = tracks.size();
        ArrayList<GridTrack> all = new ArrayList<>();
        for (int i = -origin; i < 0; i++) {
            all.add(implicit.get(Math.floorMod(i, implicit.size())));
        }
        all.addAll(tracks);
        int count = Math.min(MAX_TRACKS, Math.max(all.size(), origin + after));
        while (all.size() < count) {
            all.add(implicit.get(Math.floorMod(all.size() - origin - explicitSize, implicit.size())));
        }
        if (all.size() > MAX_TRACKS) all.subList(MAX_TRACKS, all.size()).clear();
        tracks.clear();
        tracks.addAll(all);
        collapsed = new boolean[tracks.size()];
    }

    double areaStart(int line) {
        return line < starts.length ? starts[Math.max(0, line)] : extent;
    }

    double areaEnd(int line) {
        return line > 0 ? ends[Math.min(ends.length, line) - 1] : 0;
    }

    double span(int start, int span) {
        return Math.max(0, areaEnd(start + span) - areaStart(start));
    }
}
