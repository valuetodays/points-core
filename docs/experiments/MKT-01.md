# MKT-01：营销活动定义、版本与生命周期

依据已确认 DEC-43～54，同仓独立包，积分核心生产类与 Maven 坐标不变。本阶段拆分：

- MKT-01A：草稿与不可变发布快照、操作版本冲突、时间窗口、历史查询、发布人及原因；覆盖 S001/S002/S004/S005/S006/S009/S010 的基础子场景。先以固定积分奖励最小配置建立发布门禁，完整事件注册、条件、金额比例、期限、预算配置及精度校验分别随后续子阶段实现；不可宣称 S001～12 全完成。
- MKT-01B1：暂停/恢复/显式终止、历史状态及结构化操作审计。
- MKT-01B2：配置校验及预览、外部授权应用契约边界（具体事件注册、条件、奖励计算等随对应阶段扩展）。
- MKT-01C：独立 SQLite 存储、原子乐观更新、并发发布、重开读取及审计历史；无核心服务调用。

MKT-01A 初始 RED：7 项领域测试及 4 项独立窗口 JSON 场景。测试定义不是实际通过证据。发布版本的时间为可信操作时刻，窗口左闭右开；查询历史版本与查询该时刻的可执行状态是不同操作。发布不得回填早于已发生变更的时间；自然结束后不得通过新版本复活。显式暂停与结束将在 B 中补齐。

RED 核查：[CI #95](https://github.com/valuetodays/points-core/actions/runs/51733473803) 发现重复执行场景及未注册动作，修正测试路由后 [CI #97](https://github.com/valuetodays/points-core/actions/runs/51733553392) 确认真实负对照：271 项，260 原测试通过，11 项新增预期未实现错误，零跳过。随后实现最小领域逻辑；[GREEN Push #98](https://github.com/valuetodays/points-core/actions/runs/51733696136)、[GREEN PR #99](https://github.com/valuetodays/points-core/actions/runs/51733699751) 均实测 271/271，零失败、错误、跳过（Maven 13.655s / 14.397s）。 仍未实现 B/C 中的工作。

## MKT-01B1

基线 PR #23 已合并 main `0af7df05b738e0e6819c87a3402961d58bedec2a`，[Main #102](https://github.com/valuetodays/points-core/actions/runs/51733928134) 实测 271/271。
- 已发布活动（含定时未开始）可暂停或终止；恢复只解除暂停，不改变窗口或重新发布；未发布草稿不执行这三类操作。显式结束及自然到期均为终态，过去的状态和发布版本仍可查询。暂停期间新发布版本不隐式恢复；版本/时刻冲突及非法状态转换不改变聚合。
- 成功发布、暂停、恢复、终止记录聚合操作版本、对应发布版本、绝对时刻、操作人引用、原因；同一微秒按操作版本确定状态，最后一个合法操作生效。操作审计不等同身份验证，真实授权及拒绝入口留 B2；草稿编辑审计/持久化随 B2/C 扩展。
- 8 项 Java 测试 + 3 项独立 JSON 场景；覆盖 S007/S008 的活动层、S009/S010 的补测，S026 的历史状态前提。不能据此宣称已实现事件受理、旧计划履约、预算或重启审计。
- [RED #104](https://github.com/valuetodays/points-core/actions/runs/51739749775) 实际 282 项，原 271 通过，新增 2 failures + 9 errors（未实现），零跳过。[GREEN Push #105](https://github.com/valuetodays/points-core/actions/runs/51739897547)、[GREEN PR #106](https://github.com/valuetodays/points-core/actions/runs/51739902234) 实测 282/282，零失败、错误、跳过（10.818s / 13.749s）。
