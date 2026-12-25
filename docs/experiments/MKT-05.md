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

## B1 原请求查询与安全重放

- B 分为 B1 恢复和 B2 安全终止两个验收批次，避免把一次查无记录当作最终失败。B1 提供显式内部 recover(fact,campaignId)，只读取已领取的 UNKNOWN 或有成功引用的 SUCCEEDED；不受理新的 PENDING、不恢复预算拒绝或 FAILED_FINAL。原 fulfill 仍要求首次领取或已成功回放，UNKNOWN 需显式恢复。
- 从原冻结选择重建 A 的完全相同 caller/requestId/GrantRequest，先调用 core.findGrant。若查到，核对原请求并复用真实回执，连同已有成功引用核对后幂等完成；已完成但 core 原回执缺失拒绝，不重新发放。若 UNKNOWN 未查到，仅使用完全相同原请求调用 core.grant，由核心事务幂等处理竞态，成功后原子 complete。任何冲突、拒绝、技术失败或原有效期过期的失败都保留 UNKNOWN，不释放占用、不延长截止、不换账户或自动开户。
- 领取后未调用 core 及 core 提交成功营销写入失败，均可通过重新打开独立 SQLite 恢复；原核心成功在期限已过后仍可查回原回执。并发恢复或与其他原请求提交竞争依赖核心固定身份的事务幂等，完成记录仍唯一。无新增表、任务框架或核心生产代码修改。
- 6 项 Java + 3 个独立 JSON，[RED #250](https://github.com/valuetodays/points-core/actions/runs/51804190215) 实测 592 项，583 原通过、新增 9 项预期未实现失败（4 failures、5 errors、0 skips）。覆盖真实提交后回写回滚及重开、领取后未调用、账户后续正式开户、六执行器并发同一原请求、ID 内容冲突、过期未到账、未领取/已终止/拒绝不可恢复。最终 GREEN/合并/Main CI 见对应 PR / Issue #20。
- B2 另行实现可证明未提交且阻断后续执行的安全终止；B1 不把空查询、INVALID_VALIDITY 或 ACCOUNT_NOT_FOUND 自动当成永久终止证据。实际不存在可靠证明时继续 UNKNOWN；不使用超时强解锁、擅自释放或新键重试。

## B2 确定过期终止与提交屏障

- 仅自动处理有原绝对截止且可信营销时钟已达到截止的奖励（永久或未过期不自动终止）。核心已有成功不论当前是否过期均核对、复用，不释放。使用显式内部 terminateExpired；不引入运营或用户任意取消接口。
- 新增一个 marketing_reward_execution 表，在既有选择身份下存 TRACKED、FENCED 和 A:UUID 标记。首次 PENDING→UNKNOWN 同事务写 TRACKED 及独立执行标记；UNKNOWN 恢复写独立执行标记。仅真实同步核心操作已返回/抛出才在 finally 等价清理中删除自身标记（重复删除无影响）；崩溃、无法确认返回或清理失败留下标记，绝不按时间清除。旧 UNKNOWN 无 TRACKED，恢复不会补写虚假历史证明；仍可查回成功，但不能因无活跃标记自动终止。已冻结的请求身份与 core API 不变。
- 终止先在营销 BEGIN IMMEDIATE 中核查原绝对截止、状态及执行标记。未领取 PENDING 或有 TRACKED 且无任何 A: 标记的 UNKNOWN 才可持久化 FENCED，PENDING 同事务转 UNKNOWN，仍占用预算和次数。FENCED 阻止 begin/resume 申请新执行，内置可信状态接口也不能绕过有标记的终止流程。随后独立调用真实 core.findGrant，存在则核对原请求及批次、落 SUCCEEDED；为空且屏障持续、无活跃标记、无成功引用才原子转 FAILED_FINAL。查询或写入失败保持屏障和占用，重开可继续 terminateExpired，不恢复执行；重复终止不额外释放。
- 证明范围：本仓库所有真实履约路径遵守登记，核心为同步 Java/SQLite 公开应用方法（不启动会在调用返回后提交的后台工作）；不允许外部绕过营销执行器以相同 caller/requestId 直接提交。旧版执行器必须停止后再使用新版本，不承诺混合版本执行；历史未跟踪 UNKNOWN 或崩溃遗留执行若不能证明停止，继续保留占用、允许原请求查证恢复成功，不自动清理/释放。后续若引入真正异步外部核心须另行设计可靠停止证明。没有修改核心生产代码或跨域持锁。
- 6 项 Java + 3 个独立 JSON，[RED #255](https://github.com/valuetodays/points-core/actions/runs/51806030952) 实际 601 项，592 旧通过、9 项预期失败（3 failures、6 errors、0 skipped），再追加屏障中断恢复、执行标记重复清理两项 Java 回归。真实 SQLite 验证未领取过期、已返回失败、可能迟到、核心已成功、历史 UNKNOWN、领取/终止竞争。最终 GREEN/合并/Main CI 见对应 PR / Issue #20。C 综合验收，不提前做纠错撤销或 UI。

## C 跨域综合场景与阶段验收

- 真实注册永久赠送（可信事件/双层重放/每受益人一次/预算拒绝）、比例充值赠送（独立基础购买、首充条件、门槛、向下取整、封顶、原 30 日截止、用途与账本）、同邀请关系两个独立可信受益人事实（一方失败后一方已成功不受影响，正式开户后恢复）。三个 JSON 均真实重开独立营销/core SQLite、核对原回执及实际资产、核心账本 PASS。
- 两项 Java 集成补测：营销受理事务注入失败后无可执行选择、无实际核心批次；账户受限不开户/换账户/自动恢复，经正式核心状态恢复后原请求完成。只修改测试及文档，未修改任何生产代码或数据库。
- [阶段验收矩阵](../acceptance/marketing-mkt-05.md) 对应 S055～62。基线 [Main #258](https://github.com/valuetodays/points-core/actions/runs/51806430819) 603/603；首次 [CI #260](https://github.com/valuetodays/points-core/actions/runs/51807535936) 608 项、1 夹具时钟回退失败，修正时钟与首充事实后 [CI #261](https://github.com/valuetodays/points-core/actions/runs/51807703287) 608/608，零失败/错误/跳过（Maven 14.979s）。A/B 已有真实 RED；C 是补充回归不刻意制造功能失败。最终 PR/Main CI 见 Issue #20。MKT-06 纠错、撤销、补偿与营销对账尚未实施。
