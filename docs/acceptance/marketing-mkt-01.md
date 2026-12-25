# MKT-01 活动定义、生命周期及持久化阶段验收

依据 [DEC-43～54](../decisions/0010-marketing-proposal.md)、[MKT-00](../experiments/MKT-00.md) 与 [MKT-01](../experiments/MKT-01.md)。本阶段只验收活动配置/版本/生命周期及其持久化应用入口，不代表完整营销或生产就绪。功能验收 GREEN CI 已通过；合并与 main 回归结果以 PR #27、Issue #20 的证据为准。

| 场景 | 本阶段覆盖 | 待后续验证 |
|---|---|---|
| S001 | 草稿不可生效，保存和读回 | 实际不产生奖励随 MKT-02/05 |
| S002 | 缺配置或未注册事件禁止发布、保留草稿 | 完整配置 schema 随各阶段 |
| S003 | 事件允许清单，不支持脚本能力 | 结构化字段/条件完整验证 MKT-02 |
| S004 | 活动窗口、固定数量、精度及跨版本 scale | 奖励期限/预算 MKT-03/04 |
| S005 | 活动开始边界、历史状态 | 实际事件资格 MKT-02 |
| S006 | 结束边界 | 新事实拒收 MKT-02 |
| S007 | 暂停/恢复，时间窗口、历史状态 | 新事实及旧计划 MKT-02/05 |
| S008 | 终态拒绝恢复 | 其他域不受影响 MKT-02/05 |
| S009 | 不可变发布版本，历史查询 | 已受理计划与核心请求 MKT-02/05 |
| S010 | 乐观版本竞争，双连接并发发布及创建 | 事件并发及预算 MKT-02/04 |
| S011 | 授权优先，操作分别授权，失败无写入 | 实际认证/策略由外部系统，非本库 |
| S012 | 重开查询草稿/版本/状态/审计；损坏日志拒绝 | 事件、奖励及核对 MKT-02～06 |

验收证据：
- A：[Main #102](https://github.com/valuetodays/points-core/actions/runs/51733928134) 271/271。
- B1：[Main #109](https://github.com/valuetodays/points-core/actions/runs/51740153105) 282/282。
- B2：[Main #117](https://github.com/valuetodays/points-core/actions/runs/51746055747) 298/298。
- C1：[Main #124](https://github.com/valuetodays/points-core/actions/runs/51748896499) 308/308。
- C2：[RED #127](https://github.com/valuetodays/points-core/actions/runs/51752213032) 308 旧测试通过，9 个预期失败。[GREEN Push #128](https://github.com/valuetodays/points-core/actions/runs/51752449478)、[GREEN PR #129](https://github.com/valuetodays/points-core/actions/runs/51752454425) 均实测 317/317，零失败、错误、跳过（Maven 18.582s / 10.630s）。

参考实现保留独立 SQLite 全量日志重放，未做容量/延迟基线或历史快照压缩；首期无运营 UI/HTTP、真实身份认证、可靠事件、积分发放。下一阶段 MKT-02，按已确认业务语义实施可信事件、双层去重、时效及资格规则；若有新 L2 规则需另行决策。
