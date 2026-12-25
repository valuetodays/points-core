package io.github.valuetodays.points.domain;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/** An unrestricted asset or a nonempty exact-match set of opaque business purposes. */
public record UsageScope(boolean unrestricted, Set<String> purposes) {
    public static final UsageScope ANY = new UsageScope(true, Set.of());

    public UsageScope {
        if (purposes == null || unrestricted != purposes.isEmpty()) {
            throw new DomainException("INVALID_SCOPE");
        }
        for (String purpose : purposes) {
            if (purpose == null) {
                throw new DomainException("INVALID_PURPOSE");
            }
            validatePurpose(purpose);
        }
        purposes = Set.copyOf(purposes);
    }

    public static UsageScope only(Collection<String> purposes) {
        if (purposes == null) {
            throw new DomainException("INVALID_SCOPE");
        }
        return new UsageScope(false, new HashSet<>(purposes));
    }

    public static void validatePurpose(String purpose) {
        if (purpose != null && (purpose.isBlank() || !purpose.equals(purpose.strip()))) {
            throw new DomainException("INVALID_PURPOSE");
        }
    }

    public boolean matches(String purpose) {
        validatePurpose(purpose);
        return unrestricted || (purpose != null && purposes.contains(purpose));
    }
}
