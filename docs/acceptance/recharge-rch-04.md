# RCH-04 充值营销联动阶段验收

依据 [RCH-04](../experiments/RCH-04.md)、DEC-64/65（同时沿用 DEC-45/49），仅功能参考实现验收。最终合并与 Main CI 见 [PR #64](https://github.com/valuetodays/points-core/pull/64)。

| 场景 | 验证结果 | 直接证据 |
|---|---|---|
| RCH-S018 | 100 CNY 合法付款生成 200 赠送（2 积分/元），未购买到账也可先发赠送；实际核心 1000+200，两独立来源、批次、请求和回执 | RechargeMarketingIntegrationTest.truePaymentFactGrantsIndependentGiftBeforePurchase；JSON RCH-04-01 |
| RCH-S019 | 无活动/未命中/预算不足仍实际购买到账，不错误赠送 | noCampaignOrNoEligibilityDoesNotBlockPurchase；insufficientMarketingBudgetDoesNotBlockPurchase；RCH-04-02 |
| RCH-S020 | 同 owner 跨账户并发仅一首充、同 ID 不同 owner 类型各自首充，晚到更早事实不重排 | firstIsPerOwnerAcrossAccountsAndNotByActualOccurrenceOrdering；lateEarlierPaymentNeverReordersFirst |
| RCH-S021 | 支付/营销重放保持原计划、原回执；营销写入故障不阻止购买，原事实重试；购买 UNKNOWN、营销履约故障分别恢复，伪造或异常事实拒绝 | paymentReplayAndMarketingReplayKeepOriginalPlanAndReceipt；failedMarketingWriteCanRetryWithoutBlockingPurchase；marketingFailureAndPurchaseUnknownRecoverIndependently；anomalyAndForgedPayloadCannotReceiveMarketing；RCH-04-01/03 |
| RCH-S022 | 首次营销受理恰在活动截止时无资格，不增加宽限；原已受理计划仍可按原计划重放，原赠送期限来自真实支付时间 | lateFirstReceiptDoesNotExtendCampaignWindow；truePaymentFactGrantsIndependentGiftBeforePurchase；paymentReplayAndMarketingReplayKeepOriginalPlanAndReceipt；RCH-04-04 |

实际测试：RED #349 缺接口预期编译失败；#350/#351 真实 730 中 729 通过、1 error，修正无条件活动夹具的 schema 后 [Push #352](https://github.com/valuetodays/points-core/actions/runs/51887166912) / [PR #353](https://github.com/valuetodays/points-core/actions/runs/51887170845) 实际 730/730，零失败、错误、跳过。10 Java + 4 JSON。核心及营销生产代码不变。未验证真实支付、可靠消息投递、跨库原子性、退款阻断或撤销。
