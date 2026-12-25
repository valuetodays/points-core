# RCH-01：固定套餐、订单及状态管理

状态：RCH-01A/B/C 实现及测试完成；整体阶段验收见 [RCH-01 验收矩阵](../acceptance/recharge-rch-01.md)，最终合并及 Main CI 见 PR #61。依据 [DEC-58～61](../decisions/0011-recharge.md) 及 [RCH-00](RCH-00.md) RCH-S001～006。首期不收付款、不发积分、不触发营销、不实现退款。

## 实施批次

| 批次 | 验证内容 | 退出门槛 |
|---|---|---|
| RCH-01A | 固定套餐条款、单币种/金额 scale、正量与精确单位、启停及更新、订单不可变购买条款、创建时间/截止、取消/过期纯领域语义 | 真实 RED 后最小领域实现；Java 单测、独立 JSON；覆盖 S001～003、S006 的纯领域部分 |
| RCH-01B | 独立充值 SQLite 持久化、管理操作与创建请求身份幂等、同语义重放原订单（含关闭/过期状态和历史购买条款）、冲突拒绝、并发原子写入及故障重开 | 真实 SQLite 集成与 JSON，覆盖 S001～004、S006 的应用/持久化部分 |
| RCH-01C | 使用核心公开 AccountService 查询已开户 ACTIVE 账户、OwnerRef、scale（禁止自动开户或更换目标）、可信创建权限边界；跨库不承诺原子，实际支付后发放时重新校验核心门禁 | S005 真实核心账户测试，RCH-S001～006 全部确认，完整回归与验收 |

A 只用独立充值包内领域对象及可信时钟输入，不为后续支付/退款预建状态机框架或通用网关。采用现有 Maven 工程与独立 `io.github.valuetodays.points.recharge` 包；复用无业务专用分支的公开量/身份契约，不更改核心生产代码。B 的独立 SQLite 文件不读取或写入 core 数据表。C 通过公开账户服务执行目标核验；所有创建/管理授权为可信应用入口，真实认证系统不在本期范围。

## 业务断言

- 单部署币种与金额 scale 明确；金额/积分使用正 long 最小单位；scale 0～18，不使用浮点、换汇或舍入。套餐稳定标识，改变后的订单仍以创建时快照为准；停用后不得新下单，原订单不撤销。
- 下单记录明确账户及稳定受益人、套餐及购买条款、创建时间和绝对截止；时刻精确到微秒，窗口起点含、截止不含。示例 30 分钟由部署配置，不写死生产规则。业务层不使用不受信任客户端时钟。
- 采用未付款待确认、取消、自然过期的最小状态；自然过期为观察时点状态，取消有可信时刻且幂等；不把取消/过期解释为确认未收款。RCH-02 才加入可信付款事实及迟到付款关联。
- 同创建请求语义重放原订单，不重新校验当前套餐条款来改变合同；新的请求必须检查启用、真实账户归属及权限。变更同身份参数拒绝，重复不能延长截止。
- 测试遵循 [场景契约](../design/scenario-contract.md)，独立 JSON 动作在测试实现时注册并补充具体契约；then 不用于生成实际结果。Java 测试覆盖边界及真实 SQLite 故障、并发、重开。

各实施批次必须先 RED 后 GREEN，补充新场景/必要回归后核查 PR CI、合并及 Main CI，更新 PROGRESS 和阶段验收；不伪造未执行的验证。

## RCH-01A 实际证据

基线 Main #312 653/653。7 个 Java 单测（RechargeOrderTest）及 4 个 JSON（scenarios/recharge/rch-01a-01～04.json，动作 recharge.orderLifecycle）。[RED #314](https://github.com/valuetodays/points-core/actions/runs/51823066670) 是预期缺少领域类型而 testCompile 失败；[GREEN #315](https://github.com/valuetodays/points-core/actions/runs/51823152629)、[PR #316](https://github.com/valuetodays/points-core/actions/runs/51823168524) 日志均实际 664/664，零失败、错误、跳过，ScenarioRunnerTest 248、RechargeOrderTest 7。S001～003、S006 的纯领域部分通过；不是完整 RCH-01 验收。实际持久化、创建身份/授权及 core 账户验证留 B/C。未修改核心或营销生产代码。[PR #59](https://github.com/valuetodays/points-core/pull/59) 记录最终 CI。

## RCH-01B 实际证据

[Main #319](https://github.com/valuetodays/points-core/actions/runs/51823453408) 664/664。9 个 Java 真实 SQLite 集成测试（PersistentRechargeTest）和 3 个独立 JSON（scenarios/recharge/rch-01b-01～03.json，recharge.persistedOrder）。[RED #321](https://github.com/valuetodays/points-core/actions/runs/51825247479) 预期新类型缺失 testCompile 失败；[GREEN #322](https://github.com/valuetodays/points-core/actions/runs/51825422807) / [PR #323](https://github.com/valuetodays/points-core/actions/runs/51825425191) 日志实际 676/676、零失败/错误/跳过。RCH-S001～004、006 应用/持久化部分已验证；S005 账户状态与可信权限待 C，不宣称整体 RCH-01 验收。

- 最小实现：独立 recharge.application 端口及服务、recharge.infrastructure SQLite 实现；三表 recharge_package、recharge_package_operation、recharge_order。管理与下单为各自独立 caller+requestId 命名空间，管理重放返回保存的原操作快照，不再次执行；订单重放比较 orderId、packageId、beneficiary、accountId，读取原条款和已提交取消事实，不重新取套餐或延长截止。新订单 ID 不可复用。可信 Clock 截断到微秒，部署期限不是创建请求字段；过期为只读推导，不改变原事实。
- SQLite BEGIN IMMEDIATE 将读身份、验证、写业务和记录合为一事务，唯一约束作防线；读操作 query_only。管理及下单分别注入 SQL trigger 写入失败，验证无半写和失败请求可重试；独立连接并发同一请求仅一订单，不同语义请求恰一胜者。此阶段不证明跨库原子性、生产吞吐或真实权限。最终 CI 见 [PR #60](https://github.com/valuetodays/points-core/pull/60)。

## RCH-01C 实际证据

[Main #326](https://github.com/valuetodays/points-core/actions/runs/51825731540) 676/676。10 项 Java 真双库测试（RechargeAccountAcceptanceTest）和 3 个独立 JSON（scenarios/recharge/rch-01c-01～03.json，recharge.accountGate）；[RED #328](https://github.com/valuetodays/points-core/actions/runs/51826350605) 预期新授权类型缺失 testCompile 失败，[GREEN #329](https://github.com/valuetodays/points-core/actions/runs/51826525028) / [PR #330](https://github.com/valuetodays/points-core/actions/runs/51826528321) 实测 689/689，零失败、错误、跳过。完整 RCH-S001～006 阶段覆盖见矩阵。

- RechargeService 必须注入核心公开 AccountService 与 RechargeAuthorization；无宽松默认构造器。创建请求/套餐管理先校验可信调用者与目标的外部权限（含重放），订单读取及取消按已保存目标校验，套餐管理查询须管理权限。外部凭证的真实认证及复杂代付/组织 ACL 不在本库内。
- 原合法订单同身份重放先过当前权限，随后返回保存快照及已提交取消事实，不重新检查账户/套餐；仅新订单在充值写事务内使用公开 core 账户读取校验 ACTIVE、OwnerRef、scale。不存在跨库原子锁，若下单后账户发生变化，RCH-03 实际发放重新走核心门禁。测试不自动开户（开户及状态变更为明确测试夹具），不产生积分或资金交易。旧 B 测试保留断言及 JSON 预期，仅加真实开户和可信测试权限；核心及营销生产代码未改。最终 CI 见 [PR #61](https://github.com/valuetodays/points-core/pull/61)。
