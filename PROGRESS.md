# PROGRESS

## 当前阶段：EXP-00

| 任务 | 状态 |
|---|---|
| 00.01 Java 25 / Maven 单模块 | 已实现 |
| 00.02 领域、应用、基础设施边界 | 已定义包边界 |
| 00.03 基线规范与决策 | 已记录，领域详细规则仍是草案 |
| 00.04 跨语言场景契约 | v1 bootstrap 格式已定义 |
| 00.05 场景执行器 | 已实现，测试通过 |
| 00.06 SQLite 环境 | 文件数据库 smoke 场景及回滚测试通过 |
| 00.07 CI | 首轮 push CI 通过 |
| 00.08 验收报告 | Surefire XML + CI 产物及时间日志已验证 |

未实现积分账户、资产、发放、消费等业务能力。EXP-01 之前先集中确认涉及外部语义的 L2 决策。
本地执行环境只有 JDK 21，未安装 Maven；Java 25 完整构建以 CI 为准，不能以提交代替通过。

## 验证证据
- 首轮提交：`d45a6b67d66597642c46413ea4739a7e05802b51`
- [GitHub Actions run 50453783421](https://github.com/valuetodays/points-core/actions/runs/50453783421)（push）成功。
- Java 25.0.5.1 / Maven 3.9.15，8 tests / 0 failures / 0 errors / 0 skipped，BUILD SUCCESS，22s。
- EXP-00 候选成果已达基础设施验收条件；尚未合并到 main，也尚未开始 EXP-01。
