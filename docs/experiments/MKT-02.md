# MKT-02：可信业务事件与活动资格

依据 DEC-45/46/47/54。基线 MKT-01C2 已合并 main `99cb482af802b5ea2197acc1d64f654e5aff5c10`，[Main CI #132](https://github.com/valuetodays/points-core/actions/runs/51752728107) 317/317、零失败/错误/跳过。积分核心生产代码不变。

## 分阶段实施

- A1：可信事件协议、版本化属性 schema、来源授权与业务事实身份边界，明确拒绝无效输入（S017/18/25/30 的入口部分）。
- A2：SQLite 持久化受理、来源+消息 ID 与域+事实 ID 双层去重、事实冲突、重开/并发/回滚；S019～22。受理与资格决策的最终原子集成在 C。
- B：活动匹配、发生时历史发布版本、首次受理窗口及暂停边界（S013～16/23～26）；不重算已受理快照。
- C1：有限结构化条件模型、schema 校验与纯求值，S003/18/27～29 的条件部分。
- C2：活动草稿规则配置、发布校验、历史规则版本及 SQLite 持久化。
- C3：事务内固定首次完整资格结果、幂等重放和阶段验收 S013～30。频控、金额计算、预算和履约仍属 MKT-03～05。

## A1 实现边界

- 可信适配器传递已认证来源引用，不允许自行在业务 payload 声明来源。外部授权端口按来源与完整输入验证事实权威、主体、受益人及账户上下文；不实现真实认证/支付/邀请关系，也不默认信任所有来源。
- 消息身份是 (source,eventId)，业务事实身份是 (factDomain,factId)；后者由权威系统按真实事实定义，独立于消息 ID、规则版本、活动及账户。不同受益人须由权威系统提供各自明确语义的事实身份；不在营销层推断。当前只构造身份，尚无持久化去重。
- 明确注册 (eventType,schemaVersion) 与权威域及字段声明；注册表与快照不可变。A1 的属性最小类型集为文本、布尔、有符号 64 位整数（Java Long，金额按最小单位精确传入），可选字段可缺失，声明外字段、必需字段缺失、null/错类型/浮点数明确拒绝；不执行脚本或转换/舍入。后续条件算子与活动配置集成在 C。业务类型、金额语义、首次付款等由外部提供者担责；测试中的支付 schema 仅夹具。
- 发生时间为 UTC 绝对微秒，未来或超精度拒绝；可信 Clock 截断到微秒，验证时间不是首次持久化受理时间，不进入事实身份。活动时效另行判定。
- A1 返回不可变验证快照，不持久化、不分配积分、不判断活动是否命中。内部 Java 记录不是安全凭证，对外只暴露认证适配器包装的验证/受理入口；不能接受调用方自行构造的快照绕过校验。

[RED #135](https://github.com/valuetodays/points-core/actions/runs/51753990521)：331 项，原 317 项通过，新增 14 项预期失败（6 failures、8 errors），零跳过。10 项 Java 测试、4 项独立 JSON 场景。[GREEN Push #136](https://github.com/valuetodays/points-core/actions/runs/51754203064)、[GREEN PR #137](https://github.com/valuetodays/points-core/actions/runs/51754206610) 实测 331/331，零失败、错误、跳过（Maven 13.410s / 10.275s）。[PR #28](https://github.com/valuetodays/points-core/pull/28)；最终合并及 main CI 见 Issue #20。

## A2 持久化事实收件箱（非活动资格受理）

- 基线 PR #28 已合并 main `4c0ac1435cc07968c753a00a20562c81b541b2ba`，[Main #140](https://github.com/valuetodays/points-core/actions/runs/51754451238) 实测 331/331。验证入口先执行 A1 来源授权及 schema 验证，再访问内部持久化端口；不接受外部构造 BusinessEvent 绕过校验。历史重放仍须合法认证及可验证 schema；生产 schema 版本保留策略后续接入时需落实。
- SQLite 事实、属性与消息别名在一个写事务内持久化，复合主键独立保证消息 (source,eventId) 与事实 (domain,factId) 身份；显式 BEGIN IMMEDIATE 在读前获取 SQLite 写锁，独立连接竞争，10s busy timeout，失败回滚。无 JVM 全局锁。精确属性使用 STRICT 表的 INTEGER/TEXT 及明确布尔类型，不用浮点、拼接键或哈希代替事实等价。
- 先查消息身份，再查事实身份；同消息同事实内容为 MESSAGE_REPLAY；新消息同事实内容为 FACT_REPLAY 并保存该消息别名；否则 MESSAGE_CONFLICT 或 FACT_CONFLICT，原事实不改、失败消息不占用身份。初次 RECEIVED 固定原消息、完整事实及收件时刻。事实内容比较包含域/事实 ID、类型、schema 版本、发生时刻、主体、受益人、账户、带类型的属性；不比较运输消息身份或验证时刻。属性顺序无关。
- 收件时刻从受锁事务中的可信 Clock 截断至微秒取得，首次保存时不得早于发生/验证时刻；重放返回原收件快照。收件与活动资格是两个不同事实，B 使用历史版本和首次收件时刻建立匹配逻辑，最终受理、资格及结果固化原子集成在 C；现阶段不产生奖励或下游副作用。未实现可靠投递、原始拒绝尝试审计、全量数据迁移及数据库恶意篡改防护。
- 11 项真实 SQLite Java 测试和 3 项独立 JSON 场景，覆盖 S019～22 的收件/冲突/重开语义、并发、精确值、授权及事务回滚；不宣称资格结果或次数/预算已固化。[RED #143](https://github.com/valuetodays/points-core/actions/runs/51756505735) 345 项，331 原测试通过，14 预期未实现失败（1 failure、13 errors），零跳过。[GREEN Push #144](https://github.com/valuetodays/points-core/actions/runs/51756717108)、[GREEN PR #145](https://github.com/valuetodays/points-core/actions/runs/51756722542) 实测 345/345，零失败、错误、跳过（Maven 15.966s / 16.471s）。[PR #29](https://github.com/valuetodays/points-core/pull/29)；最终合并及 main CI 见 Issue #20。

## B 活动历史匹配与双时间门槛（纯匹配预览）

- 基线 PR #29 已合并 main `07f68a9c7c67ff77385b3d8e175195cb78efc45c`，[Main #148](https://github.com/valuetodays/points-core/actions/runs/51756983963) 345/345。复用 MKT-01 的活动历史版本、左闭右开窗口、暂停/恢复/终态判定，不引入新的活动状态，也不改核心域。
- 匹配输入是 A2 原始 EventReceipt 与活动历史快照，而不是当前系统时间或本次重放验证时间。校验发生、验证、首次收件三个绝对微秒时刻及顺序；与 Campaign 现有有符号微秒范围一致。历史触发类型与奖励配置只按发生时已发布版本解析，首次收件时按当时的活动状态再次要求 ACTIVE；新版本触发类型不替代历史类型。草稿不参与；发布前发生、开始前发生、暂停/终止期间发生或首次收件均拒绝。结束不设宽限；恢复不追溯暂停期间发生的事实。
- 每个活动返回不可变结果及发生时发布版本（可能缺失）、发生/收件状态，按稳定 Java String 自然序（UTF-16 code units）输出，不依赖 SQL 扫描顺序；同 ID 重复输入拒绝。不进行互斥/优先级筛选（MKT-03）。原因优先级：NO_PUBLISHED_REVISION、EVENT_NOT_ACTIVE、EVENT_TYPE_MISMATCH、RECEIPT_NOT_ACTIVE、MATCHED；MATCHED 仅表示时效与事件类型匹配，不表示业务条件满足、奖励可发或已受理。
- SQLite 历史读取端口通过一个读事务获得所有活动头与版本/操作日志，复用现有重放校验；结果脱离数据库、列表不可变，单个 Campaign 聚合仍为内部可变副本。无全局锁或写操作。参考实现全量读取历史，尚未做规模/时延优化。
- B 的独立预览不保证冻结首次资格结果：若收件后又产生同微秒或时钟回拨的活动操作，之后重新扫描历史可能改变预览（各聚合当前仍按自身操作序号解释同微秒先后）。C 必须在同一 SQLite 写事务内冻结首次事实及完整活动资格/拒绝结果，读取该事务可见的发布与操作版本，重放原结果而非重新匹配；不将 B 预览用于生产发奖。A2 单独收件 API 尚为阶段参考，不自动补发历史收件。
- 11 项领域 Java + 2 项 SQLite 集成 + 3 项独立 JSON 场景，覆盖 S013～16/23～26 的时间/类型部分；业务条件、频控、预算、发放均未完成。[RED #151](https://github.com/valuetodays/points-core/actions/runs/51757801614) 361 项，原 345 项通过、新增 16 项预期失败（1 failure、15 errors），零跳过。[GREEN Push #152](https://github.com/valuetodays/points-core/actions/runs/51758049398)、[GREEN PR #153](https://github.com/valuetodays/points-core/actions/runs/51758052931) 实测 361/361，零失败、错误、跳过（Maven 17.093s / 16.499s）。[PR #30](https://github.com/valuetodays/points-core/pull/30)；最终合并及 main CI 见 Issue #20。


## C1 通用结构化条件和规则求值

- 基线 PR #30 已合并 main `2638046b109b27dd139c4916a239dc069390d5ae`，[Main #156](https://github.com/valuetodays/points-core/actions/runs/51758320936) 361/361，零失败、错误、跳过。
- 封闭 Condition 模型：EQ 单值比较、IN 非空同类型集合、BETWEEN 精确 64 位整数闭区间（允许相等端点），AND/OR 非空子条件列表，可嵌套。比较使用 A1 的 TEXT/BOOLEAN/INTEGER（Long），文本精确区分大小写，不做隐式转换、浮点、算术、外部查询或任意脚本执行。
- 独立 validate(schema, condition) 完整检查每个节点的字段、算子、参数数量与类型，拒绝非法区间和空组合；evaluate(schema, condition, event) 再检查 schema 身份（类型、版本、事实域）和事件属性，返回布尔命中或稳定 EventException code。所有分支均先验证、再完整求值；被条件引用的可选属性也必须存在，不因 AND/OR 短路隐藏缺失事实，未引用的可选属性可缺失。规则仅依赖已授权外部事实，不推断会员/首充或归属。
- 实现限制：根深度为 1，最大深度 16、节点总数 128、每比较操作数 128；超限拒绝。条件记录复制列表；配置解析和发布入口仍由 C2 负责，C1 不接受任意表达式文本、不提供对外解析接口或真实性凭证。
- 10 项 Java 领域测试 + 6 项独立 JSON 场景。C1 纯求值不改变活动聚合、SQLite、积分核心或奖励记录；C2 负责校验发布及历史存储；C3 才集成原子受理、资格固化与重放。S003 的发布拒绝、S018/27～29 的正式资格、S030 权威归属端到端验收仍需对应阶段完成。
- [RED #158](https://github.com/valuetodays/points-core/actions/runs/51759850299) 377 项，原 361 通过、新增 16 项预期未实现失败（6 failures、10 errors），零跳过。
 [GREEN Push #159](https://github.com/valuetodays/points-core/actions/runs/51759959389)、[GREEN PR #160](https://github.com/valuetodays/points-core/actions/runs/51759963881) 均实测 377/377，零失败、错误、跳过。 [PR #31](https://github.com/valuetodays/points-core/pull/31)；最终合并及 Main CI 见 Issue #20。


## C2 活动规则配置、发布校验及历史版本持久化

- 基线 PR #31 已合并 main `582b1812ece4c8f8883b7f8a76af4a2794ba7d9c`，[Main #163](https://github.com/valuetodays/points-core/actions/runs/51760225053) 377/377，零失败、错误、跳过。
- CampaignConfig 增加可选 ruleSchema + condition，两者同时提供或同时省略；旧五参数构造和无条件活动兼容。条件配置必须与活动触发类型一致；聚合预览复用 C1 完整校验，不合法发布不修改活动版本、草稿或历史。schema 快照包含类型、版本、权威事实域和全部字段定义，合法条件只含不可变文本、布尔和 64 位整数。
- 受授权 CampaignAdministration / PersistentCampaignAdministration 在发布时对比受信任注册表中同类型、同版本的完整 schema；缺失返回 UNKNOWN_RULE_SCHEMA，内容不一致返回 RULE_SCHEMA_MISMATCH，旧仅事件类型注册的入口不能发布带条件活动。授权、操作版本、时间窗口、固定 scale、暂停与结束约束沿用原契约；领域聚合仅承担结构校验，不是外部授权入口。schema 管理由调用方可信接入，C3 仍需落实事件与规则快照匹配；不提供生产 HTTP 或运营 UI。
- SQLite 活动操作日志增加可空 rule_json（仅 SAVE_DRAFT 使用），独立连接初始化时序列化加列迁移并二次检查，旧行保持 NULL，不重写已有活动历史。版本化 JSON 仅显式编码 schema 和封闭条件节点，整数精确 Long、文本/布尔不转换；严格拒绝未知字段、重复键、非法节点与超限，非草稿行出现规则也拒绝。允许保存可表示但未通过发布校验的草稿，不支持的标量或超限树在存储前拒绝；无任意 Java 对象反序列化。复用原事务与版本 CAS，追加失败整个操作回滚。Jackson 已有版本从测试 scope 提升为编译依赖，仅营销 SQLite 编解码使用，不改积分核心领域生产代码。
- 历史重放从保存草稿日志复原发布配置和 schema，不依赖当前映射或外部注册表，已发布历史不会被后续编辑改变；无条件旧活动保留行为。此为受控数据库日志，不承诺恶意直接修改 SQLite 防篡改或自动降级迁移；生产接入需保留旧 schema 版本与备份。
- 8 项 Java 测试、3 项独立 JSON 场景，覆盖合法发布、规则校验、未知及伪造 schema、历史版本与精确整数、旧库升级、异常回滚、损坏日志拒绝、旧入口拒绝条件规则。C2 不进行活动资格求值、事件受理固化、预算或发放；C3 再处理首次资格、重放及阶段验收。
- [RED #165](https://github.com/valuetodays/points-core/actions/runs/51760873276)：388 项，377 原测试通过，11 项预期失败（10 failures、1 error），零跳过。
 [GREEN Push #166](https://github.com/valuetodays/points-core/actions/runs/51761067657)、[GREEN PR #167](https://github.com/valuetodays/points-core/actions/runs/51761071398) 均实测 388/388，零失败、错误、跳过。 [PR #32](https://github.com/valuetodays/points-core/pull/32)；最终合并及 Main CI 见 Issue #20。


## C3 原子资格判定、幂等重放及阶段验收

- 基线 PR #32 已合并 main `91bef3969c63b6069a34bf6c9ca49aa1e7d2c090`，[Main #170](https://github.com/valuetodays/points-core/actions/runs/51761333898) 388/388，零失败、错误、跳过。
- 新 PersistentQualificationIntake 先执行 A1 可信来源/归属授权、事件 schema、属性与时间验证，再将验证事实及该次使用的可信 schema 交给内部 QualificationRepository。A2 原收件 API 仍是参考阶段入口，不用于生产资格或发奖。对旧 A2 单独收件但无资格头的事实返回 QUALIFICATION_NOT_FROZEN，不自动追溯补算；若本次是新消息别名，失败事务撤销别名。真实历史数据迁移需另外批准。
- SqliteQualificationRepository 复用 A2 的 BEGIN IMMEDIATE 写事务，按原规则完成消息与业务事实去重、固化首次收件时间；仅 RECEIVED 读取同一连接/事务可见的全部活动历史，复用 B 双时间门槛、事件类型及发生时发布版本，再对时间类型匹配者执行 C1/C2 条件与精确 schema 快照对比（类型、版本、权威域、字段定义）。无条件旧活动保留匹配行为；条件不成立为 CONDITION_NOT_MATCHED，缺失被引用可选事实或 schema 不一致为 CONDITION_REJECTED（分别记录 MISSING_CONDITION_ATTRIBUTE / CONDITION_SCHEMA_MISMATCH）。未知或不可信事件、必需属性不合法、未来/超精度等保持 A1 拒绝，不创建资格；内部非法状态或数据库错误回滚而不伪装成已受理。
- 每个事务可见活动保存稳定 ID、观察到的聚合版本、事件发生时发布版本号（可空）、发生/首次收件状态、资格结果及条件拒绝原因；按 UTF-16 自然序返回。QUALIFIED 仅表示业务条件及时效满足，不等于次数/预算通过或积分已发。非匹配活动、已结束/未发布活动也保存拒绝结果；不进行互斥、优先级或筛选。历史配置可用稳定活动 ID 与发布版本追溯，不复制整个活动配置。
- 独立 STRICT 资格头（事实复合主键、明细数量）及资格明细（事实+活动复合主键、外键）与原事实/属性/别名同事务保存；头区分有效空结果与未固化历史，读取核对数量，缺失明细失败。消息/事实 replay 均返回原收件与原完整资格明细，不再扫描活动或执行条件；新别名在同一事务写入。并发发布、首次收件竞争由 SQLite 写锁序列化，不依赖 JVM 全局锁。已受理记录即使后续活动变化或结束也不重新判定。
- 11 项 Java 集成测试与 3 项独立 JSON 场景先 RED 后 GREEN；补充 3 项集中验收回归（注册/多次登录、失败充值、并发发布与首次受理）。真实 SQLite 重开、双层重放、冲突、空结果、缺失属性与 schema、同微秒发布、迟到/暂停/结束、并发受理、日志缺损与事务故障均覆盖，不修改积分核心、不产生奖励、次数、预算或核心交易。
- [RED #172](https://github.com/valuetodays/points-core/actions/runs/51762504150)：402 项，原 388 通过、14 项预期失败（1 failure、13 errors），零跳过。[GREEN Push #173](https://github.com/valuetodays/points-core/actions/runs/51762667475)、[GREEN PR #174](https://github.com/valuetodays/points-core/actions/runs/51762670108) 均实测 402/402，零失败、错误、跳过。 最终附加回归及合并证据见 [PR #33](https://github.com/valuetodays/points-core/pull/33)、Issue #20；[MKT-02 验收矩阵](../acceptance/marketing-mkt-02.md) 区分阶段内覆盖和后续工作。
