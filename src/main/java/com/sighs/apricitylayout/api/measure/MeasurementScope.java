package com.sighs.apricitylayout.api.measure;


import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.measure.LayoutMeasureCache;

/** Host-managed, nestable measurement passes and optional diagnostics on the current thread. */
public final class MeasurementScope {
    private static final ThreadLocal<MeasurementProbe> PROBE = new ThreadLocal<>();

    private MeasurementScope() {}

    public static void begin() {
        LayoutMeasureCache.begin();
    }

    public static void end() {
        LayoutMeasureCache.end();
    }

    public static boolean isActive() {
        return LayoutMeasureCache.isActive();
    }

    public static boolean isNatural() {
        return Sizing.isNaturalMeasurementContext();
    }

    public static boolean isMinContent() {
        return Sizing.isMinContentMeasurementContext();
    }

    public static MeasurementProbe probeMeasurements() {
        return new MeasurementProbe();
    }

    public static void recordMeasurement() {
        MeasurementProbe probe = PROBE.get();
        if (probe != null) probe.count++;
    }

    /**
     * Opt-in diagnostics, including measurements outside a layout commit.
     */
    public static final class MeasurementProbe implements AutoCloseable {
        private final MeasurementProbe previous = PROBE.get();
        private int count;

        private MeasurementProbe() {
            PROBE.set(this);
        }

        public int count() {
            return count;
        }

        @Override
        public void close() {
            if (previous == null) PROBE.remove();
            else {
                previous.count += count;
                PROBE.set(previous);
            }
        }
    }
}
