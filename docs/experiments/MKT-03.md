# MKT-03：频控、精确奖励计算、期限及组合

依据 [DEC-43～54 正式决策](../decisions/0010-marketing-proposal.md)、[营销设计](../design/marketing-domain-v0.1.md)、[MKT-00 场景](MKT-00.md) 和 [MKT-02 验收](../acceptance/marketing-mkt-02.md)。基线 PR #33 已合并 main `a1a9f0a0295db272f2830bf63b6a1d6cb7b5782e`，[Main #177](https://github.com/valuetodays/points-core/actions/runs/51763098302) 405/405，零失败、错误、跳过。

## 分阶段实施

| 子阶段 | 任务 | 场景及边界 |
|---|---|---|
| A1 | 频控纯领域策略：一次、日、周、月、全活动周期；事件时间及 IANA 时区自然日历；已有占用状态计数，按活动及受益人 | S031～34 的计算部分，S035 的判定前置；无 SQLite 占用 |
| A2 | 频控配置、发布校验及版本历史，确定配置变更边界 | S031～34 配置部分；跨版本不清零；不引入未确认变更方式 |
| B1 | 固定及比例奖励、门槛、上限、精确最小单位及溢出 | S036～42 独立数学场景；不调用核心 |
| B2 | 奖励配置与可信实付 schema、币种/单位/精度绑定及版本持久化 | S037～42 配置和原始事实校验；不猜测币种或精度 |
| C1 | 奖励属性与永久/固定/相对期限固化 | S043～45；不因延迟重试改变期限，不自动开户或换账户 |
| C2 | 奖励叠加、互斥、优先级和稳定 ID 裁决 | S046～49 纯选择部分；胜出后不自动回退 |
| D | 配置发布与历史快照综合、纯奖励候选计划和验收 | S031～49 集中验收；频控/预算原子占用 MKT-04、实际履约 MKT-05 |

以上为实现拆分而非新增业务决策。每批先 RED 后 GREEN，独立 JSON 场景、Java 25 完整回归、PR 与 Main CI 实际日志核验。持续保持核心 260 项回归及 MKT-01/02 资产。

## 业务边界和待验证事项

- MKT-02 的 QUALIFIED 只是已固化时效/业务条件资格，不是奖励资格占用。MKT-03 纯频控/奖励数学、期限、候选选择均不发放积分，不改变旧资格历史，不声称已预留次数或预算。
- DEC-47：按活动稳定 ID 与明确受益人（非账户、非版本）计数，原事件发生时刻划分自然日/周（月），周一为周首，活动 IANA 时区默认 UTC，不采用服务器默认时区或固定 24h。PENDING/UNKNOWN/SUCCEEDED 占用或计入；只有确定最终未发且不能再提交的终止状态才排除；成功后撤销不自动释放。首期单奖励项单受益人。
- A1 按传入的单个频控策略对同活动同受益人的可信历史占用事实进行纯计算；重放不应重复送入候选。A2 如涉及已发布活动调整周期、时区或多重上限组合等未明确业务语义，需先明确是否允许及如何继承；本轮不开放修改，不把配置变化当作清零。MKT-04 才在事务中将实际占用与资格决策、预算绑定，避免并发检查与写入分离。
- DEC-48：比例与金额均使用整数最小单位/精确十进制，不使用 float/double；币种、金额及积分精度不符拒绝；先门槛、再比例向下取整、最后单次上限；零量不产生核心交易。购买基础积分归购买域。
- DEC-49：固定绝对截止或按事件时刻计算确定截止；保存立即生效意图，而不是改写核心实际入账时间。用途、nature/source 独立，兑现时不可修改原请求。核心属性具体映射随 C1/MKT-05 核查公开契约。
- DEC-50：只在同一可信事实/受益人内按显式组合规则选择；组内高优先级胜，同优先级稳定活动 ID 裁决，组间叠加，胜者预算不足/失败不重选。尚未确认的新业务语义均不提前开发。
- S035、S049 最终并发占用/预算失败不回退、S041 历史累计溢出、S045 实际 core 请求传递等要在 MKT-04/05 验收。MKT-03 只覆盖相应纯领域计算/配置与选择部分。


## A1 纯领域频控计算（DEC-47）

- FrequencyPolicy 定义单项 ONCE/DAY/WEEK/MONTH/CAMPAIGN、正的 signed 64-bit maximum，ONCE 固定为 1；未指定时区使用 UTC，只接受 Java tzdb 中的 IANA ID（含 UTC），不接受裸偏移或未注册缩写。时刻须为 signed 64-bit UTC 微秒范围内的绝对时刻；不使用服务器默认时区、浮点或固定 24 小时替代日历。
- 周期使用事件发生时刻在活动时区对应的 LocalDate：日即该日期，周为前一或当日周一，月为当月首日。ONCE/CAMPAIGN 为全活动生命周期，无日期 bucket。按每条历史占用的原事件发生时间判断与候选同周期；迟到事实仍需计入已先占用且事件时刻较晚但属于同周期的事实。
- FrequencyParticipation 为受信任历史数据的纯领域形态，仅包含稳定活动 ID、受益人 ID、复合业务事实 ID、发生时刻和状态，刻意没有账户或活动版本。PENDING/UNKNOWN/SUCCEEDED 计入，FAILED_FINAL（已确认未发而且不能再提交）排除；此状态不是根据查询未命中推断，成功后撤销仍保留计数。FrequencyEvaluator 过滤同活动/同受益人，校验相关业务事实不重复，候选已记录时拒绝重新评估（MKT-04 将返回原计划），不从资格命中列表直接推导占用。
- FrequencyAssessment 返回周期起点（全周期无日期）、已计次数、上限与可用/剩余；超过新上限不重置，剩余最低为 0。对历史事实来源及状态的可信性由后续事务持久化承担；A1 不保证列表完备、不实现状态迁移或并发占用。仅按传入的单个策略计算，不允许在线更改活动策略；A2 再处理版本配置及需要所有者确认的周期/时区修改、是否允许多项组合等语义。
- 11 项 Java 测试 + 5 项独立 JSON 场景，覆盖 S031～34 的纯数学、时区自然日历/DST/周月边界、晚到事实、最大整数、状态/重复事实/无效输入。S035 的事务最后一个额度不在 A1；不修改 CampaignConfig、SQLite、资格历史、核心生产代码或发放记录。
- [RED #180](https://github.com/valuetodays/points-core/actions/runs/51764324952)：421 项，原 405 通过，16 项预期未实现失败（4 failures、12 errors），零跳过。
 [GREEN Push #181](https://github.com/valuetodays/points-core/actions/runs/51764428365)、[GREEN PR #182](https://github.com/valuetodays/points-core/actions/runs/51764432839) 均实测 421/421，零失败、错误、跳过。 [PR #34](https://github.com/valuetodays/points-core/pull/34)；最终合并及 Main CI 见 Issue #20。

## A2 多周期频控配置及历史（DEC-55/56）

- [补充决策](../decisions/0010-marketing-proposal.md) 已确认：活动可同时配置多个周期上限，全部通过（AND）；同一周期至多一项、共用活动 IANA 时区。每个 maximum 必须是正 long，ONCE 必为 1。空集合表示未配置限制；首次发布后仅允许调整现有 maximum，不得添加、移除或改变周期/时区。旧无配置的已发布活动亦适用此边界；不自动创建新活动或重置已计次数。
- CampaignConfig 以不可变列表保存策略，固定周期枚举顺序，兼容原有 5/7 参数构造；草稿可保存重复周期或混合时区以供预览纠正，但发布拒绝。发布以首版的周期集合及时区为基准检查结构，保留历史版本。未通过发布不更改修订记录。
- CombinedFrequencyAssessment 返回每周期计算及明确 AND 结果；空集合不设上限但仍拒绝重复历史/候选事实。既往占用跨版本，事件时刻所适用版本决定 maximum，降低上限时既往次数不清零。没有原子写入，真实次数/预算占用仍为 MKT-04。
- SQLite 日志新增可空 frequency_json，独立 version=1 结构、严格类型及重复键校验；NULL 为旧记录空集合，不重写历史。以 BEGIN IMMEDIATE 保护添加列迁移；草稿原子追加，非草稿不得携带配置，损坏 JSON 或发布不变量不符时读取失败。
- [RED #186](https://github.com/valuetodays/points-core/actions/runs/51768298603)：原 421 通过，新增 11 项预期失败（7 failures、4 errors），零跳过。[GREEN PR #188](https://github.com/valuetodays/points-core/actions/runs/51768457576) 实测 432/432，零失败、错误、跳过。追加 1 项 Java 回归及直接组合结果 API 后重新验证；最终合并与 Main CI 见 [PR #35](https://github.com/valuetodays/points-core/pull/35) 及 Issue #20。下一步 B1；尚未实现奖励数学、期限/组合及频控占用。

## B1 精确奖励计算（DEC-48）

- 独立营销纯领域 RewardPolicy.Fixed / Proportional、PaidAmount、RewardCalculator、RewardCalculation。固定奖励正 signed 64-bit 最小积分单位；比例用正 signed 64-bit numerator/denominator 表达每一整支付币种单位对应的整积分数量，不是购买积分数的百分比。积分与支付 scale 分别 0～18，支付事实使用非负 signed 64-bit 最小金额单位，币种严格字符串相等（不做大小写、汇率或 ISO 推断）；账户 scale 必须与政策 pointsScale 相同。固定奖励不依赖支付金额。
- 比例先验证结构和支付币种/精度/目标积分精度，再判定 minimumPaidUnits（非负，达到门槛即满足）；精确整数公式 floor(paidUnits × numerator × 10^pointsScale / (denominator × 10^paymentScale))，再取可选正 maximumRewardUnits 的最小值。中间数与整除使用 BigInteger，不提前截断、浮点或四舍五入；上限之后的最终值才进行 signed 64-bit 精确检查，超界 REWARD_OVERFLOW。允许原始理论值超 long 但配置的单次奖励上限使最终值合法，不把可安全封顶的奖励当作溢出。缺失/负数支付、错误精度和币种拒绝，即使没有达到门槛也不默认通过。
- 领域结果 REWARD（正数量）、BELOW_MINIMUM（零）、ZERO_REWARD（计算为零），hasReward 仅表示数学上产生候选正奖励；不表示资格/频控/预算已占用或实际到账。购买基础积分归购买域，计算器只返回营销赠送量，不创建购买积分、核心交易或奖励计划。S036～42 的配置、可信 schema 绑定和真实来源/持久化随 B2/D 延续；S041 历史累计溢出由 MKT-04 验收；S039 无核心交易由 MKT-05 实际履约回归补全。本轮不修改 CampaignConfig、SQLite、资格记录或核心生产代码。
- 13 项 Java 测试 + 10 项独立 JSON 场景先 RED 再 GREEN，覆盖精确固定/比例、上限和门槛、整除方向、零结果、跨 scale、币种/精度不符、缺失/无效输入、Long.MAX_VALUE 及超范围；[RED #192](https://github.com/valuetodays/points-core/actions/runs/51773846648) 原 433 通过、新增 23 预期失败（6 failures、17 errors，零跳过）。

- [GREEN Push #193](https://github.com/valuetodays/points-core/actions/runs/51773974311) / [GREEN PR #194](https://github.com/valuetodays/points-core/actions/runs/51773978301) 均实测 456/456，零失败、错误、跳过。另追加 2 个独立 JSON 精确长整数回归（Long.MAX_VALUE 原样与超范围中间数封顶）；最终合并及 Main CI 见 [PR #36](https://github.com/valuetodays/points-core/pull/36) 及 Issue #20。

## B2 活动奖励配置与可信实付绑定（DEC-48/57）

- 兼容原有 CampaignConfig 固定奖励字段与构造；比例奖励用 RewardPolicy.Proportional 及 PaymentFactBinding 完整快照，禁止固定/比例同时配置、缺失映射、积分 scale 不符、事件类型不符；条件与比例奖励共存时要求同一完整事件 schema。支付币种与金额 scale 在活动内保持固定（DEC-48）。
- PaymentFactBinding 明确绑定已注册可信事件 schema 的三个不同必需属性：实付最小单位 INTEGER、币种 TEXT、金额精度 INTEGER。独立的可信支付注册表须与已有事件注册表精确一致；普通类型注册并不等于支付语义授权，运营不能替换字段角色。纯评估器读取调用者选定的发布版本与经可信应用边界验证的事件/schema，拒绝错误类型、缺失字段、币种或精度不符，不读取购买基础积分。该评估不认证外部付款、不重新匹配资格、不占用或发放。
- 新增可空 reward_json（version=1），保留旧固定字段、兼容历史；SQLite BEGIN IMMEDIATE 添加列，严格结构/键/整数校验、非草稿不得携带配置，原子追加及重开历史。未完成/不一致的草稿可以预览拒绝，不能发布。
- DEC-57 已确认 A：首次发布后禁止固定/比例奖励互换；只允许同类型调整数量、比例、门槛及上限。保持旧版本不变；仅以首版检查类型和支付单位，不引入切换机制。
- [RED #198](https://github.com/valuetodays/points-core/actions/runs/51778005789) 原 458 通过，14 项预期失败（10 failures、4 errors、零跳过）；[GREEN Push #199](https://github.com/valuetodays/points-core/actions/runs/51778165541) / [PR #200](https://github.com/valuetodays/points-core/actions/runs/51778170329) 均实测 472/472，零失败、错误、跳过。随后追加 2 项真实授权事件校验与条件/支付同 schema 回归，[Push #201](https://github.com/valuetodays/points-core/actions/runs/51778367213) / [PR #202](https://github.com/valuetodays/points-core/actions/runs/51778372795) 474/474。DEC-57 确认后再增加 2 项同类型编辑/禁止相互切换场景；最终合并与 Main CI 证据见 [PR #37](https://github.com/valuetodays/points-core/pull/37)。

## C1 三类奖励有效期与属性（DEC-49）

- 场景：注册赠送永久、活动赠送固定截止、充值赠送自事件发生后 30 天截止。RewardTerms 使用核心公开契约 GrantItem、Quantity、SourceRef、ValidityIntent、UsageScope，纯计算产出可交给后续计划的单个 GrantItem；不进入核心服务。性质、来源及用途分别保留；固定截止和相对时长互斥，均无即永久。
- 相对期以明确 Duration 表示，例 30 天为事件绝对时刻加 30×24 小时（不按服务器时区或自然月计算）；在首次受理按原始 occurredAt 计算，不以首次收件或重试时间重新起算。立即生效意图为 requestedStart=null，绝对截止为 expiresAt，核心已有窗口左闭右开。首次收件 >= 截止拒绝 REWARD_EXPIRED，零奖励无 GrantItem；实际延迟到截止时由原 ValidityIntent.resolve 拒绝。拒绝非法空/负/零期限、非微秒时间及 signed 64-bit 微秒溢出。真实计划与履约尚未实施；不在 C1 扩展 CampaignConfig、SQLite 或制造规则引擎，配置与版本整合在 D 集中验证。
- 8 项 Java + 5 项独立 JSON 场景，覆盖 S043～45 纯属性/期限部分、延迟不延长、到期边界、用途/来源保留、零奖励与非法边界。[RED #206](https://github.com/valuetodays/points-core/actions/runs/51780461863) 原 476 通过，13 项预期失败（3 failures、10 errors、零跳过）。最终 GREEN/合并/Main CI 证据见对应 PR 与 Issue #20。

## C2 活动奖励叠加与互斥（DEC-50）

- RewardSelector 只选择同一业务事实（domain+factId）及同一受益人的已符合资格候选；输入包含稳定活动 ID、互斥组和 signed 32-bit 优先级。null 互斥组表示显式可叠加，每个非空组仅选一个：优先级高者先，同优先级活动 ID 按 Java String 自然序（UTF-16 code unit）升序。不同组及显式叠加活动可共同胜出；结果按稳定活动 ID 排序且不可变，不依赖输入顺序，不列出候补。拒绝重复活动 ID、混合事实/受益人及空身份/空白组；其他事件各自独立调用。无重新判定资格、无规则引擎、无数据库写入或核心发放。
- S046～48 纯选择完成；S049 不返回候补，但真实预算不足或履约失败不回退仍须在 MKT-04/05 验收。D 再将活动版本配置、资格、奖励数学/属性及选择组合成候选计划；本轮未改 CampaignConfig 或 SQLite。
- 9 项 Java + 4 项独立 JSON 场景。[RED #210](https://github.com/valuetodays/points-core/actions/runs/51789218818) 原 489 通过，13 项预期失败（3 failures、10 errors、零跳过）。最终 GREEN/合并/Main CI 见对应 PR 与 Issue #20。


## D1 奖励属性、期限和组合的发布版本快照

- 在 CampaignConfig 中追加明确的 RewardSettings（nature/source/scope、固定或相对截止、互斥组及优先级），复用既有 RewardTerms 的校验语义；null 组表示明确可叠加。配置本身不可变，无新表或通用配置平台。旧构造和历史快照仍兼容，缺失 settings 不推断用途、性质或叠加策略；D2 的候选计划必须使用明确配置。
- SQLite 复用 reward_json：无额外设置时保持 NULL/v1；有设置时 v2 保存同一奖励配置及属性组合，严格键、类型、重复用途及期限校验，原有日志不重写。重新打开后保留各次发布的原始配置，旧版本不因编辑而改变。比例实付绑定仍遵守既有 DEC-57。
- [RED #214](https://github.com/valuetodays/points-core/actions/runs/51789964227)：506 项，502 旧项和 1 项旧数据兼容测试通过、3 项预期失败、零错误/跳过。D1 只完成配置/历史；D2 继续用独立 JSON 业务场景组合资格、频控、奖励计算和互斥计划并集中验收。不实际占用、发放或改核心生产代码。


## D2 综合纯奖励计划及阶段验收

- RewardPlanner 复用已固化 QualificationResult、可信事件 schema、活动历史、目标账户 scale 和可信频控历史。只处理 QUALIFIED 记录，按原 decision 中的 eventRevision 读取发布快照（还核对当时聚合版本可见的发布记录）；不重新匹配新活动，不读取最新草稿/配置。
- 先频控 AND、精确计算并排除门槛未达/零量，再对同一事实及受益人正量候选应用显式组/优先级选择。仅胜者使用 RewardTerms 固化原事件绝对期限及性质、来源、用途；固定/比例独立，不生成购买基础积分。返回不可变计划列表（事实、受益人、原账户、活动 ID、发布版本、核心公开 GrantItem 数据），不实际发放。缺失明确设置或历史快照拒绝，不推断旧默认配置；选定胜者到期或非法时拒绝纯计算，不自动改投。
- 此入口只接受首次 RECEIVED 资格结果；MESSAGE_REPLAY / FACT_REPLAY 明确要求原计划，不能基于已改变的历史重新计算。MKT-03 不持久化计划，也不保证频控历史完备；MKT-04 必须在同一营销写事务内完成计划、次数及预算占用并返回原计划，不能把本入口当作单独的先查后写业务 API。真实拒绝、失败及每项状态记录归后续阶段。
- 7 项 Java + 5 项独立 JSON 集成场景（真实 SQLite 发布、首次资格受理与重开配置/编辑）；[RED #219](https://github.com/valuetodays/points-core/actions/runs/51791395414) 520 项，508 原通过，新增 12 项预期失败（3 failures、9 errors、零跳过）。首次测试夹具 #218 有编译可见性问题，不作为 RED 证据；修正后使用 #219。最终 GREEN/合并/Main CI 见对应 PR 与 Issue #20。
- [MKT-03 阶段验收矩阵](../acceptance/marketing-mkt-03.md)：完成纯计算和配置/组合部分；并发最后额度、预算失败、累计溢出、实际核心发放等保持 MKT-04/05 边界。无新业务决策或核心生产代码改动。
