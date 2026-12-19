# points-core
通用积分领域核心库及跨语言业务规范参考实现

Java 25 / Maven / SQLite。目标是让营销、邀请、会员、组织等外部业务通过稳定契约接入，而不是让核心域依赖具体应用。

## 研发方式

DDD + BDD + TDD；业务规范与语言无关的 JSON 场景先行，领域层不依赖 JDBC 或 Web 框架。
当前 EXP-00 仅验证场景执行器、JDBC 持久化和 CI 基础设施，不代表积分业务已实现。

- [研发进度](PROGRESS.md)
- [协作与研发纪律](AGENTS.md)
- [领域设计草案](docs/design/core-domain-v0.1.md)
- [决策记录](docs/decisions/0001-baseline.md)
- [场景契约](docs/design/scenario-contract.md)
- [实验计划](docs/experiments/EXP-00.md)

## 执行

需要 JDK 25、Maven 3.9.x 或兼容的后续版本。

```bash
mvn -B clean verify
```

测试报告位于 `target/surefire-reports/`。GitHub Actions 保存测试报告；实验始终记录开始、结束及耗时。

## EXP-01

基础领域模型：[已确认的决策](docs/decisions/0002-foundation.md) · [实验及范围](docs/experiments/EXP-01.md)。
