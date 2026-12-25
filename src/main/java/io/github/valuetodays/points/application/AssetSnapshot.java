package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.time.Instant;

public record AssetSnapshot(AssetBatch batch, ValidityWindow window, AssetState state, Instant registeredAt,
                            UsageScope scope, Quantity consumed, Quantity pending, Quantity available,
                            Quantity expired, Quantity registeredExpired, Quantity frozen, Quantity revoked) {
    public AssetSnapshot(AssetBatch batch, ValidityWindow window, AssetState state, Instant registeredAt,
                         UsageScope scope, Quantity consumed, Quantity pending, Quantity available,
                         Quantity expired, Quantity registeredExpired, Quantity frozen) {
        this(batch, window, state, registeredAt, scope, consumed, pending, available, expired, registeredExpired, frozen, zero(batch));
    }

    public AssetSnapshot(AssetBatch batch, ValidityWindow window, AssetState state, Instant registeredAt,
                         UsageScope scope, Quantity consumed, Quantity pending, Quantity available,
                         Quantity expired, Quantity registeredExpired) {
        this(batch, window, state, registeredAt, scope, consumed, pending, available, expired, registeredExpired, zero(batch));
    }

    public AssetSnapshot(AssetBatch b, ValidityWindow w, AssetState state, Instant registeredAt) {
        this(b, w, state, registeredAt, UsageScope.ANY, zero(b),
                state == AssetState.PENDING ? b.originalQuantity() : zero(b),
                state == AssetState.AVAILABLE ? b.originalQuantity() : zero(b),
                state == AssetState.EXPIRED ? b.originalQuantity() : zero(b),
                registeredAt == null ? zero(b) : b.originalQuantity(), zero(b));
    }

    private static Quantity zero(AssetBatch b) {
        return new Quantity(0, b.originalQuantity().scale());
    }
}
