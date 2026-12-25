# MKT-03 阶段验收：奖励计算、频控和组合

依据 [MKT-03](../experiments/MKT-03.md)、[DEC-43～57](../decisions/0010-marketing-proposal.md)、[原始场景](../experiments/MKT-00.md)。验收对象为纯领域计算、发布版本、候选计划，不是已经发放的奖励。场景文件均在 [scenarios/marketing](../../scenarios/marketing)。

| 场景 | 自动化证据 | MKT-03 验收范围 |
|---|---|---|
| S031 每人一次 | frequency-once、reward-plan-filters、FrequencyEvaluatorTest | 受益人/活动计数，不因账户变化绕过 |
| S032 日与时区 | frequency-day、FrequencyEvaluatorTest | 事件日、IANA 时区及 DST |
| S033 周/月 | frequency-week/month、FrequencyEvaluatorTest | 自然周/月 |
| S034 全活动次数 | frequency-campaign、frequency-combined-*、CampaignFrequencyPublicationTest | 跨版本继承、AND、上限调整 |
| S035 并发最后资格 | frequency-combined-day-limit、FrequencyEvaluatorTest | 纯判断；并发原子占用留 MKT-04 |
| S036 固定积分 | reward-fixed、reward-plan-stack | 数量与属性 |
| S037 比例门槛上限 | reward-ratio/minimum/cap、reward-plan-stack/filters | 精确实付、门槛及封顶 |
| S038 向下取整 | reward-floor、RewardCalculatorTest | 精确整数向下取整 |
| S039 零量 | reward-zero、reward-plan-zero | 无奖励候选；实际无核心交易留 MKT-05 |
| S040 币种/scale | reward-currency/account-scale/payment-scale、CampaignRewardPublicationTest | 稳定拒绝，不换算 |
| S041 溢出 | reward-overflow/long-exact/long-capped | 单次数学溢出；预算历史累计溢出留 MKT-04 |
| S042 赠送与购买基础积分 | campaign-reward-trusted/forged、CampaignRewardPublicationTest | 可信实付独立绑定、无购买积分 |
| S043 永久与截止 | reward-terms-registration/fixed/expired、reward-plan-expired | 固定/永久窗口及到期拒绝 |
| S044 相对期限 | reward-terms-recharge、reward-plan-stack、RewardPlannerTest | 原事件绝对截止，不按重试重算；实际执行留 MKT-05 |
| S045 限定用途/新属性 | reward-terms-scoped、RewardTermsTest、RewardSettingsTest、RewardPlannerTest | 原样 GrantItem 数据；实际提交 core 留 MKT-05 |
| S046 叠加 | reward-select-stack/groups、reward-plan-stack | 独立候选 |
| S047 优先级 | reward-select-priority、reward-plan-filters | 先资格和正量，组内高优先 |
| S048 稳定 ID | reward-select-tie、reward-plan-tie-history | 相同优先级 ID 裁决 |
| S049 胜者失败不回退 | reward-plan-expired、RewardSelectorTest、RewardPlannerTest | 无候补/过期不重选；真实预算拒绝和履约失败留 MKT-04/05 |

## 集中验证

D2 以真实 SQLite 发布、可信首次资格受理和重开历史的 5 个独立 JSON 场景串联组件；Java 测试验证旧版本、属性、原账户、重放拒绝及错误边界。所有原有 MKT-01/02 和积分核心回归保留；核心生产代码未改动。旧设置不存在时不构造候选，明确配置后才可进入候选计划。

本阶段纯候选结果并非持久化授权；不调用核心发放，不写预算/频控占用，不承诺并发安全。实际计划/预算原子化、状态恢复和真实发放分别为 MKT-04/05；S035/S039/S041/S045/S049 等跨阶段承诺不得以本阶段纯计算替代其真实验收。

基线 [Main #217](https://github.com/valuetodays/points-core/actions/runs/51790251924) 508/508。[RED #219](https://github.com/valuetodays/points-core/actions/runs/51791395414) 520 项，508 原通过，12 项预期失败（3 failures、9 errors、零跳过）。最终 GREEN、合并及 Main CI 见 [Issue #20](https://github.com/valuetodays/points-core/issues/20) 与对应 PR。完成 D2 后 MKT-03 纯计算范围可结项，后续按 MKT-04 正式设计推进。
