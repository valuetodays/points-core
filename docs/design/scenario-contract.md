# 场景契约 v1（EXP-00）

每个场景使用单独 UTF-8 JSON 文件，具有 schemaVersion（整数 1）、id（唯一非空字符串）、description（非空字符串）、given、when、then（三个对象）。
when.action 是非空操作标识。执行器必须拒绝不支持的动作、未知顶层字段、重复 JSON 键、重复场景 ID、无场景文件或预期结果不匹配。
given/when/then 内部结构由已注册动作定义。测试不得从实际输出反向生成预期值。

EXP-00 唯一动作是测试基础设施用的 bootstrap.sqliteRoundTrip：given.value 为 64 位有符号整数，when 仅包含 action，then.value 为预期持久化读取值。它不是积分业务契约。
未来业务动作及错误语义在相关阶段根据 L2 决策扩充，旧兼容格式保留。

跨语言业务契约应明确整数范围、绝对时间和精度、排序稳定性、失败语义。不将 Java 类名、异常类或 SQL 作为跨语言预期。

## EXP-01 扩展

- quantity.parse：given = {scale, amount}；quantity.add / quantity.subtract 增加 operand。amount/operand 是无符号十进制字符串，scale 是 0～18 整数；then 为 {units, decimal}（字符串）或 {error}（稳定领域错误代码）。拒绝指数、负数、前置零及超过约定精度的小数位；不隐式舍入。
- foundation.persistBatch：验证账户及独立批次的原始元数据保存并重开读取；明确给出 accountId、ownerType、ownerId、scale、batchId、nature、sourceDomain、sourceType、sourceReference、amount；then 给出相同标识、状态及精确最小单位 units。它不是发放操作，尚不形成余额或交易流水。
- Java 以独立的实际输入解析和业务计算对比 then；不以 then 生成实际输出。

## EXP-02 扩展

- grant.sequence：given.accounts 是账户数组（id、ownerType、ownerId、scale）；given.requests 是按顺序执行的发放请求数组（caller、requestId、accountId、items）。每个 item 包含 nature、sourceDomain、sourceType、sourceReference、units（最小单位的无符号十进制字符串）、scale（整数）。when 仅包含 action。
- then.results 对应各请求，值为 APPLIED、REPLAY 或稳定领域错误代码；then.balances（最小单位字符串）、then.assetCounts（整数）均按给定账户顺序排列。最终结果从重开 SQLite 后真实查询取得，不从 then 推算。

## EXP-03 扩展

- lifecycle.sequence：given.steps 为按序执行的操作数组，使用时间 at（UTC 绝对时刻，测试固定时钟），op 为 grant/query/expire，account 为账户标识（夹具 a，最小单位 scale=0）；grant/expire 另含 key（同一调用方 caller），grant 含 items 数组，每项 units 字符串、start/end 为带 UTC 偏移的 ISO-8601 字符串或 null。严格校验已知字段。
- then.results 按步骤依次记录 APPLIED/REPLAY:原回执可用余额，BALANCE:可用:待生效:逻辑过期批次数:已登记批次数，EXPIRED/EXPIRE_REPLAY:回执批次数，或稳定领域错误码。每步重开 SQLite，查询不产生过期登记。

## EXP-04 扩展

- consumption.sequence：given.steps 按序执行 grant/consume/eligible/snapshot/expire，每步使用 at、account；夹具 a/b，scale=0，调用方 caller。grant.items 含 label（来源引用）、units（字符串）、nature、start/end（时间或 null）、scope（null 不限用途或用途数组）。consume 含 key、units、scale、purpose（字符串或 null）、source、policy（v1/v2 固定测试配置）；expire 含 key；eligible 含 purpose。每步重新打开 SQLite。
- then.results 对应步骤：G/GR:原发放余额，C/CR:原可用:原合格:规则版本:按分配序列的来源标签=数量，Q:总可用:合格，S:可用:待生效:按标签排序的标签=已消费/待生效/可用/失效/已登记失效，E/ER:按标签排序的失效明细，或稳定领域错误码。每个查询实际断言批次守恒及重放回执；标签仅为跨语言场景可读标记，实际持久化使用批次 ID，不将标签作幂等键。

## EXP-05 reservation.sequence

沿用 schemaVersion=1 / given.steps / when.action / then.results。步骤包括 grant、freeze、act、reservation、snapshot、consume、eligible、expire；预留引用使用冻结请求 key，实际预留 id 由运行器记录。
冻结结果 F/FR 展示可用、合格、冻结、策略版本和原批次分配；操作 A/AR 展示可用、冻结、累计结算、累计释放、剩余、原策略及逐批次效果。
R 展示累计结算、释放、剩余、closed、overdue 和原始/结算/释放/剩余分配。
S 展示账户可用、待生效、冻结及每个批次消费/待生效/可用/过期/登记过期/冻结。
失败步骤以稳定 DomainException code 表示。历史回执重放须与原回执结构完全相等，快照按守恒不变量校验。

## EXP-06 correction.sequence

沿用 reservation.sequence 的 grant/consume/freeze/act/eligible/expire/reservation，另增 refund、revoke、refundable、revocable。原交易用夹具操作 key 解析真实交易 ID；grant key 及批次 label 仅是夹具引用，不是生产 API。refund 指定 kind（CONSUMPTION/SETTLEMENT）、original、caller、source、scale、units；revoke 指定 grant、caller、source、allocations（label、units、scale），多明细按批次身份规范化。RF/RR 表示退款/重放（可用、待生效、冻结、余可退、原策略、批次流向数量），V/VR 表示撤销/重放（可用、待生效、冻结、按 label 排序显示流向），RFQ/VQ 表示当前可退/撤查询。S 增加每批次已撤销量；守恒断言包含净消费、待生效、可用、逻辑过期、冻结、撤销。原 reservation.sequence 的输出不变。拒绝以稳定领域错误码表示。

## EXP-07 ledger.sequence

沿用 correction.sequence，增 ledger/history/audit。ledger 额外字段 types（数组）、caller、source（domain/type/reference 或 null）、from/to（时间或 null）、limit、cursor（null、next 或显式游标）；L:hasMore:类型/请求标识=效果数量，按实际稳定排序。history 指定 asOf，H 输出与 S 相同的批次守恒分量，但使用指定历史时点，含已登记失效与撤销。audit 输出 AUD:状态:排序后的问题代码。每步重开 SQLite；所有数量仍是最小单位精确整数，错误使用稳定领域代码。

## MKT-01A campaign.window

沿用 schemaVersion=1。given 仅包含 startsAt、endsAt、publishedAt、queryAt（ISO-8601 UTC 绝对时刻，微秒精度）；when.action 为 campaign.window；then 仅包含 status（DRAFT/SCHEDULED/ACTIVE/ENDED）和 publishedRevision（布尔值）。夹具使用固定注册赠送 100 最小单位、scale=0。查询历史发布版本是否存在不等同该时刻活动允许执行；本阶段不产生积分奖励。

## MKT-01B1 campaign.lifecycle

给定 startsAt、endsAt、publishedAt、operations（action 为 pause/resume/end、at 为 UTC 微秒时刻）、queries（按序待查绝对时刻）。when.action 为 campaign.lifecycle，then.statuses 为相同长度的预期状态列表（DRAFT/SCHEDULED/ACTIVE/PAUSED/ENDED）。操作依输入顺序以固定测试授权主体执行，查询历史状态不产生变更。自然结束优先于暂停；恢复不改变窗口；无积分发放或事件受理。

## MKT-01B2 campaign.preview

给定 eventType（字符串或 null）、units（signed 64-bit 整数）、scale（整数）、startsAt/endsAt/at（UTC 微秒时刻），when.action 为 campaign.preview；then.problems 为按稳定顺序返回的配置问题码数组，then.proposedStatus 为拟发布状态或 null。夹具仅保存草稿后调用领域预览；断言版本和发布记录不变。未注册事件及授权由应用层测试单独验证。本阶段不模拟资格、预算、积分发放。

## MKT-01C2 campaign.persisted

schemaVersion=1。given.startsAt/endsAt 为活动窗口；given.steps 为 op(create/save/publish/pause/resume/end/read/preview)、actor、version、at、units（64-bit 整数，create/save 使用）。固定注册事件、scale=0；每步重新创建 SQLite 仓储及应用服务，使用该步 at 的固定可信时钟；测试策略 ops 全操作，reader 仅 READ/PREVIEW。then.results 与 steps 对应，成功写入 OK，失败为稳定错误码；read 返回 READ:version:status:revisionCount:operationCount，preview 返回 PREVIEW:拟状态 或 PREVIEW:逗号连接问题码。create 忽略 version（固定初始版本），read 忽略 version，非草稿操作忽略 units。测试执行器只用于跨语言语义复刻，不是 HTTP 或实际授权策略。

## MKT-02A1 event.validate

given 包含 source（测试认证上下文，不是业务 payload）、eventId、factDomain、factId、type、version（整数）、at/now（绝对时刻）、subject、beneficiary、account、attributes（对象，文本/布尔/signed 64-bit 整数）。when.action 为 event.validate；then.result 为 VALID:source:eventId:factDomain:factId:units 或稳定错误码。固定夹具授权 payment-service + account-1；注册 payment.confirmed v1，权威域 payments，units（整数）及 currency（文本）必需。此为验证协议的跨语言测试夹具，不是固定生产事件清单，不证明付款成功或实际奖励已受理。

## MKT-02A2 event.receive

given.steps 数组，每步 source（认证上下文）、message、fact、units（signed 64-bit 整数）、now（绝对微秒时刻）。固定 payment.confirmed v1，payments 域，固定发生时间 2026-12-25T00:00:00Z，subject/beneficiary/account，units 整数必需，夹具拒绝 untrusted 来源。when.action=event.receive，then.results 对应每步：RECEIVED/MESSAGE_REPLAY/FACT_REPLAY:原source:原message:原units:原receivedAt，或稳定错误码。每步重开 SQLite 并实际执行授权与收件；别名保存不改原始快照。此测试不产生资格、预算或奖励。

## MKT-02B campaign.match

given.campaigns 数组含 id、operations；publish 操作含 op、at、type、units（正 64-bit 整数）、start、end，夹具自动保存草稿后发布（scale=0）；pause/resume/end 含 op、at。given.event 含 type、occurredAt、receivedAt，夹具验证时刻等于首次收件时刻，其余身份固定。when.action=campaign.match；then.results 每个活动按稳定 ID 的 UTF-16 code unit 自然序返回 id:outcome:eventRevision（缺失用 -）:eventStatus:receiptStatus。MATCHED 仅时效与类型满足，不固化资格或发奖。所有时刻为绝对微秒。


## MKT-02C1 condition.evaluate

given 包含 condition（树）与 attributes（对象）；测试 schema 固定 payment.confirmed v1 / payments，units（signed 64-bit 整数）与 currency（文本）必需，first（布尔）可选。叶节点恰含 op（EQ/IN/BETWEEN）、attribute、operands（标量数组）；组合节点恰含 op（AND/OR）、children（非空条件数组）。EQ 一个同类型标量；IN 至少一个同类型标量；BETWEEN 两个有序整数端点（闭区间）。不做类型转换或脚本；根深度 1、最多 16 层、128 节点、每叶最多 128 个操作数。then.result 为 MATCHED、NOT_MATCHED 或稳定错误码（如 UNKNOWN_CONDITION_ATTRIBUTE、INVALID_CONDITION_OPERAND、MISSING_CONDITION_ATTRIBUTE）。完整验证所有分支；任何被引用但缺失的事实拒绝，即使其他 OR 分支已命中。未引用可选字段不要求存在。此动作为纯规则求值夹具，不是运营发布 API、外部事件认证或已持久化资格。


## MKT-02C2 campaign.rulePublication

given 恰含 schemaVersion（正整数）、registeredVersion（正整数）、condition（沿用 C1 结构），夹具固定 payment.confirmed / payments，units 必需整数、first 可选布尔；活动固定 100 最小单位、scale=0、有效窗口 [1970-01-01T00:00:00Z,1970-01-01T00:01:00Z)，固定授权 ops 与时钟。创建持久化草稿，执行预览、发布，然后重开真实 SQLite 检查配置、schema 和条件树完整一致；then.result 为 PUBLISHED:实际规则 schema 版本，或 预览问题码（逗号连接）:发布错误码，同时失败必须保持原活动版本和空发布历史。此场景不评价事件资格、奖励或真实外部事实。


## MKT-02C3 qualification.sequence

given.steps 是顺序操作，when.action=qualification.sequence。固定 payment.confirmed v1 / payments，units signed 64-bit 整数必需、first 布尔可选，发生时刻 1970-01-01T00:00:00Z，活动窗口延续 60s，固定奖励 100 最小单位、scale=0。publish 含 op、at、id、version（0 创建，否则当前聚合版本）、condition（C1 树）；先保存草稿再发布，输出 PUBLISHED:实际版本号。receive 含 op、at（验证与首次收件固定时钟）、source、message、fact、units、first（null 表示属性缺失）；测试授权拒绝 untrusted。每步重开真实 SQLite。then.results 按步骤返回发布、稳定 EventException code，或 disposition|按活动 ID 自然序逗号连接的 id@观察聚合版本/发生时发布版本:outcome[:reason]（无发生时版本以 - 表示；无活动仅保留 |）。使用原资格头及明细，不重新匹配重放，不发积分。夹具仅表达可信事实输入与资格，不代表真实付款、频次或发放。


## MKT-03A1 frequency.assess

given 恰含 period（ONCE/DAY/WEEK/MONTH/CAMPAIGN）、maximum（正 signed 64-bit 整数，ONCE=1）、zone（IANA 时区或 null 表示 UTC）、campaign、beneficiary、occurredAt（UTC 微秒绝对时刻）、history（数组，每项 campaign、beneficiary、fact、occurredAt、state）。夹具事实域 domain，候选 factId=candidate、固定受益人由 given 提供、账户仅为测试上下文。state=PENDING/UNKNOWN/SUCCEEDED/FAILED_FINAL，前三种占用计数，最后一种只代表已证明不能到账和不能再发的确定终止。仅统计同活动及同受益人在事件日/周/月或生命周期内的占用，周一为周首、月为自然月，迟到候选计入同周期先占用的其他事实。then.result 为 bucketStart:used:remaining:AVAILABLE 或 LIMIT_REACHED（完整格式末段为上述状态；全周期 bucket 为 -）、或稳定错误码。remaining 不小于 0；重复历史事实或候选已记录拒绝重算。本动作只执行纯领域计数，不创建资格占用、预算或积分交易。

## MKT-03A2 frequency.assessAll

- given 与 frequency.assess 相同，但以 policies 数组替代 period/maximum/zone；每项严格为 {period,maximum,zone}，maximum 是正 64 位整数，zone 为注册 IANA ID 或 null（UTC）。按活动/受益人共用历史，所有周期限制必须满足。
- then.results 为固定 ONCE/DAY/WEEK/MONTH/CAMPAIGN 顺序的 `PERIOD:used:remaining` 字符串数组（只返回配置项），then.available 为领域组合结果布尔值。独立 JSON 覆盖每日达限、每月达限和全部满足；配置持久化、版本结构约束与跨版本历史另由真实 SQLite Java 测试验证。此动作不占用次数。

## MKT-03B1 reward.calculate

given 恰含 policy、paid、accountScale。policy.kind=FIXED 时附 units（正 signed 64-bit 最小积分单位）、pointsScale；PROPORTIONAL 时附 currency（非空文本）、paymentScale、pointsScale、numerator/denominator（正 signed 64-bit 整数，整积分/整币种单位比率）、minimumPaidUnits（非负 signed 64-bit）、maximumRewardUnits（null 不限或正 signed 64-bit）。paid 为 null 或 {currency,scale,units}，units 为非负 signed 64-bit 最小币种单位。各 scale 0～18，accountScale 与 pointsScale 必须一致。固定奖励不依赖支付事实；比例要求 paid、币种及 scale 与 policy 精确一致。门槛包含等于；精确公式见 MKT-03B1；在最终最小积分单位向下取整后才应用上限，再检查最终 long 范围。

then.result 为 REWARD:units:scale、BELOW_MINIMUM:0:scale、ZERO_REWARD:0:scale 或稳定错误码（如 REWARD_OVERFLOW、PAYMENT_CURRENCY_MISMATCH、PAYMENT_SCALE_MISMATCH、REWARD_SCALE_MISMATCH、INVALID_REWARD_POLICY、INVALID_PAID_AMOUNT）。不从 then 生成实际值。纯数学场景，不代表可信付款认证、活动发布、实际核心交易或基础购买积分。

## MKT-03B2 campaign.rewardPublication

given 恰含 registered（模拟可信支付注册表是否注册）、unitsAttribute（paid 或 base）、paid（signed 64-bit 最小金额单位）、currency（文本）、scale（signed 64-bit 整数）。夹具 payment.confirmed v1 / payments，paid、base、scale 为必需 INTEGER，currency 为必需 TEXT；可信支付绑定固定 paid/currency/scale，比例固定 5/2 整积分/整 CNY、支付 scale=2、积分 scale=2、门槛 100、无上限。保存草稿并真实预览/发布/重开 SQLite；固定夹具 base=999999，不用于赠送金额。then.result 为 REWARD:units:scale 等 B1 结果、发布预览码:错误码（失败保持版本 1 及无发布历史），或实际支付校验错误码。该夹具不产生核心交易或占用；生产付款真实性由外部权威系统和既有授权/事件验证边界承担。DEC-57：首次发布后不得互换固定和比例奖励类型，同类型数值调整及旧版本不变由 Java 场景测试验证。

## MKT-03C1 reward.terms

given 恰含 nature、source（domain/type/reference）、purposes（null 不限或非空用途数组）、fixedExpiry（null 或 UTC 微秒绝对时刻）、relativeDays（null 或正整数，明确每日至 24 小时的时长）、occurredAt、receivedAt（UTC 微秒绝对时刻，收到不早于发生）、units（非负 signed 64-bit 最小积分单位）、scale（0～18）。固定与相对截止不能同时指定，两者 null 表示永久。then.result 为 nature|domain:type:reference|units:scale|IMMEDIATE|expiresAt 或 PERMANENT|用途排序逗号连接或 ANY（完整格式使用竖线分隔），NO_REWARD 或稳定错误码。该夹具只产出核心公开 GrantItem 数据，不调用 GrantService，不表示已发布/占用/到账；Java 测试另验证原意图延迟处理的截止不变与过期拒绝。

## MKT-03C2 reward.select

given.candidates 为已符合资格且同一事实/受益人的候选数组；每项恰含 campaign（稳定活动 ID 非空文本）、group（null 显式叠加或非空互斥组文本）、priority（signed 32-bit 整数）。夹具固定 fact=payments/fact 与 beneficiary=beneficiary。then.selected 为所选活动 ID 数组：每组最大优先级胜、同优先级 ID 自然序（UTF-16 code unit）升序胜；不同组和显式叠加独立；结果按 ID 升序。Java 测试另验证混合事实/受益人和重复活动拒绝。不判定资格、不占用预算、不生成实际交易。


## MKT-03D2 reward.plan

使用真实 SQLite 活动发布、可信事件首次受理资格、重开历史，再进行纯候选计划。夹具固定 payment.confirmed v1 / payments，paid、currency、scale、first 为必需属性；支付 CNY scale=2，目标积分 scale=2；活动时间 2026-12-25T00:00:00Z 起 120 秒、事件 +10s、首收 +20s。given 恰含 paid（整数最小金额单位）、first（布尔）、campaigns、occupied、edit。
- campaigns 每项 id、fixed（最小积分单位或 null）、ratio（每整币种单位整积分比例分子，分母固定 2，或 null）、minimum、cap（可空）、firstOnly、once、group（null 显式叠加）、priority、relativeDays（可空）、fixedExpiry（可空）。性质 gift、来源 marketing/campaign/id、限定 video；先发布，再首次受理。比例实付绑定为受信任注册映射，不读取购买基础积分。
- occupied 每项 id、state；同 beneficiary 的既往独立事实，发生 +1s；纯历史夹具而非真实占用。edit 为 null 或 {id,units}，在首收后 +25s 编辑固定数量并发布；计划读取原资格记录中的发生时发布版本。
- then.result 为所选活动按 ID 排序、逗号连接的 id@revision:units:scale:expiry:sourceReference:purposes，expiry 为绝对截止或 PERMANENT；用途按自然序以 + 连接，空字符串表示无奖励，或稳定错误码。先已有时效/条件资格、频控、精确计算和正量筛选，再互斥选择及胜者期限固化；不返回候补，不写计划、预算、次数、核心交易。非法/到期胜者拒绝此次纯计算；MKT-04 负责真实原子计划和逐项状态。


## MKT-04A1 budget.assess

given 恰含 maximum（非负 signed 64-bit 最小积分单位或 null 表示不限）、scale（0～18）、requested（正 signed 64-bit 最小积分单位）、history（数组，每项 units 正整数、state 为 PENDING/UNKNOWN/SUCCEEDED/FAILED_FINAL）。夹具全部历史属于同一活动，不区分活动版本及受益人；同一奖励只出现一次。前三种占用计入，FAILED_FINAL 代表可信的确认未到账且不再提交，排除但仍校验数量与单位。then.result 为 used:remaining:AVAILABLE 或 used:remaining:BUDGET_INSUFFICIENT（remaining 是请求前余额，null 用 UNLIMITED 表示），或稳定错误码（如 BUDGET_OVERFLOW、BUDGET_BELOW_OCCUPIED、INVALID_BUDGET）。无上限仍检查累计及加入请求的 signed long 溢出；有限预算先减后比较。只做纯预算数学，不产生实际占用/释放、预算配置发布或核心发放。


## MKT-04A2 campaign.budgetPublication

given.budgets 为按顺序保存、尝试发布的预算上限数组，每项 null 表示不限或 signed 64-bit 整数（负值保留草稿但不可发布）。夹具固定 registration.completed、scale=2、100 最小单位固定奖励；每步使用真实 SQLite、同一活动稳定 ID、独立重开，时钟按秒递增。then.results 为 PUBLISHED:revision 或预览错误码:发布错误码（负值 INVALID_BUDGET:INVALID_CONFIG）；then.history 为最终已发布版本预算的十进制字符串，null 用 UNLIMITED 表示，保留 0 与 Long.MAX_VALUE。失败保持草稿版本且不产生发布版本，无实际占用、释放或核心交易；实际历史预算下调及跨版本累计由 B 阶段写事务验证。


## MKT-04B1 reward.intake

given 为 budget（null 不限或非负 signed 64-bit 最小单位）、once（布尔）、events（数组，每项 message、fact、beneficiary、account）。固定 registration.completed v1 / registration、固定奖励 100、scale=0、永久、显式叠加，同一活动 a，时钟固定 Epoch，活动有效期 60 秒。每条事件使用重新打开 SQLite 的可信首次奖励受理入口。then.results 按步骤为 RECEIVED / MESSAGE_REPLAY / FACT_REPLAY + 冒号 + 所选活动 id:state（逗号连接，无选择为空）。PENDING 同时占用预算和次数，BUDGET_INSUFFICIENT 不占用但保存原拒绝；重放不重算。真实 SQLite 并发、故障回滚及版本下调由 Java 集成测试补充；不调用真实积分发放。


## MKT-04B2 reward.concurrentIntake

沿用 reward.intake 的 given（budget、once、events），2～16 个事件以独立 SQLite 仓储/连接并发提交，使用统一启动闩锁及固定可信时钟。then.results 是同格式结果的无序多重集（保留重复项，不要求线程完成顺序或具体赢家）；then.occupiedUnits、then.pendingCount 是所有请求结束后实际 SQLite PENDING 选择的最小单位总额及行数。固定奖励 100、scale=0；场景覆盖预算最后一份、同受益人不同账户 ONCE、同事实双层消息/事实重放。仅用于正确性回归，不是并发性能测试；不实际发放或释放积分。

## MKT-04C reward.outcome

沿用 reward.intake 的 budget、once、固定夹具和结果格式，以 steps 代替 events。每步为同样的事件对象，或 {fact,outcome}（固定事实域 registration、活动 a）。outcome 为 UNKNOWN、SUCCEEDED、CONFIRMED_TERMINATED_UNGRANTED，表示测试夹具已取得可信结论，不模拟核心调用或验证外部证据。每步重开真实 SQLite；结论返回状态名（最后一种映射 FAILED_FINAL）或稳定错误码 REWARD_SELECTION_NOT_FOUND / REWARD_OUTCOME_CONFLICT。受理重放返回原选择及当前持久化状态，不重新匹配；空计划和 BUDGET_INSUFFICIENT 不复活。新事实实际检验释放后的频控/预算，未知/成功仍占用。此不是业务开放 API、任意释放权限或核心发放恢复实现。

## MKT-05A reward.fulfill

given.budget 为 null 或非负整数，given.steps 为按序操作。夹具固定 registration.completed v1、活动 a、固定 100 最小单位、scale=0、永久；营销与积分核心使用独立真实 SQLite。每步重开仓储及 core；open 含 account（正式开户，测试 owner=account），receive 含 message、fact、account（固定事实域 registration、受益人=account）；fulfill 含 fact（只按已持久化选择执行活动 a），balance 含 account。then.results 依次为 OPEN、受理 disposition:选择状态、GRANT:account:units、BALANCE:units:核心批次数量或稳定业务错误码。重复成功必与原核心回执结构一致。未开户/预算不足不伪造成功，UNKNOWN 不在 A 盲重试。实际核心调用及回执验证，不是外部授权接口。

## MKT-05B1 reward.fulfill 恢复步骤

沿用 MKT-05A 的同一夹具、真实独立 SQLite 与 then.results。新增 claim（含 fact，仅营销领取并提交 UNKNOWN，返回 CLAIMED，模拟进程在核心提交前停止）、coreCommit（含 fact，领取后使用冻结原请求真实调用 core 但不写营销 completion，返回 CORE_COMMITTED，测试夹具模拟回写中断）、recover（含 fact，调用正式恢复入口，GRANT:account:units 或稳定错误码）。重开真实 SQLite 后先查原请求，存在复用真实回执，否则仅重放原请求；与之前 coreCommit/fulfill 返回的回执完全相等，实际余额及批次数量验证不重复。未开户错误保持 UNKNOWN；过期/冲突及并发由 Java 测试补充。claim/coreCommit 只用于故障测试夹具，不是生产 API；终止证明及自动释放不属于 B1。

## MKT-05B2 reward.fulfill 安全过期终止

沿用 MKT-05A/B1 夹具。given 可选 expirySeconds（Epoch 起绝对截止秒，未指定为永久），步骤可选 atSeconds 作为该步可信营销及核心时钟（默认 Epoch）。新增 terminate（含 fact，由真实终止入口执行），then.results 返回 FAILED_FINAL、SUCCEEDED 或稳定错误码 REWARD_NOT_EXPIRED / REWARD_EXECUTION_IN_PROGRESS / REWARD_TERMINATION_UNPROVEN 等。未领取或已返回失败且可证明无活跃执行时先持久封闭后续提交，再查询真实 core，确认未发才释放；claim 夹具留下活跃执行证明不得终止。通过重开、原状态、原请求与真实核心余额/批次核对，不以任意时间超时或空查询作为终止证据。

## MKT-05C reward.business

given.profile 为 registration/recharge/invitation（三个明确测试夹具，不是生产统一配置），given.steps 为顺序操作。T=2026-12-25T00:00:00Z、固定积分 scale=2，步骤可选 at（T 后秒数），默认上一时点 +1s，不允许时钟回退；事件发生固定 T。每步重开独立真实营销和核心 SQLite。open 含 account、beneficiary；receive 含 message、fact、account、beneficiary、可选 source（默认 profile，错误来源拒绝），充值另含 paid 最小单位/currency/first，邀请另含 invitation/role。base 含 fact、account、units，夹具独立购买域 caller/source 发放而非营销；fulfill/recover 含 fact；balance/audit 含 account；eligible 含 account、purpose。then.results 按序返回 OPEN、disposition:EMPTY 或 disposition:state:units、BASE:units、GRANT:account:units:原绝对截止或 PERMANENT、BALANCE:units:批次数量、ELIGIBLE:units、AUDIT:status:核心交易数，或稳定业务错误码。真实回执与冻结原请求精确相等，同事实回执完全相同。各 profile 的具体活动条款与证据见 MKT-05 验收。邀请两个不同事实仅表示上游可信受益人输入，不替代邀请关系认证。


## MKT-06A reward.fulfill 可信纠错

沿用 MKT-05A/B 的真实独立 SQLite、固定活动 a 和 registration 夹具。correct 步骤含 message、correction（独立纠错事实 ID）、fact（原 registration 事实）、account（原受益人=账户），可选 source（默认 trusted）；使用专用 v1 纠错事件，不经过普通奖励受理，结果为 RECEIVED / MESSAGE_REPLAY / FACT_REPLAY 或稳定错误码。reconcileCorrection 含 fact，由真实纠错核查入口执行，返回 FAILED_FINAL / SUCCEEDED / BUDGET_INSUFFICIENT 或稳定错误码（如 REWARD_EXECUTION_IN_PROGRESS、REWARD_TERMINATION_UNPROVEN）。早到纠错命中的计划保存 FAILED_FINAL；持久纠错后的原非成功计划 fulfill/recover 返回 REWARD_CORRECTED，不再提交。确认未发才释放预算/次数，仍可能迟到的原执行保留占用；查到核心成功只保存原成功链接，本批不撤销。通过实际余额、核心批次数、原选择重放及新事实验证。


## MKT-06B1 reward.fulfill 全额原批次撤销

沿用 MKT-05/MKT-06A 的真实 SQLite 夹具、统一活动 a。consume 步骤含 message、fact、account、units（正整数最小单位），使用独立 usage caller 消费；返回 CONSUMED。revokeFull 含 fact，调用已保存可信纠错对应的原发放撤销入口；返回 REVOKED:原数量 或 WAIT_COORDINATION:原数量:该次真正可撤数量，或稳定错误码（如 CORRECTION_NOT_FOUND、REWARD_NOT_GRANTED）。不足不自动撤销任何份额，真实核心余额/批次、原发放状态及预算继续计入；Java 另核查原批次数量分量、写回故障恢复及 ONCE 频控。不接受部分授权，本批没有补偿或退款自动化。


## MKT-06B2 reward.fulfill 授权部分撤销

沿用真实独立 SQLite、活动 a、注册事实与 100 最小单位奖励。authorizePartial 步骤含 message、authorization（独立授权事实 ID）、fact（原注册事实）、account、units（正整数最小单位），可选 source（默认 operator），固定 scale=0、授权主体 operator-1 与非空 reason；返回收件 disposition 或稳定错误码。revokePartial 含 authorization，执行确切已批准数量，返回 PARTIAL:units 或核心/营销错误码；重复同授权不得重复扣回。responsibility 含 fact，返回 RESPONSIBILITY:original:confirmedRevoked:remaining，营销已确认累计，不等于可撤余额。通过真实核心余额、扣回不足、不重复、责任数和数据库重开验证；Java 另核查多个授权并发、回执丢写恢复及非可信/错误关联拒绝。未实现自动补偿、审批流程、核心跨域异常对账。


## MKT-06C reward.fulfill 只读对账

沿用独立真实营销/Core SQLite 与活动 a。audit 含原 fact，调用真实只读对账入口，then.results 格式 AUDIT:status:grantVerified:marketingRevoked:coreRevoked（最小单位数量，无可观察值用 -；grantVerified 是原发放链接和真实原请求验证，不是剩余余额）。MATCHED 表示记录一致，不表示责任已经结清；WAITING 表示尚待原事实、冻结计划或执行确认；ANOMALY 表示发现跨域或关联差异。早到纠错、未发终止、真实全额撤销和重复查询为独立 JSON，Java 核查部分撤销、缺失/矛盾回执、核心提交未写回、提前纠错错误账户、外部原批次撤销及历史版本。查询不得补发、撤销或修复。结果不是跨库原子快照。

## MKT-07A reward.fulfill 活动级汇总

沿用真实独立营销/Core SQLite、固定活动 a。summary 步骤无需参数，使用既有 READ 授权查询最新已提交发布版本及所有历史选择。then.results 为 SUMMARY:occupied:succeeded:remaining:pendingCount:unknownCount:succeededCount:failedFinalCount:budgetInsufficientCount，其中最小单位精确整数，剩余不限为 null。成功撤销仍计入占用与历史成功，未知保留占用；明确终止未到账才释放，拒绝不占用；状态计数仅包括选择记录，不包括所有资格候选。MKT-07A-01 验证真实核心发放/未知/预算拒绝/撤销/重放/余额独立；Java 补充跨活动、跨发布、终止释放、授权与空活动。查询不写记录、不调用 core，与单笔对账的证明范围不同。

## RCH-01A recharge.orderLifecycle

given 恰含 currency、moneyUnits、moneyScale、pointUnits、pointScale、steps。夹具固定部署币种 CNY/2、套餐 p、受益人 user/u、账户 a、可信时钟 Epoch 起绝对秒、有效期 1800 秒；数量为精确整数（正 signed 64-bit 最小单位，scale 0～18）。steps 支持 order（id、at）、revise（moneyUnits、pointUnits）、disable、inspect（id）、status（id、at）、cancel（id、at），其余字段拒绝。then.results 首项为 PACKAGE_CREATED 或稳定业务错误码；有效套餐的后续步骤分别返回 ORDER:金额最小单位:积分最小单位、REVISED、DISABLED、SNAPSHOT:金额最小单位:积分最小单位:截止 epoch 秒、WAITING/EXPIRED/CANCELLED、CANCELLED:首次取消 epoch 秒、或稳定错误码。无效套餐夹具 steps 为空。旧订单以原快照查询；纯领域动作，不调用 SQLite、账户授权、支付或核心发放，后续阶段使用实际应用入口测试。

## RCH-01B recharge.persistedOrder

给定 steps 数组，每步使用独立 SQLite 实例重开数据库，可信时钟 at 为 Epoch 后绝对秒；部署固定 CNY/2、积分 scale=0、有效期 1800 秒、管理 caller=ops、创建 caller=app、套餐 p、受益人 user/u。支持 package/revise（key,money,points）、disable（key）、create（key,order,account）、cancel/read（order），均含 op,at；严格校验字段。then.results：PACKAGE:金额最小单位:积分最小单位；ENABLED:false；订单操作返回 order:金额最小单位:积分最小单位:原截止 epoch 秒:观察状态:首次取消 epoch 秒或 -；拒绝返回稳定业务错误码。重放保留整个创建快照和当前取消事实；管理重放返回原操作结果不重施。主要验证独立充值存储。RCH-01C 后夹具在独立 core SQLite 显式开立 user/u 的 a 账户、注入可信测试授权以通过正式入口；原步骤及预期不变。未实现真实认证或支付。

## RCH-01C recharge.accountGate

独立充值库与 core SQLite 分开，每步重开真实仓储，at 是 Epoch 后绝对秒；固定可信时钟、CNY/2、100 元/1000 积分、期限 1800 秒，受益人 user/u；可信测试权限策略只允许 ops 管理、app 操作该受益人的订单，可用 permission 步骤切换 order 权限。given.steps：package（op,at）、open（account,ownerType,ownerId,scale）、transition（account,action,revision）、permission（allowed 布尔）、create（key,order,account），均含 op,at。then.results 为 PACKAGE、OPEN、真实核心状态、PERMISSION:true/false、order:account:积分最小单位:观察状态:原截止 epoch 秒，或稳定充值错误码。实际调用公开 AccountService 查询、显式开户和状态变更（后两者只为测试夹具）；不发积分，不修改核心数据表，不模拟真实认证。新订单验证 ACTIVE、owner 类型及 ID、scale；授权先于查重，重放不以当前账户、套餐改变原合同。

## RCH-02 recharge.persistedOrder 可信支付事实

沿用 RCH-01B/C 的独立充值/core SQLite、显式开户、可信测试权限、每步重开仓储和 at 绝对秒。新增 payment（op,at,source,message,payment,order,currency,money,scale,occurred），source=trusted 为夹具唯一授权来源；money 是正 long 最小单位，scale 为显式整数，occurred 为真实支付发生 epoch 秒，不等同 at。返回 paymentId:outcome:first:首收 epoch 秒 或稳定错误码；outcome 为 ACCEPTED/UNKNOWN_ORDER/AMOUNT_MISMATCH/OUTSIDE_WINDOW/SECOND_PAYMENT，first 为布尔。重复消息或事实返回原首收结果；read/cancel 观察状态增加 PAID 并保留原取消秒，已付款取消拒绝。balance（op,at,account）使用真实核心公开 GrantService.balance，结果 BALANCE:units。JSON RCH-02-01～03 分别验证合法付款、两级去重、异常、迟到和首充不重排；Java 补并发/回滚/跨账户首充和跨来源身份。没有实际支付、积分发放或营销履约。

## RCH-03 recharge.persistedOrder 购买积分履约

沿用 RCH-02 真实独立充值/core SQLite、每步重开仓储、固定时钟及付款夹具。新增 purchase/fulfill/recover（op,at,payment），payment 为权威支付事实 ID；purchase 返回 state:积分最小单位（PENDING/UNKNOWN/SUCCEEDED），fulfill/recover 返回 GRANT:account:units:nature:source.domain:source.reference:PERMANENT 或 EXPIRING，或稳定错误码。新增 transition（op,at,action,revision），固定目标 a，调用实际核心 AccountService 状态变更，仅测试夹具，返回 ACTIVE/RESTRICTED/CLOSED；balance 继续通过实际核心公开读取。支付被确认时冻结购买计划，核心实际发放之前余额为 0；重复、恢复、套餐修改不影响原请求。JSON RCH-03-01～03 验证正常购买、受限恢复、关闭/异常；Java 验证实际回执完全一致、并发、故障回写、升级及冲突。未引入真实支付或营销赠送。

## RCH-04 recharge.marketing

独立充值/营销/core SQLite，每步重开真实仓储，可信时钟 at 为 Epoch 后绝对秒；夹具明确开户 a（user/u，积分 scale=0），原固定套餐 10000 CNY/2 与 1000 积分并创建 o1。given.steps 支持 campaign（op,at=0,firstOnly,budget,end；2 积分/元、30 天赠送有效期、预算 long 最小单位、截止绝对秒，活动 bonus）；payment（op,at,message,payment,occurred；真实模拟成功事实固定原实付金额）；marketing（op,at,payment,allowed；调用正式桥接，allowed 是测试授权故障开关）；purchase/gift/recoverGift（op,at,payment；实际公开核心发放与恢复）；transition（op,at,action,revision；实际核心账户状态操作）；balance（op,at）。then.results 顺序为 PUBLISHED、支付 outcome:first、营销 disposition:state:units 或 disposition:EMPTY、PURCHASE:units、GIFT:units、BALANCE:units:真实资产批次数、状态变更 action 或稳定异常码。JSON RCH-04-01～04 验证独立发放/重放、预算不足、受限恢复及首次受理窗口；Java 验证真实原回执、期限、并发首充、跨 owner 类型、异常及写入故障。固定测试配置非产品定价或统一营销策略。

## RCH-05A recharge.marketing 可信退款与正向阻断

沿用 RCH-04 三独立真实 SQLite 及每步重开夹具。新增 refund（op,at,source,message,refund,payment,currency,money,scale,occurred），money 是正 long 最小币种单位，scale 显式整数，occurred 为 Epoch 后绝对秒；source=trusted 为唯一模拟授权。refundStatus（op,at,refund）只读当前匹配结果。返回 outcome:首次收件 epoch 秒（WAITING_PAYMENT/MATCHED/AMOUNT_MISMATCH/ORIGINAL_PAYMENT_NOT_ACCEPTED/OUTSIDE_WINDOW/SECOND_REFUND）或稳定错误码。已匹配退款后新的 purchase/marketing 返回 PAYMENT_REFUNDED，已有未成功 gift/recoverGift 返回 REWARD_CORRECTED；已经成功的核心回执可原样读取，退款不撤销资产。独立 JSON RCH-05A-01～04 覆盖已受理赠送封闭、早到匹配、非可信/部分退款、原到账保留；Java 补双层幂等、首充、跨活动、实际领取/退款竞争、迟到回执和旧授权。空回执非最终未发证明，05B/05C 负责撤销与异常恢复。

## RCH-05B recharge.marketing 原批次撤销

沿用 RCH-04/05A 三独立 SQLite 夹具及每步重开。新增 reversePurchase（op,at,refund）调用真实购买撤销，结果 PURCHASE_REVERSAL:state:remainingResponsibility:shortage；reverseMarketing（op,at,refund）调用真实营销纠错，结果 GIFT_REVERSAL:按活动 ID 排序逗号连接的 campaign:state:remainingResponsibility:shortage，未有成功赠送责任观察值为 -。state 为 REVOKED/NOT_GRANTED/WAIT_EXECUTION/WAIT_COORDINATION；shortage 为 - 或 原批次可撤:已消费:冻结:过期:已撤 最小单位精确整数，来源为实际核心原子不足拒绝。consume（op,at,units）使用独立 usage caller 真实消费，返回 CONSUMED。场景 RCH-05B-01～04 验证整批撤销、重放、购买不足而赠送独立、未领证明、赠送过期责任；Java 补消费/冻结/过期原批次、多个活动、后续购买、并发、旧 UNKNOWN/迟到提交、明确营销部分授权保持独立。退款事实不表示责任清零；跨库故障恢复与只读对账 RCH-05C。

## RCH-05C recharge.marketing 退款恢复与只读对账

沿用三独立真实 SQLite、每步重开。resumeRefundFence（op,at,refund）只对已持久 MATCHED 退款幂等恢复营销事实屏障及独立确认，返回 FENCE:MATCHED 或稳定错误码；auditRefund（op,at,payment）单笔只读对账，返回 AUDIT:status:responsibilitySettled:fenceAcknowledged:marketingFenced，三个布尔量独立，status 为 MATCHED/WAITING/ANOMALY。MATCHED 不表示不足责任清零。RCH-05C-01～03 覆盖完成前后重复只读、原批次不足一致但未结清、早到退款之后恢复屏障与证明未发。Java 额外以 SQL trigger 制造各独立库写失败、核心成功但回写丢失并重开、孤立屏障及异常/错回执，不把对账作为修复命令。报告不是跨库全局快照。

## RCH-06 recharge.marketing 整体组合验收

沿用实际三独立库及原夹具。新增测试动作 ledgerAudit（op,at），调用核心 LedgerService.audit 和账本 page，返回 LEDGER:status:grantCount:consumeCount:revokeCount（PASS/FAIL/INCOMPLETE、真实交易计数；夹具限定单页，超出拒绝）。RCH-06-01/02 分别真实双撤回与消费后不足、账本独立核对和重复操作；Java 另比对原 grant/batch/revoke receipt、历史余额及分量、冻结赠送不足、后续充值和首充不恢复。不是生产 API，未改变 schemaVersion。

## REF-01A referral.registration 注册事实和直接邀请关系

given 恰含 fact、receivedAt、inviterAtAcceptance（原可信邀请人注册事实或 null）、resolve（按序原 inviter 事实或 null 数组）。每个事实对象恰含 registrationId、ownerType、ownerId、account、scale（0～18）、occurredAt（UTC 微秒时刻）、inviterType、inviterId（两者同时 null 或非空文本）；receivedAt 为 UTC 微秒时刻且不早于原发生时刻。本阶段夹具已提供权威事实，不验证来源权限或真实账户。then.results 为接受及每次 resolve 的顺序 outcome:inviterRegistrationId 或 -:首次接收 epoch 秒，或 resolve 的稳定错误码；outcome=UNINVITED/WAIT_INVITER/BOUND/SELF_INVITE/INVITER_NOT_EARLIER。场景使用整秒时刻，Java 另验证微秒精度。原 fact/receivedAt 在任何成功解析后必须完全不变，错误证明不替换结果。无实际 SQLite/注册去重/营销发放，REF-01B 再验证应用及持久化。

## REF-01B referral.persistedRegistration 独立注册库

given 恰含 steps 数组，每步重开同一独立 referral SQLite，固定时钟 at 为 ISO UTC 时刻。register（op,at,source,message,fact），fact 沿用 REF-01A；仅 trusted/other 为测试授权来源，模拟内部可信适配器，不模拟真实账号注册。resolve/read（op,at,registration）按持久权威注册 ID 核对/读取；resolve 不接受替代 proof。then.results 为 outcome:registrationId:原 inviterRegistrationId 或 -:首次接收 epoch 秒，或稳定错误码（REGISTRATION_FORBIDDEN、REGISTRATION_NOT_FOUND、IDEMPOTENCY_CONFLICT、OWNER_ALREADY_REGISTERED 等）。重复消息及原事实返回当前持久关系，原注册/首次接收不变，晚到证据不经显式 resolve 不改变待核对关系。REF-01B-01～03 验证可信来源及两级幂等、owner 类型+ID、乱序重开、无效关系；Java 单独验证微秒、完整 payload 冲突、事务故障、双实例并发和直接关系。没有开户、首充资格、积分或营销调用。

## REF-02A referral.persistedRegistration 注册资格

复用 REF-01B 真实独立 SQLite 和每步重开夹具。新增 qualify/findQualification（op,at,registration）：显式受理/只读查询原受邀 registrationId。未知注册返回 REGISTRATION_NOT_FOUND；已存在但无正向资格为 NO_QUALIFICATION（关系状态用 read 独立观察）；仅 BOUND 可 qualify 并持久化一次。find 不触发 resolve 或 qualify。正向结果为 QUALIFIED|registrationId|inviter 角色观察|invitee 角色观察。每个角色观察为 factDomain|factId|beneficiaryRegistrationId|ownerType|ownerId|account|scale|原受邀 occurredAt（Instant.toString UTC）；factDomain 固定 referral.registration，factId 分别 INVITER:原受邀 registrationId 和 INVITEE:原受邀 registrationId，ID 不作 trim/拆分，两个角色只映射各自原注册事实。观察字符串仅测试格式，生产角色保留结构化字段。REF-02A-01～04 验证原时间/重放、乱序、无效/非可信、多受邀和直接链；Java 验证微秒、SQLite 原子失败、双实例竞争、显式 resolve 与 qualify 竞争、旧库拓展。无首充、营销、积分账户验证或发放。

## REF-02B referral.firstRecharge

真实独立 referral/recharge/core SQLite，每步重开。given.steps：package（op,at）、order（op,at,order,ownerType,ownerId,account；夹具通过真实 AccountService 开户及 RechargeService 下单，固定 CNY 10000/2、1000 积分/0）、pay/refund（op,at,payment,occurred；pay 另有 order），调用真实可信回执服务，退款测试 fence 为无操作，非真实营销屏障；register（op,at,fact，沿 REF-01A）、resolve（op,at,registration）、qualify/find（op,at,payment）。at 与 occurred 为 UTC ISO 时刻。then.results：PACKAGE、ORDER:id、支付 outcome:first、退款/注册 outcome、资格 outcome 或 NONE/错误码；正向为 QUALIFIED|paymentId|occurredAt|currency|units|scale|referral.first-recharge|INVITER:paymentId|原 inviter account|INVITEE:paymentId|原 invitee account。find 只读历史观察，不代表当前允许正向履约；qualify 在实际已 MATCHED 退款时返回 REFUNDED。无购买履约、营销或实际货币交易。REF-02B-01～03 覆盖真实首充/跨账户第二笔、早到显式匹配、退款历史和新正向阻断；Java 补错误金额/owner、严格时间、独立注册资格、退款先于资格。跨库竞态/回滚和阶段整体验收留 REF-02C；真实营销 fence 留 REF-04。

## REF-02C 资格整体验收

复用 referral.firstRecharge，无新增 action 或生产契约。REF-02C-01 先收退款并由付款匹配、资格拒绝且后续非首充；REF-02C-02 自邀终态保持、不以第二笔替代。Java 注入真实 SQLite INSERT/UPDATE trigger、事务尾部异常、双实例并发、显式关系解析竞争、退款 fence 抛错与快照间隙、旧库添加表、原微秒和不透明事实身份。快照间隙仅为历史观察，禁止拿 QUALIFIED 作为当前营销授权，后续真实 fence 留 REF-04。


## REF-03A referral.firstRecharge 可信双角色营销受理

四个独立 SQLite（REF/RCH/CORE/MKT），实际服务、每步重开。新增 openReward（op,at,account,ownerType,ownerId,scale；显式真实核心开户夹具，返回 OPEN:account），qualifyRegistration（op,at,registration；QUALIFIED_REGISTRATION/NO_QUALIFICATION），receiveRegistration（op,at,registration,role）及 receiveFirstRecharge（op,at,payment,role）；role=INVITER/INVITEE。调用正式 ReferralMarketingBridge 及 PersistentRewardIntake，营销库无活动配置。返回 RECEIVED|factDomain|factId|beneficiaryId|accountId|occurredAt|role|pointScale|paid 或 -|selectionCount，或稳定业务错误码。REF-03A-01/02 验证双侧不同精度账户、单侧缺失后恢复、原发生时刻、注册和首充相同 ID 隔离、已匹配退款后新首充拒绝及注册独立。Java 补 owner/scale 错误、受限/关闭、可信 envelope 篡改、原付款 binding、无资格拒绝、零余额及幂等。没有实际发放；退款夹具仍不构成真实营销 fence（REF-04）。


## REF-03B referral.firstRecharge 真实活动与履约

延续四独立 SQLite，新增 campaign（op,at,id,trigger,role,scale,kind,units,budget,end,min）。trigger=registration/first-recharge，kind=fixed/proportional；units 为固定积分最小单位或比例分子（分母固定 1，CNY/2），budget 为积分最小单位，end 为 epoch 秒，min 为支付最小单位门槛（固定奖励必须 0）；at 为发布时刻，活动从 epoch 开始，真实角色条件，30 日有效期从原事实发生开始，测试配置仅注册固定、首充固定/比例。返回 PUBLISHED:id。fulfillReward（op,at,trigger,role,id,campaign）按原 factDomain 及 role:id 交给真实营销持久履约和核心 GrantService，返回 GRANTED|accountId|原批次units|scale|expiry；重复使用相同原回执。rewardBalance（op,at,account）读取真实核心 BALANCE|units|scale|assetCount。沿用 A 的 receive 动作；selectionCount 仅表示实际选择记录数（可含预算不足），不是履约数量。REF-03B-01/02 验证四笔到账、单位与原期限、购买账户隔离、重放、无活动、首充门槛与截止。Java 补状态/原回执/预算/频控/禁止注册比例/首充固定与后发布活动不追溯。未启用退款 fence 或撤销。


## REF-03C referral.firstRecharge 独立履约故障及恢复

沿用四独立 SQLite。transitionReward（op,at,account,action,revision）调用真实 AccountService.transition，返回 ACCOUNT:after:revision 或稳定业务错误码；action=RESTRICT/RESTORE/CLOSE，revision 为预期账户版本。recoverReward 与 fulfillReward 字段及结果一致，调用真实 PersistentRewardFulfillment.recover，不允许领取 PENDING。rewardStatus（op,at,trigger,role,id,campaign）只读营销 auditSnapshot 与独立核心原 request 查找，核对 completion grantId/batchId 和实际回执一致；返回 NO_SELECTION 或 STATE|原 Selection.State|LINKED/NO_LINK|CORE_OBSERVED/CORE_NOT_OBSERVED。CORE_NOT_OBSERVED 仅是当前观察，非未发证明；不是全局跨库快照。REF-03C-01/02 验证限制/恢复和关闭、不误领 PENDING/UNKNOWN、另一侧实际到账不重复、原账户不替换。Java 补真实 SQLite fault、接收/核心 append 回滚、核心完成后营销回写失败、并发接收/领取/恢复、原活动版本与互斥、晚开户及币种/精度错误。没有退款持久屏障或撤销。


## REF-04A referral.firstRecharge 三事实退款屏障

真实四独立 SQLite；新增 refundFenced（op,at,payment,occurred），按原固定 CNY 10000/2 可信全额退款事实，通过真实 RechargeRefundService 注入 ReferralRefundFence，返回实际退款 outcome；退款 ID 为 r-原 paymentId。既有 refund 动作仍为旧无操作 fence 夹具，不能替代新动作。resumeRefundFence（op,at,payment）显式重放原匹配退款并补齐真实 fence 与 recharge ack，返回 outcome 或稳定错误码；refundFenceState（op,at,payment）独立查询退款、充值 ack 及三个实际营销 fence，返回 FENCE|outcome|ack|paymentFence|inviterFence|inviteeFence，布尔小写；旧 ack 不证明三屏障，状态亦非全局原子快照或责任结清证明。沿用 fulfill/recover/receive 动作，匹配正常后已有未完成计划阻断、新受理拒绝，原成功回执保留；注册计划不受影响。REF-04A-01/02 正常和早到；Java 补旧验证/在途领取竞争、sqlite 触发器局部 fence 与 ack 失败、旧 ack、非可信/异常退款及不同原 ID 隔离。无真实撤销，空核心查询非未发证明。


## REF-04B referral.firstRecharge 原角色奖励纠错

延续真实四独立 SQLite。reverseReferralReward（op,at,payment,role）通过可信 refundId=r-payment 调用 ReferralRefundReversal.reverse；不指定活动或目标账户、批次/金额，按原选择确定；返回按 campaignId 的 campaign|state|remainingUnits（无责任对象用 '-'），多个以逗号连接；空选择返回 NO_SELECTION（非全局无责任证明）。state=NOT_GRANTED/WAIT_EXECUTION/WAIT_COORDINATION/REVOKED。consumeReward（op,at,account,units,scale）夹具用真实核心消费，返回 CONSUMED|units|scale。REF-04B-01 原一侧已授予另一侧未领、双注册保留、重复撤销；REF-04B-02 原一侧消费导致全额责任保留，后有其他积分也不能跨批次扣减，另一角色独立撤销。Java 补匹配/旧 ack、原在途迟到回执及核心撤销提交后营销回写故障。


## REF-05A referral.firstRecharge 单笔只读审计

沿用真实四独立 SQLite，每步重开。auditReferralPayment（op,at,payment）调用 ReferralRewardAudit.payment，返回 AUDIT|status|refundResponsibilitySettled|两角色；auditReferralRegistration（op,at,registration）调用 registration，返回 AUDIT|status|两角色。角色观察 role:intake:status:campaignId:remainingUnits:responsibilitySettled（多个 campaign 逗号分隔，无已知剩余量用 '-'）；完整结构保留原事实、冻结决策、计划、core/marketing 已撤量、发现的差异及回执链接，不以字符串代替生产结构。intake=NOT_RECEIVED/UNFROZEN/NO_ACTIVITY/NOT_SELECTED/SELECTED，status=MATCHED/WAITING/ANOMALY。只观察，不执行命令；非全局快照。REF-05A-01 全撤/未领取且注册独立；REF-05A-02 原批次短缺与另一侧已结清，重复查询；Java 补无活动/不满足/预算不足、旧 ack、在途与实际未回写证据。REF-05B 再做整体账本验证。


## REF-05B referral.firstRecharge 四库综合与核心账本

沿用四真实独立 SQLite 每步重开，追加仅测试夹具动作：fulfillPurchase（op,at,payment）通过持久支付 ID 调 RechargePurchaseService.fulfill，返回 PURCHASE|account|units|scale；reversePurchase（op,at,payment）调用 RechargePurchaseReversal.reverse，refundId=r-payment，返回 PURCHASE_REVERSED|state（状态为真实结果，不代表货币退款）。ledgerAudit（op,at,account）调用 LedgerService.audit/page/historical（单页、不允许其他交易类型），核对生产余额与独立历史 replay，返回 LEDGER|status|grantCount:units|consumeCount:units|revokeCount:units|balance|scale；ledgerHistorical（op,at,account,observedAt）返回 HISTORY|availableUnits|scale。计数与单位来自实际账本正数交易明细，不能把不同账户精度混加。REF-05B-01 A→B→C 直接归因、真实两笔首充及购买、B 实际消费、原 B 全额退款和独立撤销、C 奖励保留、B 后续不同账户充值不是首充，六账户真实账本及历史时点。REF-05B-02 原 inviter 批次已消费而待撤责任全保留，另一角色与原购买足量撤销，真实三账户账本及历史时点。Java 冻结及过期短缺，显式释放原冻结后纠错（不自动释放、不跨批次扣减）。不是生产 API，无新 schemaVersion。

维护说明：PR #81 的 scenario-contract.md 被错误覆盖为 REF-05A 追加段（前缀 undefined），本版从 PR #80 main 196f18e432b7d219f9b481164755873a26471e82 原文完整恢复，保留 REF-05A 段并追加以上内容。


## CROSS-01 同账户四域综合场景

沿用 referral.firstRecharge 真实四独立 SQLite 夹具，追加 rechargeCampaign（op,at）通过真实营销管理发布固定200、10天有效、预算400的充值活动；receiveRechargeGift（op,at,payment）真实桥接受理，GIFT_RECEIVED|payment|account|selectionCount；fulfillRechargeGift（op,at,payment）按 payments 原事实领取，沿用 GRANTED 格式；reverseRechargeGift（op,at,payment）按 r-payment 原退款调用 RechargeMarketingReversal，返回 campaign|state|remainingUnits（无责任用 '-'）；auditRechargePayment（op,at,payment）只读调用 RechargeRefundAudit，RCH_AUDIT|status|responsibilitySettled|purchaseCoreRevokedUnits|giftCoreRevokedUnits，独立核对营销已撤单位等于核心已撤单位。两场景的 B 所有积分共用真实 wallet-b，A 共用 wallet-a，均 scale=0；正常全部撤销、原赠送消费短缺整笔待协调、两域独立责任、后续同账户充值及重放、历史和账本数量审计。仅测试夹具，不是生产 API，无新 schemaVersion。


## CROSS-02 四库竞态及异常恢复组合

沿用 referral.firstRecharge 路由及原真实四 SQLite。raceCrossClaims（op,at,payment）仅测试代理使三个真实 fulfillment 调用各自持久领取提交后暂停（有界 latch、没有跨库事务）；可信退款、三屏障和原逆向状态观察后释放，真实核心提交、SQL trigger 拒绝业务完成写回；实际 attempts 收尾后查询原核心回执。返回 RACE|refund|purchaseState|giftState|inviterState|inviteeState|rechargeAudit|referralAudit。faultCrossReversal（op,at,payment,target）target 仅 purchase/gift/inviter，通过真实 SQLite trigger 拒绝原撤销业务回写，必须查询实际原核心撤销回执且业务未记录，返回 CORE_REVOKED_UNRECORDED|target|revokedUnits；恢复 trigger 不意味着自动修复。auditRefundPair（op,at,payment）真实两域只读复查，PAIR|rechargeStatus|rechargeSettled|referralStatus|referralSettled，连续相同观察不修改历史。其余逆向、账本、历史动作沿用 CROSS-01/REF-05；无新生产 API/schemaVersion。
