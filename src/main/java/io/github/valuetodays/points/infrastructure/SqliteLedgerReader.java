package io.github.valuetodays.points.infrastructure;

import io.github.valuetodays.points.application.Ledger;
import io.github.valuetodays.points.application.port.StorageException;
import io.github.valuetodays.points.domain.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import static io.github.valuetodays.points.application.Ledger.Type.*;

/** Raw committed facts, intentionally independent of lifecycleAssets SQL and receipt reconstruction. */
final class SqliteLedgerReader {
    private final Connection connection;
    private record Spec(String header,String detail,String parent,Ledger.Type type) {}
    private static final List<Spec> SPECS=List.of(
            new Spec("grant_tx","grant_batch","grant_id",GRANT),
            new Spec("consumption_tx","consumption_entry","tx_id",CONSUME),
            new Spec("reservation","reservation_allocation","reservation_id",FREEZE),
            new Spec("reservation_action","reservation_effect","action_id",SETTLE),
            new Spec("expiration_scan","expiration_entry","scan_id",EXPIRE),
            new Spec("refund_tx","refund_entry","tx_id",REFUND),
            new Spec("revocation_tx","revocation_entry","tx_id",REVOKE));
    SqliteLedgerReader(Connection connection) { this.connection=connection; }

    Ledger.Facts read(String account) {
        var transactions=new ArrayList<Ledger.Transaction>();
        var findings=new ArrayList<Ledger.Finding>();
        try {
            int scale;
            try(var p=statement("SELECT scale FROM account WHERE id=?",account);var r=p.executeQuery()) {
                if(!r.next()) {
                    throw new DomainException("ACCOUNT_NOT_FOUND");
                }
                scale=r.getInt(1);
            }
            for(var spec:SPECS) {
                try(var p=statement("SELECT * FROM "+spec.header()+" WHERE account_id=?",account);
                    var r=p.executeQuery()) {
                    while(r.next()) {
                        var header=header(spec,r,scale);
                        transactions.add(header);
                        if(header.policyVersion()!=null && !policyExists(header.policyVersion())) {
                            findings.add(new Ledger.Finding("MISSING_POLICY",header.ref(),null,"existing rule version",header.policyVersion()));
                        }
                    }
                }
                // Account-visible orphan/cross-account detail, including links through a batch.
                String sql="SELECT d."+spec.parent()+" parent_id,d.account_id detail_account,h.account_id header_account,"
                        +"d."+ (spec.type()==GRANT?"id":"batch_id")+" batch_id,b.account_id batch_account"
                        +" FROM "+spec.detail()+" d LEFT JOIN "+spec.header()+" h ON h.id=d."+spec.parent()
                        +" LEFT JOIN grant_batch b ON b.id=d."+ (spec.type()==GRANT?"id":"batch_id")
                        +" WHERE (d.account_id=? OR h.account_id=? OR b.account_id=?)"
                        +" AND (h.id IS NULL OR b.id IS NULL OR d.account_id!=h.account_id OR d.account_id!=b.account_id)";
                try(var p=statement(sql,account,account,account);var r=p.executeQuery()) {
                    while(r.next()) {
                        findings.add(new Ledger.Finding("DETAIL_RELATION_MISMATCH",new Ledger.Ref(spec.type(),r.getString("parent_id")),
                                r.getString("batch_id"),"header/detail/batch in same account",
                                r.getString("header_account")+"/"+r.getString("detail_account")+"/"+r.getString("batch_account")));
                    }
                }
            }
            return new Ledger.Facts(transactions,findings);
        } catch(SQLException e) {
            throw new StorageException("Read raw grant ledger",e);
        }
    }

    private boolean policyExists(String version) throws SQLException {
        try(var p=statement("SELECT 1 FROM consumption_policy WHERE version=?",version);var r=p.executeQuery()) {
            return r.next();
        }
    }

    private Ledger.Transaction header(Spec spec,ResultSet r,int accountScale) throws SQLException {
        var type=spec.type();
        String id=r.getString("id");
        String account=r.getString("account_id");
        int scale=type==EXPIRE?accountScale:r.getInt("scale");
        Instant time=Instant.parse(r.getString(type==EXPIRE?"registered_at":"occurred_at"));
        SourceRef source=null;
        String purpose=null,policy=null,mode=null;
        Instant deadline=null;
        Ledger.Ref original=null;
        Long requested=null;
        var receipt=new LinkedHashMap<String,Long>();
        switch(type) {
            case GRANT -> receipt.put("availableAfter",r.getLong("balance_after"));
            case CONSUME -> {
                source=source(r);
                purpose=r.getString("purpose");
                policy=r.getString("policy_version");
                requested=r.getLong("units");
                receipt.put("availableAfter",r.getLong("balance_after"));
                receipt.put("eligibleAfter",r.getLong("eligible_after"));
            }
            case FREEZE -> {
                source=source(r);
                purpose=r.getString("purpose");
                policy=r.getString("policy_version");
                deadline=time(r.getString("deadline"));
                requested=r.getLong("units");
                balances(r,receipt,"available","eligible","frozen");
            }
            case SETTLE -> {
                type=Ledger.Type.valueOf(r.getString("operation"));
                if(type!=SETTLE && type!=RELEASE) {
                    throw new DomainException("INVALID_LEDGER_OPERATION");
                }
                source=source(r);
                policy=r.getString("policy_version");
                mode=r.getString("mode");
                original=new Ledger.Ref(FREEZE,r.getString("reservation_id"));
                requested=r.getLong("units");
                balances(r,receipt,"available","eligible","frozen","settled","released","remaining");
            }
            case REFUND -> {
                source=source(r);
                policy=r.getString("policy_version");
                requested=r.getLong("units");
                String direct=r.getString("consumption_id");
                original=direct!=null?new Ledger.Ref(CONSUME,direct):new Ledger.Ref(SETTLE,r.getString("settlement_id"));
                balances(r,receipt,"available","pending","frozen","refundable");
            }
            case REVOKE -> {
                source=source(r);
                original=new Ledger.Ref(GRANT,r.getString("grant_id"));
                balances(r,receipt,"available","pending","frozen");
            }
            case EXPIRE -> {}
            default -> throw new DomainException("INVALID_LEDGER_OPERATION");
        }
        return new Ledger.Transaction(new Ledger.Ref(type,id),account,scale,r.getString("caller"),r.getString("request_id"),
                time,source,purpose,policy,mode,deadline,original,requested,receipt,details(spec,id,time));
    }

    private List<Ledger.Detail> details(Spec spec,String id,Instant at) throws SQLException {
        var result=new ArrayList<Ledger.Detail>();
        try(var p=statement("SELECT * FROM "+spec.detail()+" WHERE "+spec.parent()+"=? ORDER BY ordinal",id);
            var r=p.executeQuery()) {
            while(r.next()) {
                String batch=r.getString(spec.type()==GRANT?"id":"batch_id");
                String account=r.getString("account_id");
                int scale=r.getInt("scale");
                long units=r.getLong("units");
                SourceRef source=null;
                Ledger.GrantFact grant=null;
                Instant end=null;
                String reservation=null;
                Ledger.Effect effect=switch(spec.type()) {
                    case GRANT -> Ledger.Effect.GRANT;
                    case CONSUME -> Ledger.Effect.CONSUME;
                    case FREEZE -> Ledger.Effect.FREEZE;
                    case SETTLE -> Ledger.Effect.valueOf(r.getString("kind"));
                    case EXPIRE -> Ledger.Effect.REGISTER_EXPIRATION;
                    case REFUND -> Ledger.Effect.valueOf("REFUND_"+r.getString("flow"));
                    case REVOKE -> switch(r.getString("flow")) {
                        case "PENDING_REVOKED" -> Ledger.Effect.REVOKE_PENDING;
                        case "AVAILABLE_REVOKED" -> Ledger.Effect.REVOKE_AVAILABLE;
                        default -> throw new DomainException("INVALID_LEDGER_EFFECT");
                    };
                    default -> throw new DomainException("INVALID_LEDGER_EFFECT");
                };
                if(spec.type()==GRANT) {
                    source=source(r);
                    grant=new Ledger.GrantFact(new AssetBatch(batch,account,r.getString("nature"),source,new Quantity(units,scale)),
                            window(batch,at),scope(batch));
                } else if(spec.type()==EXPIRE) {
                    end=Instant.parse(r.getString("expires_at"));
                } else if(spec.type()==SETTLE) {
                    reservation=r.getString("reservation_id");
                }
                result.add(new Ledger.Detail(batch,account,scale,r.getInt("ordinal"),units,effect,source,grant,end,reservation));
            }
        }
        return result;
    }
    private ValidityWindow window(String batch,Instant granted) throws SQLException {
        try(var p=statement("SELECT * FROM grant_validity WHERE batch_id=?",batch);var r=p.executeQuery()) {
            if(!r.next()) {
                // Legacy EXP-02 assets were immediate and permanent.
                return new ValidityWindow(ValidityIntent.IMMEDIATE_PERMANENT,granted);
            }
            return new ValidityWindow(new ValidityIntent(time(r.getString("requested_start")),time(r.getString("expires_at"))),
                    Instant.parse(r.getString("effective_at")));
        }
    }
    private UsageScope scope(String batch) throws SQLException {
        var codes=new ArrayList<String>();
        try(var p=statement("SELECT purpose FROM grant_scope WHERE batch_id=?",batch);var r=p.executeQuery()) {
            while(r.next()) {
                codes.add(r.getString(1));
            }
        }
        return codes.isEmpty()?UsageScope.ANY:UsageScope.only(codes);
    }
    private void balances(ResultSet rows,Map<String,Long> result,String... fields) throws SQLException {
        for(var field:fields) {
            result.put(field+"After",rows.getLong(field+"_after"));
        }
    }
    private PreparedStatement statement(String sql,Object... args) throws SQLException {
        var p=connection.prepareStatement(sql);
        try {
            for(int i=0;i<args.length;i++) {
                p.setObject(i+1,args[i]);
            }
            return p;
        } catch(SQLException e) {
            p.close();
            throw e;
        }
    }
    private static SourceRef source(ResultSet r) throws SQLException {
        return new SourceRef(r.getString("source_domain"),r.getString("source_type"),r.getString("source_reference"));
    }
    private static Instant time(String value) { return value==null?null:Instant.parse(value); }
}
