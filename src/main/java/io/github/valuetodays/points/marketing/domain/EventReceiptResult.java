package io.github.valuetodays.points.marketing.domain;

public record EventReceiptResult(Disposition disposition, EventReceipt receipt) {
    public enum Disposition { RECEIVED, MESSAGE_REPLAY, FACT_REPLAY }
}
