# RCH-05B 原批次撤销与不足责任阶段验收

依据 DEC-66/67，[实施记录](../experiments/RCH-05B.md)。最终合并/Main CI 见 [PR #66](https://github.com/valuetodays/points-core/pull/66)。不代表 RCH-05C 故障恢复/跨域对账或整体验收完成。

| 场景 | 验证 | 直接证据 |
|---|---|---|
| RCH-S023 | 合法全额退款后购买与营销两独立原批次全撤；相同退款重放同回执，并发一次实际扣回 | successfulIndependentFullReversalAndReplay、concurrentFullReversalUsesOneStableCoreReceipt；JSON RCH-05B-01 |
| RCH-S024 | 不存在/不匹配退款拒绝撤销，不扣积分 | onlyMatchedRefundAuthorizesReversal；沿用 05A |
| RCH-S025 | 原购买消费或冻结不足保持整笔不扣、记录原批次分量，不扣后续购买；赠送独立可全撤 | consumedPurchaseDoesNotTouchLaterPurchase、frozenPurchaseDoesNotAutomaticallyRelease、purchaseShortfallDoesNotBlockIndependentGiftReversal；RCH-05B-02 |
| RCH-S026 | 赠送消费、过期不足；其他活动/购买可独立撤销，不扣后续批次；成功不释放预算，已有明确营销部分授权不自动追回剩余 | consumedGiftDoesNotTakePurchasedOrLaterPoints、expiredGiftRetainsOriginalResponsibilityAndPurchaseCanRevoke、allOriginalCampaignsCorrectedButUnaffectedOtherPaymentNotRevoked、existingExplicitPartialGiftCorrectionNeverTriggersAutomaticRemainder；RCH-05B-04 |
| RCH-S028 | 先屏障后查原回执；从未领取或可证明所有同步尝试已结束才确认未发；旧 UNKNOWN/在途不能凭空查结清，真实迟到购买和赠送回执核对后撤销 | neverClaimedPurchaseAndGiftCanBeProvenUngrant、trackedReturnedPurchaseFailureCanBeProvenUngrant、legacyUnknownCannotBeProvenUngrantByEmptyCore、oldActivePurchaseMayCommitAfterRefundAndThenBeRevoked、activeMarketingClaimRemainsUnknownThenLateGrantIsRevoked；RCH-05B-03 |
| RCH-S029/031 | 稳定撤销身份、成功结果和不足持久；完整异常回写恢复及跨领域对账留 05C | 本批只验证正常重放/竞争，不宣称 05C 已覆盖 |

基线 746；RED #368 为预期 testCompile 失败；GREEN #369 754/754、#370 764/764；[Push #371](https://github.com/valuetodays/points-core/actions/runs/51889858632) / [PR #372](https://github.com/valuetodays/points-core/actions/runs/51889891787) 765/765、零失败、错误及跳过（15 Java + 4 JSON）。无核心生产变更、实际货币退款、自动部分追回、跨批次扣款、自动释放冻结、负债或恢复首充。
