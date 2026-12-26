# points-core
通用积分领域核心库及跨语言业务规范参考实现

Java 25 / Maven / SQLite。目标是让充值、营销、邀请、会员、组织等外部业务通过稳定契约接入，而不是让核心域依赖具体应用。

## 研发方式

DDD + BDD + TDD；业务规范与语言无关的 JSON 场景先行，领域层不依赖 JDBC 或 Web 框架。
当前 EXP-00～09 已完成，V0.1 为积分核心域功能验收里程碑（非生产发布）。正式开户、资产生命周期、八类积分交易、查询与对账已具备；外部领域独立实现。营销活动域 MKT-00～07 亦已通过功能验收。当前 Maven 版本仍为开发快照。

## 研发路线

1. 积分核心域 CORE（EXP-00～09）：已完成。
2. 营销活动域 MKT（MKT-00～07）：已完成。
3. 充值域 RECHARGE（RCH）：DEC-58～67 已确认，RCH-00～06 已实现及完成首期功能验收（非生产发布）。
4. 邀请推广域 REFERRAL：[REF-00 规划](docs/experiments/REF-00.md)，[DEC-68～77](docs/decisions/0012-referral-proposal.md) 已确认，[REF-01A/B 注册事实及直接关系](docs/experiments/REF-01.md) 已实现，[REF-01B 验收](docs/acceptance/referral-ref-01b.md)，[REF-02A 注册资格](docs/experiments/REF-02.md) 已实现，[验收](docs/acceptance/referral-ref-02a.md)，[REF-02B 真实首充资格](docs/acceptance/referral-ref-02b.md) 已实现，[REF-02 整体资格验收](docs/acceptance/referral-ref-02.md)，[REF-03A 可信营销受理](docs/acceptance/referral-ref-03a.md)，[REF-03B 真实活动及履约](docs/acceptance/referral-ref-03b.md)，[REF-03 双角色营销联动整体验收](docs/acceptance/referral-ref-03.md)，[REF-04A 首充退款持久屏障](docs/acceptance/referral-ref-04a.md)，[REF-04 首充原奖励纠错及整体验收](docs/acceptance/referral-ref-04.md)，[REF-05A 单笔只读追溯](docs/acceptance/referral-ref-05a.md)，[REF-05 邀请推广域首期整体验收](docs/acceptance/referral-ref-05.md) 已完成（非生产发布）。
5. 跨领域综合业务场景验收：[CROSS-01 同账户综合场景](docs/acceptance/cross-domain-01.md)，[CROSS-02 竞态及恢复](docs/experiments/CROSS-02.md)，[首期四领域整体验收](docs/acceptance/cross-domain.md)。

[充值域范围与实施计划](docs/experiments/RCH-00.md) · [已确认 DEC-58～67](docs/decisions/0011-recharge.md) · [RCH-01 验收](docs/acceptance/recharge-rch-01.md) · [RCH-02 验收](docs/acceptance/recharge-rch-02.md) · [RCH-03 验收](docs/acceptance/recharge-rch-03.md) · [RCH-04 验收](docs/acceptance/recharge-rch-04.md) · [RCH-05A 验收](docs/acceptance/recharge-rch-05a.md) · [RCH-05B 验收](docs/acceptance/recharge-rch-05b.md) · [RCH-05C 验收](docs/acceptance/recharge-rch-05c.md) · [RCH-06 整体验收](docs/acceptance/recharge-rch-06.md)。充值域只验证购买积分及其业务链路，不建设支付网关或货币账户。

- [研发进度](PROGRESS.md)
- [协作与研发纪律](AGENTS.md)
- [V0.1 阶段性验收](docs/acceptance/core-v0.1.md)
- [营销 MKT-00～07 功能验收](docs/acceptance/marketing-mkt-07.md)
- [外部业务接入指南](docs/design/core-integration-v0.1.md)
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
