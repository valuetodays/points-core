package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventReceiptResult;

/** Internal persistence port. Only verified inputs from the trusted application boundary. */
public interface EventReceiptRepository {
    EventReceiptResult receive(BusinessEvent event);
}
