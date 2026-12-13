package com.sighs.apricitylayout.measure;


import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.measure.MeasureInput;
import com.sighs.apricitylayout.api.measure.MeasureMode;
import com.sighs.apricitylayout.api.measure.MeasureResult;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.tree.LayoutNode;

import java.util.Objects;
import java.util.function.Function;

/** Allocated only for nodes with a host measurement callback. */
public final class IntrinsicMeasurement {
    private final Function<MeasureInput, MeasureResult> callback;
    private MeasureResult measured;
    private MeasureInput lastInput;
    private long lastMeasureVersion;

    public IntrinsicMeasurement(Function<MeasureInput, MeasureResult> callback) {
        this.callback = callback;
    }

    public void invalidate() {
        measured = null;
    }

    public MeasureResult result() {
        return measured;
    }

    public Size resolve(LayoutNode node) {
        LayoutConstraints constraints = node.constraints();
        Double constraint = Sizing.getNaturalContentWidthConstraint(node);
        double basis = constraint == null ? Sizing.getScaleWidth(node) : constraint;
        Double width = node.getComputedStyle().width.resolve(basis);
        Double height = node.getComputedStyle().height.resolve(Sizing.getScaleHeight(node));
        double font = node.environment().defaultFontSize();
        double w = width == null ? basis : width;
        double h = height == null ? Sizing.getScaleHeight(node) : height;
        MeasureMode wm = width == null ? MeasureMode.AT_MOST : MeasureMode.EXACTLY;
        MeasureMode hm = height == null ? MeasureMode.AT_MOST : MeasureMode.EXACTLY;
        if (constraints != null) {
            if (width == null || constraints.widthMode() == MeasureMode.EXACTLY) {
                wm = constraints.widthMode();
                w = constraints.width();
            }
            if (height == null || constraints.heightMode() == MeasureMode.EXACTLY) {
                hm = constraints.heightMode();
                h = constraints.height();
            }
        }
        MeasureInput input = new MeasureInput(w, h, wm, hm, font, font * 1.2);
        if (measured == null || !input.matches(lastInput) || lastMeasureVersion != node.layoutDependency()) {
            measured = Objects.requireNonNull(callback.apply(input));
            lastInput = input;
            lastMeasureVersion = node.layoutDependency();
        }
        return new Size(measured.width(), measured.height());
    }

    public static Size text(LayoutNode node) {
        LayoutConstraints constraints = node.constraints();
        InlineContent t = node.inlineContent();
        if (Sizing.isMinContentMeasurementContext() && t.whiteSpace.allowsSoftWrap()) {
            double minimum = t.minWidth();
            return new Size(minimum, t.wrap(Math.max(0.000001, minimum)).height(t.lineHeight));
        }
        double available = Sizing.getScaleWidth(node);
        boolean cyclic = Sizing.isNaturalMeasurementContext() && node.getComputedStyle().width.dependsOnPercentage()
                && node.parent() != null && !Sizing.hasDefiniteAutoResolvedWidth(node.parent());
        if (cyclic && !Sizing.hasNaturalWidthConstraint(node)) available = 0;
        Double width = cyclic ? null : node.getComputedStyle().width.resolve(available);
        if (width != null) available = width;
        if (constraints != null) available = constraints.constrainWidth(available);
        InlineContent.WrappedText w = t.wrap(available);
        return new Size(w.width(), w.height(t.lineHeight));
    }
}
