package io.github.valuetodays.points.marketing.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

import static io.github.valuetodays.points.marketing.domain.CampaignMatch.Outcome.*;

/** Pure preliminary matching of an original receipt against a supplied history snapshot. */
public final class CampaignEventMatcher {
    public List<CampaignMatch> evaluate(EventReceipt receipt, List<Campaign> campaigns) {
        validateTime(receipt);
        var ids = new HashSet<String>();
        var results = new ArrayList<CampaignMatch>();
        for (var campaign : campaigns) {
            if (!ids.add(campaign.id())) {
                throw new CampaignException("DUPLICATE_CAMPAIGN");
            }
            results.add(evaluateOne(receipt,campaign));
        }
        results.sort(Comparator.comparing(CampaignMatch::campaignId));
        return List.copyOf(results);
    }

    private static CampaignMatch evaluateOne(EventReceipt receipt, Campaign campaign) {
        var event = receipt.event();
        var revision = campaign.revisionAt(event.occurredAt());
        var eventStatus = campaign.statusAt(event.occurredAt());
        var receiptStatus = campaign.statusAt(receipt.receivedAt());
        CampaignMatch.Outcome outcome;
        if (revision.isEmpty()) {
            outcome = NO_PUBLISHED_REVISION;
        } else if (eventStatus != Campaign.Status.ACTIVE) {
            outcome = EVENT_NOT_ACTIVE;
        } else if (!revision.orElseThrow().config().eventType().equals(event.eventType())) {
            outcome = EVENT_TYPE_MISMATCH;
        } else if (receiptStatus != Campaign.Status.ACTIVE) {
            outcome = RECEIPT_NOT_ACTIVE;
        } else {
            outcome = MATCHED;
        }
        return new CampaignMatch(campaign.id(),outcome,revision,eventStatus,receiptStatus);
    }

    private static void validateTime(EventReceipt receipt) {
        if (receipt == null || receipt.event() == null
                || !validTime(receipt.event().occurredAt()) || !validTime(receipt.event().validatedAt())
                || !validTime(receipt.receivedAt()) || receipt.event().occurredAt().isAfter(receipt.event().validatedAt())
                || receipt.event().validatedAt().isAfter(receipt.receivedAt())) {
            throw new EventException("INVALID_RECEIPT_TIME");
        }
    }

    private static boolean validTime(Instant time) {
        if (time == null || time.getNano() % 1_000 != 0) {
            return false;
        }
        try {
            Math.addExact(Math.multiplyExact(time.getEpochSecond(),1_000_000L),time.getNano()/1_000);
            return true;
        } catch (ArithmeticException ex) {
            return false;
        }
    }
}
