package io.github.valuetodays.points.marketing.infrastructure;

import io.github.valuetodays.points.marketing.application.QualificationRepository;
import io.github.valuetodays.points.marketing.domain.*;
import java.nio.file.Path;
import java.time.Clock;

public final class SqliteQualificationRepository implements QualificationRepository {
    public SqliteQualificationRepository(Path database, Clock clock) {}

    public QualificationResult qualify(BusinessEvent event, EventSchema schema) {
        throw new UnsupportedOperationException("MKT-02C3 RED");
    }
}
