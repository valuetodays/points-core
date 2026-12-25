package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.time.Instant;
import java.util.List;

/** Immutable effect of a committed grant; balanceAfter is the original snapshot, not current balance. */
public record GrantReceipt(String id, String caller, String requestId, String accountId,
                           Instant occurredAt, Quantity balanceAfter, List<AssetBatch> batches) {
    public GrantReceipt {
        batches = List.copyOf(batches);
    }

    public GrantRequest request() {
        return new GrantRequest(caller, requestId, accountId,
                batches.stream().map(b -> new GrantItem(b.nature(), b.source(), b.originalQuantity())).toList());
    }
}
