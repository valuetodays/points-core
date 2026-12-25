# RCH-01 固定套餐与订单阶段验收

依据 [DEC-58～61](../decisions/0011-recharge.md)、[RCH-00](../experiments/RCH-00.md) 与 [RCH-01](../experiments/RCH-01.md)。本验收为业务参考实现的阶段功能验证，不是生产就绪认定。RCH-01 已实现与测试，最终合并和 Main CI 见 [PR #61](https://github.com/valuetodays/points-core/pull/61)。

| 场景 | 已验证业务语义 | 直接证据 |
|---|---|---|
| RCH-S001 | 固定套餐、有效订单、真实已存在 ACTIVE 目标账户、冻结原购买条款及身份 | RechargeOrderTest.snapshotsPriceQuantityOwnerAccountAndTime；PersistentRechargeTest.snapshotsSurviveRevisionDisableAndReopen；RechargeAccountAcceptanceTest.explicitActiveAccountOwnerAndScaleVerifiedWithoutGrant；JSON RCH-01A-01、RCH-01C-01 |
| RCH-S002 | 正量、显式精度、long 最小单位、无浮点；不支持币种/scale 拒绝 | RechargeOrderTest.moneyAndPointsMustBePositiveAndScaleExact / rejectsUnsupportedCurrencyOrPaymentScaleAndRevisionMismatch；核心 Quantity 精确数量回归；场景 RCH-01A-03/04 |
| RCH-S003 | 调价及下架不改变旧订单；新订单读最新有效套餐 | RechargeOrderTest.newPriceAndDisableDoNotRewriteExistingOrder；PersistentRechargeTest.snapshotsSurviveRevisionDisableAndReopen；JSON RCH-01A-01、RCH-01B-01 |
| RCH-S004 | 创建请求原身份及同语义重放，冲突拒绝，独立连接并发恰一订单；管理操作回执及写入故障回滚 | PersistentRechargeTest 的 9 项 SQLite 测试；JSON RCH-01B-01～03；RechargeAccountAcceptanceTest.revokedAuthorizationRejectsReplayButRestoredAuthorityGetsOriginal |
| RCH-S005 | 未开户、RESTRICTED/CLOSED、owner 类型/ID 不符、quantity scale 不符拒绝；可信权限检查；恢复后可用原未成功请求重试 | RechargeAccountAcceptanceTest 10 项真实双库测试；JSON RCH-01C-01～03 |
| RCH-S006 | 半开时间窗口、取消首时刻幂等、过期只读推导、订单重开/replay 保留原事实、权限保护 | RechargeOrderTest.expirationIsHalfOpenAndDoesNotMutate / cancellationKeepsFirstTrustedTimeAndIsIdempotent；PersistentRechargeTest.cancellationAndCreationReplayKeepFirstCancellation；RechargeAccountAcceptanceTest.unauthorizedReadsAndCancellationCannotExposeOrMutateOrder；JSON RCH-01A-02、RCH-01B-02、RCH-01C-03 |

## 实际 CI

- A：Main #319 664/664；7 Java + 4 JSON。
- B：[Main #326](https://github.com/valuetodays/points-core/actions/runs/51825731540) 676/676；9 Java + 3 JSON。
- C：RED #328 预期新类型缺失导致 testCompile 失败，不声称执行了失败用例；[GREEN Push #329](https://github.com/valuetodays/points-core/actions/runs/51826525028) / [PR #330](https://github.com/valuetodays/points-core/actions/runs/51826528321) 689/689，零失败、错误、跳过。10 Java + 3 JSON；此前 A/B 全回归。其中 689 为项目全部测试，RCH-01 合计新增 36 项（26 Java、10 JSON）。实际最终 Main CI 由 PR #61 记录。
- 生产改动仅独立 recharge 包；既有 B 测试改为真实开户与明确授权夹具，原业务断言和 JSON 预期保留。

## 边界

- 可信权限端口由集成方提供。无真实登录、组织权限系统、运营页面、外部支付渠道；不依据客户端宣称的 actor 自动授予权限。
- 创建时通过 core 公开读取核验目标存在、owner、状态、scale；原订单不随账户/套餐变更重写。跨独立库无原子事务；状态后续变更由实际核心发放再次门禁。没有自动开户、账户切换或发积分。
- 订单取消/过期不是确认未付款；支付成功事实、迟到支付、金额校验、first 及真实付款持久化在 RCH-02 后按已确认决策推进。RCH-01 不能作为实际收付系统部署。
