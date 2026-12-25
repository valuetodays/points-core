# MKT-05：营销奖励真实履约与恢复

依据 [DEC-43～57](../decisions/0010-marketing-proposal.md)、[营销设计](../design/marketing-domain-v0.1.md)、[核心公开契约](../design/core-integration-v0.1.md)、[MKT-04 验收](../acceptance/marketing-mkt-04.md)。基线 main 4931521f209a159a3121cc868c3def16528800ae，[Main #243](https://github.com/valuetodays/points-core/actions/runs/51799596844) 572/572。按已确认规则实现，核心生产代码不修改。

| 阶段 | 最小范围 |
|---|---|
| A | 已持久化选择、稳定单奖励原请求、实际 core grant、成功引用原子保存、原成功回执重放；首次错误保留 UNKNOWN |
| B | UNKNOWN 的真实 core 查询/原请求安全重放、重启、并发执行、拒绝及过期处理；确认终止必须有足够证据及阻断可能迟到提交 |
| C | 跨域综合场景、单受益人独立履约及阶段验收；不提前做纠错撤销、运营 UI 或消息系统 |

## A 真实核心发放及稳定身份

- 内部 PersistentRewardFulfillment 按事实身份及活动 ID 请求执行。通过 RewardFulfillmentRepository 从既有真实 SQLite 读取原选择、资格收件及冻结 GrantItem，不接收调用方自组请求。PENDING 在营销 BEGIN IMMEDIATE 中先变为 UNKNOWN（仍占用），提交后方调用核心公开 GrantService.grant；未找到、预算拒绝、终止、空计划不可执行，失败领取不得调用 core。营销与 core 不共享事务，核心 SQLite 可独立文件。
- 固定 caller=marketing-reward；requestId 为 reward:v1: 加活动 ID、事实域、事实 ID、明确受益人 ID 的四个连续长度前缀组件（UTF-16 code unit 十进制长度、冒号、原文本）。v1 是首期单奖励项身份格式，不含活动修订号、消息 ID、账户、执行次数、时间；原账户及 GrantItem 已冻结，必须按原数据派生同一 GrantRequest，后续不得更改此格式。两受益人使用不同可信事实身份，各活动独立发放，不跨账户原子。
- 新增 marketing_reward_completion 单行关联原选择，保存实际 core grant ID 与单批次 ID（分别唯一）。原请求通过 core 回执重建并与冻结计划精确核对；成功引用与 UNKNOWN→SUCCEEDED 在同一营销事务，写入失败一起回滚。成功重放按原固定 caller/requestId 调用 findGrant、校验请求及两 ID 后返回原回执，不重新发放，不读当前活动、余额或期限来重算。历史 SUCCEEDED 无成功引用时拒绝伪造回执。
- 暂停、活动版本变化不改变已受理指令；核心拒绝（例如未开户）或任何不确定错误保留 UNKNOWN，绝不自动开户、换账户、释放或延期期限。A 不主动再次提交 UNKNOWN、不宣称已实现恢复；B 增加受控查询/重放与终止证明。C 阶段保留的 recordTrustedOutcome 仅用于可信状态输入，不是外部释放接口，真实成功由本阶段回执路径记录。
- 7 项 Java + 3 个独立 JSON：[RED #245](https://github.com/valuetodays/points-core/actions/runs/51800903275) 实测 582 项，572 原通过、10 项因未实现失败（3 failures、7 errors、0 skipped）。再追加真实 core 成功、营销写回故障的回归（尚不恢复）。最终 GREEN/合并/Main CI 见对应 PR / Issue #20。实际发放采用真实独立 SQLite、账户正式开户与核心公开流水/对账，不用模拟 core 成功替代真实回执。
