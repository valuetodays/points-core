# REF-03 — 双角色营销联动阶段整体验收

依据 [REF-00](../experiments/REF-00.md) 场景矩阵及 [DEC-68～77](../decisions/0012-referral-proposal.md)。承接 [REF-03A](referral-ref-03a.md) 与 [REF-03B](referral-ref-03b.md)；本批 REF-03C 验收已有可信桥及通用营销履约，不新增生产代码。真实 REF/RCH/MKT/CORE 四独立 SQLite，按步骤/服务重开，核心真实账本与原回执可核对。

| 场景 | 阶段及验证证据 |
|---|---|
| REF-S014 注册/首充独立可配置双侧、单侧或无奖励 | REF-03A-01/02、REF-03B-01/02、firstPaymentCanUseFixedRewardAndNewCampaignNeverReplansOriginalFact |
| REF-S015 首充原实付比例/门槛/币种/精度、后续付款不补发 | REF-03B-01/02、thresholdAndLateReceiptCannotBeReplacedByLaterPaymentOrReplay、incompatibleCurrencyRejectsOnlyAffectedRole、incompatiblePaymentPrecisionRejectsOnlyAffectedRole |
| REF-S016 原发生时刻、首次受理窗口和原奖励期限 | REF-03A/B、REF-03C-01、missingOriginalRewardAccountCanBeOpenedAndReceiveOriginalFirstPaymentReward |
| REF-S017 固定双角色账户，缺失/归属/精度异常/受限/关闭不阻断另一方 | REF-03A Java、REF-03B-01、REF-03C-01/02、restrictedInviterRecoversOriginalRequestWithoutRegrantingInvitee、closedRewardTargetNeverRedirectsToAnotherAccountOfSameOwner |
| REF-S018 原预算、次数、互斥及历史版本重放 | REF-03B Java、exclusiveWinnerAndOriginalRevisionStayFrozenAfterNewPublication、concurrentRoleReceiptsAndClaimsRemainIndependentAndIdempotent |
| REF-S019 独立营销写失败、核心写回滚、核心已提交但营销回写失败及显式恢复 | roleSpecificMarketingIntakeFailureRollsBackReceiptAndCanReceiveAgain、realCoreBatchWriteFailureRollsBackHeaderAndOtherRoleStillGrants、lostMarketingCompletionAfterRealCoreCommitRecoversOriginalReceipt、failureAfterCompletionInsertRollsBackLinkAndConcurrentRecoveryUsesOneReceipt |

REF-03C 新增 11 Java + 2 JSON；RED #456 预期新动作缺失，GREEN #457/#458 874/874，最终 CI、合并及 Main 实测见 [PR #78](https://github.com/valuetodays/points-core/pull/78)。REF-03A/B 基线 864 项无回归。全阶段仅 A 新增 referral bridge，B/C 使用原通用营销/核心生产能力。测试夹具中的奖励额度和权益不是业务固定承诺。

**边界：** 缺少当前核心回执只可报告 CORE_NOT_OBSERVED，不可断言将来不会提交；UNKNOWN 保留原计划与占用。关闭账户无自动替代、回滚双方或强制终态结清。真实退款持久屏障及纠错尚未实施（REF-04A/B），不得将当前正向验收当作退款链路验收。REF-05 单笔只读对账与总体验收待后续。本阶段非生产发布，也不包含支付渠道、后台可靠调度或跨库全局原子性。
