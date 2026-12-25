package io.github.valuetodays.points.application;

import io.github.valuetodays.points.application.port.GrantStore;
import io.github.valuetodays.points.domain.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static io.github.valuetodays.points.application.Ledger.*;

/** Each public read is executed in a single transaction and fixes one observation time. */
public final class LedgerService {
    private final GrantStore store;
    private final Clock clock;
    public LedgerService(GrantStore store,Clock clock) {
        this.store=Objects.requireNonNull(store);
        this.clock=Objects.requireNonNull(clock);
    }
    public Page page(Filter filter) {
        Objects.requireNonNull(filter);
        return store.read(tx->{
            requiredAccount(tx,filter.accountId());
            Instant observed=now();
            var facts=checkedFacts(tx,filter.accountId());
            var matches=facts.transactions().stream().filter(t->LedgerPagination.matches(filter,t))
                    .sorted(LedgerPagination.ORDER).toList();
            return LedgerPagination.page(filter,matches,observed);
        });
    }
    public Optional<Transaction> detail(String accountId,Ref ref) {
        Objects.requireNonNull(ref);
        return store.read(tx->{
            requiredAccount(tx,accountId);
            return checkedFacts(tx,accountId).transactions().stream().filter(t->t.ref().equals(ref)).findFirst();
        });
    }
    public AccountSnapshot historical(String accountId,Instant at) {
        if(at==null) {
            throw new DomainException("INVALID_HISTORICAL_TIME");
        }
        Ledger.precise(at);
        return store.read(tx->{
            var account=requiredAccount(tx,accountId);
            Instant observed=now();
            if(at.isAfter(observed)) {
                throw new DomainException("INVALID_HISTORICAL_TIME");
            }
            var result=LedgerReplay.replay(account,tx.ledgerFacts(accountId),at,false);
            if(!result.findings().isEmpty() || result.snapshot()==null) {
                throw new DomainException("LEDGER_INCONSISTENT");
            }
            return result.snapshot();
        });
    }
    public Audit audit(String accountId) {
        return store.read(tx->{
            var account=requiredAccount(tx,accountId);
            Instant observed=now();
            return audit(tx,account,observed);
        });
    }

    /** Shared by read-only audit and close, without opening another transaction. */
    static Audit audit(GrantStore.Read tx,PointsAccount account,Instant observed) {
        String accountId=account.id();
        var findings=new ArrayList<Finding>();
        var checks=new ArrayList<String>();
        boolean incomplete=false;
        LedgerReplay.Result replay=null;
        try {
            replay=LedgerReplay.replay(account,tx.ledgerFacts(accountId),observed,true);
            findings.addAll(replay.findings());
            checks.add("RAW_FACTS_RELATIONS_AND_CONSERVATION");
        } catch(IllegalArgumentException|DateTimeException|ArithmeticException ex) {
            findings.add(new Finding("RAW_FACTS_UNINTERPRETABLE",null,null,"readable coherent facts",describe(ex)));
            incomplete=true;
        }
        try {
            var actual=GrantService.summarize(account,tx.lifecycleAssets(accountId),observed);
            if(replay!=null && replay.snapshot()!=null) {
                compare(replay.snapshot(),actual,findings);
                checks.add("INDEPENDENT_REPLAY_VS_PRODUCTION_PROJECTION");
            } else {
                incomplete=true;
            }
        } catch(IllegalArgumentException|ArithmeticException|DateTimeException ex) {
            findings.add(new Finding("PROJECTION_INVALID",null,null,"constructible production projection",describe(ex)));
            incomplete=true;
        }
        boolean contradicted=findings.stream().anyMatch(f->!f.code().equals("RAW_FACTS_UNINTERPRETABLE") && !f.code().equals("PROJECTION_INVALID"));
        var status=contradicted?Status.FAIL:incomplete?Status.INCOMPLETE:Status.PASS;
        return new Audit(accountId,observed,status,checks,findings);
    }

    private static String describe(RuntimeException ex) {
        return ex instanceof DomainException d?d.code():ex.getClass().getSimpleName();
    }

    private static void compare(AccountSnapshot expected,AccountSnapshot actual,List<Finding> findings) {
        if(!expected.available().equals(actual.available()) || !expected.pending().equals(actual.pending())
                || !expected.frozen().equals(actual.frozen())) {
            findings.add(new Finding("ACCOUNT_PROJECTION_MISMATCH",null,null,
                    expected.available()+"/"+expected.pending()+"/"+expected.frozen(),actual.available()+"/"+actual.pending()+"/"+actual.frozen()));
        }
        var byBatch=new HashMap<String,AssetSnapshot>();
        for(var x:actual.assets()) {
            byBatch.put(x.batch().id(),x);
        }
        for(var x:expected.assets()) {
            var y=byBatch.remove(x.batch().id());
            if(!x.equals(y)) {
                findings.add(new Finding("BATCH_PROJECTION_MISMATCH",null,x.batch().id(),x.toString(),String.valueOf(y)));
            }
        }
        for(var x:byBatch.values()) {
            findings.add(new Finding("UNEXPECTED_PROJECTED_BATCH",null,x.batch().id(),"no additional batch",x.toString()));
        }
    }

    private Facts checkedFacts(GrantStore.Read tx,String account) {
        var facts=tx.ledgerFacts(account);
        if(!facts.findings().isEmpty()) {
            throw new DomainException("LEDGER_INCONSISTENT");
        }
        return facts;
    }
    private PointsAccount requiredAccount(GrantStore.Read tx,String id) {
        return tx.account(id).orElseThrow(()->new DomainException("ACCOUNT_NOT_FOUND"));
    }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
}
