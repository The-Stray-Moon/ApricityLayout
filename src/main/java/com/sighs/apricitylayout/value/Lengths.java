package com.sighs.apricitylayout.value;


import com.sighs.apricitylayout.api.style.Length;
import com.sighs.apricitylayout.api.style.LengthContext;
import com.sighs.apricitylayout.api.style.LengthExpression;

import java.util.Arrays;

public final class Lengths {
    private Lengths() {}

    public static Length auto() {
        return AutoLength.INSTANCE;
    }

    public static Length px(double value) {
        return new ScalarLength(value, Unit.PX);
    }

    public static Length percent(double value) {
        return new ScalarLength(value, Unit.PERCENT);
    }

    public static Length em(double value) {
        return new ScalarLength(value, Unit.EM);
    }

    public static Length rem(double value) {
        return new ScalarLength(value, Unit.REM);
    }

    public static Length vw(double value) {
        return new ScalarLength(value, Unit.VW);
    }

    public static Length vh(double value) {
        return new ScalarLength(value, Unit.VH);
    }

    public static Length calc(LengthExpression expression) {
        if (expression == null) throw new NullPointerException("expression");
        return new ExpressionLength(expression);
    }

    public static Length sum(Length... values) {
        return composite(Kind.SUM, values);
    }

    public static Length min(Length... values) {
        return composite(Kind.MIN, values);
    }

    public static Length max(Length... values) {
        return composite(Kind.MAX, values);
    }

    public static Length clamp(Length min, Length preferred, Length max) {
        return new CompositeLength(Kind.CLAMP, new Length[]{require(min), require(preferred), require(max)});
    }

    private static Length require(Length value) {
        if (value == null) throw new NullPointerException("length");
        return value;
    }

    private static Length composite(Kind kind, Length[] values) {
        if (values == null) throw new NullPointerException("values");
        for (Length value : values) require(value);
        return new CompositeLength(kind, values);
    }

    private enum Kind {MIN, MAX, CLAMP, SUM}

    private enum Unit {PX, PERCENT, EM, REM, VW, VH}

    private static final class AutoLength extends Length {
        private static final AutoLength INSTANCE = new AutoLength();

        public Double resolve(LengthContext c) {
            return null;
        }

        public boolean isAuto() {
            return true;
        }

        public String toString() {
            return "auto";
        }
    }

    private static final class ScalarLength extends Length {
        private final double value;
        private final Unit unit;

        ScalarLength(double value, Unit unit) {
            this.value = value;
            this.unit = unit;
        }

        public Double number() {
            return value;
        }

        public boolean pixels() {
            return unit == Unit.PX;
        }

        public boolean isPercent() {
            return unit == Unit.PERCENT;
        }

        public boolean dependsOnPercentage() {
            return isPercent();
        }

        public Double resolve(LengthContext c) {
            switch (unit) {
                case PERCENT:
                    return c.percentageBase() * (value / 100d);
                case EM:
                    return c.fontSize() * value;
                case REM:
                    return c.rootFontSize() * value;
                case VW:
                    return c.viewportWidth() * (value / 100d);
                case VH:
                    return c.viewportHeight() * (value / 100d);
                default:
                    return value;
            }
        }

        public boolean isAuto() {
            return false;
        }
    }

    private static final class ExpressionLength extends Length {
        private final LengthExpression expression;

        private ExpressionLength(LengthExpression expression) {
            this.expression = expression;
        }

        public boolean dependsOnPercentage() {
            return expression.dependsOnPercentage();
        }

        public Double resolve(LengthContext c) {
            return expression.resolve(c);
        }

        public boolean isAuto() {
            return false;
        }
    }

    private static final class CompositeLength extends Length {
        private final Kind kind;
        private final Length[] values;

        private CompositeLength(Kind kind, Length[] values) {
            this.kind = kind;
            this.values = Arrays.copyOf(values, values.length);
            if (this.values.length == 0) throw new IllegalArgumentException("length list is empty");
        }

        public boolean dependsOnPercentage() {
            for (Length v : values) if (v.dependsOnPercentage()) return true;
            return false;
        }

        public Double resolve(LengthContext c) {
            if (kind == Kind.CLAMP) {
                Double low = values[0].resolve(c), value = values[1].resolve(c), high = values[2].resolve(c);
                return low == null || value == null || high == null ? null : Math.max(low, Math.min(value, high));
            }
            Double result = kind == Kind.SUM ? 0d : null;
            for (Length v : values) {
                Double x = v.resolve(c);
                if (x == null) return null;
                if (kind == Kind.SUM) {
                    result += x;
                    continue;
                }
                result = result == null ? x : (kind == Kind.MIN ? Math.min(result, x) : Math.max(result, x));
            }
            return result;
        }

        public boolean isAuto() {
            return false;
        }
    }
}
