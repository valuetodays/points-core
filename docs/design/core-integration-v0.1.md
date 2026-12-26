# 积分核心域 V0.1 外部业务接入指南

适用：Java 参考实现，依据 DEC-01～42；不是 HTTP API 规范或最终跨语言 SDK。本文归纳当前真实公开应用方法，非新增契约。以[阶段验收](../acceptance/core-v0.1.md)为范围。

## 1. 职责分离

外部业务决定账户归属、权限、事件真实性、活动资格、赠送数量、期限与用途、支付金额、补偿策略，并持久化业务事件和稳定操作身份。核心处理数量、资产、状态、分配、并发、幂等、回执及内部账本。外部业务不得调用 FoundationStore/GrantStore 的底层写入方法、直接修改 SQLite 或伪造交易；这些属于内部端口/测试元数据设施。核心不发出“注册/会员/邀请”等专用命令。

## 2. 应用契约索引

| 目的 | 类及方法 | 输入/结果关键语义 |
|---|---|---|
| 账户开户、查找 | AccountService.open / account / findOpen | AccountLifecycle.Open 含 caller、requestId、accountId、OwnerRef、scale、SourceRef；空账户及原回执 |
| 账户门禁 | AccountService.transition / findTransition / history | 预期修订号、操作、来源、原因；状态历史与资产流水分离 |
| 发放 | GrantService.grant / findGrant | GrantRequest 含单账户、同一请求多个 GrantItem；原批次、窗口、回执 |
| 当前余额 | GrantService.balance / snapshot / assets / eligibleBalance | 分清总可用、待生效、冻结、用途合格余额及批次；读取不锁定额度 |
| 即时消费 | GrantService.consume / findConsumption | ConsumptionRequest；单账户正数量、可选用途、来源、原实际分配 |
| 冻结 | GrantService.freeze / findFreeze / findReservation / reservationView | Reservation.Freeze；固定批次、用途、数量、可选处理期限（不自动解冻） |
| 结算/释放 | GrantService.act / findReservationAction | Reservation.Action 指向原预留，PARTIAL、FINAL、RELEASE；FINAL 同一事务结算并释放余量，可零结算 |
| 过期 | GrantService.expire / findExpiration | ExpirationRequest；单账户扫描登记。到期本身不依赖此调用；相同请求不重新扫描 |
| 退款 | GrantService.refund / refundable / findRefund | Correction.Refund 指向实际消费或结算；返还原批次属性，到期则直接失效 |
| 撤销 | GrantService.revoke / revocable / findRevocation | Correction.Revoke 指向原发放及明确批次数量，整笔不足拒绝并返回结构化 Shortfall |
| 流水 | LedgerService.page / detail | Ledger.Filter、Ledger.Ref（交易类型 + ID）；支持过滤及游标，静态账本不重不漏 |
| 历史及对账 | LedgerService.historical / audit | 统一观察时刻、独立还原与对账 PASS/FAIL/INCOMPLETE；技术失败也可能抛出 |

构建入口：`new SqliteGrantStore(path)`，注入可信 Clock；三个 Service 共享同一存储实例或同一 SQLite 文件。真实用法参考 `src/test/java/io/github/valuetodays/points/integration/ExternalBusinessContractTest.java` 与 `AccountLifecycleUpgradeTest.java`，均为已执行测试；不是建议直接把 JDBC 文件暴露给用户。

## 3. 输入与操作身份

- accountId 是稳定、全局唯一且不复用的账户标识；OwnerRef 只是通用类型与标识，不是访问授权。独立账户明确指定，不自动合并或借用。
- Quantity 使用非负 long 最小单位及固定 scale（0～18）；变动通常为正，FINAL 可为零。用精确十进制字符串构造，不使用浮点、不舍入。历史累计可超 long，不应转成浮点。
- 时间是微秒绝对时刻（有效期起含、止不含）；永久无截止。业务“30天”、会员账期、自然日边界由外部计算。来源、性质、用途各自独立，性质未知按规则默认等级；用途精确匹配。
- 操作身份由 caller + requestId 在各自操作域内确定。发放、消费、冻结、结算、释放、退款、撤销、过期分别独立；开户及状态变更共享一个生命周期域。SourceRef 是业务凭证而非幂等键，同样参与请求语义（按具体命令）；caller 不是鉴权凭据。
- 外部保存完整原请求与版本。相同已成功语义返回原回执，变更参数同身份 IDEMPOTENCY_CONFLICT。未成功的请求不占用成功身份；未知结果先查或以原请求重试，不换新键。旧回执不按当前余额、期限、活动配置或状态重算。

## 4. 调用流程范例

| 外部业务 | 业务所做的事 | 使用核心能力 |
|---|---|---|
| 注册/登录赠送 | 验证事件、频次、配置版本、活动期限 | 开户（如需）→ 单次发放 |
| 充值额外送 | 确认真实支付；计算基础积分和赠送积分 | 同账户独立批次发放；撤单时按原批次撤销，不直接追回已消费 |
| 邀请注册送/拉人充值送 | 验证关系、达标付款、双方资格、各受益人稳定身份 | 两个独立发放；允许部分成功后重试未成功一方；不承诺跨账户原子 |
| 会员/权益 | 判断订阅有效、周期额度与使用权限 | 按周期发放，限定用途；用途校验不代替访问授权 |
| 团队账户 | 决定组织归属、成员权限、项目预算 | 正式开户、指定团队账户消费；不向成员账户借用 |
| 模型/服务计费 | 估算、实际费用、上游结果、异常补偿 | freeze → PARTIAL/FINAL 或 RELEASE；超预算单独授权，失败不透支；合法退款指向原消费/结算 |

以上为现有核心契约能支撑的模式，不是各外部业务的已批准规则。营销活动域已完成 [MKT-00～07 验收](../acceptance/marketing-mkt-07.md)。2026-12-26 确认新增 [充值域 RCH-00 规划](../experiments/RCH-00.md)：购买基础积分由独立充值域直接使用核心公开发放契约；额外赠送由营销域基于可信充值事实独立决定及执行。独立原请求、业务来源、批次及回执；不得把购买所得积分计入营销奖励。此段为 RCH-00 规划时的历史说明。现 DEC-58～67 已确认，RCH-00～06 首期功能验收已完成；REF-00～05 及 CROSS-01/02 亦完成。同一核心应用契约不变，四域实际组合方式见 [开发者接入指南](../developer-guide.zh-CN.md)。

## 5. 状态与异常处理

| 新命令 | ACTIVE | RESTRICTED | CLOSED |
|---|---|---|---|
| 发放 / 消费 / 冻结 | 按规则 | 拒绝 | 拒绝 |
| 结算 / 释放 / 退款 / 撤销 / 到期登记 | 按原关联规则 | 按原关联规则 | 拒绝 |
| 读取及原成功请求重放 | 支持 | 支持 | 支持 |

常见拒绝码（非穷尽）：
- ACCOUNT_NOT_FOUND、ACCOUNT_ALREADY_EXISTS、ACCOUNT_RESTRICTED、ACCOUNT_CLOSED：账户身份/状态问题。
- ACCOUNT_REVISION_MISMATCH、INVALID_ACCOUNT_TRANSITION、ACCOUNT_CLOSE_BLOCKED：重新读取状态、按已授权业务决策处理；关闭阻塞明细含原因和可定位对象。不得强制清账；未退款消费仍有责任。
- INSUFFICIENT_BALANCE、INSUFFICIENT_ELIGIBLE_BALANCE、UNIT_MISMATCH：余额、用途或单位不合法；不能自动调整数量或跨账户扣。
- RESERVATION_CLOSED、RESERVATION_AMOUNT_EXCEEDED、REFUND_AMOUNT_EXCEEDED、REVOCATION_AMOUNT_EXCEEDED：原责任已结束或额度不足；查询原交易/当前责任，另由外部决定补偿。
- IDEMPOTENCY_CONFLICT：停止盲重试，核对已保存原语义。
- 存储异常、响应丢失及不确定结果：查原身份，安全重试；不能直接当未成功、自动退款或再次发放。
- 账本异常或 INCOMPLETE 不当健康处理；核查后通过已授权的合法操作处理，未经确认不改历史。

## 6. 当前非承诺

无外部事件可靠交付、跨账户原子事务、账户关户退款责任最终性、真实业务鉴权、营销管理页面、自动任务调度、正式生产迁移、生产性能或跨语言运行结果。流水/当前回执是查询契约，不代替 outbox 或持久消费者去重。分页查询不是全量冻结快照。具体支付、会员、邀请及团队模块由对应业务域决定。
