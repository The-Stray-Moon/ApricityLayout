package com.sighs.apricitylayout.measure;


import com.sighs.apricitylayout.api.content.InlineContent;
import com.sighs.apricitylayout.api.host.LayoutConstraints;
import com.sighs.apricitylayout.api.measure.MeasureInput;
import com.sighs.apricitylayout.api.measure.MeasureMode;
import com.sighs.apricitylayout.api.measure.MeasureResult;
import com.sighs.apricitylayout.api.geometry.Size;
import com.sighs.apricitylayout.layout.Sizing;
import com.sighs.apricitylayout.layout.Box;
import com.sighs.apricitylayout.layout.Layout;
import com.sighs.apricitylayout.value.FlowStyle;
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
        MeasureInput input = new MeasureInput(Sizing.innerWidth(node, w), Sizing.innerHeight(node, h), wm, hm, font, font * 1.2);
        if (measured == null || !input.matches(lastInput) || lastMeasureVersion != node.layoutDependency()) {
            measured = Objects.requireNonNull(callback.apply(input));
            lastInput = input;
            lastMeasureVersion = node.layoutDependency();
        }
        return new Size(measured.width(), measured.height());
    }

    public static Size text(LayoutNode node) {
        InlineContent text = node.inlineContent();
        InlineContent.WrappedText wrapped = wrap(node, text);
        return new Size(wrapped.width(), text.measuredHeight(wrapped));
    }

    public static InlineContent.WrappedText wrappedText(LayoutNode node) {
        return wrap(node, node.inlineContent());
    }

    private static InlineContent.WrappedText wrap(LayoutNode node, InlineContent text) {
        if (!text.whiteSpace.allowsSoftWrap()) return text.wrap(0);
        if (Sizing.isMinContentMeasurementContext()) return text.minContentWrap();
        return text.wrapAtWidth(availableWidth(node));
    }

    // The final flex, grid or table allocation takes precedence over the preferred size.
    private static double availableWidth(LayoutNode node) {
        Double natural = Sizing.getNaturalContentWidthConstraint(node);
        if (natural != null) return Sizing.innerWidth(node, natural);
        boolean intrinsic = Sizing.isNaturalMeasurementContext();
        Box box = Box.of(node);
        if (!intrinsic) {
            if (node.size.get() != null) return box.innerSize().width();
            Double assigned = Layout.assignedTextContentWidth(node);
            if (assigned != null) return assigned;
        }
        FlowStyle style = node.getComputedStyle();
        boolean unconstrained = intrinsic && !Sizing.hasNaturalWidthConstraint(node);
        if (unconstrained && (style.width.auto() || style.width.dependsOnPercentage()
                && node.parent() != null && !Sizing.hasDefiniteAutoResolvedWidth(node.parent()))) return Double.POSITIVE_INFINITY;
        double basis = Sizing.getScaleWidth(node);
        Double width = style.width.resolve(basis);
        double decoration = box.getBorderHorizontal() + box.getPaddingHorizontal();
        double outer;
        if (width != null) outer = width + (style.isBorderBox() ? 0 : decoration);
        else if ("inline".equals(style.display) || "inline-block".equals(style.display)) return Double.POSITIVE_INFINITY;
        else outer = basis - box.getMarginHorizontal();
        LayoutConstraints limits = node.constraints();
        if (limits != null) outer = limits.constrainWidth(outer);
        return Sizing.innerWidth(node, outer - decoration);
    }
}
