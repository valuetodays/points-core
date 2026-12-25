package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.*;
import io.github.valuetodays.points.marketing.domain.*;
import java.nio.file.Path;
import java.time.Clock;

/** Atomic reward intake. */
public final class SqliteRewardRepository implements RewardIntakeRepository {
    public SqliteRewardRepository(Path db,Clock clock) {}

    @Override
    public RewardIntakeResult receive(BusinessEvent event,EventSchema schema,int accountScale) {
        throw new UnsupportedOperationException("Reward intake not implemented");
    }
}
