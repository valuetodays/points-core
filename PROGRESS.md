# PROGRESS

## EXP-00 — 已合并
- main 合并提交 `ead5448bbfef3de59e73327998657194e6983f08`。
- [合并后 CI 50455033507](https://github.com/valuetodays/points-core/actions/runs/50455033507) 成功；首轮 8 项测试通过。

## EXP-01 — 基础领域模型

决策见 [DEC-0002](docs/decisions/0002-foundation.md)，范围及验收见 [EXP-01](docs/experiments/EXP-01.md)。

| 子实验 | 状态 |
|---|---|
| 01.01 数量与固定精度 | PASS |
| 01.02 账户所有者 | PASS |
| 01.03 账户基础模型 | PASS |
| 01.04 原始资产批次 | PASS |
| 01.05 领域不变量 | PASS |
| 01.06 SQLite 持久化 | PASS |
| 01.07 场景和回归测试 | PASS |

### 测试证据
- RED `b9d129bed7bfd6f9fcd08c162d21bf4b9cfe56b8`：[CI 50455933926](https://github.com/valuetodays/points-core/actions/runs/50455933926) 预期失败，31 tests，8 failures、1 error；错误由故意缺失的精确转换造成。
- GREEN `0135cc9a31bf719ead2fe2a9c5e7346d741c7b9e`：[CI 50456004651](https://github.com/valuetodays/points-core/actions/runs/50456004651) 成功，31 tests / 0 failures / 0 errors / 0 skipped；两项属性测试各 300 次；12 个新增跨语言 JSON 场景；构建 10s。
- 收尾将 SQLite JDBC 声明为 runtime 依赖，使使用主工程持久化适配器的消费者能自动获得驱动；收尾提交需重跑 CI。
- 本地没有 javac/Maven，运行证据来自 GitHub Actions，不宣称本地通过。

### 范围与下一步
本阶段只持久化原始账户和资产元数据，不实现余额、发放、交易、生命周期、有效期等业务。PR #2 待统一验收、合并。下一阶段 EXP-02 进入积分发放及余额查询；发放操作与原始资产存储端口严格分离，集中确认可能影响外部业务语义的决策。
