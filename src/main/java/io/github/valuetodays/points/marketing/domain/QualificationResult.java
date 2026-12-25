package io.github.valuetodays.points.marketing.domain;

import java.util.List;

public record QualificationResult(EventReceiptResult.Disposition disposition, EventReceipt receipt,
                                  List<QualificationDecision> decisions) {
    public QualificationResult {
        decisions = List.copyOf(decisions);
    }
}
