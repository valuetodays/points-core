package io.github.valuetodays.points.domain;

import org.junit.jupiter.api.Test;
import net.jqwik.api.*;
import static org.junit.jupiter.api.Assertions.*;

class QuantityTest {
    @Test void exactConversionAndArithmetic() {
        assertEquals(125, Quantity.parse(2, "1.25").units());
        assertEquals("1.75", Quantity.parse(2, "1.25").add(Quantity.parse(2, "0.50")).decimal());
        assertEquals("0.00", Quantity.parse(2, "1.25").subtract(Quantity.parse(2, "1.25")).decimal());
    }
    @Test void rejectsInvalidAmounts() {
        for (String value : new String[]{"-1", "1e2", " 1", "1.", ".5", "01"}) {
            assertEquals("INVALID_QUANTITY", assertThrows(DomainException.class, () -> Quantity.parse(2, value)).code());
        }
        assertEquals("EXCESS_PRECISION", assertThrows(DomainException.class, () -> Quantity.parse(2, "1.001")).code());
        assertEquals("EXCESS_PRECISION", assertThrows(DomainException.class, () -> Quantity.parse(2, "1.000")).code());
        assertEquals("QUANTITY_OVERFLOW", assertThrows(DomainException.class, () -> Quantity.parse(0, "9223372036854775808")).code());
        assertThrows(DomainException.class, () -> new Quantity(-1, 0));
        assertThrows(DomainException.class, () -> new Quantity(0, 19));
    }
    @Test void arithmeticLimits() {
        assertEquals("QUANTITY_OVERFLOW", assertThrows(DomainException.class, () -> new Quantity(Long.MAX_VALUE, 0).add(new Quantity(1, 0))).code());
        assertEquals("INSUFFICIENT_QUANTITY", assertThrows(DomainException.class, () -> new Quantity(0, 0).subtract(new Quantity(1, 0))).code());
        assertEquals("UNIT_MISMATCH", assertThrows(DomainException.class, () -> new Quantity(10, 0).add(new Quantity(10, 1))).code());
        assertEquals("UNIT_MISMATCH", assertThrows(DomainException.class, () -> new Quantity(10, 0).subtract(new Quantity(10, 1))).code());
    }
    @Property(tries = 300, seed = "20261219")
    void exactDecimalRoundTrip(@ForAll @net.jqwik.api.constraints.LongRange(min=0) long units,
                               @ForAll @net.jqwik.api.constraints.IntRange(min=0,max=18) int scale) {
        var q = new Quantity(units, scale);
        assertEquals(q, Quantity.parse(scale, q.decimal()));
    }
    @Property(tries = 300, seed = "20261220")
    void sumThenSubtractPreservesAmount(@ForAll @net.jqwik.api.constraints.LongRange(min=0,max=1000000000) long a,
                                        @ForAll @net.jqwik.api.constraints.LongRange(min=0,max=1000000000) long b) {
        var q = new Quantity(a, 2);
        var r = new Quantity(b, 2);
        assertEquals(q, q.add(r).subtract(r));
    }
}
