package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantItem;
import io.github.valuetodays.points.marketing.domain.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/** Pure candidate planning over trusted first-receipt qualification and participation history. */
public final class RewardPlanner {
    public record Plan(BusinessEvent.FactIdentity fact,String beneficiaryId,String accountId,
                       String campaignId,long revision,GrantItem item) {}

    private record Eligible(CampaignRevision revision,RewardCalculation calculation) {}

    /**
     * No reservation, durable plan, or actual grant. A replay must use its original durable
     * plan (MKT-04), never this advisory calculation over potentially changed history.
     */
    public List<Plan> plan(QualificationResult qualification,EventSchema verifiedSchema,List<Campaign> campaigns,
                           int accountScale,List<FrequencyParticipation> history) {
        if (qualification==null || qualification.disposition()==null || qualification.receipt()==null
                || qualification.receipt().event()==null || campaigns==null || history==null) {
            throw new EventException("INVALID_REWARD_PLAN_INPUT");
        }
        if (qualification.disposition()!=EventReceiptResult.Disposition.RECEIVED) {
            throw new EventException("REWARD_PLAN_REPLAY_REQUIRES_ORIGINAL");
        }
        var receipt=qualification.receipt();
        var event=receipt.event();
        if (event.fact()==null || verifiedSchema==null || !verifiedSchema.eventType().equals(event.eventType())
                || verifiedSchema.version()!=event.schemaVersion()
                || !verifiedSchema.factDomain().equals(event.fact().domain())) {
            throw new EventException("CONDITION_SCHEMA_MISMATCH");
        }
        var indexed=new HashMap<String,Campaign>();
        for (var campaign:campaigns) {
            if (campaign==null || indexed.putIfAbsent(campaign.id(),campaign)!=null) {
                throw new CampaignException("DUPLICATE_CAMPAIGN");
            }
        }
        var seen=new HashSet<String>();
        var candidates=new ArrayList<RewardSelector.Candidate>();
        var eligible=new HashMap<String,Eligible>();
        var frequency=new FrequencyEvaluator();
        var evaluator=new CampaignRewardEvaluator();
        for (var decision:qualification.decisions()) {
            if (!seen.add(decision.campaignId())) {
                throw new CampaignException("DUPLICATE_REWARD_CANDIDATE");
            }
            if (decision.outcome()!=QualificationDecision.Outcome.QUALIFIED) {
                continue;
            }
            var campaign=indexed.get(decision.campaignId());
            var revision=originalRevision(campaign,decision,event);
            var config=revision.config();
            var settings=config.rewardSettings();
            if (settings==null) {
                throw new CampaignException("MISSING_REWARD_SETTINGS");
            }
            if (config.ruleSchema()!=null && !config.ruleSchema().equals(verifiedSchema)) {
                throw new EventException("CONDITION_SCHEMA_MISMATCH");
            }
            if (!frequency.assessAll(campaign.id(),event,config.frequencyPolicies(),history).available()) {
                continue;
            }
            var reward=evaluator.evaluate(revision,event,verifiedSchema,accountScale);
            if (!reward.hasReward()) {
                continue;
            }
            candidates.add(new RewardSelector.Candidate(event.fact(),event.beneficiaryId(),campaign.id(),
                    settings.exclusiveGroup(),settings.priority()));
            eligible.put(campaign.id(),new Eligible(revision,reward));
        }
        var result=new ArrayList<Plan>();
        for (var selected:new RewardSelector().select(candidates)) {
            var match=eligible.get(selected.campaignId());
            var settings=match.revision().config().rewardSettings();
            var terms=new RewardTerms(settings.nature(),settings.source(),settings.scope(),settings.fixedExpiry(),
                    settings.relativeValidity());
            // Only materialize winners. An invalid/expired winner fails rather than selecting a substitute.
            var item=terms.materialize(match.calculation(),event.occurredAt(),receipt.receivedAt()).orElseThrow();
            result.add(new Plan(event.fact(),event.beneficiaryId(),event.accountId(),selected.campaignId(),
                    match.revision().number(),item));
        }
        return List.copyOf(result);
    }

    private static CampaignRevision originalRevision(Campaign campaign,QualificationDecision decision,BusinessEvent event) {
        if (campaign==null || campaign.version()<decision.campaignVersion() || decision.eventRevision()==null) {
            throw new CampaignException("MISSING_REWARD_REVISION");
        }
        var revision=campaign.revisions().stream().filter(r->r.number()==decision.eventRevision()).findFirst()
                .orElseThrow(()->new CampaignException("MISSING_REWARD_REVISION"));
        if (revision.publishedAt().isAfter(event.occurredAt()) || !revision.config().eventType().equals(event.eventType())
                || decision.eventStatus()!=Campaign.Status.ACTIVE || decision.receiptStatus()!=Campaign.Status.ACTIVE
                || campaign.operations().stream().noneMatch(op->op.type()==CampaignOperation.Type.PUBLISH
                && op.revision()==revision.number() && op.version()<=decision.campaignVersion())) {
            throw new CampaignException("INVALID_REWARD_REVISION");
        }
        return revision;
    }
}
