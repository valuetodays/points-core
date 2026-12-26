# PointGrain

简体中文 | [English](README.md)

原名 `points-core`。Maven 坐标：`io.github.valuetodays:pointgrain:0.0.1-SNAPSHOT`（未发布）。原 Java 包名保持不变。

面向业务场景的通用积分领域核心库及跨语言业务规范，提供 Java 25 / Maven / SQLite 参考实现。

本项目验证独立业务领域如何复用通用积分核心，而不让核心依赖具体的充值、营销或邀请业务。**积分核心、营销活动、充值、邀请推广** 四领域已完成首期功能验收。本项目不是支付网关、生产服务或已正式发布的稳定 SDK。

## 功能概览

| 领域 | 已实现并验证的功能 |
| --- | --- |
| 积分核心 | 正式开户、精确固定单位、独立资产批次、有效期/用途、消费、冻结、结算/释放、消费退款、发放撤销、到期登记、历史及账本对账 |
| 营销活动 | 活动版本、可信事件、资格、固定/比例奖励、频控与预算、独立履约、纠错及对账 |
| 充值 | 套餐/订单快照、可信支付事实、永久购买积分、独立营销赠送、全额外部退款事实及原批次纠错 |
| 邀请推广 | 直接邀请关系、注册/首充资格、邀请人/受邀人独立奖励、首充退款纠错及追溯 |

详见 [完整功能清单及边界](docs/features.md)、[四领域首期整体验收](docs/acceptance/cross-domain.md)。

## 快速开始

环境：JDK 25、Maven 3.9.x 或兼容后续版本、Git。

```bash
git clone https://github.com/valuetodays/pointgrain.git
cd pointgrain
mvn -B -ntp clean verify
```

集成测试使用真实独立 SQLite，自动创建临时测试数据；不需要运行真实支付渠道、数据库服务器或应用服务。测试报告位于 `target/surefire-reports/`。

单独运行外部业务示例或 JSON 场景测试：

```bash
mvn -B -ntp -Dtest=ExternalBusinessContractTest test
mvn -B -ntp -Dtest=ScenarioRunnerTest test
```

开户、发放、消费、原回执恢复以及四领域组合接入详见 [开发者接入指南](docs/developer-guide.zh-CN.md)。

## 工程结构

- `src/main/java/io/github/valuetodays/points/`：核心领域、应用服务、基础设施；同一 Maven 工程内独立的 `marketing`、`recharge`、`referral` 分包。
- `src/test/java/`：领域、集成、故障注入、并发测试。
- `scenarios/`：独立 JSON 业务场景，由 Java 测试执行器验证。
- `docs/`：决策、设计、实验、验收证据及开发者文档。

业务适配器负责鉴权、事实真实性、资格、支付和恢复编排；核心负责精确数量、资产分配、账户门禁、幂等与账本一致性。货币退款成功与积分撤销分别记录，原批次不足不自动扣减其他批次或账户。

## 当前状态

首期 DEC-01～77 已完成对应功能验收。基线提交 `e74f0d3ab661be8c275bdd21bb98cc9f99522808` 的 [Main CI #505](https://github.com/valuetodays/pointgrain/actions/runs/51932207494) 实测 913/913，零失败、错误及跳过。Maven 版本为 `0.0.1-SNAPSHOT`；这是历史验收基线，不是实时徽章或正式发布。

未实现真实货币支付/退款、提现、积分自由转让、负债、跨库原子事务、可靠事件投递及生产后台调度。会员、组织账户、按量计费已有核心契约模拟场景，尚不是独立业务模块。

## 文档导航

- [PointGrain 系统介绍](docs/pointgrain-introduction.md) · [198 项业务场景与自动化测试证据](docs/pointgrain-business-scenarios.md)

- [开发者接入指南](docs/developer-guide.zh-CN.md) · [English guide](docs/developer-guide.md)
- [功能清单](docs/features.md)
- [核心验收](docs/acceptance/core-v0.1.md) · [营销验收](docs/acceptance/marketing-mkt-07.md) · [充值验收](docs/acceptance/recharge-rch-06.md) · [邀请验收](docs/acceptance/referral-ref-05.md)
- [综合验收](docs/acceptance/cross-domain.md)
- [场景契约](docs/design/scenario-contract.md) · [核心应用契约](docs/design/core-integration-v0.1.md)
- [决策基线](docs/decisions/0001-baseline.md) · [研发进度](PROGRESS.md) · [协作规范](AGENTS.md)

## 研发方式

DDD + BDD + TDD。先明确业务场景与失败测试，再最小实现并全量回归；不使用浮点数表示积分，不为具体业务修改核心生产分支。保留场景 ID、原回执及 CI 证据。变更业务行为前阅读 [AGENTS.md](AGENTS.md)。
