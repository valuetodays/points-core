package io.github.valuetodays.points.infrastructure;

import io.github.valuetodays.points.application.AccountLifecycle;
import io.github.valuetodays.points.domain.*;
import java.sql.*;
import java.time.Instant;
import java.time.DateTimeException;
import java.util.*;

/** Current state projection and append-only transition facts; original account rows stay unchanged. */
final class SqliteAccountState {
    private SqliteAccountState() {}

    static void initialize(Statement s) throws SQLException {
        s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS account_state (
                    account_id TEXT PRIMARY KEY NOT NULL,
                    status TEXT NOT NULL CHECK(status IN ('ACTIVE','RESTRICTED','CLOSED')),
                    revision INTEGER NOT NULL CHECK(revision>0),
                    FOREIGN KEY(account_id) REFERENCES account(id)
                ) STRICT
                """);
        s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS account_transition (
                    id TEXT PRIMARY KEY NOT NULL,
                    caller TEXT NOT NULL, request_id TEXT NOT NULL, account_id TEXT NOT NULL,
                    action TEXT NOT NULL CHECK(action IN ('RESTRICT','RESTORE','CLOSE')),
                    expected_revision INTEGER NOT NULL CHECK(expected_revision>=0),
                    revision INTEGER NOT NULL CHECK(revision>0),
                    before_status TEXT NOT NULL CHECK(before_status IN ('ACTIVE','RESTRICTED','CLOSED')),
                    after_status TEXT NOT NULL CHECK(after_status IN ('ACTIVE','RESTRICTED','CLOSED')),
                    occurred_at TEXT NOT NULL, source_domain TEXT NOT NULL,
                    source_type TEXT NOT NULL, source_reference TEXT NOT NULL, reason TEXT NOT NULL,
                    UNIQUE(caller,request_id), UNIQUE(account_id,revision),
                    FOREIGN KEY(account_id) REFERENCES account(id)
                ) STRICT
                """);
    }
    record Current(AccountStatus status,long revision,List<AccountLifecycle.TransitionReceipt> history) {}

    static Current load(Connection c,String id) throws SQLException {
        try {
            AccountStatus projected=AccountStatus.ACTIVE;
            long projectedRevision=0;
            try(var p=c.prepareStatement("SELECT status,revision FROM account_state WHERE account_id=?")){
                p.setString(1,id);
                try(var r=p.executeQuery()){
                    if (r.next()) {
                        projected=AccountStatus.valueOf(r.getString("status"));
                        projectedRevision=r.getLong("revision");
                        if (projectedRevision<=0) {
                            throw inconsistent();
                        }
                    }
                }
            }
            AccountStatus state=AccountStatus.ACTIVE;
            long revision=0;
            var history=new ArrayList<AccountLifecycle.TransitionReceipt>();
            try(var p=c.prepareStatement("SELECT * FROM account_transition WHERE account_id=? ORDER BY revision")){
                p.setString(1,id);
                try(var r=p.executeQuery()){
                    while(r.next()){
                        var request=new AccountLifecycle.Transition(r.getString("caller"),r.getString("request_id"),id,
                                AccountAction.valueOf(r.getString("action")),r.getLong("expected_revision"),
                                new SourceRef(r.getString("source_domain"),r.getString("source_type"),r.getString("source_reference")),
                                r.getString("reason"));
                        var before=AccountStatus.valueOf(r.getString("before_status"));
                        var after=AccountStatus.valueOf(r.getString("after_status"));
                        var time=Instant.parse(r.getString("occurred_at"));
                        long next=Math.addExact(revision,1);
                        if (request.expectedRevision()!=revision || r.getLong("revision")!=next
                                || before!=state || after!=state.next(request.action()) || time.getNano()%1000!=0) {
                            throw inconsistent();
                        }
                        history.add(new AccountLifecycle.TransitionReceipt(r.getString("id"),request,time,before,after,next));
                        state=after;
                        revision=next;
                    }
                }
            }
            if (projected!=state || projectedRevision!=revision) {
                throw inconsistent();
            }
            return new Current(state,revision,List.copyOf(history));
        } catch (IllegalArgumentException|DateTimeException|ArithmeticException ex) {
            throw inconsistent();
        }
    }
    private static DomainException inconsistent(){ return new DomainException("ACCOUNT_STATE_INCONSISTENT"); }

    static Optional<AccountLifecycle.TransitionReceipt> find(Connection c,String caller,String requestId) throws SQLException {
        try(var p=c.prepareStatement("SELECT account_id FROM account_transition WHERE caller=? AND request_id=?")){
            p.setString(1,caller); p.setString(2,requestId);
            try(var r=p.executeQuery()){
                if (!r.next()) {
                    return Optional.empty();
                }
                return load(c,r.getString("account_id")).history().stream()
                        .filter(t->t.request().caller().equals(caller)&&t.request().requestId().equals(requestId)).findFirst();
            }
        }
    }
    static void append(Connection c,AccountLifecycle.TransitionReceipt receipt) throws SQLException {
        var request=receipt.request();
        try(var p=c.prepareStatement("""
                INSERT INTO account_transition(id,caller,request_id,account_id,action,expected_revision,revision,
                  before_status,after_status,occurred_at,source_domain,source_type,source_reference,reason)
                  VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """)){
            p.setString(1,receipt.id()); p.setString(2,request.caller()); p.setString(3,request.requestId());
            p.setString(4,request.accountId()); p.setString(5,request.action().name()); p.setLong(6,request.expectedRevision());
            p.setLong(7,receipt.revision()); p.setString(8,receipt.before().name()); p.setString(9,receipt.after().name());
            p.setString(10,receipt.occurredAt().toString()); p.setString(11,request.source().domain());
            p.setString(12,request.source().type()); p.setString(13,request.source().reference()); p.setString(14,request.reason());
            p.executeUpdate();
        }
        if (request.expectedRevision()==0) {
            try(var p=c.prepareStatement("INSERT INTO account_state(account_id,status,revision) VALUES(?,?,?)")){
                p.setString(1,request.accountId()); p.setString(2,receipt.after().name()); p.setLong(3,receipt.revision());
                p.executeUpdate();
            }
        } else {
            try(var p=c.prepareStatement("UPDATE account_state SET status=?,revision=? WHERE account_id=? AND status=? AND revision=?")){
                p.setString(1,receipt.after().name()); p.setLong(2,receipt.revision()); p.setString(3,request.accountId());
                p.setString(4,receipt.before().name()); p.setLong(5,request.expectedRevision());
                if (p.executeUpdate()!=1) {
                    throw inconsistent();
                }
            }
        }
    }
}
