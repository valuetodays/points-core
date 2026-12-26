# RCH-05A 可信退款及正向阻断阶段验收

依据 [实施记录](../experiments/RCH-05A.md)、DEC-66/67。仅 A 阶段，不代表 RCH-05 已完成。最终合并和 Main CI 见 [PR #65](https://github.com/valuetodays/points-core/pull/65)。

| 范围 | 实际验证 | 证据 |
|---|---|---|
| RCH-S024 | 非可信拒绝；原付款关联、实付单位精确匹配；错误退款保留异常且不封锁合法购买；双层去重、冲突拒绝、独立第二全额异常 | exactRefundReplayAndConflict、mismatchDoesNotFenceValidPayment、concurrentAliasesConverge；JSON RCH-05A-03 |
| RCH-S027 | 提前退款保存首收时间、付款确认同事务匹配；正确阻断购买及营销；错误金额及异常付款不当作正常退款 | refundBeforePaymentBlocksBothAndDoesNotRestoreFirst、earlyMismatchResolvesWithoutBlockingAndAnomalousPaymentStaysAnomaly；JSON RCH-05A-02 |
| RCH-S028（A 部分） | 已领取 UNKNOWN 的空核心回执不宣告未发；退款禁止新领取与重试；独立旧请求允许真实迟到提交，正回执保留原链接；营销所有活动及授权到受理间隙封闭 | refundRacingClaimedPurchaseNeverTreatsEmptyLookupAsUngrant、claimedMarketingCanCommitLateButNoNewRecovery、simultaneousRefundAndGiftClaimConvergeWithoutAnyNewGrant、existingMarketingPlanAndPurchaseCannotStartAfterRefund、factFenceBlocksAllSelectedCampaignsAndNotOtherPayments、alreadyValidatedEventCannotCreatePositivePlanAfterFence；JSON RCH-05A-01 |
| RCH-S023（A 部分） | 已到账购买/赠送原回执保留、退款确认不直接撤销任何积分 | committedPurchaseReplayAndRefundRemainIndependent；JSON RCH-05A-04 |
| RCH-S030 | 已匹配全额退款不恢复首充资格 | refundBeforePaymentBlocksBothAndDoesNotRestoreFirst |

实际基线 Main #356 730/730。RED #358 预期 testCompile 失败；GREEN #359 737/737；Push #360 744/744；[Push #362](https://github.com/valuetodays/points-core/actions/runs/51888526914) / [PR #363](https://github.com/valuetodays/points-core/actions/runs/51888532872) 746/746，零失败、错误、跳过。12 项 Java + 4 JSON；核心生产代码不变。05B 才验证未发证明、原批次全额撤销、不足责任（S023/025/026/028 剩余部分），05C 验证故障恢复、跨域对账（S029/031）；不宣称跨库原子性、实际货币退款或责任清零。
