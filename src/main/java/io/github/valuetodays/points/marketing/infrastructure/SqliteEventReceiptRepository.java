package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.EventReceiptRepository;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventReceiptResult;
import java.nio.file.Path;
import java.time.Clock;

public final class SqliteEventReceiptRepository implements EventReceiptRepository {
    public SqliteEventReceiptRepository(Path database, Clock clock) {}

    @Override
    public EventReceiptResult receive(BusinessEvent event) {
        throw new UnsupportedOperationException("MKT-02A2 not implemented");
    }
}
