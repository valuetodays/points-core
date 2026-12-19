package io.github.valuetodays.points.application.port;

import io.github.valuetodays.points.domain.AssetBatch;
import io.github.valuetodays.points.domain.PointsAccount;
import java.util.Optional;

/** Internal persistence port, not a public business grant service. */
public interface FoundationStore {
    void insertAccount(PointsAccount account);
    void insertOriginalBatch(AssetBatch batch);
    Optional<PointsAccount> findAccount(String id);
    Optional<AssetBatch> findBatch(String id);
}
