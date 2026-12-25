package io.github.valuetodays.points.application;

import java.time.Instant;
import java.util.List;

public record ExpirationReceipt(String id, ExpirationRequest request, Instant registeredAt, List<ExpiredBatch> batches) {
    public ExpirationReceipt {
        batches = List.copyOf(batches);
    }
}
