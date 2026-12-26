# 开发者接入指南

简体中文 | [English](developer-guide.md)

本文归纳首期功能验收中已存在的 Java 应用契约，不是新增 API、正式 SDK、生产部署方案或支付渠道接入协议。详细行为以 [核心应用契约](design/core-integration-v0.1.md)、[场景契约](design/scenario-contract.md) 和 [整体验收](acceptance/cross-domain.md) 为准。

## 1. 从源码运行

使用 JDK 25、Maven 3.9.x 或兼容后续版本，在仓库根目录执行：

```bash
mvn -B -ntp clean verify
mvn -B -ntp -Dtest=ExternalBusinessContractTest test
```

不需要应用服务器。当前为单 Maven 工程，坐标 `io.github.valuetodays:points-core:0.0.1-SNAPSHOT`，不是已发布的依赖。以下 Java 片段依据现有接口签名编写，用于解释接入路径，不是单独执行过的示例应用。

## 2. 仅接入积分核心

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

预期只产生一笔发放、一笔消费，余额 70；重复发放返回原回执而非新批次。账户 owner 不代表实际调用权限。示例用临时库及固定时钟，使用后清理临时目录。可执行断言详见 [ExternalBusinessContractTest](../src/test/java/io/github/valuetodays/points/integration/ExternalBusinessContractTest.java)，覆盖幂等、独立批次、计费及丢失响应恢复。

## 3. 应用入口选择

| 目的 | 现有入口 |
| --- | --- |
| 正式开户/账户管理 | `AccountService.open/account/transition/history` |
| 积分交易 | `GrantService.grant/consume/freeze/act/expire/refund/revoke` 及原 caller、requestId 回执查询 |
| 账本及历史 | `LedgerService.page/detail/historical/audit` |
| 营销 | `PersistentCampaignAdministration`、`PersistentRewardIntake.receive`、`PersistentRewardFulfillment.fulfill/recover`、`PersistentRewardCorrection`、`PersistentRewardAudit`、`PersistentCampaignRewardQuery` |
| 充值 | `RechargeService`、`RechargePaymentService.confirm`、`RechargePurchaseService.fulfill/recover`、`RechargeMarketingBridge.receive`、`RechargeRefundService.confirm/resumeFence`、购买/赠送撤销及对账 |
| 邀请 | `ReferralRegistrationService.confirm/resolve`、注册/首充资格服务、`ReferralMarketingBridge.receiveRegistration/receiveFirstRecharge`、`ReferralRefundReversal.reverse`、`ReferralRewardAudit` |

外部三个领域为同 Maven 项目的独立分包，并非已拆分的服务。不要直接写 repository session 或 SQLite 表，这些由应用契约后的基础设施承担。

## 4. 四领域组合接入

通过 `SqliteGrantStore`、`SqliteCampaignRepository` 与 `SqliteRewardRepository`（共同营销文件）、`SqliteRechargeRepository`、`SqliteReferralRepository` 接入四个独立 SQLite 文件。注入可信时钟及真实应用级鉴权；这些独立数据库不是一个分布式事务。

1. 正式开户，固化 accountId、owner 与 scale。调用方身份及访问授权由业务适配器确认，不仅凭 owner 标签。
2. 配置并发布营销活动，包含可信 schema、条件、奖励设置、次数与预算。充值/邀请使用各自 bridge 的 schema/binding 及授权重建原可信事实；营销受理冻结计划，不等于到账。
3. 可信注册由 `ReferralRegistrationService.confirm` 保存；邀请人事实晚到时显式 resolve，注册资格显式 qualify，并按角色调用 `ReferralMarketingBridge.receiveRegistration`。
4. 使用 `RechargeService.createPackage/createOrder` 建套餐及订单，`RechargePaymentService.confirm` 只接受可信支付成功事实。购买积分调用 `RechargePurchaseService.fulfill(paymentId)`；充值赠送由 `RechargeMarketingBridge.receive(paymentId)` 独立受理，不等待购买到账。
5. `FirstRechargeQualificationService.qualify(paymentId)` 用真实首笔支付及直接关系确定资格；按角色调用 `ReferralMarketingBridge.receiveFirstRecharge(paymentId, role)`。营销已选择的事实用 `PersistentRewardFulfillment` 按原 fact identity + campaignId 履约，各结果独立处理。
6. 外部可信全额退款确认时，以共用营销库的 `ReferralRefundFence` 作为 `RechargeRefundService` 的组合屏障；不能使用空回调代替四域退款屏障。只受理真实原匹配退款，不实际退钱。
7. 显式调用 `RechargePurchaseReversal.reverse(refundId)`、`RechargeMarketingReversal.reverse(refundId)` 与 `ReferralRefundReversal.reverse(refundId, role)`。空选择/空回执不等于确定未发；屏障或回写失败按原身份恢复（适用时显式 `resumeFence`），禁止新键盲发。部分营销纠错需要独立明确授权，不由全额货币退款自动执行。
8. `RechargeRefundAudit.audit(paymentId)`、`ReferralRewardAudit.payment/registration` 和独立的 `LedgerService.audit(accountId)` 只读核查事实、原回执、待处理责任与账本。不是跨库原子快照，不会自动修复。

可执行示例：[CROSS-01](../scenarios/referral/cross-01-01.json)、[CROSS-02 并发领取](../scenarios/referral/cross-02-01.json)、[CROSS-02 回写异常](../scenarios/referral/cross-02-02.json)，由 [ReferralFirstRechargeScenarios](../src/test/java/io/github/valuetodays/points/bootstrap/ReferralFirstRechargeScenarios.java) 执行。测试夹具中的授权与故障闸门不能直接当生产鉴权或调度。

## 5. 业务正确性与恢复

- 持久化原业务身份、操作身份及完整原请求。同操作域的 caller + requestId、相同语义成功重放返回原回执；不同语义同键冲突，应核查，不得重新生成键绕过。
- 使用固定 scale（0～18）和精确整数最小单位，区分货币币种/金额与积分；不使用浮点舍入。总余额并非预留或用途合格余额。
- 区分业务拒绝、存储/传输未知与成功结果。未知时查询原身份，或在领域允许的屏障约束下重放原请求。退款后不能因为查询空而创建新正向请求。
- 原批次不足整笔不扣、原责任保留；不自动扣其他批次、不释放冻结、不产生负债。另一原批次足量时可以独立结清。
- `MATCHED` 仅表示观察到的记录相符，另看结清与剩余责任；`WAITING/ANOMALY` 需外部排查或显式恢复。核心账本另有 PASS/FAIL/INCOMPLETE，不与业务状态混同。

## 6. 接入真实业务前

仍需另行设计和验证真实鉴权、可靠事实传递、持久任务恢复、运营审批、备份恢复、数据库迁移、安全、容量及可观测性。本工程没有 HTTP 接口、实际支付执行、货币账户、可靠 outbox 或跨库原子承诺。会员、团队及按量计费的具体业务规则仍由接入方决定，[ExternalBusinessContractTest](../src/test/java/io/github/valuetodays/points/integration/ExternalBusinessContractTest.java) 仅证明通用核心场景。

扩展行为前请阅读 [功能清单](features.md)、[综合验收](acceptance/cross-domain.md)、[协作规范](../AGENTS.md)、[进度](../PROGRESS.md)。
