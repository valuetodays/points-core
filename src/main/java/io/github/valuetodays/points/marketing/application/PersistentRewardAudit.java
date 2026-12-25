package io.github.valuetodays.points.marketing.application;

import io.github.valuetodays.points.application.GrantService;
import io.github.valuetodays.points.domain.Quantity;
import io.github.valuetodays.points.marketing.domain.BusinessEvent;
import io.github.valuetodays.points.marketing.domain.EventException;
import java.util.List;

public final class PersistentRewardAudit {
    public enum Status { MATCHED, WAITING, ANOMALY }
    public record Finding(String code,String reference) {}
    public record Report(Status status,RewardCorrectionRepository.AuditSnapshot snapshot,boolean grantVerified,
                         Quantity marketingRevoked,Quantity coreRevoked,List<Finding> findings) {
        public Report {
            findings=List.copyOf(findings);
        }
    }
    private final RewardCorrectionRepository repository;
    private final GrantService core;

    public PersistentRewardAudit(RewardCorrectionRepository repository,GrantService core) {
        this.repository=repository;
        this.core=core;
    }

    public Report audit(BusinessEvent.FactIdentity fact,String campaignId) {
        throw new EventException("AUDIT_NOT_IMPLEMENTED");
    }
}
