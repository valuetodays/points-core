package io.github.valuetodays.points.domain;

import java.util.Map;

/** Immutable versioned deployment configuration. Lower rank wins only when deadlines tie. */
public record DeductionPolicy(String version, Map<String, Integer> ranks, int defaultRank) {
    public static final DeductionPolicy DEFAULT = new DeductionPolicy("v1", Map.of("gift", 0), 1);

    public DeductionPolicy {
        if (version == null || version.isBlank() || ranks == null || defaultRank < 0) {
            throw new DomainException("INVALID_POLICY");
        }
        for (var entry : ranks.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null || entry.getValue() < 0) {
                throw new DomainException("INVALID_POLICY");
            }
        }
        ranks = Map.copyOf(ranks);
    }

    public int rank(String nature) {
        return ranks.getOrDefault(nature, defaultRank);
    }
}
