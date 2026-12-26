# points-core 首期四领域功能验收

性质：Java 25 / Maven / SQLite 通用积分参考实现的功能验收；非生产发布或 Maven 版本/API 稳定承诺。基线 [Main #499](https://github.com/valuetodays/points-core/actions/runs/51930675548) 911/911，DEC-01～77。验收证据以各原矩阵和本轮实际 CI 为准，原业务场景编号不等同测试数量。

## 原领域覆盖索引

| 领域 | 原验收范围 | 正式证据 |
|---|---|---|
| CORE | EXP-00～09，账户、精确量、资产、八类积分交易、用途/有效期、预留、回执、历史/账本及外部接入 | [核心 V0.1 矩阵](core-v0.1.md) |
| MKT | MKT-00～07，S001～072，活动、事实/资格、规则、预算/频控、真实发放、纠错、责任及查询 | [营销总矩阵](marketing-mkt-07.md) |
| RCH | RCH-00～06，RCH-S001～032，商品/订单、可信付款、购买、赠送、退款及恢复/对账 | [充值总矩阵](recharge-rch-06.md) |
| REF | REF-00～05，REF-S001～028，直接邀请、注册、真实首充、双角色活动、退款及追溯 | [邀请总矩阵](referral-ref-05.md) |

原矩阵全部保留，尤其 CORE V15 局部迁移与 V16 可靠事件未实现、所有外部授权/生产边界，不因四领域组合自动升级为生产完成。

## 真实四库组合验收

| 验收主题 | 可执行证据 |
|---|---|
| 同账户多来源原批次真实授予；原付款、两角色与两注册事实独立 | CROSS-01-01/02，REF-05B-01 |
| 原支付全额退款、三实际 fence 与 ack、原购买/赠送/首充奖励撤销，注册保留 | CROSS-01-01，REF-04 |
| 原赠送/购买/邀请不足、冻结或过期保持全责任，其他来源/新充值不扣，另一责任可以结清 | CROSS-01-02，RCH-05B/06，REF-04B/05B |
| 早到退款、旧验证与部分屏障/ack 失败，显式恢复，不凭空查判断未发 | RCH-05A/C，REF-04A/B |
| 三实际旧领取线程并行，退款后空查询三处 WAIT_EXECUTION；未领取角色有屏障证据才 NOT_GRANTED，新领取被阻断 | CROSS-02-01 |
| 三旧领取迟到实际提交、充值/营销回写失败；两域 ANOMALY 后显式纠错恢复 | CROSS-02-01 |
| 三实际原撤销提交后回写失败，另一角色仍独立结清；两域只读对账不会自动修复，原回执重放不重复扣 | CROSS-02-02 |
| 后续充值/他人关系隔离、首充不重置、历史和真实独立 ledger audit PASS | CROSS-01-01/02，CROSS-02-01/02，REF-05B-01/02 |

### CROSS-02 组合账本预期

| 场景 | A 最终账本 | B 最终账本 | 责任 |
|---|---|---|---|
| CROSS-02-01 | 2 GRANT 150、1 REVOKE 100、余额50 | 3 GRANT 1300、2 REVOKE 1200、余额100 | WAITING → ANOMALY → MATCHED/结清；未领取邀请对象无真实授予 |
| CROSS-02-02 | 2 GRANT 150、1 REVOKE 100、余额50 | 4 GRANT 1500、3 REVOKE 1400、余额100 | ANOMALY → MATCHED/结清；原撤销真实回执不重复 |

正式验收条件为上述场景与原全量测试均通过，独立核心账本检查及历史值通过。按事实确认和撤销独立记录，MATCHED 不代表一定结清（CROSS-01-02）。本轮只改测试和文档。

## 仍不在首期范围

实际支付/退款、货币账户、提现/交易/透支、自动跨批次扣减或负债、跨库原子快照、可靠消息投递和生产后台调度、人工审批/协调、全量对账、生产安全与容量 SLA、会员/组织等其他新领域。未承诺生产上线或计划中的业务功能已经实现。下一阶段如需生产接入或新业务范围，由所有者确认。

[RED Push #501](https://github.com/valuetodays/points-core/actions/runs/51931663438)：913 项，原 911 通过，2 新 JSON 预期缺 raceCrossClaims/faultCrossReversal 动作（0失败、2错误、0跳过，49.440s）。

[实施记录](../experiments/CROSS-02.md)；最终 GREEN、合并和 Main CI 证据见 [PR #84](https://github.com/valuetodays/points-core/pull/84)。


最终 [GREEN Push #503](https://github.com/valuetodays/points-core/actions/runs/51932012144) / [PR #504](https://github.com/valuetodays/points-core/actions/runs/51932017504) / [Main #505](https://github.com/valuetodays/points-core/actions/runs/51932207494)：913/913、0 失败/错误/跳过（45.991s / 44.050s / 50.491s），main `e74f0d3ab661be8c275bdd21bb98cc9f99522808`。首期四领域功能验收通过，非生产发布。
