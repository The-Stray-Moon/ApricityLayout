package com.sighs.apricitylayout.api.style;


import java.util.Objects;
import java.util.function.Function;

/**
 * Structured arithmetic for calc(), evaluated against the current constraints.
 */
public final class LengthExpression {
    private final boolean relative;
    private final Function<LengthContext, Double> resolver;

    private LengthExpression(Function<LengthContext, Double> resolver, boolean relative) {
        this.resolver = resolver;
        this.relative = relative;
    }

    public static LengthExpression of(Length value) {
        return new LengthExpression(value::resolve, value.dependsOnPercentage());
    }

    public static LengthExpression px(double value) {
        return of(Length.px(value));
    }

    public static LengthExpression percent(double value) {
        return of(Length.percent(value));
    }

    public boolean dependsOnPercentage() {
        return relative;
    }

    public Double resolve(LengthContext context) {
        return resolver.apply(context);
    }

    public LengthExpression add(LengthExpression other) {
        Objects.requireNonNull(other);
        return new LengthExpression(c -> {
            Double a = resolve(c), b = other.resolve(c);
            return a == null || b == null ? null : a + b;
        }, relative || other.relative);
    }

    public LengthExpression subtract(LengthExpression other) {
        return add(other.multiply(-1));
    }

    public LengthExpression multiply(double factor) {
        return new LengthExpression(c -> {
            Double v = resolve(c);
            return v == null ? null : v * factor;
        }, relative);
    }
}
