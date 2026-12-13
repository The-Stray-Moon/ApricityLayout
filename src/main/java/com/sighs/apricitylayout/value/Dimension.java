package com.sighs.apricitylayout.value;


import com.sighs.apricitylayout.api.style.Length;
import com.sighs.apricitylayout.tree.LayoutNode;

/**
 * A structured length with optional syntax facts needed by intrinsic sizing.
 */
public final class Dimension {
    public static final Dimension AUTO = new Dimension(Length.auto(), null);
    private final Length length;
    private final LayoutNode node;

    Dimension(Length length, LayoutNode node) {
        this.length = length;
        this.node = node;
    }

    public Double resolve(double basis) {
        if (length.isAuto()) return null;
        if (length.pixels()) return length.number();
        if (length.isPercent()) return basis * (length.number() / 100d);
        return length.resolve(node.context(basis));
    }

    public boolean auto() {
        return length.isAuto();
    }

    public boolean hasNumber() {
        return length.number() != null;
    }

    public Double numberValue() {
        return length.number();
    }

    public boolean isPercent() {
        return length.isPercent();
    }

    public boolean dependsOnPercentage() {
        return length.dependsOnPercentage();
    }

    public double resolveOr(double fallback, double basis) {
        Double result = resolve(basis);
        return result == null ? fallback : result;
    }
}
