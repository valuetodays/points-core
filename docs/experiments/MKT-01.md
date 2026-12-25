# MKT-01：营销活动定义、版本与生命周期

依据已确认 DEC-43～54，同仓独立包，积分核心生产类与 Maven 坐标不变。本阶段拆分：

- MKT-01A：草稿与不可变发布快照、操作版本冲突、时间窗口、历史查询、发布人及原因；覆盖 S001/S002/S004/S005/S006/S009/S010 的基础子场景。先以固定积分奖励最小配置建立发布门禁，完整事件注册、条件、金额比例、期限、预算配置及精度校验分别随后续子阶段实现；不可宣称 S001～12 全完成。
- MKT-01B1：暂停/恢复/显式终止、历史状态及结构化操作审计。
- MKT-01B2：配置校验及预览、外部授权应用契约边界（具体事件注册、条件、奖励计算等随对应阶段扩展）。
- MKT-01C1：独立 SQLite 活动存储、操作日志重放、原子乐观更新、并发发布、重开及故障回滚。
- MKT-01C2：持久化运营应用入口、跨语言场景与端到端复核；无积分核心服务调用。

MKT-01A 初始 RED：7 项领域测试及 4 项独立窗口 JSON 场景。测试定义不是实际通过证据。发布版本的时间为可信操作时刻，窗口左闭右开；查询历史版本与查询该时刻的可执行状态是不同操作。发布不得回填早于已发生变更的时间；自然结束后不得通过新版本复活。显式暂停与结束将在 B 中补齐。

RED 核查：[CI #95](https://github.com/valuetodays/points-core/actions/runs/51733473803) 发现重复执行场景及未注册动作，修正测试路由后 [CI #97](https://github.com/valuetodays/points-core/actions/runs/51733553392) 确认真实负对照：271 项，260 原测试通过，11 项新增预期未实现错误，零跳过。随后实现最小领域逻辑；[GREEN Push #98](https://github.com/valuetodays/points-core/actions/runs/51733696136)、[GREEN PR #99](https://github.com/valuetodays/points-core/actions/runs/51733699751) 均实测 271/271，零失败、错误、跳过（Maven 13.655s / 14.397s）。 仍未实现 B/C 中的工作。

## MKT-01B1

基线 PR #23 已合并 main `0af7df05b738e0e6819c87a3402961d58bedec2a`，[Main #102](https://github.com/valuetodays/points-core/actions/runs/51733928134) 实测 271/271。
- 已发布活动（含定时未开始）可暂停或终止；恢复只解除暂停，不改变窗口或重新发布；未发布草稿不执行这三类操作。显式结束及自然到期均为终态，过去的状态和发布版本仍可查询。暂停期间新发布版本不隐式恢复；版本/时刻冲突及非法状态转换不改变聚合。
- 成功发布、暂停、恢复、终止记录聚合操作版本、对应发布版本、绝对时刻、操作人引用、原因；同一微秒按操作版本确定状态，最后一个合法操作生效。操作审计不等同身份验证，真实授权及拒绝入口留 B2；草稿编辑审计/持久化随 B2/C 扩展。
- 8 项 Java 测试 + 3 项独立 JSON 场景；覆盖 S007/S008 的活动层、S009/S010 的补测，S026 的历史状态前提。不能据此宣称已实现事件受理、旧计划履约、预算或重启审计。
- [RED #104](https://github.com/valuetodays/points-core/actions/runs/51739749775) 实际 282 项，原 271 通过，新增 2 failures + 9 errors（未实现），零跳过。[GREEN Push #105](https://github.com/valuetodays/points-core/actions/runs/51739897547)、[GREEN PR #106](https://github.com/valuetodays/points-core/actions/runs/51739902234) 实测 282/282，零失败、错误、跳过（10.818s / 13.749s）。

## MKT-01B2

基线 PR #24 已合并 main `e9c4efa0797f4ec3896b285a6a4aa458d32df7dd`，[Main #109](https://github.com/valuetodays/points-core/actions/runs/51740153105) 实测 282/282。
- 当前固定奖励配置的结构化预览：活动版本、拟发布版本、可信操作时刻、草稿、拟状态及稳定问题码；同一结构校验用于正式发布，预览不改版本、不产生操作/积分。草稿可不完整，发布必须合法；跨版本 scale 固定。操作版本、时间、终态优先校验，配置问题按固定顺序返回。
- CampaignAdministration 对每项操作分别授权，含草稿保存和只读预览；外部策略端口接收已认证主体引用/活动 ID/操作类型，拒绝不改变聚合；调用方不能通过该入口指定操作时间，注入可信 Clock 后统一微秒精度。此为可信应用代码边界，不是身份认证系统或对外 HTTP API。现有直接聚合方法是内部领域入口，不可暴露给不可信调用方。MKT-01C 再实现持久化和原子版本竞争；当前单个已加载聚合不承诺跨线程并发。
- 发布入口检查外部明确提供的事件类型允许清单（不可变副本），未注册类型不能正式发布；具体事件注册属性 schema、规则条件能力、奖励比例、期限及预算校验随 MKT-02/03/04 扩展。预览仅为当前固定配置的结构合法性，不模拟真实领取，不发积分。成功草稿保存审计记录操作者、原因、版本及当前发布版本引用（未发布为 0），不隐式改变活动状态；不宣称已持久化审计或记录所有拒绝尝试。
- 7 项领域 + 6 项应用 Java 测试、3 项 JSON 场景。覆盖 S001/S002/S004/S009/S010/S011 的已实现配置和授权边界；S003 条件/属性 schema 随 MKT-02 完整验证，S012 随 C。
- RED 首次 #111 编译阶段发现新增枚举分支未穷尽；修正骨架后 [RED #112](https://github.com/valuetodays/points-core/actions/runs/51745599291) 实测 298 项，原 282 通过、新增 16 预期未实现失败（2 failures、14 errors），零跳过。[GREEN Push #113](https://github.com/valuetodays/points-core/actions/runs/51745798619)、[GREEN PR #114](https://github.com/valuetodays/points-core/actions/runs/51745803756) 实测 298/298，零失败、错误、跳过（15.034s / 13.126s）。

## MKT-01C1

基线 PR #25 已合并 main `29cf1aae7bbde718d4f02e1d8a8fb159ec00b165`，[Main #117](https://github.com/valuetodays/points-core/actions/runs/51746055747) 实测 298/298。
- L3 实现：营销独立 SQLite 文件（调用者选择专用路径）；marketing_campaign 记录当前操作版本，marketing_campaign_operation 追加完整成功操作及每次草稿配置，包括未完善的草稿。发布快照、状态、原因及历史通过领域方法重放恢复，不把当前状态或余额反推历史；不删除/覆盖历史。不声称防数据库管理员篡改，缺失、序号/版本不一致及无法合法重放的操作拒绝加载。
- 每次可信 change 先在写事务中对活动版本做条件更新，再读取已提交前缀、执行恰好一项审计操作、追加日志并提交；失败回滚版本及日志，旧版本回调不执行。SQLite busy_timeout 10 秒，连接按操作独立，竞争为真实文件库；没有 JVM 全局锁。读取在同一读事务内重放，返回脱离数据库的聚合副本。对相同活动/版本的竞争仅一个成功，不将锁超时自动视为版本冲突。
- 领域层只增加只读草稿访问，存储端口无 JDBC 依赖。使用既有 CampaignAdministration 作为可信事务回调；create 为内部空聚合初始化，不等同已授权公开创建活动。回调仅允许本地领域操作，不做外部网络调用或其他不可回滚副作用；拒绝未审计、零次或多次变更。C2 将提供封装后的授权持久化入口和独立 JSON 持久化场景，完整 MKT-01 验收留 C2。
- 时间以 ISO-8601 文本无损保存（未完成草稿可含非法/空时间以便修复），领域操作时刻仍按已确认微秒规则校验；数量为 SQLite INTEGER，不使用浮点。参考实现每次重放全部活动操作，尚未做容量/性能评估或历史快照优化。
- 10 项真实 SQLite Java 集成测试：空草稿/非法字段无损、重开历史与终止、过期版本、双连接并发发布、回调失败、SQL trigger 故障注入、授权拒绝、非法变更次数、隔离及损坏日志检测。覆盖 S010/S012 的存储前提，同时回归 S001/S007/S008/S009/S011；不含事件受理或奖励发放。
- [RED #119](https://github.com/valuetodays/points-core/actions/runs/51748463219) 实测 308 项，原 298 通过，新增 10 项预期未实现错误，零跳过。[GREEN Push #120](https://github.com/valuetodays/points-core/actions/runs/51748662694)、[GREEN PR #121](https://github.com/valuetodays/points-core/actions/runs/51748666274) 实测 308/308，零失败、错误、跳过（15.935s / 20.014s）。

## MKT-01C2

基线 PR #26 已合并 main `e850d66cf9ecc16ec5bf2eb698a207840536673d`，[Main #124](https://github.com/valuetodays/points-core/actions/runs/51748896499) 实测 308/308。
- PersistentCampaignAdministration 以活动 ID 和期望版本为写入入口，复用 CampaignAdministration 的校验与可信时钟。每次要求外部授权先于查询活动存在性、版本或写入事务；授权一次，内部复用同一个领域操作实现。初始化首份草稿复用 SAVE_DRAFT 权限并在单事务完成 ID 创建、版本 1 和首条日志，失败不残留空活动；重复 ID 拒绝，不暗中覆盖。READ 权限独立于 PREVIEW，返回不可变当前状态、草稿、历史版本、操作日志及可信查询时刻，不返回可变聚合。
- 对同版本发布、状态操作及草稿编辑仍使用 C1 的事务比较；读/预览不写库。身份认证/实际策略、权限变更跨系统强原子性、HTTP/UI 不在本阶段；外部适配器必须提供已认证主体，不暴露内部领域方法或 repository 回调。外部授权为操作入口时刻决策，不承诺事务期间撤权同步；策略不能在库写事务中进行不可回滚外部操作。
- 7 项 Java 真实 SQLite 应用集成测试、2 项独立 JSON 持久化场景，每一步新建存储/应用对象并重开文件库。验证权限拒绝优先、原子初始化/失败回滚、并发首份草稿、不可变视图、全生命周期、预览不保留版本、授权一次。原 C1 集成测试继续验证双连接竞争及损坏日志。
- [RED #127](https://github.com/valuetodays/points-core/actions/runs/51752213032) 实测 317 项，原 308 项通过，新增 9 项预期未实现失败（3 failures、6 errors），零跳过。[GREEN Push #128](https://github.com/valuetodays/points-core/actions/runs/51752449478)、[GREEN PR #129](https://github.com/valuetodays/points-core/actions/runs/51752454425) 均实测 317/317，零失败、错误、跳过（Maven 18.582s / 10.630s）。
- 阶段验收见 [MKT-01 活动定义及生命周期验收](../acceptance/marketing-mkt-01.md)。后续 MKT-02 接入真实业务事件及条件；不宣称 S003/期限/预算/受理/履约等已实现。
