# PROGRESS

## EXP-00 — 已合并

main 合并提交 `ead5448bbfef3de59e73327998657194e6983f08`。
[合并后的 CI](https://github.com/valuetodays/pointgrain/actions/runs/50455033507) 成功。
首轮 8 项测试通过，Java 25.0.5.1 / Maven 3.9.15，耗时 22s。

## EXP-01 — 基础领域模型（已合并）

决策见 [DEC-0002](docs/decisions/0002-foundation.md)，范围及验收见 [EXP-01](docs/experiments/EXP-01.md)。
- 01.01～01.07：数量、所有者、账户、批次、领域不变量、SQLite 保存原始元数据、场景及回归测试已完成。PR #2 合并至 main `dd2e75d6cc01465e25ca2456312c17bd1bfc7a68`；[Main CI](https://github.com/valuetodays/pointgrain/actions/runs/51698888778) 第 2 次运行成功，31 项测试全部通过（首次运行没有可用作业日志）。
- 不包含业务发放、账户余额、消费、有效期、冻结结算。存储端口不是业务接口。
- 本地无 javac 和 Maven，不能进行本地完整构建，CI 为实际运行证据。

## EXP-02 — 积分发放与余额查询

[已确认决策](docs/decisions/0003-grant.md)；[场景和验收](docs/experiments/EXP-02.md)。[PR #4](https://github.com/valuetodays/pointgrain/pull/4) 已提交。RED CI #14 确认负对照；GREEN Push CI #15 与 PR CI #16 均为 46/46 全部通过，零失败、错误及跳过。已合并到 main `7a820e4128697f30d95774d13ac012343cf0a704`；[Main CI #19](https://github.com/valuetodays/pointgrain/actions/runs/51701049167) 实际 46/46，0 失败、错误、跳过，15 秒。

## EXP-03 — 积分有效期与资产生命周期

[已确认决策](docs/decisions/0004-lifecycle.md)；[场景及验收](docs/experiments/EXP-03.md)。[PR #6](https://github.com/valuetodays/pointgrain/pull/6) 已提交；RED #21 确认负对照，GREEN #22、#23 均 74/74，零失败/错误/跳过。已合并至 main `2c4f8d3410253d9632d60caeb4d18ff8c0c1bf0c`；[Main CI #26](https://github.com/valuetodays/pointgrain/actions/runs/51703070071) 74/74，零失败、错误、跳过，12s。

## EXP-04 — 积分使用范围与即时扣减

[已确认决策](docs/decisions/0005-consumption.md)；[场景及验收](docs/experiments/EXP-04.md)。[PR #8](https://github.com/valuetodays/pointgrain/pull/8) 已提交；RED #28 负对照，GREEN #29、#30 均 123/123，零失败、错误及跳过。已合并至 main `f30c64bc738d0e3ed60c9a081cda95f90c1a3d1d`；Main CI #33 123/123，零失败、错误及跳过。

## EXP-05 — 冻结、结算、释放

DEC-19～24 已确认，见 [Issue #9](https://github.com/valuetodays/pointgrain/issues/9)。
[决策](docs/decisions/0006-reservation.md) / [实验](docs/experiments/EXP-05.md)。
RED CI #35：123 旧测试通过，新增 9 项预期失败。GREEN CI #36：132/132，零失败、错误及跳过。CI #37：155/155，零失败、错误、跳过；19 个 JSON 场景及 4 个 SQLite 集成测试扩充通过。最后 4 项边界补测通过；[Push CI #38](https://github.com/valuetodays/pointgrain/actions/runs/51708785941) 和 [PR CI #39](https://github.com/valuetodays/pointgrain/actions/runs/51708789522) 均 159/159，零失败、错误及跳过。PR #10 已合并至 main `aae5f85fc8bba6fa88fc2ee70743e5ad4e3c323e`；[Main CI #40](https://github.com/valuetodays/pointgrain/actions/runs/51710505985) 实测 159/159，零失败、错误及跳过，10 秒。Issue #9 已关闭。


## EXP-06 — 积分退款与发放撤销

DEC-25～30 已确认；[Issue #11](https://github.com/valuetodays/pointgrain/issues/11)、[决策](docs/decisions/0007-correction.md)、[EXP-06 实验](docs/experiments/EXP-06.md)。RED CI #44：159 旧测试通过，新增 8 项预期失败。GREEN CI #45：167/167，零失败、错误、跳过。[CI #46](https://github.com/valuetodays/pointgrain/actions/runs/51714027031)：188/188，零失败、错误及跳过。13 个 JSON 组合场景及 16 项 SQLite 集成测试通过；最后 4 项边界补测通过；[Push CI #47](https://github.com/valuetodays/pointgrain/actions/runs/51714195902) 和 [PR CI #48](https://github.com/valuetodays/pointgrain/actions/runs/51714200983) 均 192/192，零失败、错误及跳过。PR #12 已合并至 main `90cd8f84a43897411a748e3f1eaea767829aae1f`；[Main CI #49](https://github.com/valuetodays/pointgrain/actions/runs/51714787523) 实测 192/192，零失败、错误及跳过，15 秒。Issue #11 已关闭。


## EXP-07 — 流水、历史余额与内部对账（已合并）

DEC-31～36 已确认；[Issue #13](https://github.com/valuetodays/pointgrain/issues/13)、[决策](docs/decisions/0008-ledger-audit.md)、[实验](docs/experiments/EXP-07.md)。[RED CI #52](https://github.com/valuetodays/pointgrain/actions/runs/51719522308)：192 旧测试通过、5 项预期未实现失败；[GREEN CI #53](https://github.com/valuetodays/pointgrain/actions/runs/51719850005)：197/197，零失败、错误及跳过。[CI #54](https://github.com/valuetodays/pointgrain/actions/runs/51720229371)：212/212，零失败、错误、跳过。新增 10 个 JSON 组合场景及 5 项 SQLite 边界/异常集成测试通过；最后 4 项补测通过；[Push CI #55](https://github.com/valuetodays/pointgrain/actions/runs/51720364246)、[PR CI #56](https://github.com/valuetodays/pointgrain/actions/runs/51720368661) 均 216/216。PR #14 已合并至 main `eba77bdb4da2a4cbe2f8c5f203da4aba49244829`；[Main CI #57](https://github.com/valuetodays/pointgrain/actions/runs/51722468253) 实测 216/216，零失败、错误及跳过，18 秒。Issue #13 已关闭。


## EXP-08 — 核心域完整性与外部接入验收（已合并）

[Issue #15](https://github.com/valuetodays/pointgrain/issues/15)、[验收计划](docs/experiments/EXP-08.md)。新增 8 项外部业务契约集成测试，仅测试及文档；识别未实现的正式开户、账户状态、可靠事件和迁移等边界，[Push CI #59](https://github.com/valuetodays/pointgrain/actions/runs/51722749233) 和 [PR CI #60](https://github.com/valuetodays/pointgrain/actions/runs/51722772446) 实际 224/224，零失败、错误及跳过。最终 [Push CI #61](https://github.com/valuetodays/pointgrain/actions/runs/51722889151)、[PR CI #62](https://github.com/valuetodays/pointgrain/actions/runs/51722896254) 均 224/224。PR #16 已合并至 main `a2b842aca79cef8db4cbdcf78daed50addefb712`；[Main CI #63](https://github.com/valuetodays/pointgrain/actions/runs/51726708371) 实测 224/224，零失败、错误及跳过，18 秒。Issue #15 已关闭。


## EXP-09 — 积分账户完整生命周期（已合并）

[Issue #17](https://github.com/valuetodays/pointgrain/issues/17)、[实验草案](docs/experiments/EXP-09.md)。DEC-37～42 已确认；[正式决策](docs/decisions/0009-account-lifecycle.md)。EXP-09A 正式开户：[RED CI #66](https://github.com/valuetodays/pointgrain/actions/runs/51727669892) 224 旧测试通过、8 新测试预期未实现失败（1 failure、7 errors）；[GREEN CI #67](https://github.com/valuetodays/pointgrain/actions/runs/51727758155) 实际 232/232，零失败、错误、跳过。新增开户原子回滚、并发原请求两项补测通过；[CI #68](https://github.com/valuetodays/pointgrain/actions/runs/51727907823) 实测 234/234，零失败、错误及跳过。EXP-09A 已完成。EXP-09B/C：[RED CI #70](https://github.com/valuetodays/pointgrain/actions/runs/51728333624) 234 旧测试通过、9 项预期未实现失败（2 failure、7 error）；[GREEN CI #71](https://github.com/valuetodays/pointgrain/actions/runs/51728542455) 实测 243/243，零失败、错误、跳过。追加 4 项状态原子回滚、并发竞争、并发重放、状态投影篡改检测，通过；[CI #72](https://github.com/valuetodays/pointgrain/actions/runs/51728688719) 实测 247/247，零失败、错误、跳过，17 秒。EXP-09B/C 受限/恢复及门禁已完成。EXP-09D 已完成：[RED CI #74](https://github.com/valuetodays/pointgrain/actions/runs/51729134188) 247 旧测试通过、9 新测试预期未实现失败（6 failures、3 errors）；[GREEN CI #75](https://github.com/valuetodays/pointgrain/actions/runs/51729256687) 实际 257/257，零失败、错误及跳过，Maven 13.346 秒（新增 10 项，含损坏账本负对照）。关闭责任核对与状态写入同一事务，返回可定位阻塞原因；无隐式清账。EXP-09E 完成：[CI #77](https://github.com/valuetodays/pointgrain/actions/runs/51730008570) 实测 260/260，零失败、错误、跳过，Maven 16.717 秒；新增 3 项旧库兼容及事务集成测试，原 8 项外部契约测试改用正式开户。[Push CI #78](https://github.com/valuetodays/pointgrain/actions/runs/51730164909) / [PR CI #79](https://github.com/valuetodays/pointgrain/actions/runs/51730168718) 均 260/260。PR #18 已合并至 main `17d34e549c218dbb93e4587865bcdf3799ad936d`；[Main CI #80](https://github.com/valuetodays/pointgrain/actions/runs/51730277227) 260/260、零失败/错误/跳过，Maven 14.784 秒，Issue #17 已关闭。

## V0.1 — 积分核心域阶段性验收

[阶段验收](docs/acceptance/core-v0.1.md) / [对外接入指南](docs/design/core-integration-v0.1.md)。基线 Main CI #80 260/260。原设计 V01～V18：16 项核心语义覆盖（含模拟）、1 项部分覆盖（外部历史永久积分迁移）、1 项未实现（可靠事件交付）。本轮仅文档，不改业务代码或 Maven 版本。下一步建议独立设计营销活动域，生产迁移、可靠事件及容量验证保留边界。

## MKT-00 — 通用营销活动体系（业务决策已确认）

独立营销领域方向已确认；[设计规范](docs/design/marketing-domain-v0.1.md)、[DEC-43～54 正式决策](docs/decisions/0010-marketing-proposal.md)、[72 项候选场景与实施计划](docs/experiments/MKT-00.md)、[Issue #20](https://github.com/valuetodays/pointgrain/issues/20)。核心基线 `9b8a7a965077fa280538b532df69e34dfd30d157`，[Main CI #84](https://github.com/valuetodays/pointgrain/actions/runs/51731139568) 实际 260/260，零失败/错误/跳过。PR #21 已合并 main `cc5f2213656a8475f08c63c1de2d2d3d91ebc6db`；[Main CI #88](https://github.com/valuetodays/pointgrain/actions/runs/51732307403) 实际 260/260。2026-12-25 所有者明确确认 DEC-43～54 全部，并补充确认采用同仓独立营销领域，不创建新仓库，独立 Maven 模块或分包均可。首期独立营销包保持现有 Maven 坐标与核心代码不变；下一阶段 MKT-01。72 项为候选验收场景，尚未实施。


## MKT-01A — 活动草稿、发布与版本窗口（已合并）

[阶段计划](docs/experiments/MKT-01.md)。决策确认 PR #22 已合并至 main `ba0f15cdbb25f9bd6357b582bc9ca9bb0a5e0b63`；[Push #92](https://github.com/valuetodays/pointgrain/actions/runs/51733325305)、[PR #93](https://github.com/valuetodays/pointgrain/actions/runs/51733330259)、[Main #96](https://github.com/valuetodays/pointgrain/actions/runs/51733490398) 实际 260/260，零失败、错误、跳过。[RED #97](https://github.com/valuetodays/pointgrain/actions/runs/51733553392) 260 原测试通过、11 新测试预期未实现错误、零跳过。[GREEN Push #98](https://github.com/valuetodays/pointgrain/actions/runs/51733696136)、[GREEN PR #99](https://github.com/valuetodays/pointgrain/actions/runs/51733699751) 均实测 271/271，零失败、错误、跳过（Maven 13.655s / 14.397s）。 [PR #23](https://github.com/valuetodays/pointgrain/pull/23) 已合并 main `0af7df05b738e0e6819c87a3402961d58bedec2a`，[Main #102](https://github.com/valuetodays/pointgrain/actions/runs/51733928134) 实测 271/271、零失败/错误/跳过。MKT-01A 仅活动聚合基础与固定积分配置形态，暂停、配置完整性及 SQLite 仍待 B/C。


## MKT-01B1 — 暂停、恢复、终止与操作审计（已合并）

[阶段计划](docs/experiments/MKT-01.md)。8 项 Java 测试、3 项独立 JSON 场景；[RED #104](https://github.com/valuetodays/pointgrain/actions/runs/51739749775) 原 271 通过，新增 11 预期未实现失败（2 failures、9 errors）。[GREEN Push #105](https://github.com/valuetodays/pointgrain/actions/runs/51739897547)、[GREEN PR #106](https://github.com/valuetodays/pointgrain/actions/runs/51739902234) 实测 282/282，零失败、错误、跳过（10.818s / 13.749s）。 [PR #24](https://github.com/valuetodays/pointgrain/pull/24) 已合并 main `e9c4efa0797f4ec3896b285a6a4aa458d32df7dd`，[Main #109](https://github.com/valuetodays/pointgrain/actions/runs/51740153105) 实测 282/282、零失败/错误/跳过。B2 配置校验/预览及授权契约、C SQLite 持久化留后续。


## MKT-01B2 — 配置校验预览及授权应用契约（已合并）

[阶段计划](docs/experiments/MKT-01.md)。当前固定奖励配置；运营操作授权端口、可信时钟、结构化预览、活动固定 scale 与草稿审计。[RED #112](https://github.com/valuetodays/pointgrain/actions/runs/51745599291) 原 282 通过，新增 16 项预期未实现失败。[GREEN Push #113](https://github.com/valuetodays/pointgrain/actions/runs/51745798619)、[GREEN PR #114](https://github.com/valuetodays/pointgrain/actions/runs/51745803756) 实测 298/298，零失败、错误、跳过（15.034s / 13.126s）。 [PR #25](https://github.com/valuetodays/pointgrain/pull/25) 已合并 main `29cf1aae7bbde718d4f02e1d8a8fb159ec00b165`，[Main #117](https://github.com/valuetodays/pointgrain/actions/runs/51746055747) 实测 298/298、零失败/错误/跳过。完整事件属性/条件/奖励计算等随 MKT-02/03/04；C SQLite 持久化留后续。


## MKT-01C1 — 独立 SQLite 存储及并发版本控制（已合并）

[阶段计划](docs/experiments/MKT-01.md)。追加活动操作日志、事务内版本比较、重开与回滚。10 项真实 SQLite 集成测试；[RED #119](https://github.com/valuetodays/pointgrain/actions/runs/51748463219) 原 298 通过、新增 10 项预期未实现错误。[GREEN Push #120](https://github.com/valuetodays/pointgrain/actions/runs/51748662694)、[GREEN PR #121](https://github.com/valuetodays/pointgrain/actions/runs/51748666274) 实测 308/308，零失败、错误、跳过（15.935s / 20.014s）。 [PR #26](https://github.com/valuetodays/pointgrain/pull/26) 已合并 main `e850d66cf9ecc16ec5bf2eb698a207840536673d`，[Main #124](https://github.com/valuetodays/pointgrain/actions/runs/51748896499) 实测 308/308、零失败/错误/跳过。C2 持久化运营入口及跨语言场景尚未实施。


## MKT-01C2 — 持久化运营入口与阶段验收（实现及测试完成）

[阶段计划](docs/experiments/MKT-01.md) / [验收矩阵](docs/acceptance/marketing-mkt-01.md)。原子创建首份草稿、授权优先、独立读权限、不可变读视图、持久化全生命周期。7 项 Java 应用集成 + 2 项 JSON 场景；[RED #127](https://github.com/valuetodays/pointgrain/actions/runs/51752213032) 原 308 通过、新增 9 项预期失败。[GREEN Push #128](https://github.com/valuetodays/pointgrain/actions/runs/51752449478)、[GREEN PR #129](https://github.com/valuetodays/pointgrain/actions/runs/51752454425) 均实测 317/317，零失败、错误、跳过（Maven 18.582s / 10.630s）。 [PR #27](https://github.com/valuetodays/pointgrain/pull/27)；最终合并及 Main CI 见 PR/Issue #20。MKT-02 后续业务事件与条件，未覆盖边界留在验收矩阵。

## MKT-02A1 — 可信事件协议与来源边界（实现及测试完成）

[阶段计划](docs/experiments/MKT-02.md)。基线 [Main #132](https://github.com/valuetodays/pointgrain/actions/runs/51752728107) 317/317。10 项 Java、4 项 JSON；独立消息/事实身份、注册 schema、来源/归属授权、精确属性及可信时钟验证。[RED #135](https://github.com/valuetodays/pointgrain/actions/runs/51753990521) 原 317 通过、新增 14 预期失败，[GREEN Push #136](https://github.com/valuetodays/pointgrain/actions/runs/51754203064)、[GREEN PR #137](https://github.com/valuetodays/pointgrain/actions/runs/51754206610) 实测 331/331，零失败、错误、跳过（Maven 13.410s / 10.275s）。[PR #28](https://github.com/valuetodays/pointgrain/pull/28)；最终合并及 main CI 见 Issue #20。下一步 A2 SQLite 去重，不宣称已完成持久化受理或条件规则。

## MKT-02A2 — 事件持久化收件与双层去重（实现及测试完成）

[实施计划](docs/experiments/MKT-02.md)。基线 [Main #140](https://github.com/valuetodays/pointgrain/actions/runs/51754451238) 331/331。11 项 Java SQLite + 3 项 JSON；消息别名、事实快照、首次收件时间、冲突、并发及回滚。[RED #143](https://github.com/valuetodays/pointgrain/actions/runs/51756505735) 原 331 通过，14 预期失败。[GREEN Push #144](https://github.com/valuetodays/pointgrain/actions/runs/51756717108)、[GREEN PR #145](https://github.com/valuetodays/pointgrain/actions/runs/51756722542) 实测 345/345，零失败、错误、跳过（Maven 15.966s / 16.471s）。[PR #29](https://github.com/valuetodays/pointgrain/pull/29)；最终合并及 main CI 见 Issue #20。资格及实际奖励不在 A2 范围。

## MKT-02B — 活动历史匹配与双时间门槛（实现及测试完成）

[实施计划](docs/experiments/MKT-02.md)。基线 [Main #148](https://github.com/valuetodays/pointgrain/actions/runs/51756983963) 345/345。13 项 Java、3 项 JSON；历史触发类型及版本、发生与首次收件双状态、只读 SQLite 一致活动历史、稳定说明。[RED #151](https://github.com/valuetodays/pointgrain/actions/runs/51757801614) 原 345 通过、新增 16 预期失败。[GREEN Push #152](https://github.com/valuetodays/pointgrain/actions/runs/51758049398)、[GREEN PR #153](https://github.com/valuetodays/pointgrain/actions/runs/51758052931) 实测 361/361，零失败、错误、跳过（Maven 17.093s / 16.499s）。[PR #30](https://github.com/valuetodays/pointgrain/pull/30)；最终合并及 main CI 见 Issue #20。匹配预览非固化资格，C 原子集成仍待实施。


## MKT-02C1 — 通用结构化条件与规则求值（实现及测试完成）

[实施计划](docs/experiments/MKT-02.md) / [场景契约](docs/design/scenario-contract.md)。基线 [Main #156](https://github.com/valuetodays/pointgrain/actions/runs/51758320936) 361/361。10 项 Java、6 项 JSON；EQ/IN/整数闭区间、AND/OR、完整类型与 schema 校验、缺失事实拒绝、有限树规模，无任意脚本。[RED #158](https://github.com/valuetodays/pointgrain/actions/runs/51759850299) 原 361 通过、新增 16 预期失败。[GREEN Push #159](https://github.com/valuetodays/pointgrain/actions/runs/51759959389)、[GREEN PR #160](https://github.com/valuetodays/pointgrain/actions/runs/51759963881) 均实测 377/377，零失败、错误、跳过。[PR #31](https://github.com/valuetodays/pointgrain/pull/31)；最终合并及 Main CI 见 Issue #20。C2 活动规则发布、历史持久化，C3 原子资格与幂等重放仍待实施；不进入 MKT-03。


## MKT-02C2 — 活动规则配置、发布校验及历史版本持久化（实现及测试完成）

[实施计划](docs/experiments/MKT-02.md) / [场景契约](docs/design/scenario-contract.md)。基线 [Main #163](https://github.com/valuetodays/pointgrain/actions/runs/51760225053) 377/377。8 项 Java、3 项 JSON；规则及完整 schema 快照、注册校验、SQLite 追加日志及兼容迁移、精确整数、重开历史、回滚与损坏日志拒绝。[RED #165](https://github.com/valuetodays/pointgrain/actions/runs/51760873276) 原 377 通过、新增 11 预期失败。[GREEN Push #166](https://github.com/valuetodays/pointgrain/actions/runs/51761067657)、[GREEN PR #167](https://github.com/valuetodays/pointgrain/actions/runs/51761071398) 均实测 388/388，零失败、错误、跳过。[PR #32](https://github.com/valuetodays/pointgrain/pull/32)；最终合并及 Main CI 见 Issue #20。C3 原子资格判定、幂等重放及阶段验收仍待实施，未进入 MKT-03。


## MKT-02C3 — 原子资格判定、幂等重放及阶段验收

[实施计划](docs/experiments/MKT-02.md) / [场景契约](docs/design/scenario-contract.md) / [验收矩阵](docs/acceptance/marketing-mkt-02.md)。基线 [Main #170](https://github.com/valuetodays/pointgrain/actions/runs/51761333898) 388/388。11 项 Java + 3 项 JSON RED/GREEN、3 项追加阶段回归；受理与完整资格原子冻结、精确 schema、双层重放与拒绝、旧收件不回填、并发发布及回滚。[RED #172](https://github.com/valuetodays/pointgrain/actions/runs/51762504150) 原 388 通过、新增 14 预期失败。[GREEN Push #173](https://github.com/valuetodays/pointgrain/actions/runs/51762667475)、[GREEN PR #174](https://github.com/valuetodays/pointgrain/actions/runs/51762670108) 均实测 402/402，零失败、错误、跳过。 [PR #33](https://github.com/valuetodays/pointgrain/pull/33)；最终附加回归及 Main CI 见 Issue #20。MKT-02 阶段验收范围见矩阵；下一步 MKT-03，不提前实施频控、奖励计算、预算或发奖。


## MKT-03A1 — 频控纯领域策略及自然周期计算（实现及测试完成）

[实施计划](docs/experiments/MKT-03.md) / [场景契约](docs/design/scenario-contract.md)。基线 [Main #177](https://github.com/valuetodays/pointgrain/actions/runs/51763098302) 405/405。MKT-03 已拆分 A1/A2/B1/B2/C1/C2/D，A1 11 项 Java、5 项 JSON；一次/日/周/月/全周期、IANA 时区与 DST、受益人/活动历史计数、占用状态与重复事实拒绝。[RED #180](https://github.com/valuetodays/pointgrain/actions/runs/51764324952) 原 405 通过、新增 16 预期失败。[GREEN Push #181](https://github.com/valuetodays/pointgrain/actions/runs/51764428365)、[GREEN PR #182](https://github.com/valuetodays/pointgrain/actions/runs/51764432839) 均实测 421/421，零失败、错误、跳过。[PR #34](https://github.com/valuetodays/pointgrain/pull/34)；最终合并及 Main CI 见 Issue #20。A2 活动频控配置与历史，后续奖励计算、期限、组合及验收待实施；实际次数和预算原子占用仍为 MKT-04。


## MKT-03A2 — 频控配置、发布校验及历史版本持久化

[实施计划](docs/experiments/MKT-03.md) / [DEC-55/56](docs/decisions/0010-marketing-proposal.md) / [场景契约](docs/design/scenario-contract.md)。基线 [Main #185](https://github.com/valuetodays/pointgrain/actions/runs/51764660164) 421/421。多周期 AND，首次发布后只可修改既有上限，类型、时区及周期集合不变；频控跨版本计数，历史快照与 SQLite 兼容迁移、回滚、损坏拒绝。8 项 Java + 3 项 JSON RED/GREEN；[RED #186](https://github.com/valuetodays/pointgrain/actions/runs/51768298603) 原 421 通过，新增 11 项预期失败；[GREEN PR #188](https://github.com/valuetodays/pointgrain/actions/runs/51768457576) 432/432，零失败、错误及跳过。再追加 1 项跨版本计数回归及直接 AND 结果 API；最终证据见 [PR #35](https://github.com/valuetodays/pointgrain/pull/35) / Issue #20。下一步 B1 精确奖励数学；不提前实现次数/预算占用、实际发放。


## MKT-03B1 — 固定及精确比例奖励数学

[实施计划](docs/experiments/MKT-03.md) / [场景契约](docs/design/scenario-contract.md) / DEC-48。基线 [Main #191](https://github.com/valuetodays/pointgrain/actions/runs/51768738087) 433/433。固定最小单位、按实付精确比例、先门槛/向下取整/上限、最终 long 范围、币种和精度拒绝、显式零结果；13 项 Java + 10 项 JSON。[RED #192](https://github.com/valuetodays/pointgrain/actions/runs/51773846648) 原 433 通过，新增 23 预期失败（6 failures、17 errors，零跳过）。下一步 B2 活动奖励配置及可信实付 schema 与历史；不提前计算购买积分、占用预算或发放。

[GREEN Push #193](https://github.com/valuetodays/pointgrain/actions/runs/51773974311) / [GREEN PR #194](https://github.com/valuetodays/pointgrain/actions/runs/51773978301) 均实测 456/456，零失败、错误、跳过。另追加 2 个独立 JSON 精确长整数回归（Long.MAX_VALUE 原样与超范围中间数封顶）；最终合并及 Main CI 见 [PR #36](https://github.com/valuetodays/pointgrain/pull/36) 及 Issue #20。


## MKT-03B2 — 奖励配置、可信实付绑定及历史（DEC-57 已确认）

基线 [Main #197](https://github.com/valuetodays/pointgrain/actions/runs/51774238640) 458/458。[RED #198](https://github.com/valuetodays/pointgrain/actions/runs/51778005789) 原 458 通过、新增 14 项预期失败；[GREEN Push #199](https://github.com/valuetodays/pointgrain/actions/runs/51778165541) / [PR #200](https://github.com/valuetodays/pointgrain/actions/runs/51778170329) 472/472。追加 2 项回归后 [Push #201](https://github.com/valuetodays/pointgrain/actions/runs/51778367213) / [PR #202](https://github.com/valuetodays/pointgrain/actions/runs/51778372795) 474/474。完成配置、可信支付 schema/字段映射、旧固定数据兼容、SQLite 历史与回滚、独立 JSON；DEC-57 确认 A，首次发布后禁止固定/比例互换，可调整同类型数量、比例、门槛、上限。再追加 2 项验证；最终证据见 [PR #37](https://github.com/valuetodays/pointgrain/pull/37) 及 Issue #20。无频控/预算占用及实际发奖。


## MKT-03C1 — 奖励属性及三类有效期

基线 [Main #205](https://github.com/valuetodays/pointgrain/actions/runs/51779942557) 476/476。DEC-49，注册永久、活动固定截止、充值后 30 天，直接复用核心 GrantItem/ValidityIntent 数据契约；按事件时间确定截止、首次收件过期拒绝、重试不延长、来源/性质/用途保留。8 项 Java + 5 独立 JSON，[RED #206](https://github.com/valuetodays/pointgrain/actions/runs/51780461863) 476 原通过、13 新项预期失败（3 failures、10 errors、零跳过）。最终 CI 见对应 PR 与 Issue #20。未修改核心生产、活动配置或数据库；不提前实施实际占用及发放。下一步 C2 奖励叠加与互斥。


## MKT-03C2 — 奖励叠加与互斥选择

基线 [Main #209](https://github.com/valuetodays/pointgrain/actions/runs/51780712202) 489/489。DEC-50，显式叠加、互斥组、高优先级及稳定 ID 裁决；同事实同受益人范围、重复拒绝、不可变结果且不返回候补。9 项 Java + 4 项独立 JSON；[RED #210](https://github.com/valuetodays/pointgrain/actions/runs/51789218818) 489 原通过、13 新项预期失败（3 failures、10 errors、零跳过）。最终 CI 见对应 PR 与 Issue #20。仅新增一个纯选择器，不修改活动配置、SQLite 或积分核心；下一步 D 候选计划与综合验收，预算失败不回退需 MKT-04/05 验证。


## MKT-03D1 — 奖励属性、期限及组合配置历史

基线 [Main #213](https://github.com/valuetodays/pointgrain/actions/runs/51789496103) 502/502。[RED #214](https://github.com/valuetodays/pointgrain/actions/runs/51789964227) 506 项、3 项预期失败、零错误/跳过。复用现有 reward_json 保存明确奖励属性与组合配置，兼容旧历史且不推断缺失设置，新增 6 项 Java 测试（含比例共存及损坏拒绝）。最终 CI 证据见对应 PR / Issue #20。D2 综合候选计划与独立 JSON 场景验收仍待完成，不进入 MKT-04/05。


## MKT-03D2 — 综合奖励候选计划与阶段验收

基线 [Main #217](https://github.com/valuetodays/pointgrain/actions/runs/51790251924) 508/508。7 项 Java + 5 个独立 JSON 综合场景，[RED #219](https://github.com/valuetodays/pointgrain/actions/runs/51791395414) 520 项，新增 12 预期失败（3 failures、9 errors、零跳过）。使用首次资格结果和原活动版本，组合频控、精确正量奖励、叠加/互斥、原事件期限、原账户与 GrantItem，重放要求原计划而非重算。正式[阶段验收矩阵](docs/acceptance/marketing-mkt-03.md)，最终 GREEN/合并/Main CI 见 PR / Issue #20。纯计算、配置、候选计划完成后进入 MKT-04 设计；当前没有实际原子预算、次数占用或发放，核心生产代码不变。


## MKT-04A1 — 精确预算计算与正式实施计划

[实施计划](docs/experiments/MKT-04.md)，DEC-51，基线 [Main #222](https://github.com/valuetodays/pointgrain/actions/runs/51791712214) 520/520。10 项 Java + 6 项独立 JSON；总上限/不限、精确最小单位、PENDING/UNKNOWN/SUCCEEDED 计入、已确定最终未发排除、整额拒绝、累计和不限额预期溢出、低于已占用限制。[RED #223](https://github.com/valuetodays/pointgrain/actions/runs/51793426241) 536 项，520 旧项通过，新增 16 项预期失败（5 failures、11 errors、零跳过）。最终 GREEN、合并/Main CI 见对应 PR / Issue #20。只新增纯预算计算器，不修改活动配置、SQLite 或核心生产代码。A2 预算配置/历史；B 实际资格/预算/次数占用与计划事务；C 释放及阶段验收，实际发放与核心恢复留 MKT-05。


## MKT-04A2 — 活动预算配置与发布版本历史

基线 [Main #226](https://github.com/valuetodays/pointgrain/actions/runs/51793713262) 536/536。7 项 Java + 2 项独立 JSON；CampaignConfig 可空 Long 上限、零/不限、负值预览/发布拒绝、SQLite 既有日志整数列与兼容迁移、历史快照、损坏拒绝及比例/频控共存。[RED #227](https://github.com/valuetodays/pointgrain/actions/runs/51794191369) 545 项，新增 9 项预期失败（7 failures、2 errors、0 skipped）。最终 GREEN/合并/Main CI 见对应 PR / Issue #20。A2 已完成结构与版本保存；真实活动级占用累计、下调保护、选择/预算/频次原子化及重放在 B 阶段完成，不能将配置发布误视为实际占用。核心生产代码不变。


## MKT-04B1 — 首次奖励计划及预算/次数原子占用

基线 [Main #230](https://github.com/valuetodays/pointgrain/actions/runs/51794473049) 545/545。[RED #231](https://github.com/valuetodays/pointgrain/actions/runs/51796439528) 553 项，8 项预期失败（1 failure、7 errors、0 skips）。6 项 Java + 2 独立 JSON RED/GREEN，追加 1 项实际下调/跨版本累计验证。同一 SQLite 写事务冻结收件、资格、选择、原奖励属性及占用；预算不足保留拒绝、互斥不回退、两层重放、旧资格不回填、第二条选择注入失败整笔回滚。新奖励选择记录既是计划又是占用依据；发布写事务拒绝低于实际用量的上限。最终 GREEN、合并及 Main CI 见 PR / Issue #20。B2 继续真实并发抢占及发布竞争集中验收，C 安全释放，MKT-05 实际发放/恢复。核心生产代码不变。


## MKT-04B2 — 多连接并发占用及重放验收

基线 [Main #234](https://github.com/valuetodays/pointgrain/actions/runs/51796822145) 554/554。新增 5 项真实 SQLite Java 并发测试 + 3 项独立 JSON 场景；最后一份预算、同受益人不同账户次数争抢、消息/事实并发重放、发布下调与受理竞争、冲突事实。使用启动闩锁和独立连接，不依赖固定赢家或 sleep；核对真实持久化头、选择、消息及占用。[首次测试 CI #235](https://github.com/valuetodays/pointgrain/actions/runs/51798259316) 562/562，零失败、错误、跳过（Maven 17.766s；SQLite 奖励测试 12 项、JSON 场景 218 项）。B1 已有 RED，B2 是既有实现的补充回归，首次即通过，不制造 RED 或修改生产代码。[PR #68](https://github.com/valuetodays/pointgrain/pull/68)/Main CI 见对应 PR / Issue #20。下一步 C 安全释放及阶段验收，真正核心发放仍留 MKT-05。

## MKT-04C — 确定终止安全释放及阶段验收

基线 [Main #238](https://github.com/valuetodays/pointgrain/actions/runs/51798574074) 562/562，PR #45 合并 main bb96318749a89952b80b848cc74a774674d0da2f。6 项 Java + 3 个独立 JSON，[RED #240](https://github.com/valuetodays/pointgrain/actions/runs/51799231231) 实测 571 项，562 原通过、9 项预期未实现失败（2 failures、7 errors、0 skipped）。追加 1 项独立叠加/互斥不回退回归。原选择同一 SQLite 写锁下记录可信 UNKNOWN/SUCCEEDED/确定终止未发；FAILED_FINAL 排除预算/次数，重复同终态无操作、冲突终态拒绝，原计划/拒绝/空计划不重算。没有实际发放或外部结果验证入口，真实恢复/证明留 MKT-05。正式[阶段验收矩阵](docs/acceptance/marketing-mkt-04.md)，最终 GREEN/合并/Main CI 见对应 PR / Issue #20。核心生产代码不变。

## MKT-05A — 实际核心发放、固定请求身份与成功回执

基线 [Main #243](https://github.com/valuetodays/pointgrain/actions/runs/51799596844) 572/572。[实施计划](docs/experiments/MKT-05.md)。7 项 Java + 3 独立 JSON，[RED #245](https://github.com/valuetodays/pointgrain/actions/runs/51800903275) 582 项，572 原通过、10 项预期失败（3 failures、7 errors、0 skipped）；追加 1 项核心成功后营销写回失败回归。已冻结选择先持久化 UNKNOWN，再调用公开 GrantService，成功在营销事务原子落 core grant/batch 引用及状态。固定原请求、成功查询重放、拒绝/终止不调用、未开户保留 UNKNOWN、暂停旧计划不重算、独立受益人及叠加。不修改核心生产代码。最终 GREEN/合并/Main CI 见对应 PR / Issue #20。B 负责 UNKNOWN 原请求恢复及安全终止；C 阶段验收。

## MKT-05B1 — UNKNOWN 原请求查询、安全重放及并发恢复

基线 [Main #248](https://github.com/valuetodays/pointgrain/actions/runs/51801241889) 583/583，PR #47 合并 main 6927289fa7b26b68c4d61c995411780c387bf1ad。[实施计划](docs/experiments/MKT-05.md)。6 项 Java + 3 个独立 JSON；[RED #250](https://github.com/valuetodays/pointgrain/actions/runs/51804190215) 592 项，583 原通过、9 项预期失败（4 failures、5 errors、0 skips）。显式 recover 仅 UNKNOWN/真实 SUCCEEDED，先查原请求，存在则验证并原子补记，否则以同一冻结请求调用核心幂等；六执行器恢复同一奖励、真实回写失败重开、账户后续开户、冲突拒绝、过期不延长、占用不释放。最终 GREEN/合并/Main CI 见对应 PR / Issue #20。B2 安全终止另批，B1 不自动释放 UNKNOWN，不改积分核心生产代码。

## MKT-05B2 — 安全过期终止与迟到提交阻断

基线 [Main #253](https://github.com/valuetodays/pointgrain/actions/runs/51804529295) 592/592，PR #48 合并 main f271323f1a390b7f313816a2af21e2151dc06eb4。[实施计划](docs/experiments/MKT-05.md)。6 项 Java + 3 JSON，[RED #255](https://github.com/valuetodays/pointgrain/actions/runs/51806030952) 601 项、592 原通过、9 预期失败（3 failures、6 errors、0 skipped），追加 2 项 Java 回归。单执行标记表与持久终止屏障；可证明未领取/已结束的过期奖励先阻断后查原 core，查到成功不释放、确实未发才 FAILED_FINAL；未结束、历史无跟踪及崩溃标记保留，拒绝强清理。核心生产代码不变，非混合版本/异步核心承诺。最终 GREEN/合并/Main CI 见 PR / Issue #20。下一步 C 综合验收。

## MKT-05C — 跨域综合业务场景与阶段验收

基线 [Main #258](https://github.com/valuetodays/pointgrain/actions/runs/51806430819) 603/603，PR #49 合并 main 5448e6586dff6b7609c0cd054d43a2f71ba6addb。[验收矩阵](docs/acceptance/marketing-mkt-05.md)。新增 2 Java + 3 独立 JSON：真实注册赠送、比例充值赠送与独立购买基础积分、邀请双方独立恢复，另验证受理失败不调用核心及受限账户不自动恢复/换账户。首次 [CI #260](https://github.com/valuetodays/pointgrain/actions/runs/51807535936) 607/608，失败原因为测试夹具时钟退回发放前，零错误/跳过；修正单调时钟及独立首充事实后 [CI #261](https://github.com/valuetodays/pointgrain/actions/runs/51807703287) 608/608、零失败/错误/跳过，Maven 14.979 秒。此次仅修改测试与正式文档；A/B 真实 RED 已在实施计划归档。[PR #68](https://github.com/valuetodays/pointgrain/pull/68)/Main CI 见 Issue #20。MKT-05 验收范围结束后再进入 MKT-06 纠错、撤销及营销对账；不声称已具备生产异步交付或外部邀请关系认证。


## MKT-06A — 可信纠错受理、原关联与未发安全终止

基线 [Main #264](https://github.com/valuetodays/pointgrain/actions/runs/51808106730) 608/608，PR #50 合并 main 664d3f630c7c1bf05a71f1b00cc67f90e34d0da4。[实施计划](docs/experiments/MKT-06.md)。5 Java + 3 独立 JSON：[RED #266](https://github.com/valuetodays/pointgrain/actions/runs/51809460033) 616 项，608 旧项通过、8 预期不通过（4 failures、4 errors、0 skipped）；[GREEN #267](https://github.com/valuetodays/pointgrain/actions/runs/51809620390) 616/616，零失败、错误、跳过，Maven 17.375s；追加 4 Java 回归。可信纠错事实和原奖励关联原子落库；早到阻断后续发放；既有非成功计划禁止新提交，核查原核心成功或在持久屏障下确认未发并释放一次。活跃/无跟踪的空查询不释放，核心成功仍保留占用。[PR #68](https://github.com/valuetodays/pointgrain/pull/68)/Main CI 见 PR 与 Issue #20。B 才实际撤销原批次与不足协调，C 才完成对账验收；核心生产代码不变。


## MKT-06B1 — 全额原奖励撤销与不足待协调

基线 [Main #270](https://github.com/valuetodays/pointgrain/actions/runs/51809938666) 620/620，PR #51 合并 main 1730291aa64aa70202bd80a7ef93cf4ee1967e16。[实施计划](docs/experiments/MKT-06.md)。4 Java + 3 独立 JSON：[RED #272](https://github.com/valuetodays/pointgrain/actions/runs/51810962485) 627 项，620 原通过、7 预期不通过（4 failures、3 errors、0 skipped）；[GREEN #273](https://github.com/valuetodays/pointgrain/actions/runs/51811096187) 627/627，零失败、错误、跳过，Maven 21.818s。追加 3 Java 边界回归。用真实原核心 grant/batch/数量执行全额撤销，原请求固定、真实成功回执存储；不足保存原批次状态分量且不自动部分、不扣其他批次、不释放冻结、不产生负债。成功不恢复原活动预算/次数；B2 才明确部分授权和剩余责任，C 对账及阶段验收。[PR #68](https://github.com/valuetodays/pointgrain/pull/68)/Main CI 见对应 PR / Issue #20。核心生产代码不变。


## MKT-06B2 — 明确授权部分撤销与剩余责任

基线 [Main #276](https://github.com/valuetodays/pointgrain/actions/runs/51811460486) 630/630，PR #52 合并 main 81fb320d894ba0c70ea7d8c17775dcf3418eb05e。[实施计划](docs/experiments/MKT-06.md)。4 Java + 2 独立 JSON：[RED #278](https://github.com/valuetodays/pointgrain/actions/runs/51813078772) 636 项，630 原通过、6 预期不通过（4 failures、2 errors、0 skipped）；[GREEN #279](https://github.com/valuetodays/pointgrain/actions/runs/51813252079) 636/636，零失败、错误、跳过，Maven 24.577s。追加 3 Java 边界回归。通过已记录全额不足后独立可信授权（精确量、原因和身份）执行真实原批次部分撤销；不可改量/自动缩减/超额，不重做成功授权，保存已确认累计与剩余责任，预算/次数仍占用。[PR #68](https://github.com/valuetodays/pointgrain/pull/68)/Main CI 见 PR / Issue #20。授权不冻结积分，未确认核心回执不计入营销已撤金额；C 做实际对账、异常与阶段验收。核心生产代码不变。


## MKT-06C — 只读对账及阶段验收

基线 [Main #282](https://github.com/valuetodays/pointgrain/actions/runs/51813574628) 639/639，PR #53 合并 main 0a79c2763047578cb69f57e9e5a72a37bd5ae486。5 Java + 2 独立 JSON：[RED #284](https://github.com/valuetodays/pointgrain/actions/runs/51815035110) 646 项、639 原通过、7 预期不通过（2 failures、5 errors、0 skipped）；[GREEN #285](https://github.com/valuetodays/pointgrain/actions/runs/51815179620) 646/646，零失败、错误、跳过，Maven 26.195s；追加 4 Java 回归。单笔原奖励只读交叉核查真实 core grant/revoke 回执与原批次累计撤销；异常不修复、不变更预算/次数/核心余额。提前纠错错误账户、缺失/矛盾回执、未记账核心提交、外部撤销差额可报告。正式[验收矩阵](docs/acceptance/marketing-mkt-06.md) 覆盖 S063～72 已确认场景及证明边界；全库自动扫描、跨库原子快照不在本批。[PR #68](https://github.com/valuetodays/pointgrain/pull/68)/Main CI 见 PR / Issue #20。核心生产代码不变，下一阶段 MKT-07 综合验收与运营契约核查。

## MKT-07 — 运营应用契约与营销整体功能验收

基线 PR #54，main `5b80d1d210c316923bad0453f99a0bcfd42cf939`，[Main #288](https://github.com/valuetodays/pointgrain/actions/runs/51815590882) 650/650。新增 2 Java + 1 独立 JSON：[RED #290](https://github.com/valuetodays/pointgrain/actions/runs/51817853224) 新查询接口缺失导致预期 testCompile 失败；[GREEN #291](https://github.com/valuetodays/pointgrain/actions/runs/51818003473) 653/653，零失败、错误、跳过，Maven 27.318s。已发布活动 READ 授权的只读奖励状态及预算汇总，跨版本、精确最小单位、全部五种选择状态、成功撤销不释放预算，独立于核心余额。正式[实施记录](docs/experiments/MKT-07.md)及[整体验收](docs/acceptance/marketing-mkt-07.md)串联 S001～72、DEC-43～57 已确认范围。对比 MKT-00 基线积分核心生产 Java 未改变，原核心测试与场景保留。[PR #68](https://github.com/valuetodays/pointgrain/pull/68)/Main CI 见对应 PR 与 Issue #20；通过后结束本次营销阶段功能验收，不宣称生产就绪，不自动进入 UI/邀请关系等未确认阶段。

## 研发路线调整 — 先充值域，再邀请推广域（2026-12-26）

MKT-07 已完成：PR #55 合并 main `282a6b0513754593d1c05e4c6f4f13b73dffc9be`，[Main CI #294](https://github.com/valuetodays/pointgrain/actions/runs/51818434360) 653/653，零失败、错误、跳过，Maven 24.723s；Issue #20 已关闭。所有者确认在已完成的核心域与营销域之后增加充值域（RECHARGE/RCH），再开展邀请推广域及跨领域综合验收。充值负责套餐、订单、可信支付事实、购买积分独立履约、充值赠送联动、退款关联撤销及对账，具体细则下一阶段集中确认；不建设真实支付渠道、货币账户、清结算或财务管理。见 [RCH-00](docs/experiments/RCH-00.md)。本轮仅更新正式规划，不新增生产代码、测试或已确认业务决策；下一步 RCH-00 具体场景及集中决策。

## RCH-00 — 充值领域业务场景与集中决策（已确认）

已核查 main `24a83b5d1acebf2dac8b88a34219e22efd87ac5c`、PR #56 已合并；[Main CI #299](https://github.com/valuetodays/pointgrain/actions/runs/51820705523) 日志实际 653/653，零失败、错误、跳过，Maven 26.276s。读取 AGENTS、README、现有 core/marketing 验收、核心接入及场景契约后，补齐 [RCH-00](docs/experiments/RCH-00.md) 的 DEC-58～67 候选决策与 RCH-S001～32 候选验收场景。提案 [PR #57](https://github.com/valuetodays/pointgrain/pull/57) 已合并至 main `bc5cc1f60d731abfb3ef02ccc42ce83a05ef15e2`；[Push #302](https://github.com/valuetodays/pointgrain/actions/runs/51821384923)、[PR #303](https://github.com/valuetodays/pointgrain/actions/runs/51821399651)、[Main #304](https://github.com/valuetodays/pointgrain/actions/runs/51822488361)、[Main #305](https://github.com/valuetodays/pointgrain/actions/runs/51822514977) 日志均实际 653/653，零失败、错误、跳过。所有者确认全部 A 方案，见 [DEC-58～67 正式记录](docs/decisions/0011-recharge.md)，已确认决策扩展至 DEC-01～67。仅文档，未写生产代码或新增可执行测试。下一步 [RCH-01A](docs/experiments/RCH-01.md)，待确认文档合并且 Main CI 通过后进入 RED。

## RCH-01A — 固定套餐与未付款订单领域基础（实现与测试完成）

正式决策 [DEC-58～67](docs/decisions/0011-recharge.md)、计划 [RCH-01](docs/experiments/RCH-01.md)。确认文档 PR #58 已合并 main `aaf4c48dcfddfbf45ef2f07176b5faaf1360e5fb`，[Push #310](https://github.com/valuetodays/pointgrain/actions/runs/51822692403) / [PR #311](https://github.com/valuetodays/pointgrain/actions/runs/51822707150) / [Main #312](https://github.com/valuetodays/pointgrain/actions/runs/51822900843) 日志实测 653/653、零失败/错误/跳过。RCH-01A 新增 7 Java 单测 + 4 独立 JSON；[RED #314](https://github.com/valuetodays/pointgrain/actions/runs/51823066670) 为预期新领域类型缺失的 testCompile 失败，不声称执行 11 个失败测试；[GREEN Push #315](https://github.com/valuetodays/pointgrain/actions/runs/51823152629) / [PR #316](https://github.com/valuetodays/pointgrain/actions/runs/51823168524) 实测 664/664，零失败、错误及跳过，Maven 24.598s / 24.216s。新增独立 recharge 领域的 Money/RechargePackage/RechargeOrder/RechargeException，正量与显式单位、价格更新、启停、订单快照、半开窗口及首次取消时间幂等；核心和营销生产代码未改变。仅纯领域能力，SQLite、创建请求幂等、可信授权及实际账户状态校验留 B/C，未实现支付、发放或退款。最终合并及 Main CI 见 PR #59。

## RCH-01B — 独立 SQLite 持久化与请求幂等（实现与测试完成）

基线 PR #59 已合并 main `bb4c6d8628e21680c6dc93d538dff71def5cbb09`，[Main #319](https://github.com/valuetodays/pointgrain/actions/runs/51823453408) 日志实测 664/664，零失败、错误及跳过。RCH-01B 新增 9 项真实 SQLite Java 集成及 3 项独立 JSON；[RED #321](https://github.com/valuetodays/pointgrain/actions/runs/51825247479) 预期新应用/仓储类型缺失 testCompile 失败（未执行新增测试），[GREEN Push #322](https://github.com/valuetodays/pointgrain/actions/runs/51825422807) / [PR #323](https://github.com/valuetodays/pointgrain/actions/runs/51825425191) 实际 676/676，零失败、错误、跳过（Maven 30.946s / 26.139s，PersistentRechargeTest 9 项，ScenarioRunnerTest 251 项）。独立充值 SQLite 三表保存套餐、不可变管理操作回执、订单购买快照及创建身份；管理/下单分别按 caller+requestId 幂等，冲突拒绝，订单 ID 唯一，原创建重放返回原快照及当前取消事实，取消时间不变，过期由可信时钟观察。BEGIN IMMEDIATE 串行化写事务，故障注入验证回滚及可安全重试；并发独立连接同请求仅一单、冲突恰一胜者。领域、core/marketing 生产代码不变；尚未实现真实账户状态与授权、支付、发放、退款。最终合并和 Main CI 见 [PR #60](https://github.com/valuetodays/pointgrain/pull/60)，下一批 RCH-01C。

## RCH-01C — 真实账户与可信授权校验、RCH-01 阶段验收（实现与测试完成）

基线 PR #60 已合并 main `3a833679fe154ba5f08be072eb7eb599819fda83`，[Main #326](https://github.com/valuetodays/pointgrain/actions/runs/51825731540) 日志实际 676/676，零失败、错误及跳过，Maven 28.575s。新增 10 项双 SQLite 账户/应用集成测试及 3 项独立 JSON；[RED #328](https://github.com/valuetodays/pointgrain/actions/runs/51826350605) 预期新权限类型缺失 testCompile 失败；[GREEN Push #329](https://github.com/valuetodays/pointgrain/actions/runs/51826525028) / [PR #330](https://github.com/valuetodays/pointgrain/actions/runs/51826528321) 实际 689/689，零失败、错误及跳过（Maven 20.775s / 20.639s、RechargeAccountAcceptanceTest 10、原 PersistentRechargeTest 9、ScenarioRunnerTest 254）。新增必需授权端口，管理操作含管理查询、订单创建含重放、读取及取消均校验；无默认放行构造器。新订单通过公开 AccountService 查询真实账户，核对 ACTIVE、owner 类型/ID 及 scale，未开户拒绝且无隐式开户、换账户或发放；授权失败不写记录，原合法请求重放不重新判断当前账户/套餐。旧 B 夹具补显式开户与可信测试权限，原断言和 JSON 预期不变。RCH-S001～006 按[阶段验收](docs/acceptance/recharge-rch-01.md)覆盖完毕；不承诺跨库检查与写入原子、真实身份认证或支付履约。积分核心及营销生产代码不变。最终合并及 Main CI 见 [PR #61](https://github.com/valuetodays/pointgrain/pull/61)，通过后下一步 RCH-02 可信支付事实及校验。

## RCH-02 — 可信支付成功事实、金额币种核对及幂等（实现与测试完成）

基线 PR #61 已合并 main `2bf9c0818f36d3d4fc1dc4b04ec69bfcd096b053`，[Main #333](https://github.com/valuetodays/pointgrain/actions/runs/51826864198) 日志实际 689/689，零失败、错误、跳过，Maven 24.263s。新增 9 Java + 3 独立 JSON；[RED #335](https://github.com/valuetodays/pointgrain/actions/runs/51834704384) 预期新接口及类型缺失 testCompile 失败；[GREEN Push #336](https://github.com/valuetodays/pointgrain/actions/runs/51834867679) / [PR #337](https://github.com/valuetodays/pointgrain/actions/runs/51834886103) 实测 701/701，零失败、错误、跳过（28.051s / 33.596s）。新增受信来源入口、权威付款事实及来源+消息两级幂等、精确快照比对、半开付款实际时窗、异常持久化与原回执。订单 PAID 是合法付款首收投影，保留取消事实，禁止已付款再取消；按 owner 类型+ID 同事务冻结首充，跨账户、并发恰一且晚到不重排。真实核心余额仍为 0。核心及营销生产代码不变。见 [实施记录](docs/experiments/RCH-02.md)、[RCH-S007～013 阶段验收](docs/acceptance/recharge-rch-02.md)，最终合并和 Main CI 见 [PR #62](https://github.com/valuetodays/pointgrain/pull/62)。下一步 RCH-03 购买积分原请求及异常恢复，不引入真实支付渠道。

## RCH-03 — 购买积分原请求及异常恢复（实现与测试完成）

基线 PR #62 已合并 main `fe4ee41122c8ad47220aaa7b3b0c688b579d205f`，[Main #340](https://github.com/valuetodays/pointgrain/actions/runs/51835258058) 日志 701/701，零失败、错误、跳过，Maven 29.621s。新增 12 Java + 3 独立 JSON；[RED #342](https://github.com/valuetodays/pointgrain/actions/runs/51835918686) 预期新购买接口缺失 testCompile 失败；[GREEN Push #343](https://github.com/valuetodays/pointgrain/actions/runs/51836064516) / [PR #344](https://github.com/valuetodays/pointgrain/actions/runs/51836078684) 实测 716/716，零失败、错误、跳过（27.519s / 28.841s）。接受支付同事务保存 v1 原购买请求；旧 RCH-02 库首次新表创建时从原订单快照回填已接受付款。PENDING/UNKNOWN/SUCCEEDED 分别体现独立购买状态；真实核心调用、原回执核对、并发收敛、受限/关闭、回写丢失及重启恢复通过。单批永久 purchased/recharge、原账户、ANY，与营销无关；核心及营销生产代码未变。正式[实施记录](docs/experiments/RCH-03.md)、[RCH-S014～017 验收](docs/acceptance/recharge-rch-03.md)，最终合并和 Main CI 见 [PR #63](https://github.com/valuetodays/pointgrain/pull/63)。不承诺跨库原子、退款终止证明或后台可靠消息；下一阶段 RCH-04 充值赠送联动。

## RCH-04 — 充值与营销赠送联动（实现与测试完成）

基线 PR #63 合并 main `31590603ce9224e47d8f744cb75d7c80022255b7`，[Main #347](https://github.com/valuetodays/pointgrain/actions/runs/51836439614) 实测 716/716、零失败/错误/跳过，Maven 30.177s。新增 10 Java + 4 独立 JSON；[RED #349](https://github.com/valuetodays/pointgrain/actions/runs/51886940292) 预期桥接类型缺失 testCompile 失败；[Push #350](https://github.com/valuetodays/pointgrain/actions/runs/51887052331) / [PR #351](https://github.com/valuetodays/pointgrain/actions/runs/51887061353) 实际 730 项 729 通过、1 error（无条件活动夹具误带规则 schema），仅修正夹具后 [GREEN #352](https://github.com/valuetodays/pointgrain/actions/runs/51887166912) / [PR #353](https://github.com/valuetodays/pointgrain/actions/runs/51887170845) 实测 730/730，零失败、错误、跳过（21.801s / 32.854s）。新增充值域稳定可信已接受支付事件桥接，精确原实付金额、发生时间、首充、owner 类型和 ID、原目标账户及 scale；现有营销受理/履约独立、原计划重放、首次受理窗口及赠送期限不变。真实 1000 purchased + 200 gift 两批次/回执；异常、无资格、预算不足、故障和购买 UNKNOWN 均保持独立。核心与营销生产代码不变。见 [实施记录](docs/experiments/RCH-04.md)、[RCH-S018～022 验收](docs/acceptance/recharge-rch-04.md)，最终合并和 Main CI 见 [PR #64](https://github.com/valuetodays/pointgrain/pull/64)。下一阶段 RCH-05 退款、关联撤销及对账；可靠投递、退款屏障及实际支付渠道未实现。


## RCH-05A — 可信退款事实与正向履约阻断（实现与测试完成）

基线 PR #64 已合并 main `9ee0e65b1da1292f231daf9b7e52139733e5dbd0`，[Main #356](https://github.com/valuetodays/pointgrain/actions/runs/51887515646) 日志实测 730/730，零失败、错误、跳过，Maven 30.150s。RED [#358](https://github.com/valuetodays/pointgrain/actions/runs/51888053874) 预期缺新退款 API testCompile 失败；[GREEN #359](https://github.com/valuetodays/pointgrain/actions/runs/51888234595) 737/737；[Push #360](https://github.com/valuetodays/pointgrain/actions/runs/51888383654) 744/744；最终代码 [Push #362](https://github.com/valuetodays/pointgrain/actions/runs/51888526914) / [PR #363](https://github.com/valuetodays/pointgrain/actions/runs/51888532872) 746/746，零失败、错误、跳过（48.419s / 19.137s）。新增 12 Java + 4 独立 JSON。可信全额退款事实、原付款精确关联、消息/权威退款双层幂等、早到匹配、每付款唯一匹配退款、异常保留；充值领取屏障与营销事实级屏障禁止新的正向提交，原在途/UNKNOWN 空回执不认定未发，真实迟到正回执仍可确认。首充不重置，核心生产代码不变，无实际退款或积分撤销。见 [实施记录](docs/experiments/RCH-05A.md)、[验收矩阵](docs/acceptance/recharge-rch-05a.md)，最终合并及 Main CI 见 [PR #65](https://github.com/valuetodays/pointgrain/pull/65)。下一步 RCH-05B 原购买/营销赠送撤销及不足责任；跨库技术故障间隙、恢复及对账留 05C。


## RCH-05B — 原购买及营销赠送撤销与不足责任（实现及测试完成）

基线 PR #65 合并 main `d7b0ca9845368d23b8b29643b5c835bcac996a50`，[Main #366](https://github.com/valuetodays/pointgrain/actions/runs/51888913891) 日志 746/746。RED [#368](https://github.com/valuetodays/pointgrain/actions/runs/51889368974) 预期缺新撤销 API testCompile；[GREEN #369](https://github.com/valuetodays/pointgrain/actions/runs/51889552218) 754/754；[Push #370](https://github.com/valuetodays/pointgrain/actions/runs/51889716344) 764/764；最终代码 [Push #371](https://github.com/valuetodays/pointgrain/actions/runs/51889858632) / [PR #372](https://github.com/valuetodays/pointgrain/actions/runs/51889891787) 765/765、零失败、错误、跳过（34.932s / 34.561s）。新增 15 Java + 4 JSON。独立受理原已匹配退款的购买和各营销活动原批次撤销，核心足量全撤、不足整笔不扣，保持真实分量及独立责任；持久化购买同步执行证据，旧 UNKNOWN 不伪造证明；实际迟到核心正回执随后纠错；已成功营销预算/次数不恢复，既有明确部分授权不自动调用。不修改积分核心生产代码、不实际退款/负债。见 [实施记录](docs/experiments/RCH-05B.md)、[阶段验收](docs/acceptance/recharge-rch-05b.md)，最终合并及 Main CI 见 [PR #66](https://github.com/valuetodays/pointgrain/pull/66)。下一批 RCH-05C 异常恢复、独立跨域只读对账及阶段验收。

## RCH-05C — 退款异常恢复与跨领域只读对账（实现及测试）

基线 PR #66 合并 main `1ab5138b8d81b20643910ad9b211fe404d03f472`，[Main #375](https://github.com/valuetodays/pointgrain/actions/runs/51890284883) 765/765。RED [#377](https://github.com/valuetodays/pointgrain/actions/runs/51891567354) 预期缺新 API testCompile；[Push #378](https://github.com/valuetodays/pointgrain/actions/runs/51891791213) 775 项中 10 新对账断言失败（订单 paidAt 投影比较口径），修正后 [GREEN #379](https://github.com/valuetodays/pointgrain/actions/runs/51891950730) 777/777、零失败/错误/跳过（21.375s）。最终 10 Java（真实三独立 SQLite）+ 3 JSON，实测最终 Push/PR/Main CI 见 [PR #67](https://github.com/valuetodays/pointgrain/pull/67)。正常保留 05A 营销先 fence；营销写失败仍保存可信退款与消息，独立 ack、显式恢复，早到/遗留不伪造 ack；真实核心撤销回写失败重开按原请求回执补齐；只读单笔对账区分 MATCHED/WAITING/ANOMALY 及独立责任是否结清。故障期未成功营销 fence 不等于全域阻断/未发，实际回执继续原批次纠错；无生产级可靠投递、跨库原子性、真实货币退款或积分核心生产代码变更。见 [实施记录](docs/experiments/RCH-05C.md)、[验收矩阵](docs/acceptance/recharge-rch-05c.md)。下一批 RCH-06 充值域整体验收。

## RCH-06 — 充值域首期整体功能验收

基线 PR #67 合并 main `f82d961df7dbdeb268191582f0f2a9ed3c78b597`，[Main #383](https://github.com/valuetodays/pointgrain/actions/runs/51892321110) 778/778、零失败/错误/跳过（36.478s）。[RED #385](https://github.com/valuetodays/pointgrain/actions/runs/51894150883) 780 项，原 778 通过、2 新 JSON 预期因缺 ledgerAudit 测试动作 error。[GREEN #386](https://github.com/valuetodays/pointgrain/actions/runs/51894287418) 782/782、零失败/错误/跳过（22.445s）。最终新增 3 项三库端到端 Java、2 项独立 JSON（预期 783 项） 及测试专用账本 audit，核对原合同/首充、两批次与真实撤销回执、历史余额/账本独立审计、消费或冻结不足、后续充值不被旧退款扣回；新增整体验收矩阵覆盖 RCH-S001～032，保留原 653 及 778 基线；最终实际 CI 与合并证据见[PR #68](https://github.com/valuetodays/pointgrain/pull/68)。无生产代码变更或新增业务 DEC；阶段验收非生产发布，已知跨库故障屏障待恢复边界保留，未实现邀请推广。见 [实施](docs/experiments/RCH-06.md)、[验收](docs/acceptance/recharge-rch-06.md)。下一阶段邀请推广域范围规划与业务决策（尚未开始）。

## REF-00 — 邀请推广域首期规划（待所有者确认）

基线 PR #68 已合并 main `69c504e33f4060bf163f5c66279f8c97264d6304`，[Main #390](https://github.com/valuetodays/pointgrain/actions/runs/51894658199) 实测 783/783、零失败/错误/跳过（23.473s）。已有 DEC-54 和营销 invitation 组合确认双方分别作为可信受益人营销奖励，不包含邀请关系实现。新增 [REF-00 规划草案](docs/experiments/REF-00.md)、[DEC-68～77 推荐方案（未确认）](docs/decisions/0012-referral-proposal.md)：独立直接邀请、真实注册与首充资格、稳定双角色事实复用营销、原首充退款纠错/对账，28 项推荐验收场景、REF-01～05 分批实施。未改变 DEC-01～67、生产代码或可执行测试，不将规划授权视为业务确认；当前仅文档回归，RED 留所有者确认后的 REF-01A。最终合并及 Main CI 见本次 PR。

### REF-00 — 决策确认归档

草案 PR #69 合并 main `ed91ddfa19b84d1d163f52594868ce958a5f7188`，[Main #394](https://github.com/valuetodays/pointgrain/actions/runs/51895647113) 日志实测 783/783、零失败/错误/跳过（27.658s）。所有者在全部 A 的集中确认请求后回复“好，你继续做”，据此正式确认 DEC-68～77 并授权开始研发。确认文档不变更生产代码、测试或原 DEC-01～67，CI 通过后开始 REF-01A 纯领域规则。

## REF-01A — 注册事实与直接邀请纯领域规则

确认文档 PR #70 合并 main `2f545483ed4f9b692ae60e2e4d442457c91587f5`，Push #396/PR #397 实测 783/783，[Main #398](https://github.com/valuetodays/pointgrain/actions/runs/51896245436) 783/783、零失败/错误/跳过（40.894s）。RED [#400](https://github.com/valuetodays/pointgrain/actions/runs/51896380990) 预期缺 RegistrationFact/RegistrationReceipt 等类型 testCompile 失败。新增 referral 纯领域原注册事实/不可变接收记录/原 inviter 证明，owner 类型+ID、微秒严格先后、可选邀请人、无邀/待核对/有效/自邀/时间无效，错误证明拒绝，待核对解析一次及终态不可补绑。[GREEN #401](https://github.com/valuetodays/pointgrain/actions/runs/51896474325) 796/796、零失败、错误、跳过（40.795s）。最终 9 Java + 5 JSON、完整基线回归和 Main CI 见 [PR #71](https://github.com/valuetodays/pointgrain/pull/71)。见 [实施](docs/experiments/REF-01.md)、[验收](docs/acceptance/referral-ref-01a.md)。本批不含来源认证、双层幂等、owner 唯一、SQLite 持久化/并发和发放；下一批 REF-01B。无 core/marketing/recharge 生产变更及新业务 DEC。

## REF-01B — 可信注册事实及直接邀请关系持久化

基线 PR #71 合并 main `0485b33c6b75b2c03495e50c2c47b2f1b175c95f`，[Main #405](https://github.com/valuetodays/pointgrain/actions/runs/51896759641) 实测 797/797、零失败/错误/跳过（35.632s）。[RED #408](https://github.com/valuetodays/pointgrain/actions/runs/51897301490) 预期缺应用服务/仓储 testCompile 失败（9 个新测试未运行）；[GREEN #410](https://github.com/valuetodays/pointgrain/actions/runs/51897399262) 实测 806/806、零失败/错误/跳过（37.238s）。最终 10 Java + 3 JSON，最终 CI、合并及 Main CI 见 [PR #72](https://github.com/valuetodays/pointgrain/pull/72)。独立 REF SQLite、可信内部来源、注册 ID 和 source+message 双层幂等、composite owner 唯一、原事实/首收时间、防改绑、显式待匹配、真实回滚并发重开。见 [实施](docs/experiments/REF-01.md)、[验收](docs/acceptance/referral-ref-01b.md)。不实现真实注册、首充资格或积分奖励，不修改 core/marketing/recharge 生产代码。下一阶段 REF-02 注册与首充资格。

## REF-02A — 注册邀请资格及稳定双角色事实

基线 PR #72 合并 main `8595bf8d20e469483a303dbe90ae75be2f0924b2`，[Main #413](https://github.com/valuetodays/pointgrain/actions/runs/51897720976) 实测 810/810、零失败/错误/跳过（36.008s）。[RED #416](https://github.com/valuetodays/pointgrain/actions/runs/51899468089) 预期缺资格服务 testCompile 失败；[GREEN #418](https://github.com/valuetodays/pointgrain/actions/runs/51899535131) 818/818、零失败/错误/跳过（34.560s）。最终新增 9 Java + 4 JSON，最终 CI、合并及 Main CI 见 [PR #73](https://github.com/valuetodays/pointgrain/pull/73)。从可信原 BOUND 关系一次生成持久注册资格，按原受邀注册 ID 和角色确定两个独立事实身份，保留各自原账户/scale 及受邀原发生时间，不产生奖励或验证账户；未绑定的关系无正向资格。独立 SQLite 单事务、重开、旧库兼容、故障和并发测试。见 [实施](docs/experiments/REF-02.md)、[验收](docs/acceptance/referral-ref-02a.md)。下一步 REF-02B 真实首充事实资格；不改其他域正式生产代码。

## REF-02B — 真实首充邀请资格

基线 PR #73 合并 main `799258683ccf309bd731b63bbfb27453bf667dca`，[Main #421](https://github.com/valuetodays/pointgrain/actions/runs/51899874511) 823/823、零失败/错误/跳过（37.963s）。[RED #424](https://github.com/valuetodays/pointgrain/actions/runs/51907314641) 预期缺首充资格类型 testCompile；[GREEN #426](https://github.com/valuetodays/pointgrain/actions/runs/51907415677) 831/831、零失败/错误/跳过（33.306s）。最终新增 8 Java + 3 JSON，最终 CI 和 Main 见 [PR #74](https://github.com/valuetodays/pointgrain/pull/74)。按原 paymentId 读取真实 ACCEPTED/first=true 及订单 composite owner，原付款时间不早于注册，独立双角色原账户与付款原时间/金额；待匹配状态持久化、显式重放。匹配退款后新观察拒绝正向资格，历史正向资格保留，不恢复首充；充值快照与邀请写入不跨库原子，不能把资格视为营销授权，REF-04 再实现真实屏障。见 [实施](docs/experiments/REF-02.md)、[验收](docs/acceptance/referral-ref-02b.md)。无其他领域生产修改、实际支付/退款、营销或积分发放。后续 REF-02C 故障、并发和阶段验收。

回归补充：[Push #427](https://github.com/valuetodays/pointgrain/actions/runs/51907603747) / [PR #428](https://github.com/valuetodays/pointgrain/actions/runs/51907608003) 834 项中 833 通过、1 失败、0 错误/跳过，REF-02B-02 的 expected 遗漏 inviter 自身 register 返回 UNINVITED（步骤 8），导致序列错位；补齐该独立断言，未修改生产逻辑或删减场景。最终实测见 PR #74。

## REF-02C — 注册及首充邀请资格整体验收

基线 [Main #431](https://github.com/valuetodays/pointgrain/actions/runs/51907851483) 834/834、零失败/错误/跳过（23.084s），main `5a7329f8280538c2b89be1a93bdc5c833a64ff3f`。本批验收已有契约，不新增业务语义或生产代码，直接运行现有功能的故障/并发测试；[PR #434](https://github.com/valuetodays/pointgrain/actions/runs/51908566326) 846 项，845 通过、1 error（首次故障 trigger 注入前 fixture 尚未初始化 REF 表）；补齐仓储初始化，未改变断言或业务代码。新增 10 Java + 2 JSON，最终实测、合并和 Main 见 [PR #75](https://github.com/valuetodays/pointgrain/pull/75)。覆盖真实 SQLite INSERT/UPDATE 回滚、事务回调末尾失败、双账户首充与重复资格并发、resolve/qualify 竞争、早到退款、金额不匹配与 fence 故障、已关闭快照后真实退款、旧库升级、无效邀请及微秒不透明身份重开。[REF-02 实施](docs/experiments/REF-02.md)、[阶段验收](docs/acceptance/referral-ref-02.md)。历史资格不代表当前授权，快照窗口保留，不承诺真实营销 fence，下一阶段 REF-03 双角色可信营销联动。


## REF-03A — 双角色可信营销受理

基线 PR #75 合并 main `d947f9e16350fcce1d15a24c5361ed5f144c25f7`，Main #437 846/846、零失败/错误/跳过（37.772s）。[RED #440](https://github.com/valuetodays/pointgrain/actions/runs/51912552161) 预期缺桥接类 testCompile 失败。8 Java + 2 JSON（预期 856 项），最终实测 CI 及 Main 见 [PR #76](https://github.com/valuetodays/pointgrain/pull/76)。独立 referral bridge from 原持久资格、双角色真实核心账户核查/原精度、可信完整事件 envelope 与明确首充金额 binding；退款已 MATCHED 后拒绝新的首充受理/授权，注册事实独立。无自动开户、发放或撤销，无其他域生产改动。读检查不是持久营销 fence；REF-04 另实现竞态阻断。见 [实施](docs/experiments/REF-03.md)、[验收](docs/acceptance/referral-ref-03a.md)。下一批 REF-03B。


## REF-03B — 真实营销活动及独立核心履约

基线 PR #76 合并 main `c6bfcb073fdc7cfb643df68841a7f092e0cdff08`，[Main #445](https://github.com/valuetodays/pointgrain/actions/runs/51913068551) 856/856、零失败/错误/跳过（32.893s）。[RED #448](https://github.com/valuetodays/pointgrain/actions/runs/51913956781) 858 项（856 旧测试通过、2 新 JSON 预期缺 campaign action）。[GREEN Push #449](https://github.com/valuetodays/pointgrain/actions/runs/51914123475) / [PR #450](https://github.com/valuetodays/pointgrain/actions/runs/51914127986) 863/863（29.339s / 38.717s）。最终 6 Java + 2 JSON（预期 864 项），最终 CI、合并及 Main 见 [PR #77](https://github.com/valuetodays/pointgrain/pull/77)。真实四库：发布角色活动、注册固定/首充原实付比例及固定、原计划与期限、核心真实独立批次及回执、重放、预算/频控、首次门槛及窗口、禁止注册支付比例、购买账户隔离。只扩展测试组合及正式文档，无生产代码、新业务 DEC 或实际资金操作。见 [实施](docs/experiments/REF-03.md)、[验收](docs/acceptance/referral-ref-03b.md)。下一步 REF-03C 独立失败恢复、跨库故障与并发；REF-04 持久退款 fence 仍未实施。


## REF-03C — 双角色独立失败、恢复及 REF-03 整体验收

基线 PR #77 合并 main `585b4c53a9d1d5ea7b284e3b40d94fc81da3e55f`，[Main #453](https://github.com/valuetodays/pointgrain/actions/runs/51914515839) 864/864、零失败/错误/跳过（46.764s）。[RED #456](https://github.com/valuetodays/pointgrain/actions/runs/51917132336) 866 项：864 旧通过、2 新 JSON 预期动作缺失。[GREEN Push #457](https://github.com/valuetodays/pointgrain/actions/runs/51917354019) / [PR #458](https://github.com/valuetodays/pointgrain/actions/runs/51917360195) 874/874（49.129s/45.831s）。最终 11 Java + 2 JSON（预期 877 项），最终两轮、合并及 Main 见 [PR #78](https://github.com/valuetodays/pointgrain/pull/78)。真实四库：受限/关闭、显式晚开户、独立营销受理失败/核心批次写回滚/真实核心提交后营销 completion 或状态写失败、重开原回执恢复、并发双角色及同角色幂等、互斥及原活动 revision、币种/精度拒绝。UNKNOWN 不依据空查释放占用，不替换账户、不补偿另一侧；未改生产代码，未引入新 DEC。[实施](docs/experiments/REF-03.md)、[REF-03 验收 REF-S014～019](docs/acceptance/referral-ref-03.md)。下一步 REF-04A 首充退款持久屏障及提前事实；REF-04B 纠错、REF-05 对账和整体验收。


## REF-04A — 首充退款三事实持久屏障

基线 PR #78 合并 main `95ed2604d91274e12489db0dc27b98e535db1ddd`，[Main #461](https://github.com/valuetodays/pointgrain/actions/runs/51917762937) 877/877、零失败/错误/跳过（42.629s）。[RED #464](https://github.com/valuetodays/pointgrain/actions/runs/51920852037) 预期缺 ReferralRefundFence testCompile；[GREEN Push #465](https://github.com/valuetodays/pointgrain/actions/runs/51920939970) / [PR #466](https://github.com/valuetodays/pointgrain/actions/runs/51920944777) 888/888（43.193s/44.130s）。最终 11 Java + 2 JSON（预期 890 项），最终 CI、合并及 Main 见 [PR #79](https://github.com/valuetodays/pointgrain/pull/79)。仅 referral 新增可信组合回调与统一首充角色 factId，实际 payment/inviter/invitee 持久状态独立核查；正常匹配、早到、重复、异常/ID隔离、旧验证与原领取竞争、局部 fence 与 ack 写失败、历史旧 ack 及显式恢复。已领取正回执保留，不将空查作为未发或结清证明，不改其他域生产、未做实际支付或积分撤销。见 [实施](docs/experiments/REF-04.md)、[验收 REF-S020～022](docs/acceptance/referral-ref-04a.md)。下一步 REF-04B 原首充双角色奖励纠错与独立责任。


## REF-04B — 首充原双角色奖励纠错

基线 PR #79/main `49feaedc8ade55a04faf905b48f31ab2c15301a5`，Main #469 890/890、零失败/错误/跳过。[RED #472](https://github.com/valuetodays/pointgrain/actions/runs/51923532984) 如预期缺 ReferralRefundReversal testCompile。[GREEN Push #473](https://github.com/valuetodays/pointgrain/actions/runs/51923711980) / [PR #474](https://github.com/valuetodays/pointgrain/actions/runs/51923717069) 实测 896/896、零失败/错误/跳过（51.004s / 44.050s）。原 MATCHED 退款 + recharge ack + 三真实 fence 后按原 role 独立纠错；复用营销持久纠错、原核心回执和原批次全额撤销，未发与执行未证实分离，余额不足保持完整待协调责任，原核心撤销已提交而营销回写失败可显式重放。无自动部分撤销、跨批次扣减、负债、其他领域生产改动或真实退款。最终 CI 与 Main 证据见 [PR #80](https://github.com/valuetodays/pointgrain/pull/80)，[实施](docs/experiments/REF-04.md)，[验收](docs/acceptance/referral-ref-04.md)。下一步 REF-05 只读追溯、跨域责任差异及邀请域功能验收。


## REF-05A — 单笔邀请及原奖励只读对账

基线 PR #80/main `196f18e432b7d219f9b481164755873a26471e82`，[Main #477](https://github.com/valuetodays/pointgrain/actions/runs/51924036432) 897/897、零失败/错误/跳过（47.152s）。[RED #480](https://github.com/valuetodays/pointgrain/actions/runs/51924568768) 预期缺 ReferralRewardAudit testCompile。[首轮 #481](https://github.com/valuetodays/pointgrain/actions/runs/51924808028) 902 项 1 失败，夹具消费时注册积分优先于首充积分，调整顺序不改核心扣减或断言。只读按 registrationId/paymentId 核对原直接关系、资格、真实订单/付款/退款、三实际 fence 与 ack、双角色原营销事实及冻结资格决策、原计划/状态、核心回执与已撤数量及待撤责任，发现真实回执未回写、旧 ack 等差异，不调用履约/纠错/重放。营销仅通用 FactAudit 增加原冻结资格决策，不改 schema 或业务规则；不改 CORE/RCH 生产。新增 6 Java + 2 JSON（预期 905 项），最终实际 CI 见 [PR #81](https://github.com/valuetodays/pointgrain/pull/81)。[实施](docs/experiments/REF-05.md)、[REF-S027 验收](docs/acceptance/referral-ref-05a.md)。REF-05B 继续四库整体场景、核心账本独立审计和阶段验收。


## REF-05B — 邀请推广域首期整体验收

基线 PR #81/main `6abe5ad2f8307300f58c93538262151851fe4409`，[Main #485](https://github.com/valuetodays/pointgrain/actions/runs/51925224355) 905/905、零失败/错误/跳过（27.369s）。[RED #487](https://github.com/valuetodays/pointgrain/actions/runs/51927151933) 907 项，原 905 通过、2 JSON 预期缺 fulfillPurchase 测试动作。新增 2 Java + 2 JSON：真实独立四库 A→B→C 注册、首充、购买及双角色奖励、真实消费与 B 全额退款，原购买/首充批次撤销，C 直接奖励无二级归因，B 后续不同账户真实充值非首充；六账户独立核心账本和历史余额核对；另测原消费短缺、冻结及过期，足量另一角色仍撤销、显式释放后只纠正原批次。覆盖 REF-S001～028 整体矩阵；不改任何生产代码或业务 DEC。修复 PR #81 意外覆盖的 scenario-contract.md：从 PR #80 实际 main 完整原文恢复，保留 REF-05A 新段并追加 B（不变更既有契约）。最终实测 CI 与 Main 证据见 [PR #82](https://github.com/valuetodays/pointgrain/pull/82)。[实施](docs/experiments/REF-05.md)、[整体验收](docs/acceptance/referral-ref-05.md)。下一阶段跨领域综合业务场景验收；非生产发布，无实际货币退款/可靠调度/跨库原子承诺。
[GREEN Push #489](https://github.com/valuetodays/pointgrain/actions/runs/51927361844) / [PR #490](https://github.com/valuetodays/pointgrain/actions/runs/51927368584)：909/909、零失败/错误/跳过（45.630s / 48.298s）。


## CROSS-01 — 同账户四域综合验收

基线 PR #82/main `11a82b2b6b60c9db8f554448663ee780372134d5`，Main #493 实测 909/909、零失败/错误/跳过。新增 2 个独立 JSON 与仅测试夹具动作，真实四库、同一 B 账户购买/充值赠送/邀请注册/首充赠送，原全额退款各原批次独立撤销；原赠送消费短缺时不扣其他可用余额，原责任全保留且购买/邀请可独立结清，后续同账户充值非首充且旧退款重放不扣新批次。A/B 实际账本及历史余额。无生产代码或 DEC 变更。[实施](docs/experiments/CROSS-01.md)、[验收](docs/acceptance/cross-domain-01.md)、[PR #83](https://github.com/valuetodays/pointgrain/pull/83) CI 证据。CROSS-02 补综合竞争/恢复及总验收。

[RED Push #495](https://github.com/valuetodays/pointgrain/actions/runs/51930315940)：911 项、原909通过、2新场景预期缺 rechargeCampaign 动作（0失败、2错误、0跳过；48.997s）。


## CROSS-02 — 跨领域退款竞态、恢复与首期整体验收

基线 PR #83/main `a4b49192a1ee6d3fdd3526af1f3cc34a3d3a1dcc`，[Main #499](https://github.com/valuetodays/pointgrain/actions/runs/51930675548) 911/911、零失败/错误/跳过。新增两个独立 JSON、测试夹具，不改生产代码和 DEC。三真实旧领取线程、退款空查 WAIT_EXECUTION、未领取角色可证未发、新领取阻断、真实迟到核心授予及业务写回异常；三原撤销真实提交后各业务库回写故障，两域独立只读对账与显式原回执恢复，独立账本及历史余额，注册原批次保留。汇总 CORE/MKT/RCH/REF 原验收矩阵及 CROSS-01/02；非生产发布，不扩大范围。[实施](docs/experiments/CROSS-02.md)、[首期整体验收](docs/acceptance/cross-domain.md)、[PR #84](https://github.com/valuetodays/pointgrain/pull/84) 最终 CI 证据。

[RED Push #501](https://github.com/valuetodays/pointgrain/actions/runs/51931663438)：913 项，原 911 通过，2 新 JSON 预期缺 raceCrossClaims/faultCrossReversal 动作（0失败、2错误、0跳过，49.440s）。


最终 [GREEN Push #503](https://github.com/valuetodays/pointgrain/actions/runs/51932012144) / [PR #504](https://github.com/valuetodays/pointgrain/actions/runs/51932017504) / [Main #505](https://github.com/valuetodays/pointgrain/actions/runs/51932207494)：913/913、0 失败/错误/跳过（45.991s / 44.050s / 50.491s），main `e74f0d3ab661be8c275bdd21bb98cc9f99522808`。首期四领域功能验收通过，非生产发布。

## DOC-01 — 首期工程文档收尾

基线 PR #84/main `e74f0d3ab661be8c275bdd21bb98cc9f99522808`、Main #505 913/913。整理 [功能清单](docs/features.md)、[中文开发者接入指南](docs/developer-guide.zh-CN.md)、[英文开发者接入指南](docs/developer-guide.md)、[英文 README](README.md) 与 [中文 README](README.zh-CN.md)；保留各原 DEC/阶段矩阵，更新旧核心指南的充值规划状态及综合验收 CI 实证。只改文档，无业务/生产代码、测试、pom 或工作流变动；不执行真实 LinkBox 接入/正式发布，未指定开源许可证（需所有者决定）。全量 CI 及合并证据见本阶段 PR。

## DOC-02 — 系统介绍及可执行场景索引

基线 `5440b7ed750360b5183c41af3349baf7dfd8c6e2`，[Main CI #509](https://github.com/valuetodays/pointgrain/actions/runs/51933523911) 913/913、零失败/错误/跳过（58.409s）。按所有者要求新增 [系统介绍](docs/pointgrain-introduction.md)、[业务场景及测试证据](docs/pointgrain-business-scenarios.md)，双语 README 增加导航。文章 198 项（CORE 62、MKT 72、RCH 32、REF 28、CROSS 4），每行关联真实 JSON 或基线 Java 测试方法，非一行一测试的承诺；306 JSON 与动态测试一一对应。静态核对相对路径、JSON ID、Java 方法行及表格覆盖，未新增业务决策、生产代码、测试或真实系统接入。全量 CI 及合并结果由本阶段 PR / Main CI 记录。

## DOC-03 — PointGrain 项目标识统一

统一项目品牌 PointGrain、GitHub 仓库名 `pointgrain`，Maven artifactId `pointgrain`、name `PointGrain`，groupId、版本、Java 包名及已验收业务规则不变。同步双语 README、两篇文章、开发者指南、历史文档中的仓库链接及测试注释；历史 CI/PR/提交 SHA 和实际测试证据不改。正式文章路径为 [系统介绍](docs/pointgrain-introduction.md)、[业务场景](docs/pointgrain-business-scenarios.md)。基线 `73ecc547f72652f91b984ce10be9a114362bcbfe`，Main #513 913/913；项目标识统一后的回归验收见本阶段 PR 与 Main CI。


## DOC-04 — 项目文档标识清理

按所有者要求，移除双语 README 中不必要的历史名称及兼容说明，删除已被两篇正式文章替代的迁移提示文件。正式文档、Maven 坐标、Java 包名、业务实现、测试和已有 CI 证据不变；静态检查当前树的名称及内部链接，全量 CI 由本阶段 PR 与 main 记录。

## DOC-05 — 面向读者的文档精简

按所有者确认，将双语 README、系统介绍、业务场景清单及功能清单中的历史提交、CI 编号、构建耗时和重复版本说明从正文移除，保留验收时的实际测试统计及功能边界，链接正式验收报告。场景清单中固定版本的 Java 方法链接和 JSON 场景链接原样保留；原验收、决策、实验及研发证据不变。基线 DOC-04/main `c20ff956643a4f6dcfcbfab51649a47276faaf4b`、[Main CI #520](https://github.com/valuetodays/pointgrain/actions/runs/51957010313) 913/913、零失败/错误/跳过。本次仅文档调整，不改业务、测试、Maven 或工作流；全量 CI 证据由本阶段 PR 与 main 记录。
