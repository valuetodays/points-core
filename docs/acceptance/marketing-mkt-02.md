# MKT-02 可信事件和活动资格阶段验收

依据 [DEC-43～54](../decisions/0010-marketing-proposal.md)、[MKT-00](../experiments/MKT-00.md)、[MKT-02](../experiments/MKT-02.md) 及 [场景契约](../design/scenario-contract.md)。本阶段验收的是可信事实受理、资格判定及原子冻结与重放，不代表发放计划、次数/预算、核心交易或生产部署已完成。

| 场景 | 阶段内验收证据 | 待后续验证 |
|---|---|---|
| S003 | C1 条件白名单，C2 非法字段/类别/schema 无法发布 | 外部管理 UI/API 验证 |
| S013 | C3 注册事实命中无条件注册活动，其他事件类型拒绝 | 真实注册适配器、发奖 MKT-05 |
| S014 | C3 独立登录会话分别受理与命中；重复事实去重 | 周期次数限制 MKT-03/04 |
| S015 | C3 失败充值事件不命中成功充值活动 | 真实支付系统语义与发放 MKT-05 |
| S016 | C1 精确整数区间；C3 充值可信事实判定门槛 | 比例与奖励数量 MKT-03 |
| S017 | A1 未注册 schema/错误权威域及不可信来源拒绝，C3 重放也先授权 | 生产事件认证 |
| S018 | A1 必需属性与类型拒绝；C3 被引用可选属性缺失冻结拒绝 | 真实适配器数据质量 |
| S019 | A2 消息重放原事实；C3 返回原完整资格、无新结果 | 预算/次数原占用 MKT-04 |
| S020 | A2/C3 消息内容冲突拒绝，保留原事实 | 发奖链路 MKT-05 |
| S021 | A2/C3 异 ID 同事实重放，独立连接并发只首次受理 | 奖励幂等 MKT-05 |
| S022 | A2/C3 事实内容冲突；失败别名不占用 | 真实更正事件 MKT-06 |
| S023 | B 时间边界；C3 过期首次受理拒绝资格，旧结果不改 | 未履约计划 MKT-05 |
| S024 | B 发生时版本；C2 不可变历史；C3 同微秒新版本/新活动、迟到及并发发布冻结一致快照 | 奖励计划固化 MKT-03/04 |
| S025 | A1 未来/超精度/不可信事件拒绝；B 收件时间和范围校验 | 生产时钟与可信接入 |
| S026 | B/C3 暂停期间发生、恢复送达及首次收件暂停均拒绝资格 | 旧奖励履约 MKT-05 |
| S027 | C1 等值、集合、闭区间精确 64 位边界；C3 真正条件命中 | 金额与比例精确计算 MKT-03 |
| S028 | C1/C3 AND/OR 嵌套、完整校验与缺失事实拒绝 | 外部活动运营配置 |
| S029 | C1/C3 外部布尔事实条件、不推断首充/会员，未满足/缺失拒绝 | 真实会员/首充权威适配器 |
| S030 | A1/C3 授权端口按完整事实与账户上下文拒绝；重放不绕过授权 | 外部归属/认证真实策略 |

## 跨场景不变量

- C2 发布历史不可变，C3 同一 SQLite 写事务保存首次收件、属性、消息别名、资格头和全部明细；注入后续明细写入失败后整个事务回滚。
- 首次空结果亦固化，旧 A2 单独收件明确拒绝自动补算，重放不扫描新配置；不自动发奖。
- 不宣称数据恶意篡改防护、容量基线、生产身份认证或跨域可靠消息已完成。A2/B 阶段参考入口不作为授予资格入口；外部接入需要可信适配器及保留 schema 版本。
- 402 项 RED/GREEN 基线后增加 3 项集中验收回归，最终目标 405 项。CI 实际结果和最终 main HEAD 见 PR #33 与 Issue #20，未通过不得宣布完成。

## 分阶段证据

- A1：[Main #140](https://github.com/valuetodays/points-core/actions/runs/51754451238) 331/331。
- A2：[Main #148](https://github.com/valuetodays/points-core/actions/runs/51756983963) 345/345。
- B：[Main #156](https://github.com/valuetodays/points-core/actions/runs/51758320936) 361/361。
- C1：[Main #163](https://github.com/valuetodays/points-core/actions/runs/51760225053) 377/377。
- C2：[Main #170](https://github.com/valuetodays/points-core/actions/runs/51761333898) 388/388。
- C3：[RED #172](https://github.com/valuetodays/points-core/actions/runs/51762504150) 388 原测试通过，14 个预期未实现失败。[GREEN Push #173](https://github.com/valuetodays/points-core/actions/runs/51762667475)、[GREEN PR #174](https://github.com/valuetodays/points-core/actions/runs/51762670108) 均实测 402/402，零失败、错误、跳过。

下一阶段 MKT-03（S031～49）：频控、精确奖励计算、期限及组合。MKT-03/04/05/06 保留原边界；不将 QUALIFIED 当成到账或预算占用。若新增业务决策仍需所有者确认。
