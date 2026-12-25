package io.github.valuetodays.points.recharge.application;

import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import io.github.valuetodays.points.recharge.domain.*;
import io.github.valuetodays.points.recharge.infrastructure.SqliteRechargeRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;

class RechargeAccountAcceptanceTest {
    @TempDir Path temp;
    static final Instant T=Instant.EPOCH;
    static final OwnerRef OWNER=new OwnerRef("user","u");
    static final SourceRef SOURCE=new SourceRef("test","fixture","recharge");
    static final Money PRICE=new Money("CNY",10000,2);
    static final Quantity POINTS=new Quantity(1000,0);
    private boolean allowOrders=true;
    private boolean allowManagement=true;

    private final RechargeAuthorization authorization = new RechargeAuthorization() {
        @Override public boolean managePackage(String caller,String packageId) {
            return allowManagement && "ops".equals(caller);
        }
        @Override public boolean order(String caller,String orderId,OwnerRef owner,String accountId,OrderAction action) {
            return allowOrders && "app".equals(caller) && OWNER.equals(owner);
        }
    };
    AccountService accounts(long seconds) {
        return new AccountService(new SqliteGrantStore(temp.resolve("core.db")),Clock.fixed(T.plusSeconds(seconds),ZoneOffset.UTC));
    }
    RechargeService recharge(long seconds) {
        return new RechargeService(new SqliteRechargeRepository(temp.resolve("recharge.db")),"CNY",2,
                Duration.ofMinutes(30),Clock.fixed(T.plusSeconds(seconds),ZoneOffset.UTC),accounts(seconds),authorization);
    }
    void open(String account,OwnerRef owner,int scale) {
        accounts(0).open(new AccountLifecycle.Open("fixture","open-"+account,account,owner,scale,SOURCE));
    }
    void setup() { recharge(0).createPackage("ops","p1","p",PRICE,POINTS); }
    RechargeOrder create(long seconds,String request,String id,String account) {
        return recharge(seconds).createOrder("app",request,id,"p",OWNER,account);
    }
    void transition(String id,AccountAction action,long revision,long seconds) {
        accounts(seconds).transition(new AccountLifecycle.Transition("fixture",id+"-"+action,id,action,revision,SOURCE,"test"));
    }
    void reject(String code,Runnable action) {
        assertEquals(code,assertThrows(RechargeException.class,action::run).code());
    }
    long count(String table) throws Exception {
        try(var c=DriverManager.getConnection("jdbc:sqlite:"+temp.resolve("recharge.db"));
            var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM "+table)) {
            assertTrue(r.next());
            return r.getLong(1);
        }
    }

    @Test void explicitActiveAccountOwnerAndScaleVerifiedWithoutGrant() {
        open("a",OWNER,0);
        setup();
        var original=create(1,"q1","o1","a");
        assertEquals(OWNER,original.beneficiary());
        assertEquals("a",original.accountId());
        assertEquals(POINTS,original.points());
        assertEquals(original,recharge(2).order("app","o1"));
        var core=new GrantService(new SqliteGrantStore(temp.resolve("core.db")),Clock.fixed(T,ZoneOffset.UTC));
        assertEquals(new Quantity(0,0),core.balance("a"));
    }

    @Test void missingAccountNeverAutoOpenedAndFailedRequestCanRetry() throws Exception {
        setup();
        reject("ACCOUNT_NOT_FOUND",()->create(1,"q1","o1","a"));
        assertEquals("ACCOUNT_NOT_FOUND",assertThrows(DomainException.class,()->accounts(1).account("a")).code());
        assertEquals(0,count("recharge_order"));
        open("a",OWNER,0);
        assertEquals("o1",create(2,"q1","o1","a").id());
    }

    @Test void ownerTypeAndIdentityMustMatch() throws Exception {
        open("a",new OwnerRef("org","u"),0);
        open("b",new OwnerRef("user","other"),0);
        setup();
        reject("ACCOUNT_OWNER_MISMATCH",()->create(1,"q1","o1","a"));
        reject("ACCOUNT_OWNER_MISMATCH",()->create(1,"q2","o2","b"));
        assertEquals(0,count("recharge_order"));
    }

    @Test void scaleMismatchNeverCoercesPurchasedPoints() throws Exception {
        open("a",OWNER,2);
        setup();
        reject("UNIT_MISMATCH",()->create(1,"q1","o1","a"));
        assertEquals(0,count("recharge_order"));
        recharge(2).revisePackage("ops","r1","p",PRICE,new Quantity(100000,2));
        assertEquals(new Quantity(100000,2),create(3,"q1","o1","a").points());
    }

    @Test void restrictedAndClosedAccountsRejectNewOrder() throws Exception {
        open("a",OWNER,0);
        open("b",OWNER,0);
        transition("a",AccountAction.RESTRICT,0,1);
        transition("b",AccountAction.CLOSE,0,1);
        setup();
        reject("ACCOUNT_RESTRICTED",()->create(2,"q1","o1","a"));
        reject("ACCOUNT_CLOSED",()->create(2,"q2","o2","b"));
        assertEquals(0,count("recharge_order"));
        transition("a",AccountAction.RESTORE,1,3);
        assertEquals("a",create(4,"q1","o1","a").accountId());
    }

    @Test void authorizationPrecedesLookupAndNoUnauthorizedWrites() throws Exception {
        reject("RECHARGE_FORBIDDEN",()->recharge(0).createPackage("intruder","p1","p",PRICE,POINTS));
        assertEquals(0,count("recharge_package"));
        setup();
        reject("RECHARGE_FORBIDDEN",()->recharge(1).createOrder("intruder","q1","o1","missing",OWNER,"missing"));
        assertEquals(0,count("recharge_order"));
        reject("RECHARGE_FORBIDDEN",()->recharge(1).createOrder("app","q1","o1","p",new OwnerRef("user","other"),"a"));
    }

    @Test void revokedAuthorizationRejectsReplayButRestoredAuthorityGetsOriginal() {
        open("a",OWNER,0);
        setup();
        var original=create(1,"q1","o1","a");
        allowOrders=false;
        reject("RECHARGE_FORBIDDEN",()->create(2,"q1","o1","a"));
        allowOrders=true;
        assertEquals(original,create(3,"q1","o1","a"));
    }

    @Test void priorOrderReplaySurvivesAccountRestrictionAndPackageChange() {
        open("a",OWNER,0);
        setup();
        var original=create(1,"q1","o1","a");
        transition("a",AccountAction.RESTRICT,0,2);
        recharge(2).setPackageEnabled("ops","d1","p",false);
        assertEquals(original,create(3600,"q1","o1","a"));
        assertEquals(RechargeOrder.Status.EXPIRED,original.statusAt(T.plusSeconds(3600)));
    }

    @Test void unauthorizedReadsAndCancellationCannotExposeOrMutateOrder() {
        open("a",OWNER,0);
        setup();
        var original=create(1,"q1","o1","a");
        reject("RECHARGE_FORBIDDEN",()->recharge(2).order("intruder","o1"));
        reject("RECHARGE_FORBIDDEN",()->recharge(2).cancelOrder("intruder","o1"));
        assertEquals(original,recharge(2).order("app","o1"));
        assertEquals(T.plusSeconds(3),recharge(3).cancelOrder("app","o1").cancelledAt());
    }

    @Test void revokedPackageManagementCannotReplayOrRead() {
        setup();
        allowManagement=false;
        reject("RECHARGE_FORBIDDEN",()->recharge(1).createPackage("ops","p1","p",PRICE,POINTS));
        reject("RECHARGE_FORBIDDEN",()->recharge(1).packageById("ops","p"));
        allowManagement=true;
        assertEquals(PRICE,recharge(2).packageById("ops","p").price());
    }
}
