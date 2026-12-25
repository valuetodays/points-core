# RCH-03 购买积分发放与异常恢复阶段验收

依据 [RCH-03](../experiments/RCH-03.md)、[DEC-59/63](../decisions/0011-recharge.md)。本验收为功能参考实现，不认定生产就绪。最终合并及 Main CI 见 [PR #63](https://github.com/valuetodays/points-core/pull/63)。

| 场景 | 已验证 | 直接证据 |
|---|---|---|
| RCH-S014 | 付款时冻结计划，原目标、精确数量、单批 purchased/recharge、立即永久、ANY，真实回执、余额与完成链接；旧套餐修改不影响原计划 | PersistentPurchaseTest.originalPlanFrozenAtPaymentAndActualPermanentBatch；upgradeFromRch02AcceptedFactsUsesOriginalOrderSnapshot；JSON RCH-03-01 |
| RCH-S015 | 重复支付、重复发放、首次并发执行/回放均收敛到同一真实回执，只发一批 1000 积分 | repeatAndParallelCallsReturnOriginalReceipt；concurrentInitialFulfillmentConverges；RCH-03-01 |
| RCH-S016 | UNKNOWN 提交后未执行核心、核心已提交但本地回写失败，重开后原请求恢复，真实余额仅一次；原核心请求冲突/已确认链接矛盾拒绝，不重写历史 | stoppedBeforeCommitResumesSameRequest；coreCommitWithFailedCompletionRecoversOriginalReceipt；conflictingCoreRequestNeverCompletesOrChangesIdentity；confirmedReceiptLinkMismatchIsNotSilentlyRepaired |
| RCH-S017 | 受限/关闭保持 PAID 与未完成购买，真实余额 0，恢复 ACTIVE 后原请求继续；异常支付无购买计划 | restrictedAccountPreservesPaidAndRecoversAfterRestore；closedAccountRemainsPaidButNotFulfilled；noPlanForAnomalyOrUnknownPayment；RCH-03-02/03 |

附加事务负对照 purchasePlanAndPaymentCommitAtomically：计划写入故障回滚该次尚未提交的支付/首充事务，可信事实可以原消息重试；不是已确认付款回滚。原 RCH-02 付款事实与购买完成保持独立。

实际 [RED #342](https://github.com/valuetodays/points-core/actions/runs/51835918686) 预期新 API 缺失导致 testCompile 失败；[GREEN #343](https://github.com/valuetodays/points-core/actions/runs/51836064516) / [PR #344](https://github.com/valuetodays/points-core/actions/runs/51836078684) 716/716，零失败、错误、跳过（12 Java + 3 JSON）。核心与营销生产代码不变。无真实支付、自动退款或营销赠送。退款后阻断潜在新提交及撤销责任留 RCH-05，不能将本阶段恢复机制误用为未发终止证明。
