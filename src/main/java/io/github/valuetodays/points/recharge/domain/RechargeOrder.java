package io.github.valuetodays.points.recharge.domain;

import io.github.valuetodays.points.domain.OwnerRef;
import io.github.valuetodays.points.domain.Quantity;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;

/** Original purchase terms, cancellation fact and accepted payment projection. */
public record RechargeOrder(String id, String packageId, Money price, Quantity points,
                            OwnerRef beneficiary, String accountId, Instant createdAt,
                            Instant expiresAt, Instant cancelledAt, Instant paidAt) {
    public RechargeOrder(String id,String packageId,Money price,Quantity points,OwnerRef beneficiary,
                         String accountId,Instant createdAt,Instant expiresAt,Instant cancelledAt) {
        this(id,packageId,price,points,beneficiary,accountId,createdAt,expiresAt,cancelledAt,null);
    }
    public enum Status {
        WAITING, EXPIRED, CANCELLED, PAID
    }

    public RechargeOrder {
        if (id == null || id.isBlank() || packageId == null || packageId.isBlank()
                || beneficiary == null || accountId == null || accountId.isBlank()) {
            throw new RechargeException("INVALID_IDENTITY");
        }
        if (price == null) {
            throw new RechargeException("INVALID_MONEY");
        }
        if (points == null || points.units() <= 0) {
            throw new RechargeException("INVALID_POINTS");
        }
        requireMicrosecond(createdAt);
        requireMicrosecond(expiresAt);
        if (!expiresAt.isAfter(createdAt)) {
            throw new RechargeException("INVALID_TIME");
        }
        if (paidAt != null) {
            requireMicrosecond(paidAt);
            if (paidAt.isBefore(createdAt)) {
                throw new RechargeException("INVALID_TIME");
            }
        }
        if (cancelledAt != null) {
            requireMicrosecond(cancelledAt);
            if (cancelledAt.isBefore(createdAt) || !cancelledAt.isBefore(expiresAt)) {
                throw new RechargeException("INVALID_TIME");
            }
        }
    }

    public static RechargeOrder create(String id, RechargePackage offer, OwnerRef beneficiary,
                                       String accountId, Instant now, Duration validity) {
        if (offer == null) {
            throw new RechargeException("INVALID_PACKAGE");
        }
        if (!offer.enabled()) {
            throw new RechargeException("PACKAGE_DISABLED");
        }
        requireMicrosecond(now);
        if (validity == null || validity.isNegative() || validity.isZero()) {
            throw new RechargeException("INVALID_TIME");
        }
        Instant deadline;
        try {
            deadline = now.plus(validity);
        } catch (DateTimeException | ArithmeticException ex) {
            throw new RechargeException("INVALID_TIME");
        }
        return new RechargeOrder(id, offer.id(), offer.price(), offer.points(), beneficiary,
                accountId, now, deadline, null);
    }

    public Status statusAt(Instant now) {
        requireMicrosecond(now);
        if (now.isBefore(createdAt)) {
            throw new RechargeException("INVALID_TIME");
        }
        if (paidAt != null && !now.isBefore(paidAt)) {
            return Status.PAID;
        }
        if (cancelledAt != null && !now.isBefore(cancelledAt)) {
            return Status.CANCELLED;
        }
        if (!now.isBefore(expiresAt)) {
            return Status.EXPIRED;
        }
        return Status.WAITING;
    }

    public RechargeOrder cancel(Instant now) {
        var current = statusAt(now);
        if (paidAt != null) {
            throw new RechargeException("ORDER_NOT_WAITING");
        }
        if (cancelledAt != null) {
            if (now.isBefore(cancelledAt)) {
                throw new RechargeException("INVALID_TIME");
            }
            return this;
        }
        if (current != Status.WAITING) {
            throw new RechargeException("ORDER_NOT_WAITING");
        }
        return new RechargeOrder(id, packageId, price, points, beneficiary, accountId,
                createdAt, expiresAt, now);
    }

    private static void requireMicrosecond(Instant value) {
        if (value == null || value.getNano() % 1_000 != 0) {
            throw new RechargeException("INVALID_TIME");
        }
    }
}
