package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantItem;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.domain.SourceRef;
import io.github.valuetodays.points.domain.UsageScope;
import io.github.valuetodays.points.domain.ValidityIntent;
import io.github.valuetodays.points.marketing.domain.CampaignException;
import io.github.valuetodays.points.marketing.domain.EventException;
import io.github.valuetodays.points.marketing.domain.RewardCalculation;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** Reward attributes and validity intent; no actual grant. Null cutoffs mean permanent. */
public record RewardTerms(String nature,SourceRef source,UsageScope scope,Instant fixedExpiry,Duration relativeValidity) {
    private static final Instant MIN_TIME=fromMicros(Long.MIN_VALUE);
    private static final Instant MAX_TIME=fromMicros(Long.MAX_VALUE);

    public RewardTerms {
        if (nature==null || nature.isBlank() || source==null || scope==null
                || fixedExpiry!=null && relativeValidity!=null
                || fixedExpiry!=null && !validTime(fixedExpiry)
                || relativeValidity!=null && (relativeValidity.isNegative() || relativeValidity.isZero()
                || relativeValidity.getNano()%1000!=0)) {
            throw new CampaignException("INVALID_REWARD_TERMS");
        }
    }

    /** Materialize once from the original event and first receipt, never from retry time. */
    public Optional<GrantItem> materialize(RewardCalculation reward,Instant occurredAt,Instant firstReceivedAt) {
        if (reward==null) {
            throw new CampaignException("INVALID_REWARD_CALCULATION");
        }
        if (!validTime(occurredAt) || !validTime(firstReceivedAt) || firstReceivedAt.isBefore(occurredAt)) {
            throw new EventException("INVALID_REWARD_TIME");
        }
        if (!reward.hasReward()) {
            return Optional.empty();
        }
        var expiry=fixedExpiry;
        if (relativeValidity!=null) {
            try {
                expiry=occurredAt.plus(relativeValidity);
            } catch (DateTimeException | ArithmeticException ex) {
                throw new CampaignException("REWARD_EXPIRY_OVERFLOW");
            }
            if (!validTime(expiry)) {
                throw new CampaignException("REWARD_EXPIRY_OVERFLOW");
            }
        }
        if (expiry!=null && !expiry.isAfter(firstReceivedAt)) {
            throw new CampaignException("REWARD_EXPIRED");
        }
        return Optional.of(new GrantItem(nature,source,new Quantity(reward.units(),reward.scale()),
                new ValidityIntent(null,expiry),scope));
    }

    private static boolean validTime(Instant at) {
        return at!=null && at.getNano()%1000==0 && !at.isBefore(MIN_TIME) && !at.isAfter(MAX_TIME);
    }

    private static Instant fromMicros(long micros) {
        return Instant.ofEpochSecond(Math.floorDiv(micros,1_000_000L),Math.floorMod(micros,1_000_000L)*1000L);
    }
}
