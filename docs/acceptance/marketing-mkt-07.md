# MKT-07 营销功能整体自动化验收

依据 [MKT-00 业务场景](../experiments/MKT-00.md)、[MKT-07](../experiments/MKT-07.md)、[DEC-43～57](../decisions/0010-marketing-proposal.md)。本验收为 Java 25 / SQLite 参考实现的业务功能回归，不是生产上线认定。72 是业务场景映射数量，不等于独立测试项数量。

## 1. 业务场景覆盖索引

| 场景 | 阶段证据 | 覆盖范围 |
|---|---|---|
| S001～S012 | [MKT-01](marketing-mkt-01.md)，[MKT-02](marketing-mkt-02.md)，[MKT-05](marketing-mkt-05.md) | 草稿、发布、授权、配置、版本、并发修改、生命周期、历史、实际不发/恢复 |
| S013～S030 | [MKT-02](marketing-mkt-02.md)，[MKT-05](marketing-mkt-05.md) | 可信事件、事实/消息双层重放、时效、条件、资格、独立账户归属边界 |
| S031～S049 | [MKT-03](marketing-mkt-03.md)，[MKT-04](marketing-mkt-04.md)，[MKT-05](marketing-mkt-05.md) | 次数、时区、自然周期、真实并发、精确量、比例、期限、用途、互斥/叠加、独立基础积分 |
| S050～S054、S056 | [MKT-04](marketing-mkt-04.md)，[MKT-05](marketing-mkt-05.md) | 预算、真实抢占/发布竞争、确定未发释放、原子失败 |
| S055～S062 | [MKT-05](marketing-mkt-05.md) | 真实履约、未知占用、核心回执回写失败、原请求恢复、迟到屏障、暂停旧计划、双受益人独立 |
| S063～S072 | [MKT-06](marketing-mkt-06.md)，MKT-07A-01 | 可信纠错、原批次撤销、明确授权部分撤销、独立责任、异常核对及跨版本统计 |

早期阶段矩阵中的待后续验证事项由后续对应矩阵与本轮统一回归串联；外部认证、支付/邀请事实真实性及生产运维并未被自动化证明。各矩阵保留具体测试名称、独立 JSON 及阶段证据。

## 2. 可用运营应用契约

| 入口 | 可验证职责 |
|---|---|
| PersistentCampaignAdministration | createDraft/saveDraft、read、preview、publish、pause/resume/end；可信 actor 授权、版本冲突、发布原因、历史不变；逻辑配置预览不发放，真实 publish 的写事务校验实际占用，预览非预算预留或并发发布保证 |
| CampaignMatchPreview | 内部匹配预览，不受理、不占用、不执行奖励；外部授权由可信适配器执行 |
| PersistentRewardIntake | 可信事件/资格/奖励原子受理，返回原快照及当前选择状态；预算拒绝与无资格不算到账 |
| PersistentRewardFulfillment | 只按冻结原计划请求、核查恢复、证明未发才安全终止 |
| PersistentRewardCorrection | 可信纠错、原关联、全额原批次撤销、明确部分授权、已确认及剩余责任 |
| PersistentRewardAudit | 单事实/活动只读核对，报告 MATCHED/WAITING/ANOMALY；不自动补记或修复 |
| PersistentCampaignRewardQuery | 已发布活动的跨版本五状态计数、精确预算占用/上限/剩余/历史成功；既有 READ 授权；从营销记录统计，独立于核心余额和对账验证 |

S072 新增组合回归：真实领取/发放/未知、预算拒绝、终止释放、成功撤销后不返还配额、重放、活动隔离与历史发布、数据库重开。独立 JSON `scenarios/marketing/mkt-07a-01.json` 与 RewardFulfillmentTest 的 campaignSummary 两项测试。

## 3. 证明边界与核心回归

- 对比 MKT-00 基线 `9b8a7a965077fa280538b532df69e34dfd30d157` 和本次 GREEN `7e626658e192351df5212870448dde5400c0ad0e`：243 个差异文件中，没有积分核心域生产 Java 文件变化；原核心 JSON 文件无变化；原 Java 测试文件未删改，仅公共 ScenarioRunner 增加营销场景分发及新增夹具。原 260 项纳入全量回归，不将 653 项误称为新增营销测试。
- [GREEN #291](https://github.com/valuetodays/points-core/actions/runs/51818003473) 实际 653/653，零失败、错误、跳过；其中 ScenarioRunnerTest 244 项；最终 PR/Main CI 见对应 PR 与 Issue #20。
- 只验证本库确定性的业务规则及真实 SQLite/Core 调用。没有生产部署、真实外部身份/事件系统、统一运营 UI/HTTP、审批、可靠消息、定时自动恢复、跨库原子快照、全库扫描、容量 SLA、完整邀请关系或其他营销产品。仍在 Maven 开发快照，不自动发布。
- MKT-07 为已确认营销阶段的收口；后续 UI、邀请关系等设计属于下一阶段，待所有者确认范围及新业务决策。
