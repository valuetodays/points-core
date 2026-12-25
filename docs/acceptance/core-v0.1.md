# 积分核心域 V0.1 阶段性验收

日期：2026-12-25。性质：参考实现功能验收，不是生产发布、API 兼容性承诺或 Maven 正式版本发布。代码基线 main `17d34e549c218dbb93e4587865bcdf3799ad936d`，PR #18，EXP-00～09。现有 pom 版本仍为 0.0.1-SNAPSHOT；V0.1 是设计/验收里程碑。

## 1. 验收结论

**已确认的核心交易与账户生命周期功能可进入下一阶段外部业务设计及原型接入。** 已完成单账户、精确资产、受控交易、原回执、历史及内部对账。未证明任意未来业务均无需变更，也未达成生产就绪。此文不新增业务规则；如原草案与后续已确认 DEC 冲突，以后者为准。详见[原设计草案](../design/core-domain-v0.1.md)、[对外接入指南](../design/core-integration-v0.1.md)、各阶段 [PROGRESS](../../PROGRESS.md)。

## 2. 设计条目覆盖矩阵

“已覆盖”指实现及已有组合测试支持该主题，不等于逐条候选场景独立测试通过；“部分”指必须明确的能力边界。

| 原设计编号 | 已确认契约 / 实验 | 判定及边界 |
|---|---|---|
| CORE-01～04 | DEC-0001、01～09；EXP-01/02/08 | 已覆盖。通用来源、所有者、独立领域；部署不限定；不提现、转赠、透支、货币账户 |
| ACC-01～03 | DEC-02/03/06/37/38；EXP-01/02/09 | 已覆盖。独立账户、正式幂等开户、无隐式创建；不按 owner 自动选账户 |
| ACC-04～06 | DEC-11/16/19～24/39～42；EXP-03～05/09 | 已覆盖当前规则。总可用不等于用途合格或授权；关闭终态，无人工复开 |
| AST-01～05 | DEC-01/04～06/10～17/30；EXP-01～06 | 已覆盖。独立批次、精确固定单位、属性、状态分量；零 FINAL 是明确例外 |
| TIME-01～04 | DEC-10～13/19～24；EXP-03/05 | 已覆盖。微秒、半开区间、到期与登记分离、到期冻结收尾 |
| TIME-05 | DEC-10/27/29；EXP-03/06 | 已覆盖不改原期限与补偿独立发放；专门延期操作未实现 |
| SCOPE-01～04 | DEC-14～16/19～24；EXP-04/05 | 已覆盖。单请求可选一个精确用途；复杂表达式及业务权限在外 |
| TX-01～09 | DEC-06～36；EXP-02～07 | 已覆盖八类交易及查询；开户与状态历史独立、不混入积分流水 |
| TX-10 | DEC-06/16/25/38；EXP-02/04/06/08 | 已覆盖单账户原子、跨账户独立请求；无跨账户原子批处理 |
| TX-11 | DEC-29/36/39～42；EXP-06/07/09 | 部分。可利用受控操作与来源追溯；没有运营审批、授权主体认证、通用调整 API |
| RES-01～04 | DEC-19～24；EXP-05 | 已覆盖。固定批次、分次处理、超额拒绝、截止仅提示；外部超期协调 |
| DED-01～04 | DEC-14～18/19～24；EXP-04/05 | 已覆盖。最早截止、同期限性质优先、规则版本与真实分配；无在线策略运营页 |
| REF-01～04 | DEC-25～27/30；EXP-06 | 已覆盖。原交易逐批次逆序退、过期退回失效、不代表现金退款 |
| REV-01～03 | DEC-28～30；EXP-06 | 已覆盖。明确批次、全有全无、结构化不足，不追回其他批次 |
| LOG-01～03 | DEC-09/18/30～36/42；EXP-02/04/06/07/09 | 已覆盖成功事实和历史；拒绝及未知结果由外部判断，非持久失败审计；无全局因果顺序 |
| LOG-04～05 | DEC-30/33～36；EXP-06/07 | 已覆盖。精确守恒、独立投影核对、单账户可见账本；非全库取证 |
| SAFE-01～03 | DEC-07/18/30/38；EXP-02～09 | 已覆盖本地事务、原身份查询重试、故障注入与并发；不代表跨节点 SLA |
| SAFE-04 | DEC-25/29/36/39/42；EXP-06/07/09 | 部分。核心验证关联和隔离，拒绝并报告不一致；外部授权、操作审批、差错工单与防篡改审计未实现 |
| EXT-01～02/04 | DEC-06～42；EXP-08/09 | 已覆盖 Java 应用契约及八项外部模拟；没有 HTTP API、真实会员/营销/邀请/团队系统 |
| EXT-03 | DEC-31～36 明确为只读账本；EXP-08 缺口 | 未实现可靠事件发布、outbox、补发与消费者去重协议 |

## 3. 原设计 V01～V18 代表性验收

| 编号 | 结果 | 直接证据（测试或实验） |
|---|---|---|
| V01 重复发放 | 覆盖 | GrantServiceTest.grantsIndependentBatchesAndReplaysOriginalReceiptAfterReopen |
| V02 并发超额消费 | 覆盖 | ConsumptionServiceTest.s039IndependentConcurrentConsumersCannotOverdraw；EXP-04 |
| V03 用途不符 | 覆盖 | EXP-04 S006～S009、合格余额不足及混合消费；ExternalBusinessContractTest 会员/新用途 |
| V04 先限时后永久 | 覆盖 | EXP-04 确定性扣减场景、DEC-15 |
| V05 过期不依赖清理 | 覆盖 | EXP-03 S010～S014、LifecycleServiceTest.s014ConcurrentScansRegisterEachBatchOnce |
| V06 到期后的结算释放 | 覆盖 | ReservationServiceTest.expiryScanAndExpiredReleaseAreSeparateFacts；外部用量计费案例 |
| V07 不超预留结算 | 覆盖 | EXP-05 超额场景及 ReservationServiceTest.identitiesOwnershipAndFailedRequestReuse |
| V08 部分退款逆序 | 覆盖 | CorrectionServiceTest.refundReversesOriginalAllocationAndKeepsHistoricalReceipt |
| V09 到期退款不恢复 | 覆盖 | CorrectionServiceTest.refundExpiredAfterScanAddsOnlyNewExpiredFact |
| V10 撤销不足 | 覆盖 | CorrectionServiceTest.secondRevocationEffectFailureRollsBackAndShortfallContainsExactState |
| V11 响应未知 | 覆盖核心语义 | ExternalBusinessContractTest.recoveryAfterLostResponseUsesOriginalRequestNotAnotherGrant；同 JVM 重开模拟，不是真实网络断链 |
| V12 受限期间收尾 | 覆盖 | AccountStateTest.restrictedAccountCanFinishEveryExistingTransactionKind |
| V13 外部业务接入 | 覆盖模拟契约 | ExternalBusinessContractTest 全部 8 项使用正式开户，无生产业务系统 |
| V14 守恒/对账 | 覆盖 | LedgerServiceTest.independentAuditDetectsHeaderMismatchEvenWhenProductionProjectionWorks 等和 EXP-06/07 |
| V15 历史永久积分迁移 | 部分，未完成生产验收 | LifecycleServiceTest.s026ReadsUnmodifiedExp02DatabaseAndReplaysOriginalGrant、AccountLifecycleUpgradeTest；仅核心旧 schema 兼容，不包含外部余额导入 |
| V16 事件重复/迟到 | 未实现 | 没有 outbox/投递端/消费者去重；请求幂等不可替代事件交付 |
| V17 同身份不同语义 | 覆盖 | GrantServiceTest.sameIdentityDifferentContentConflictsAcrossAccounts；各操作域原回执测试 |
| V18 已释放后迟到成功 | 覆盖核心门禁 | ReservationServiceTest.settleForwardReleaseReverseAndFinalCloses 等；外部迟到协调不在核心 |

16 项核心语义覆盖（含模拟、局部作用域），1 项部分覆盖，1 项未实现。不宣称原始 106 项候选问题逐项通过。

## 4. 实际验收证据

[Push CI #78](https://github.com/valuetodays/points-core/actions/runs/51730164909)、[PR CI #79](https://github.com/valuetodays/points-core/actions/runs/51730168718)、[Main CI #80](https://github.com/valuetodays/points-core/actions/runs/51730277227) 均实测 260/260，0 失败、错误、跳过。Main #80 日志确认 JDK 25.0.5.1、Maven 3.9.15、Maven 14.784 秒，CI verify 阶段 19 秒。133 项 ScenarioRunnerTest（127 JSON 动态场景 + 6 运行器负对照），其余 127 项其他测试（包括 jqwik 性质测试、服务、SQLite 集成及 8 项外部模拟、3 项旧库集成）。测试项数不是业务决策/断言数。没有覆盖率百分比、生产压测或 Python 一致性实测证据。

## 5. 剩余工作与建议顺序（非新增决策）

| 缺口 | 建议触发条件 |
|---|---|
| 营销/邀请领域 | 立即进入独立需求设计、场景与决策；调用本核心，不直接写资产/账本 |
| 可靠事件交付、跨域失败协调 | 当真实接入要求异步通知/自动补偿时独立定义交付责任、身份、重试及对账；在需要前不假定已支持 |
| 生产原积分迁移 | 在接入既有 系统 前先做来源数据映射、永久权益保留、数量核对、试迁与备份；不能仅以旧库测试代替 |
| 关户最终性 | 业务确需终止退款责任时独立决策；目前未全额退款即可长期不能关闭，允许 RESTRICTED |
| 生产服务化、权限、审批、审计与容量 | 具体部署前验收；SQL 并发测试不是吞吐、SLA 或跨节点证明 |
| Python 实现与跨语言契约 | JSON 已有可移植资产；EXP-09 生命周期目前 Java 集成测试为主，Python 重放和正式 wire schema 未实现 |
| 版本与发布 | 本阶段不改 Maven 版本、不打 release、不承诺稳定二进制/网络 API；正式发布需独立确定发布条件 |

本阶段只补验收和接入文档，不改生产业务代码或 schema；不擅自扩充 DEC-01～42。
