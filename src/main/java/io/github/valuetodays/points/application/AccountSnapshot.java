package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.Quantity;
import java.time.Instant;
import java.util.List;

public record AccountSnapshot(String accountId, Instant observedAt, Quantity available, Quantity pending,
                              List<AssetSnapshot> assets, Quantity frozen) {
    public AccountSnapshot(String accountId, Instant observedAt, Quantity available, Quantity pending, List<AssetSnapshot> assets) {
        this(accountId, observedAt, available, pending, assets, new Quantity(0, available.scale()));
    }

    public AccountSnapshot {
        assets = List.copyOf(assets);
    }
}
