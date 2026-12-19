# PROGRESS

## EXP-00 — 已合并

main 合并提交 `ead5448bbfef3de59e73327998657194e6983f08`。
[合并后的 CI](https://github.com/valuetodays/points-core/actions/runs/50455033507) 成功。
首轮 8 项测试通过，Java 25.0.5.1 / Maven 3.9.15，耗时 22s。

## EXP-01 — 基础领域模型

决策见 [DEC-0002](docs/decisions/0002-foundation.md)，范围及验收见 [EXP-01](docs/experiments/EXP-01.md)。
- 01.01～01.07：数量、所有者、账户、批次、领域不变量、SQLite 保存原始元数据、场景及回归测试已编写，待 CI 验证。
- 不包含业务发放、账户余额、消费、有效期、冻结结算。存储端口不是业务接口。
- 本地无 javac 和 Maven，不能进行本地完整构建，CI 为实际运行证据。
