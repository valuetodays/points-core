package io.github.valuetodays.points.application.port;

import io.github.valuetodays.points.application.AccountLifecycle;
import io.github.valuetodays.points.application.ConsumptionReceipt;
import io.github.valuetodays.points.application.Correction;
import io.github.valuetodays.points.application.ExpirationReceipt;
import io.github.valuetodays.points.application.GrantReceipt;
import io.github.valuetodays.points.application.Ledger;
import io.github.valuetodays.points.application.Reservation;
import io.github.valuetodays.points.domain.*;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Transaction-scoped ports. Implementations must serialize competing account writes and request identity checks. */
public interface GrantStore {
    interface Read {
        Optional<PointsAccount> account(String id);
        Optional<AccountLifecycle.OpenReceipt> accountOpen(String caller, String requestId);
        Optional<AccountLifecycle.OpenReceipt> accountOpening(String accountId);
        Optional<AccountLifecycle.TransitionReceipt> accountTransition(String caller,String requestId);
        List<AccountLifecycle.TransitionReceipt> accountHistory(String accountId);
        Ledger.Facts ledgerFacts(String accountId);
        Optional<GrantReceipt> grant(String caller, String requestId);
        List<AssetView> lifecycleAssets(String accountId);
        Optional<ExpirationReceipt> expiration(String caller, String requestId);
        Optional<ConsumptionReceipt> consumption(String caller, String requestId);
        Optional<Reservation.FreezeReceipt> freeze(String caller, String requestId);
        Optional<Reservation.Facts> reservation(String id);
        Optional<Reservation.ActionReceipt> action(String operation, String caller, String requestId);
        Optional<Correction.Refundable> refundable(Correction.OriginalKind kind, String originalId);
        Optional<GrantReceipt> grantById(String id);
        Optional<Correction.RefundReceipt> refund(String caller, String requestId);
        Optional<Correction.RevokeReceipt> revocation(String caller, String requestId);
    }

    interface Write extends Read {
        void appendAccountOpen(AccountLifecycle.OpenReceipt receipt);
        void appendAccountTransition(AccountLifecycle.TransitionReceipt receipt);
        void append(GrantReceipt receipt);
        void appendExpiration(ExpirationReceipt receipt);
        void appendConsumption(ConsumptionReceipt receipt, DeductionPolicy policy);
        void appendFreeze(Reservation.FreezeReceipt receipt, DeductionPolicy policy);
        void appendAction(Reservation.ActionReceipt receipt);
        void appendRefund(Correction.RefundReceipt receipt);
        void appendRevocation(Correction.RevokeReceipt receipt);
    }

    <T> T write(Function<Write, T> fn);
    <T> T read(Function<Read, T> fn);
}
