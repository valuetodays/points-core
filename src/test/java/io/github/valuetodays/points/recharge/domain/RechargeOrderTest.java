package io.github.valuetodays.points.recharge.domain;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.domain.Quantity;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class RechargeOrderTest {
    private static final Instant T = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration TTL = Duration.ofMinutes(30);
    private static final OwnerRef OWNER = new OwnerRef("user", "u1");
    private static final Money PRICE = new Money("CNY", 10_000, 2);
    private static final Quantity POINTS = new Quantity(1_000, 0);

    private RechargePackage offer() {
        return RechargePackage.create("p", "CNY", 2, PRICE, POINTS);
    }

    private RechargeOrder order(RechargePackage offer) {
        return RechargeOrder.create("o", offer, OWNER, "a", T, TTL);
    }

    @Test
    void snapshotsPriceQuantityOwnerAccountAndTime() {
        var original = order(offer());
        assertEquals("o", original.id());
        assertEquals("p", original.packageId());
        assertEquals(PRICE, original.price());
        assertEquals(POINTS, original.points());
        assertEquals(OWNER, original.beneficiary());
        assertEquals("a", original.accountId());
        assertEquals(T, original.createdAt());
        assertEquals(T.plus(TTL), original.expiresAt());
        assertEquals(RechargeOrder.Status.WAITING, original.statusAt(T));
    }

    @Test
    void newPriceAndDisableDoNotRewriteExistingOrder() {
        var initial = offer();
        var old = order(initial);
        var changed = initial.revise(new Money("CNY", 20_000, 2), new Quantity(800, 0));
        var next = RechargeOrder.create("o2", changed, OWNER, "a", T.plusSeconds(1), TTL);
        assertEquals(PRICE, old.price());
        assertEquals(POINTS, old.points());
        assertEquals(20_000, next.price().units());
        assertEquals(800, next.points().units());
        var disabled = changed.withEnabled(false);
        assertFalse(disabled.enabled());
        assertTrue(changed.enabled());
        assertEquals("PACKAGE_DISABLED", assertThrows(RechargeException.class, () -> order(disabled)).code());
        assertEquals(800, order(disabled.withEnabled(true)).points().units());
    }

    @Test
    void moneyAndPointsMustBePositiveAndScaleExact() {
        assertEquals("INVALID_MONEY", assertThrows(RechargeException.class, () -> new Money("CNY", 0, 2)).code());
        assertEquals("INVALID_MONEY", assertThrows(RechargeException.class, () -> new Money("CNY", -1, 2)).code());
        assertEquals("INVALID_MONEY", assertThrows(RechargeException.class, () -> new Money("CNY", 1, 19)).code());
        assertEquals("INVALID_MONEY", assertThrows(RechargeException.class, () -> new Money(" ", 1, 2)).code());
        assertEquals("INVALID_POINTS", assertThrows(RechargeException.class,
                () -> RechargePackage.create("p", "CNY", 2, PRICE, new Quantity(0, 0))).code());
        assertEquals(Long.MAX_VALUE, new Money("CNY", Long.MAX_VALUE, 2).units());
    }

    @Test
    void rejectsUnsupportedCurrencyOrPaymentScaleAndRevisionMismatch() {
        assertEquals("PAYMENT_UNIT_MISMATCH", assertThrows(RechargeException.class,
                () -> RechargePackage.create("p", "CNY", 2, new Money("USD", 1, 2), POINTS)).code());
        assertEquals("PAYMENT_UNIT_MISMATCH", assertThrows(RechargeException.class,
                () -> RechargePackage.create("p", "CNY", 2, new Money("CNY", 1, 0), POINTS)).code());
        assertEquals("PAYMENT_UNIT_MISMATCH", assertThrows(RechargeException.class,
                () -> offer().revise(new Money("USD", 1, 2), POINTS)).code());
    }

    @Test
    void expirationIsHalfOpenAndDoesNotMutate() {
        var o = order(offer());
        assertEquals(RechargeOrder.Status.WAITING, o.statusAt(T.plus(TTL).minusNanos(1_000)));
        assertEquals(RechargeOrder.Status.EXPIRED, o.statusAt(T.plus(TTL)));
        assertEquals(RechargeOrder.Status.EXPIRED, o.statusAt(T.plus(TTL).plusSeconds(1)));
        assertEquals(RechargeOrder.Status.WAITING, o.statusAt(T));
        assertNull(o.cancelledAt());
    }

    @Test
    void cancellationKeepsFirstTrustedTimeAndIsIdempotent() {
        var original = order(offer());
        var cancelled = original.cancel(T.plusSeconds(20));
        assertEquals(T.plusSeconds(20), cancelled.cancelledAt());
        assertEquals(RechargeOrder.Status.WAITING, cancelled.statusAt(T.plusSeconds(19)));
        assertEquals(RechargeOrder.Status.CANCELLED, cancelled.statusAt(T.plusSeconds(20)));
        assertEquals(RechargeOrder.Status.CANCELLED, cancelled.statusAt(T.plus(TTL)));
        assertEquals(cancelled, cancelled.cancel(T.plusSeconds(25)));
        assertNull(original.cancelledAt());
        assertEquals("ORDER_NOT_WAITING", assertThrows(RechargeException.class, () -> original.cancel(T.plus(TTL))).code());
    }

    @Test
    void invalidTimesAndIdentifiersRejected() {
        var o = order(offer());
        assertEquals("INVALID_TIME", assertThrows(RechargeException.class, () -> o.statusAt(T.minusSeconds(1))).code());
        assertEquals("INVALID_TIME", assertThrows(RechargeException.class, () -> o.cancel(T.plusNanos(1))).code());
        assertEquals("INVALID_TIME", assertThrows(RechargeException.class,
                () -> RechargeOrder.create("o", offer(), OWNER, "a", T, Duration.ZERO)).code());
        assertEquals("INVALID_TIME", assertThrows(RechargeException.class,
                () -> RechargeOrder.create("o", offer(), OWNER, "a", T, Duration.ofNanos(1))).code());
        assertEquals("INVALID_IDENTITY", assertThrows(RechargeException.class,
                () -> RechargeOrder.create("o", offer(), OWNER, " ", T, TTL)).code());
    }
}
