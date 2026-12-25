# MKT-04 阶段验收：活动预算、原子占用与安全释放

依据 [MKT-04](../experiments/MKT-04.md)、[DEC-43～57](../decisions/0010-marketing-proposal.md)、[场景计划](../experiments/MKT-00.md)。验收对象为真实营销 SQLite 的计划、预算/次数占用及可信结果记录；不是真实核心积分发放。独立场景在 [scenarios/marketing](../../scenarios/marketing)。

| 场景 | 自动化证据 | 验收范围 |
|---|---|---|
| S035 并发最后资格 | reward-concurrent-frequency、SqliteRewardRepositoryTest | 同受益人跨账户一次占用，独立连接 |
| S041 累计溢出 | BudgetEvaluatorTest、budget.assess 场景 | 精确整数、整额、累计与无限上限溢出保护 |
| S049 胜出活动预算不足/失败 | SqliteRewardRepositoryTest、reward.intake / reward.outcome | 预算不足冻结，确定终止不重选、独立叠加不受影响 |
| S050 恰好剩余 | budget.assess、reward-concurrent-budget | 全额占用，跨受益人总预算 |
| S051 并发争抢 | reward-concurrent-budget、SqliteRewardRepositoryTest | 至多一个全额满足，独立 SQLite 写连接 |
| S052 整额不足 | reward.intake、budget.assess | 无部分发放，原拒绝冻结 |
| S053 活动版本升级 | campaign.budgetPublication、SqliteRewardRepositoryTest | 历史配置及占用不重置，下调事务门禁，并发发布与受理 |
| S054 确定终止未到账 | reward-release-final、reward-outcome-unknown、SqliteRewardRepositoryTest | 可信结论后预算与次数原子释放一次；真实未到账证明与禁止再提交由 MKT-05 协调器提供 |
| S055 调用超时/未知 | reward-outcome-unknown、reward-outcome-success | 仅验证 UNKNOWN 及 SUCCEEDED 占用、原请求冻结、终态不可逆；真实核心超时/查询/重放留 MKT-05 |
| S056 受理写入失败 | SqliteRewardRepositoryTest | 受理/资格/计划/占用写入故障全回滚，释放写失败亦不改变占用；实际不调用 core 的协调器验证留 MKT-05 |

## 阶段边界

- 原事实/消息去重，空计划、预算拒绝、历史奖励参数和目标账户原样固化；重放读取当前状态不增占用。
- 仅可信确定终止输入将占用状态置为 FAILED_FINAL；UNKNOWN 保留占用、SUCCEEDED 保留占用；相同结果幂等、矛盾结果拒绝。无新的业务规则、无独立释放计数、无核心生产代码改动。
- 不把状态记录方法当作未到账证据、外部授权或实际发放；实际证明/调度、稳定请求、核心交易与恢复、撤销及对账后续实施，不宣称通过吞吐验收。并发测试验证合法串行结果，不要求某一请求固定获胜。

基线 [Main #238](https://github.com/valuetodays/points-core/actions/runs/51798574074) 562/562。C [RED #240](https://github.com/valuetodays/points-core/actions/runs/51799231231) 新增 9 项预期失败；随后追加 1 项跨选择回归。最终 GREEN/合并/Main CI 证据见 [Issue #20](https://github.com/valuetodays/points-core/issues/20) 与对应 PR。
