# REF-02 — 注册与首充邀请资格整体验收

依据 [DEC-68～77](../decisions/0012-referral-proposal.md)，承接 [REF-01B](referral-ref-01b.md)，覆盖 REF-S009～013 的资格部分。分项证据见 [02A](referral-ref-02a.md)、[02B](referral-ref-02b.md)。

| 验收项 | 可执行证据 |
|---|---|
| 有效关系仅一次注册资格，无邀/无效/待核对无资格 | REF-02A-01～04、RegistrationQualificationTest |
| 原真实 ACCEPTED/first=true、owner 与支付时间、双原账户 | REF-02B-01、FirstRechargeQualificationTest 原 8 项 |
| 首充跨账户并发及重复资格唯一 | concurrentFirstPaymentAndQualificationAcrossOwnerAccounts |
| 早到付款/注册/邀请人及显式匹配并发 | REF-02B-02、concurrentResolveAndQualifyConvergeUsingOriginalProof |
| 同库回滚、跨库原付款保存、原 ID 重放 | failedInitialObservationAndPendingPromotionRollBackOnReopen、failureAfterReferralWriteBeforeCommitRollsBackButPaymentRemains |
| 早到退款、匹配与异常 fence 不混淆 | REF-02C-01、earlyRefundBeforePaymentCanMatchAndBlocksNewQualification、mismatchedRefundDoesNotBlockButMatchedFactSurvivesFenceFailure |
| 真退款在已关闭的充值快照与 REF 写入间提交 | refundInSnapshotGapLeavesHistoryButNextQualificationIsBlocked |
| 旧库兼容、微秒与不透明角色键、无效邀请终态 | oldReferralDatabaseAddsObservationTableWithoutImplicitQualification、exactMicrosAndOpaqueRoleIdentityRemainStableAcrossReopen、invalidOriginalInviterNeverReplacedAfterFirstPayment、REF-02C-02 |

阶段边界：真实独立 core/recharge/referral SQLite；未执行真实货币、购买积分履约或营销奖励。本阶段仅保存历史资格，不验证账户实际状态，不提供跨库原子授权或退款 fence；REF-03/04 负责账户验证、营销受理/屏障和原批次纠错。退款 fixture 无操作或故障 fence 不是生产营销屏障。历史 QUALIFIED 在退款后可查而新 qualify 返回 REFUNDED，不能当作未发积分证明或当前授权。无其他领域生产变更，本批亦无 REF 生产代码变更。

基线 [Main #431](https://github.com/valuetodays/points-core/actions/runs/51907851483) 834/834；首次 [PR #434](https://github.com/valuetodays/points-core/actions/runs/51908566326) 846 中 845 通过、1 error（fault trigger 前未初始化独立 REF schema），修正 fixture 并保留全部断言。最终新增 10 Java + 2 JSON，预期总数 846，最终实际 CI 和 Main 见 [PR #75](https://github.com/valuetodays/points-core/pull/75)。
