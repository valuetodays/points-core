package io.github.valuetodays.points.domain;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/** Non-negative quantity in exact minimum units, with a fixed decimal scale. */
public record Quantity(long units, int scale) {
    private static final Pattern DECIMAL = Pattern.compile("(0|[1-9][0-9]*)(\\.[0-9]+)?");

    public Quantity {
        validateScale(scale);
        if (units < 0) {
            throw new DomainException("INVALID_QUANTITY");
        }
    }

    static void validateScale(int scale) {
        if (scale < 0 || scale > 18) {
            throw new DomainException("INVALID_SCALE");
        }
    }

    public static Quantity parse(int scale, String decimal) {
        validateScale(scale);
        if (decimal == null || !DECIMAL.matcher(decimal).matches()) {
            throw new DomainException("INVALID_QUANTITY");
        }
        int dot = decimal.indexOf('.');
        if (dot >= 0 && decimal.length() - dot - 1 > scale) {
            throw new DomainException("EXCESS_PRECISION");
        }
        try {
            return new Quantity(new BigDecimal(decimal).movePointRight(scale).longValueExact(), scale);
        } catch (ArithmeticException ex) {
            throw new DomainException("QUANTITY_OVERFLOW");
        }
    }

    public String decimal() {
        return BigDecimal.valueOf(units, scale).toPlainString();
    }

    public Quantity add(Quantity other) {
        sameScale(other);
        try {
            return new Quantity(Math.addExact(units, other.units), scale);
        } catch (ArithmeticException ex) {
            throw new DomainException("QUANTITY_OVERFLOW");
        }
    }

    public Quantity subtract(Quantity other) {
        sameScale(other);
        if (units < other.units) {
            throw new DomainException("INSUFFICIENT_QUANTITY");
        }
        return new Quantity(units - other.units, scale);
    }

    private void sameScale(Quantity other) {
        if (other == null || scale != other.scale) {
            throw new DomainException("UNIT_MISMATCH");
        }
    }
}
