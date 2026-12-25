package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.marketing.domain.EventSubmission;

/** External authority adapter: verifies source, domain, fact and beneficiary/account context.
 * A source reference is taken from authenticated transport, not from payload.
 */
@FunctionalInterface
public interface EventSourceAuthorization {
    boolean allowed(String authenticatedSource, EventSubmission submission);
}
