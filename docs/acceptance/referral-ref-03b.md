# REF-03B — 真实营销活动及双角色独立积分履约

依据 [REF-03](../experiments/REF-03.md) 及 DEC-72～74。四个真实独立 SQLite、通过公开应用服务，每次调用/JSON 步骤可重开。仅测试组合与文档变化，不新增生产代码；以实际通用营销能力验证邀请业务，不引入第三套奖励计算或预算。

| 验收项 | 自动化证据 |
|---|---|
| 注册双方独立活动固定奖励、真实首充双方原实付比例，两种触发各有独立事实和目标账户 | REF-03B-01、realFourGrantsUseIndependentOriginalAccountsAndReceiptReplay |
| 原账户精度不同，四笔真实核心唯一批次、原发生时间决定有效期、受理不是到账、购买账户未动 | REF-03B-01、realFourGrantsUseIndependentOriginalAccountsAndReceiptReplay |
| 注册不得使用首充比例 binding，首充可以使用固定奖励 | registrationCampaignCannotUseFirstPaymentProportionalBinding、firstPaymentCanUseFixedRewardAndNewCampaignNeverReplansOriginalFact |
| 单侧无活动、预算不足不阻断另一侧；频控按受益人跨关系 | REF-03B-02、insufficientBudgetForOneRoleDoesNotBlockOtherRole、repeatInvitationsRespectBeneficiaryFrequencyNotEachRelationship |
| 首次首充未达门槛不以第二笔补足；首次受理窗口截止无宽限 | REF-03B-02、thresholdAndLateReceiptCannotBeReplacedByLaterPaymentOrReplay |
| 重放原冻结计划及真实回执，不因后发布活动或窗口关闭改变历史结果 | REF-03B-01/02、realFourGrantsUseIndependentOriginalAccountsAndReceiptReplay、firstPaymentCanUseFixedRewardAndNewCampaignNeverReplansOriginalFact |

RED #448 两条 JSON 预期不能执行（856 旧测试通过）；GREEN #449/#450 实测 863/863；最终新增 6 Java + 2 JSON，最终实测 CI、合并及 Main 见 [PR #77](https://github.com/valuetodays/points-core/pull/77)。本阶段不替代既有 MKT 活动规则全面验收；没有实际资金支付、自动开户、跨角色原子提交或退款撤销。REF-03C 继续独立失败、故障及恢复；REF-04 实现持久退款屏障，空查询不代表未发。
