package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.*;

/** Internal transaction port, not an authenticated public API. */
public interface QualificationRepository {
    QualificationResult qualify(BusinessEvent event, EventSchema verifiedSchema);
}
