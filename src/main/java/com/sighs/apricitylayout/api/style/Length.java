package com.sighs.apricitylayout.api.style;


import com.sighs.apricitylayout.value.Lengths;

/**
 * Structured CSS-like length. It deliberately does not parse CSS strings.
 */
public abstract class Length {
    public static Length auto() {
        return Lengths.auto();
    }

    public static Length px(double value) {
        return Lengths.px(value);
    }

    public static Length percent(double value) {
        return Lengths.percent(value);
    }

    public static Length em(double value) {
        return Lengths.em(value);
    }

    public static Length rem(double value) {
        return Lengths.rem(value);
    }

    public static Length vw(double value) {
        return Lengths.vw(value);
    }

    public static Length vh(double value) {
        return Lengths.vh(value);
    }

    public static Length calc(LengthExpression expression) {
        return Lengths.calc(expression);
    }

    public static Length sum(Length... values) {
        return Lengths.sum(values);
    }

    public static Length min(Length... values) {
        return Lengths.min(values);
    }

    public static Length max(Length... values) {
        return Lengths.max(values);
    }

    public static Length clamp(Length min, Length preferred, Length max) {
        return Lengths.clamp(min, preferred, max);
    }

    public Double number() {
        return null;
    }

    public boolean pixels() {
        return false;
    }

    public boolean isPercent() {
        return false;
    }

    public boolean dependsOnPercentage() {
        return false;
    }

    public abstract Double resolve(LengthContext context);

    public abstract boolean isAuto();
}
