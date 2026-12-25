package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.time.Instant;

public record AssetSnapshot(AssetBatch batch, ValidityWindow window, AssetState state, Instant registeredAt) {}
