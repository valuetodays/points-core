# Developer integration guide

[简体中文](developer-guide.zh-CN.md) | English

This guide documents existing Java application services at the initial functional acceptance. It does not establish a new API, license, production deployment contract or payment integration. The [core contract](design/core-integration-v0.1.md), [scenario contract](design/scenario-contract.md) and [acceptance](acceptance/cross-domain.md) are authoritative for behavior and limitations.

## 1. Run the reference implementation

Use JDK 25 and Maven 3.9.x or compatible later version. From the repository root:

```bash
mvn -B -ntp clean verify
mvn -B -ntp -Dtest=ExternalBusinessContractTest test
```

No application server is needed. This is one Maven project, currently `io.github.valuetodays:points-core:0.0.1-SNAPSHOT`, not a published dependency. The commands above run verified source-based tests. The Java excerpt below illustrates existing API signatures; it is not a separate tested sample application.

## 2. Core-only example

```java
import io.github.valuetodays.points.application.*;
import io.github.valuetodays.points.domain.*;
import io.github.valuetodays.points.infrastructure.SqliteGrantStore;
import java.nio.file.Files;
import java.time.*;
import java.util.List;

// Example body in a test or a method that declares IOException.
// Fresh scratch database; fixed clock for deterministic demonstration.
var db = Files.createTempDirectory("points-demo").resolve("core.db");
var clock = Clock.fixed(Instant.parse("2026-12-25T00:00:00Z"), ZoneOffset.UTC);
var store = new SqliteGrantStore(db);
var accounts = new AccountService(store, clock);
var points = new GrantService(store, clock);
var ledger = new LedgerService(store, clock);

accounts.open(new AccountLifecycle.Open(
        "demo", "open-u1", "wallet-u1", new OwnerRef("user", "u1"), 0,
        new SourceRef("demo", "account", "u1")));

var request = new GrantRequest("demo", "grant-1", "wallet-u1", List.of(
        new GrantItem("gift", new SourceRef("demo", "event", "e1"),
                new Quantity(100, 0))));
var original = points.grant(request);
var replay = points.grant(request); // same original receipt, not a new grant
var spent = points.consume(new ConsumptionRequest(
        "demo", "consume-1", "wallet-u1", new Quantity(30, 0), null,
        new SourceRef("demo", "usage", "run-1")));
var balance = points.balance("wallet-u1"); // 70, scale 0
var audit = ledger.audit("wallet-u1");     // PASS
```

The example should produce one grant receipt, one consumption and a balance of 70. An account owner does not automatically authorize a caller. Treat the scratch database as test data and clean it up after the example. For executable coverage with assertions, see [ExternalBusinessContractTest](../src/test/java/io/github/valuetodays/points/integration/ExternalBusinessContractTest.java), including idempotency, independently revocable assets, usage-based billing and recovery.

## 3. Choose the domain boundary

| Purpose | Application classes and calls |
| --- | --- |
| Manage points accounts | `AccountService.open/account/transition/history` |
| Points operations | `GrantService.grant/consume/freeze/act/expire/refund/revoke`; original receipt queries by caller and request ID |
| Read ledger | `LedgerService.page/detail/historical/audit` |
| Manage campaigns and rewards | `PersistentCampaignAdministration`, `PersistentRewardIntake.receive`, `PersistentRewardFulfillment.fulfill/recover`, `PersistentRewardCorrection`, `PersistentRewardAudit`, `PersistentCampaignRewardQuery` |
| Handle recharge | `RechargeService`, `RechargePaymentService.confirm`, `RechargePurchaseService.fulfill/recover`, `RechargeMarketingBridge.receive`, `RechargeRefundService.confirm/resumeFence`, purchase/marketing reversal and recharge audit |
| Handle referral | `ReferralRegistrationService.confirm/resolve`, registration/first-recharge qualification services, `ReferralMarketingBridge.receiveRegistration/receiveFirstRecharge`, `ReferralRefundReversal.reverse`, `ReferralRewardAudit` |

The three external domains are packages in the same Maven project, not separate services. Do not write repository sessions or SQLite tables directly; the infrastructure adapters sit behind the application contracts.

## 4. Compose the four domains

Use separate SQLite files through `SqliteGrantStore`, `SqliteCampaignRepository` and `SqliteRewardRepository` (the same marketing file), `SqliteRechargeRepository`, and `SqliteReferralRepository`. Inject a trusted `Clock` and real application-defined authorization at the boundary. These files are not intended to be a distributed database transaction.

1. Provision a points account with an immutable account ID, owner and scale. A business adapter authorizes the actual caller; it must not assume owner labels establish permission.
2. Publish a campaign with trusted schema, conditions, reward setting, frequency and budget. For recharge and referral, use their bridge schemas/bindings and bridge authorization to reconstruct the canonical persisted envelope. Marketing receives and freezes a selection; receiving is not fulfillment.
3. Accept trusted registration facts with `ReferralRegistrationService.confirm`; resolve delayed inviter facts and explicitly qualify registration. Process each eligible role through `ReferralMarketingBridge.receiveRegistration`.
4. Create recharge package/order with `RechargeService.createPackage/createOrder`; accept only trusted success via `RechargePaymentService.confirm`. Purchased points use `RechargePurchaseService.fulfill(paymentId)`. Independently, `RechargeMarketingBridge.receive(paymentId)` receives a recharge reward fact. Neither is a prerequisite for the other.
5. For a qualifying accepted first payment, `FirstRechargeQualificationService.qualify(paymentId)` derives the original direct relationship. Call `ReferralMarketingBridge.receiveFirstRecharge(paymentId, role)` for each applicable role. Fulfill selected marketing facts by original fact identity and campaign ID through `PersistentRewardFulfillment`. Treat each result independently.
6. On a confirmed external full refund, compose `RechargeRefundService` with `ReferralRefundFence` using the shared marketing repository. Do not use a no-op fence in the combined workflow. Accept only the authentic original matched refund fact. This does not move money.
7. Explicitly reverse original obligations using `RechargePurchaseReversal.reverse(refundId)`, `RechargeMarketingReversal.reverse(refundId)` and `ReferralRefundReversal.reverse(refundId, role)` for each role. Do not assume an empty selection or receipt query is proof of non-fulfillment. If a fence or completion write failed, recover the original identity (including explicit `resumeFence` as appropriate); never blindly generate a new grant. Partial marketing revocation requires separate explicit authorization, not the full monetary refund path.
8. Use `RechargeRefundAudit.audit(paymentId)`, `ReferralRewardAudit.payment(paymentId)` / `registration(registrationId)` and the independent `LedgerService.audit(accountId)`. Only observe; these audits are not a cross-database snapshot or an automatic repair command.

The runnable examples are [CROSS-01](../scenarios/referral/cross-01-01.json), [CROSS-02 concurrent claims](../scenarios/referral/cross-02-01.json) and [CROSS-02 lost writeback](../scenarios/referral/cross-02-02.json), dispatched through [ReferralFirstRechargeScenarios](../src/test/java/io/github/valuetodays/points/bootstrap/ReferralFirstRechargeScenarios.java). Fixtures inject test authorization and fault gates; do not copy those as production authentication or scheduling.

## 5. Design the adapter's recovery flow

- Persist the immutable original business identity and entire request; use the same operation identity when retrying. Same successful caller + request ID (in the same operation domain) and same request returns its original receipt. A changed request under that identity must be investigated, not regenerated.
- Use signed-off account scales and integer smallest units (scale 0–18). Never round floating-point points values; distinguish monetary currency/amount from points. A total balance is not a reservation or an eligible balance.
- Distinguish business rejection, storage/transport uncertainty and successful execution. For an unknown result, query the original receipt or safely replay the original request under its domain-specific gates. After refund fences, no new positive work merely because a query is empty.
- If the original batch cannot be wholly revoked, keep the full outstanding refund responsibility and do not auto-debit unrelated batches, release reservations, or create debt. A separate original batch may settle.
- `MATCHED` is an audit agreement, not a universal debt-free signal. Read settlement/remaining-responsibility fields as well; `WAITING` or `ANOMALY` requires external investigation or explicit recovery. The core audit uses PASS/FAIL/INCOMPLETE, distinct from business audit states.

## 6. Before attempting real integration

Production authorization, reliable external fact delivery, durable recovery scheduling, operations/approval, backup/restore, database migration, security, load and observability must be designed and verified separately. This project has no HTTP endpoints, real payment execution, cash account, reliable outbox or cross-database atomicity guarantee. Membership, organization and usage pricing rules must be decided by the consuming system; the existing [ExternalBusinessContractTest](../src/test/java/io/github/valuetodays/points/integration/ExternalBusinessContractTest.java) demonstrates general core building blocks only.

Read [features](features.md), [functional acceptance](acceptance/cross-domain.md), [development guidelines](../AGENTS.md) and [progress](../PROGRESS.md) before extending behavior.
