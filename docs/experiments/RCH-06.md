# RCH-06 — 充值域首期整体功能验收

依据 [RCH-00](RCH-00.md) 32 项场景及 [DEC-58～67](../decisions/0011-recharge.md)。基线 main `f82d961df7dbdeb268191582f0f2a9ed3c78b597`，[Main #383](https://github.com/valuetodays/points-core/actions/runs/51892321110) 日志 778/778，零失败/错误/跳过；原 MKT-07 的 653 项完整回归。RCH-06 不新增业务功能或决策，只补组合验收及证据索引。

## 验收方法

- RCH-S001～031 逐项对应阶段验收矩阵（RCH-01/02/03/04/05A/B/C），本次保留并完整执行全部基线测试。
- RCH-S032：三份独立真实 SQLite（充值、营销、core），每步重新构建仓储/服务，可信模拟付款及退款，不连接或操作实际资金渠道。固定套餐 CNY/2 10000 最小单位与 1000 积分，示例首充 200 赠送；不是产品定价。
- 两个独立 JSON RCH-06-01/02 使用既有 recharge.marketing 契约，分别真实购买、赠送、全额退款及原批次双撤销重放、部分消费导致一侧不足；新增测试动作 ledgerAudit 直接调用核心独立账本审计与交易查询，期望 PASS 且真实 GRANT/CONSUME/REVOKE 次数不增加。绝不从期望字段推导实际结果。
- Java 组合：旧订单调价后原支付/赠送仍用原快照，原购买及赠送 grant/batch/revoke receipt 精确关联，撤销重放不增加核心交易；退款后首充不恢复，新套餐购买批次不被旧退款扣回；赠送消费和冻结分别不足时保持整笔不扣、其他原批次独立可撤，不释放冻结，不跨订单、不产生负债；账本独立 replay PASS、实际历史余额和批次分量一致，退款责任与账本一致性分开。
- 不改任何生产代码（不改 core、marketing 或 recharge）；继续 Java 25 + Maven + SQLite，测试、场景和文档为唯一变更。

## 退出门槛

1. [整体矩阵](../acceptance/recharge-rch-06.md) 全 32 项有明确对应自动化证据且基线 778 项无回归。
2. 新增真实三库 Java 与独立 JSON 全通过；核心历史审计 PASS 与原请求/回执关系一致。
3. 最终 Push/PR CI 均成功才合并，随后 Main CI 实际日志证据归档至[PR #68](https://github.com/valuetodays/points-core/pull/68)；阶段验收不等于生产发布。

## 已知边界

正常成功确认后双屏障禁止新领取；营销屏障技术故障期间独立 writer 的已冻结/旧验证事件可能领取，必须保留 MATCHED 货币事实及待恢复标记、显式恢复 fence 后按真实原回执撤销。不以空查/超时结清，也不保证跨库原子性、自动后台调度或全库外部渠道对账。账本 PASS/充值 MATCHED 并不意味着原批次不足责任清零。无实际货币操作、自动追回、跨批次扣款、负债、部分购买撤销或恢复首充；邀请推广尚未研发。生产接入需要另行设计可靠投递/故障恢复及运行约束。

## CI

RED [#385](https://github.com/valuetodays/points-core/actions/runs/51894150883) 执行 780 项（778 通过，2 新场景因尚无 ledgerAudit 测试动作预期 error，零失败/跳过）；[GREEN #386](https://github.com/valuetodays/points-core/actions/runs/51894287418) 782/782、零失败/错误/跳过（22.445s）；最终合并、Main CI 实际日志见[PR #68](https://github.com/valuetodays/points-core/pull/68)。
