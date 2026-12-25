package io.github.valuetodays.points.marketing.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import static io.github.valuetodays.points.marketing.domain.QualificationDecision.Outcome.*;

/** Pure first-receipt decision over the transaction-visible campaign histories. */
public final class QualificationEvaluator {
    private final CampaignEventMatcher matcher = new CampaignEventMatcher();
    private final ConditionEvaluator conditions = new ConditionEvaluator();

    public List<QualificationDecision> evaluate(EventReceipt receipt, EventSchema verifiedSchema, List<Campaign> campaigns) {
        var event = receipt.event();
        if (verifiedSchema == null || !verifiedSchema.eventType().equals(event.eventType())
                || verifiedSchema.version() != event.schemaVersion()
                || !verifiedSchema.factDomain().equals(event.fact().domain())) {
            throw new EventException("CONDITION_SCHEMA_MISMATCH");
        }
        var matches = matcher.evaluate(receipt,campaigns);
        var versions = new HashMap<String,Long>();
        for (var campaign : campaigns) {
            versions.put(campaign.id(),campaign.version());
        }
        var results = new ArrayList<QualificationDecision>();
        for (var match : matches) {
            var revision = match.eventRevision().orElse(null);
            var outcome = match.outcome() == CampaignMatch.Outcome.MATCHED
                    ? QUALIFIED : QualificationDecision.Outcome.valueOf(match.outcome().name());
            String reason = null;
            if (outcome == QUALIFIED) {
                var config = revision.config();
                if (config.condition() != null) {
                    if (!config.ruleSchema().equals(verifiedSchema)) {
                        outcome = CONDITION_REJECTED;
                        reason = "CONDITION_SCHEMA_MISMATCH";
                    } else {
                        try {
                            if (!conditions.evaluate(config.ruleSchema(),config.condition(),event)) {
                                outcome = CONDITION_NOT_MATCHED;
                            }
                        } catch (EventException ex) {
                            // A missing explicitly referenced optional fact is an ineligible result.
                            // Unexpected invalid persisted rules or invalid internal facts abort intake.
                            if (!ex.code().equals("MISSING_CONDITION_ATTRIBUTE")) {
                                throw ex;
                            }
                            outcome = CONDITION_REJECTED;
                            reason = ex.code();
                        }
                    }
                }
            }
            results.add(new QualificationDecision(match.campaignId(),versions.get(match.campaignId()),
                    revision == null ? null : revision.number(),match.eventStatus(),match.receiptStatus(),outcome,reason));
        }
        return List.copyOf(results);
    }
}
