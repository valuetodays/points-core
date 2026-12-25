# MKT-04：活动预算、原子占用与奖励计划

依据 [DEC-43～57](../decisions/0010-marketing-proposal.md)、[营销域设计](../design/marketing-domain-v0.1.md)、[MKT-03 验收](../acceptance/marketing-mkt-03.md)、[业务场景](MKT-00.md)。基线 PR #41 合并，main eb85e97ebbee6c0436be8bfb4398e3409530ed13，[Main #222](https://github.com/valuetodays/points-core/actions/runs/51791712214) 520/520，零失败、错误或跳过。

## 分阶段实现

| 阶段 | 最小范围 | 场景 |
|---|---|---|
| A1 | 单活动预算纯数学：总上限/不限、占用状态、全额够/不够、精确累计溢出 | S050、S052、S041 与 S054 的计算部分 |
| A2 | 总预算配置、发布校验和历史，预算稳定活动 ID 不因新版本重置；下调不得低于实际占用 | S004、S053；与写事务中的真实历史衔接 |
| B | 基于已有 SQLite 首次收件事务，冻结资格和候选选择，原子保存实际计划、次数及预算占用；拒绝及重放稳定；验证争抢和回滚 | S035、S049～53、S056 |
| C | 确定终止未到账时原子释放一次，确认未知保留；阶段验收 | S054、S055 占用部分；真实核心调用及恢复留 MKT-05 |

拆分为实现批次，不新增业务决策。A2/B 可进一步按可验收的具体场景拆批。先 RED 再 GREEN，完整回归与独立 JSON 场景，GitHub PR/Main CI 核实实际结果。积分核心生产代码不变。

## 约束与事务边界

- DEC-51：单活动固定积分精度，预算上限是非负最小单位，null 表示不限；0 不允许任何正额新占用。预算按稳定活动 ID 汇总，跨版本、跨受益人，不是账户余额或购买基础积分。既有占用不清零；不隐式部分发放。
- PENDING、UNKNOWN、SUCCEEDED 均保留预算及次数占用；FAILED_FINAL 必须代表已证实未到账、无正在执行或可能迟到的提交且不能再次发放。成功后撤销不默认返还占用。历史状态只从可信持久化事实获取，不能由一次未查到记录推断。
- 资格、首次受理事实、选择、原奖励请求、预算及次数必须在同一 SQLite 营销写事务中固定；复用已有 receipt transaction，不先查后写、不跨域发放。不使用最新规则重算旧事实；老版本未冻奖励计划的收件不得静默回填。预算不足的已选活动不回退到组内候补；显式独立活动仍各自独立。真实核心请求执行、异常恢复和状态迁移的外部证据留 MKT-05。
- A2 确定预算配置/发布与实际占用检查的落地接口；在实际预算写入出现前不得声称已实施并发安全或下调保护。发布及占用都需使用同一事务认定已占用总量。未经确认的预算回补、周期预算、跨活动池、部分发放不实现。

## A1 精确预算计算

- BudgetEvaluator 使用核心公开 Quantity 最小单位及现有 FrequencyParticipation.State。输入为一个稳定活动已占用/已发的可信历史快照（包含所有受益人和版本；调用者必须确保同一奖励不重复投影），活动 scale、总上限、正奖励数量；输出当前 used、占用前 remaining（null 表示无上限）及 available。既有历史每项数量为正、单位须一致，即使 FAILED_FINAL 也校验。该计算不会写入占用，不负责历史完备、事实去重、释放授权或状态迁移。
- 历史占用正数累加使用 Math.addExact；不限额仍验证本次全额加入后不溢出 signed long。有限预算先算剩余，再比较请求，避免不足时直接加法溢出；现有占用已经超过预算上限拒绝为 BUDGET_BELOW_OCCUPIED。负值、非法 scale、零奖励及单位不一致明确拒绝。仅已证实最终未发的历史项从预算总量排除；不执行释放动作。
- 新增 10 项 Java、6 个独立 JSON 场景，覆盖恰好剩余额度、整额不足、零/不限、状态计数、累计/预期溢出、下调低于占用、非法输入与单位不匹配。[RED #223](https://github.com/valuetodays/points-core/actions/runs/51793426241)：536 项，520 原通过，16 项预期失败（5 failures、11 errors、0 skipped）。最终 GREEN/合并及 Main CI 见对应 PR 和 Issue #20。A2 再进行配置和历史，尚未修改 CampaignConfig 或 SQLite。


## A2 活动预算配置与发布版本历史

- CampaignConfig 增加可空 Long budgetMaximumUnits，使用活动既有固定 scale，不引入独立币种/精度。null 不限（也是旧构造/旧库历史的兼容语义）、0 表示无正额新占用、非负 signed long 为有限总预算；负预算可以保存为不完整草稿供预览纠正，预览 INVALID_BUDGET，发布 INVALID_CONFIG 且事务不变更版本。保留原固定/比例、属性和频控配置。
- SQLite 在已有营销活动操作日志新增 nullable INTEGER budget_maximum_units，不新建表；BEGIN IMMEDIATE 下兼容迁移，旧操作保持 NULL 不重写；只允许 SAVE_DRAFT 附带整数配置，类型及非草稿附带预算在存储/重放处防护。发布通过草稿快照重放得到原版本的预算配置，编辑不覆盖旧版本。
- 预算上限是整个稳定活动的限制，不是每次发布新增一份额度。后续 B 在实际首次受理事务中使用当时已发布的活动级上限与同一活动所有历史实际占用（事件发生时版本仍决定奖励数量/频控规则）；并在发布写事务中检查下调不得小于该活动已占用量。A2 尚无实际占用记录，不能声称已验证真实下调保护、跨版本累计或并发一致性。不限转有限、有限转不限或额度调整仍受该约束，不重置历史；无跨活动池、周期预算、部分发放。
- 7 项 Java + 2 个独立 JSON，真实 SQLite 草稿/发布/重开、精确 Long.MAX_VALUE、零/不限、非法草稿拒绝回滚、旧库迁移、损坏类型、比例及频控共存。[RED #227](https://github.com/valuetodays/points-core/actions/runs/51794191369) 545 项，原 536 通过，新增 9 项预期失败（7 failures、2 errors、0 skipped）。最终 GREEN/合并/Main CI 见对应 PR / Issue #20。B 阶段补齐实际占用与原子下调保护后才完整验收 S053。


## B1 首次受理、预算/次数占用和原奖励计划原子化

- 新的 PersistentRewardIntake 经已有 BusinessEventValidator 认证与 schema 校验，再进入 SqliteRewardRepository；复用 SqliteQualificationRepository 的包内同事务回调及 receipt BEGIN IMMEDIATE。不改变既有 MKT-02 的仅资格入口；此前只有资格未冻结奖励计划的历史收件拒绝 REWARD_PLAN_NOT_FROZEN，不能按当前活动补发。
- 营销 SQLite 新增 marketing_reward_plan（事实级头及选择数量，含空计划）与 marketing_reward_selection（同一事实同一活动唯一，关联原资格决策）。保存胜者历史活动版本、精确数量/精度、性质、来源、用途及原绝对截止；原事实收件提供受益人/账户及事实身份。立即生效意图仍 null，不调用核心，不生成新重试键。后续 MKT-05 以稳定身份构造原核心请求。
- 首次资格及选择使用原事件版本，频控及预算从同一写锁下的既有选择记录计算。PENDING 记录本身即同时占用活动总预算与受益人次数，不另建冗余占用表；BUDGET_INSUFFICIENT 保存胜者但不占用，不自动重选同组；独立叠加活动各自判断。先前无资格/频控/零量无选择的结果以空头固化。重放读原头与选择，不按当前 cap/规则重算，事实与消息别名共用事务。现阶段明确不提供 UNKNOWN/SUCCEEDED/FAILED_FINAL 的写入接口，实际执行和释放留后续阶段。
- 配置发布操作在已有 CAS 写事务中，复用同一选择记录预算累计校验：有限上限低于实际占用时拒绝 BUDGET_BELOW_OCCUPIED、整个发布回滚，等于已用允许；旧库尚无奖励选择表即无实际占用。预览仍只做结构校验，真实下调以发布事务为准。晚到新事实按发生时历史奖励版本及首次收件时活动级预算上限判定，历史占用不清零。
- 写入故障在第二条选择注入 SQLite trigger，验证收件、消息、资格、头、所有选择均回滚，重试仍为 RECEIVED。无需分布式事务、无核心生产代码修改。B2 继续独立连接并发最后配额/预算、并发发布与回滚边界的集中验证。
- [RED #231](https://github.com/valuetodays/points-core/actions/runs/51796439528)：553 项，545 原通过、8 项预期失败（1 failure、7 errors、0 skips）。6 项 Java + 2 个独立 JSON RED/GREEN，另追加 1 项实际下调/版本累计测试。最终 GREEN、合并/Main CI 见对应 PR / Issue #20。

## B2 多连接并发回归

- 8 个独立事实并发争抢最后 100 最小单位：1 PENDING、7 BUDGET_INSUFFICIENT，所有原拒绝及消息别名可持久重放；同受益人不同账户 ONCE 竞争：1 PENDING、7 空计划，另一受益人仍可受理。
- 8 个请求混合重复消息与事实别名：1 RECEIVED、3 MESSAGE_REPLAY、4 FACT_REPLAY，仅一事实、一奖励计划头、一占用及 5 个消息别名。相同事实不同账户竞争只允许一个原快照，另一请求 FACT_CONFLICT 且不新增占用/别名。
- 发布预算从 100 下调至 0 与首次受理同时竞争：允许任一合法串行顺序。若发布先成功，新受理保留预算不足拒绝；若占用先成功，发布拒绝 BUDGET_BELOW_OCCUPIED 且保留原已发布配置及草稿。均检查实际发布历史、原事件奖励版本和数量。测试不要求某一线程获胜，也不声称单轮必然覆盖两种调度顺序；B1 的顺序测试另覆盖历史下调保护。
- 3 个独立 JSON 场景分别验证真实多连接预算/次数竞争与双层重放；将结果作为无序多重集比较，核对 SQLite PENDING 数量与占用总额。Java 以启动闩锁协调，不靠 sleep；B1 已有第二选择故障注入全事务回滚。此为正确性回归而非吞吐/压力测试。
- [首次测试 CI #235](https://github.com/valuetodays/points-core/actions/runs/51798259316)：562/562，零失败、错误、跳过，Maven 17.766 秒；SqliteRewardRepositoryTest 12/12，ScenarioRunnerTest 218/218。B1 已有 RED #231；B2 仅增加验证，首次通过，无生产代码变更。最终 PR/Main CI 见对应 PR / Issue #20。C 仍待实施确定未到账安全释放及阶段验收；实际核心调用留 MKT-05。

## C 确定终止的安全释放

- 不增加释放流水、余额表或新的数据库字段。稳定奖励身份为事实域/事实 ID/活动 ID；同一选择行在 BEGIN IMMEDIATE（与受理和预算发布相同写锁）内读取当前状态并更新。PENDING/UNKNOWN 可记录 UNKNOWN、SUCCEEDED 或 FAILED_FINAL；相同状态重复请求无写入；SUCCEEDED/FAILED_FINAL 终态不允许互换或退回 UNKNOWN，预算拒绝不可转成实际奖励，缺失选择不创建。失败回滚，状态值是预算和频次的唯一占用依据，FAILED_FINAL 同时排除两者，无重复返还或负数余额。
- recordTrustedOutcome 是供后续内部履约协调器使用的存储契约，而非对外业务 API 或真实性证明。CONFIRMED_TERMINATED_UNGRANTED 仅可由已证明未到账、无正在进行/可能迟到提交且永久终止的可信结论调用；超时、查无记录、未知只允许 UNKNOWN。真实证据取得、稳定核心请求、任务执行和提交协调均留 MKT-05；本阶段测试直接注入可信结论，不调用核心，不宣称解决真实跨域恢复。
- 原资格、奖励选择、数量/期限/来源及目标账户不变；受理重放返回同一原计划及当前持久化履约状态，不重新选择活动、复活原空计划、恢复预算拒绝或切换互斥候补。成功后撤销不回补（撤销本身后续实现）。新的独立事实才可使用释放后的额度与次数；活动发布下调读取真实剩余占用。
- 6 项 Java + 3 个独立 JSON 首先 RED，[CI #240](https://github.com/valuetodays/points-core/actions/runs/51799231231) 571 项，562 原通过、9 项预期失败（2 failures、7 errors、0 skipped）；追加独立叠加和互斥不回退 Java 测试。真实 SQLite 复开、重复终止、UNKNOWN 保留、成功终态、缺失/拒绝、写入故障与发布、并发释放/受理、矛盾终态争抢。并发允许任一合法串行结果，非压力测试。
- [MKT-04 验收矩阵](../acceptance/marketing-mkt-04.md)；最终 GREEN/合并/Main CI 以相应 PR / Issue #20 核查结果为准。
