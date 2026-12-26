# RCH-05C 退款异常恢复与跨域对账阶段验收

依据 DEC-66/67，[实施记录](../experiments/RCH-05C.md)。最终合并及 Main CI 见 [PR #67](https://github.com/valuetodays/points-core/pull/67)。

| 场景 | 验收内容 | 实证 |
|---|---|---|
| RCH-S027/028 | 营销 fence 失败仍保存退款；本地 ack 失败后按原事实重放；独立营销屏障未建立时不假定未发，真实迟到赠送按原批次纠错；早到退款先待匹配、恢复 fence | marketingFenceFailureRetainsTrustedFact、pendingFenceDoesNotProveOldMarketingPlanUngrant、fenceAckFailureReplaysWithoutChangingFact、earlyRefundRequiresFenceAcknowledgement；JSON RCH-05C-03 |
| RCH-S029 | 两独立业务库各自实际核心撤销成功后写回 SQL trigger 失败，异常可查、重开同原请求补回执且不重复扣减 | purchaseCoreCommitWithoutLocalReceiptRecoversExactlyOnce、marketingCoreCommitWithoutLocalReceiptRecoversExactlyOnce |
| RCH-S031 | 对账只读；原回执一致但不足责任未结清；异常支付/退款、孤立 fence、错回执、未回写差异不自动修复 | shortageIsConsistentButNotSettled、orphanFenceIsNotMonetaryRefundEvidence、mismatchedRecordedReceiptIsReportedWithoutRepair、anomalousPaymentAndRefundRemainVisibleWithoutCorrection；JSON RCH-05C-01/02/03 |
| RCH-S023～026/030 | 原全额退款、两独立原批次、双层幂等、额度不足、首充不重置及既有部分授权场景不回归 | 05A/05B 验收矩阵与原 765 项完整回归 |

实际 RED #377、失败原因与修复 #378、GREEN #379 777/777 见实施记录；最终 10 Java + 3 JSON 与完整 PR/Main CI 见 PR #67。确认故障恢复为显式重试、单笔对账不是跨库一致快照或自动资金处理；数据库自身完全不可写时需要上游保留事实；未成功营销 fence 的间隙不承诺完整阻断。无生产核心变更，无自动部分追回/跨批次扣款/负债/实际货币退款。整体 RCH-06 验收尚未开始。
