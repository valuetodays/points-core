package io.github.valuetodays.points.recharge.domain;

import io.github.valuetodays.points.domain.Quantity;

/** Immutable offer. Revisions replace the offer, never existing order terms. */
public record RechargePackage(String id, Money price, Quantity points, boolean enabled) {
    public RechargePackage {
        if (id == null || id.isBlank()) {
            throw new RechargeException("INVALID_IDENTITY");
        }
        if (price == null) {
            throw new RechargeException("INVALID_MONEY");
        }
        if (points == null || points.units() <= 0) {
            throw new RechargeException("INVALID_POINTS");
        }
    }

    public static RechargePackage create(String id, String configuredCurrency, int configuredScale,
                                         Money price, Quantity points) {
        var offer = new RechargePackage(id, price, points, true);
        offer.price().requireUnit(configuredCurrency, configuredScale);
        return offer;
    }

    public RechargePackage revise(Money newPrice, Quantity newPoints) {
        var revised = new RechargePackage(id, newPrice, newPoints, enabled);
        revised.price().requireUnit(price.currency(), price.scale());
        return revised;
    }

    public RechargePackage withEnabled(boolean value) {
        return new RechargePackage(id, price, points, value);
    }
}
