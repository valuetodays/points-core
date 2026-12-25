package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.time.Instant;
import java.util.List;

/** Immutable effect of a committed grant; balanceAfter is the original snapshot, not current balance. */
public record GrantReceipt(String id, String caller, String requestId, String accountId,
                           Instant occurredAt, Quantity balanceAfter, List<AssetBatch> batches,
                           List<ValidityWindow> windows, List<UsageScope> scopes) {
    public GrantReceipt(String id, String caller, String requestId, String accountId, Instant occurredAt,
                        Quantity balanceAfter, List<AssetBatch> batches, List<ValidityWindow> windows) {
        this(id, caller, requestId, accountId, occurredAt, balanceAfter, batches, windows,
                batches.stream().map(b -> UsageScope.ANY).toList());
    }
    public GrantReceipt(String id, String caller, String requestId, String accountId, Instant occurredAt,
                        Quantity balanceAfter, List<AssetBatch> batches) {
        this(id, caller, requestId, accountId, occurredAt, balanceAfter, batches,
                batches.stream().map(b -> new ValidityWindow(ValidityIntent.IMMEDIATE_PERMANENT, occurredAt)).toList());
    }
    public GrantReceipt {
        batches = List.copyOf(batches);
        windows = List.copyOf(windows);
        scopes = List.copyOf(scopes);
        if (batches.size() != windows.size() || batches.size() != scopes.size()) {
            throw new IllegalArgumentException("Batch/window count mismatch");
        }
    }

    public GrantRequest request() {
        return new GrantRequest(caller, requestId, accountId,
                java.util.stream.IntStream.range(0, batches.size()).mapToObj(i -> {
                    var b = batches.get(i);
                    return new GrantItem(b.nature(), b.source(), b.originalQuantity(), windows.get(i).intent(), scopes.get(i));
                }).toList());
    }
}
