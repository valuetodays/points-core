package io.github.valuetodays.points.application;

import io.github.valuetodays.points.domain.*;
import java.math.BigInteger;
import java.time.Instant;
import java.util.*;

/** Read-only transaction contract; quantity units always carry the account scale. */
public final class Ledger {
    private Ledger() {}
    public enum Type { GRANT, CONSUME, FREEZE, SETTLE, RELEASE, EXPIRE, REFUND, REVOKE }
    public enum Effect {
        GRANT, CONSUME, FREEZE, SETTLE, RELEASE_AVAILABLE, RELEASE_EXPIRED,
        REGISTER_EXPIRATION, REFUND_AVAILABLE, REFUND_EXPIRED, REVOKE_PENDING, REVOKE_AVAILABLE
    }
    public enum Status { PASS, FAIL, INCOMPLETE }
    public record Ref(Type type,String id) {
        public Ref {
            if (type==null || id==null || id.isBlank()) {
                throw new DomainException("INVALID_LEDGER_REF");
            }
        }
    }
    public record GrantFact(AssetBatch batch,ValidityWindow window,UsageScope scope) {}
    /** Header and detail scale/account are retained for independent relationship verification. */
    public record Detail(String batchId,String accountId,int scale,int ordinal,long units,Effect effect,
                         SourceRef source,GrantFact grant,Instant expiresAt,String reservationId) {}
    public record Transaction(Ref ref,String accountId,int scale,String caller,String requestId,Instant occurredAt,
                              SourceRef source,String purpose,String policyVersion,String mode,Instant deadline,Ref original,
                              Long requestedUnits,Map<String,Long> receipt,List<Detail> details) {
        public Transaction {
            receipt=Map.copyOf(receipt);
            details=List.copyOf(details);
        }
        public BigInteger effectUnits() {
            return details.stream().map(d->BigInteger.valueOf(d.units())).reduce(BigInteger.ZERO,BigInteger::add);
        }
    }
    public record Filter(String accountId,Set<Type> types,String caller,SourceRef source,
                         Instant from,Instant to,int limit,String cursor) {
        public Filter {
            if (accountId==null || accountId.isBlank() || types==null || types.stream().anyMatch(Objects::isNull)
                    || (caller!=null && caller.isBlank()) || limit<1 || limit>200
                    || (from!=null && to!=null && !from.isBefore(to))
                    || (cursor!=null && cursor.isBlank())) {
                throw new DomainException("INVALID_LEDGER_FILTER");
            }
            precise(from);
            precise(to);
            types=Set.copyOf(types);
        }
        public Filter(String accountId) {
            this(accountId,Set.of(),null,null,null,null,50,null);
        }
    }
    static void precise(Instant time) {
        if (time!=null && time.getNano()%1000!=0) {
            throw new DomainException("INVALID_TIME_PRECISION");
        }
    }
    public record Page(Instant observedAt,List<Transaction> transactions,boolean hasMore,String nextCursor) {
        public Page { transactions=List.copyOf(transactions); }
    }
    public record Finding(String code,Ref transaction,String batchId,String expected,String actual) {}
    public record Facts(List<Transaction> transactions,List<Finding> findings) {
        public Facts {
            transactions=List.copyOf(transactions);
            findings=List.copyOf(findings);
        }
    }
    public record Audit(String accountId,Instant observedAt,Status status,List<String> checks,List<Finding> findings) {
        public Audit {
            checks=List.copyOf(checks);
            findings=List.copyOf(findings);
        }
    }
}
