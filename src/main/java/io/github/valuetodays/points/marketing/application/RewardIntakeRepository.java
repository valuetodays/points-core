package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventSchema;

/** Atomic intake of the verified event and reward decisions. */
public interface RewardIntakeRepository {
    RewardIntakeResult receive(BusinessEvent event,EventSchema schema,int accountScale);
}
