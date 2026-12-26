# REF-04A — 首充退款持久屏障

依据 [DEC-75](../decisions/0012-referral-proposal.md) 及 [REF-04](../experiments/REF-04.md)，验证 REF-S020～022，不是原批次撤销验收。真实四独立 SQLite，使用既有充值可信退款服务、组合 callback、营销持久 fence 和实际核心查询/领取。

| 验收项 | 自动化证据 |
|---|---|
| 固定三个事实身份、合法全额匹配、双层幂等、已有原正回执保留、拒绝新领取、注册与购买独立 | REF-04A-01、refundFenceIdentityIsStableBeforeAnyReferralOrPaymentExists、matchedRefundFencesAllThreeFactsAndKeepsSuccessfulRoleAndRegistration、concurrentRefundMessagesConvergeOnOriginalReceiptAndAllFences |
| 非可信/金额不匹配不 fence；其他 paymentId 不受影响 | unauthorizedOrNonmatchingRefundNeverEstablishesFence、refundOfLaterPaymentDoesNotFenceOriginalFirstPayment |
| 早到 WAITING_PAYMENT 真实付款关联；无合法旧计划；显式补齐真实屏障 | REF-04A-02、earlyRefundMatchesWithPaymentAndExplicitResumeFencesEvenAbsentRoleFacts |
| 已验证事件跨过退款，既有领取 UNKNOWN 及迟到正回执，空查不证明未发 | alreadyAuthorizedRoleEventCannotCreateExecutableRewardAfterFence、originalInFlightClaimMayCommitLateButFenceBlocksNewSubmissions |
| 组合中途故障、历史旧 ack、实际 ack INSERT 失败；原退款保留及显式重放 | partialFenceFailurePersistsRefundAndExplicitResumeDoesNotEraseLateGrant、historicalRechargeOnlyAcknowledgmentDoesNotProveReferralFences、rechargeAcknowledgmentFailureDoesNotRemoveThreeCommittedFences |

RED #464 预期缺类；GREEN #465/#466 实测 888/888；最终 11 Java + 2 JSON，最终实测 CI、合并及 Main 见 [PR #79](https://github.com/valuetodays/points-core/pull/79)。生产改动仅 referral，既有 recharge/core/marketing 生产不动。组合回调必须由可信应用装配，旧 recharge-only 配置不能视为三屏障已完成。三次独立 commit 不是全局原子；退款事实已保存而任一 fence 未确认时不得报告完整阻断。没有原批次撤销、实际货币退款、负债、自动跨批次补扣或后台可靠调度，REF-04B 后续处理原责任，REF-05 整体对账。
