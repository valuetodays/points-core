package io.github.valuetodays.points.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FoundationTest {
    private final OwnerRef owner = new OwnerRef("arbitrary-external-type", "owner-1");
    private final SourceRef source = new SourceRef("arbitrary-domain", "arbitrary-event", "record-1");

    @Test void independentAccountsForSameOwner() {
        var a = new PointsAccount("a", owner, 2);
        var b = new PointsAccount("b", owner, 2);
        assertNotEquals(a.id(), b.id());
        assertEquals(a.owner(), b.owner());
        assertEquals(AccountStatus.ACTIVE, a.status());
    }
    @Test void originalAssetsAreSeparateAndSourceIndependent() {
        var account = new PointsAccount("a", owner, 2);
        var a = account.defineBatch("batch-a", "paid", source, new Quantity(100, 2));
        var b = account.defineBatch("batch-b", "paid", source, new Quantity(100, 2));
        assertNotEquals(a.id(), b.id());
        assertEquals(a.source(), b.source());
        assertEquals("a", a.accountId());
        assertEquals("paid", a.nature());
        assertEquals(100, a.originalQuantity().units());
        var c = account.defineBatch("batch-c", "gift", source, new Quantity(100, 2));
        assertEquals(a.source(), c.source());
        assertNotEquals(a.nature(), c.nature());
    }
    @Test void rejectsInvalidAssetAndAccount() {
        var account = new PointsAccount("a", owner, 2);
        assertEquals("UNIT_MISMATCH", assertThrows(DomainException.class, () -> account.defineBatch("b", "gift", source, new Quantity(1, 0))).code());
        assertEquals("NON_POSITIVE_ASSET", assertThrows(DomainException.class, () -> account.defineBatch("b", "gift", source, new Quantity(0, 2))).code());
        assertThrows(DomainException.class, () -> new PointsAccount(" ", owner, 2));
        assertThrows(DomainException.class, () -> new OwnerRef("", "1"));
        assertThrows(DomainException.class, () -> new SourceRef("a", "b", ""));
        assertThrows(DomainException.class, () -> new PointsAccount("a", owner, -1));
    }
}
