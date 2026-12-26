# RCH-05B — 原购买积分与营销赠送撤销、未发证明及不足责任

状态：实现及测试完成；最终合并/Main CI 见 [PR #66](https://github.com/valuetodays/points-core/pull/66)。依据 [DEC-66/67](../decisions/0011-recharge.md)、[RCH-05A](RCH-05A.md)、[RCH-00](RCH-00.md)。基线 main `d7b0ca9845368d23b8b29643b5c835bcac996a50`，[Main #366](https://github.com/valuetodays/points-core/actions/runs/51888913891) 实测 746/746。

## 实现契约

- 两个内部执行入口 RechargePurchaseReversal.reverse(refundId)、RechargeMarketingReversal.reverse(refundId) 独立校验已持久 MATCHED 的可信退款及原付款；非匹配退款拒绝。只接受退款身份，不接受调用者构造批次、撤销量、账户或营销活动。原退款成功、首充、支付和购买/赠送正向履约事实保持原独立记录。
- 购买领取在充值写事务内登记首次由 PENDING 转 UNKNOWN 的 TRACKED 证明，以及每个同步核心执行的独立 attempt marker。只有该次同步调用返回或抛出后才移除其 marker，进程中断或清理失败保守保留，不按超时自动清除；旧版本 UNKNOWN 不补造 TRACKED。退款后新领取/提交仍被 05A 屏障拒绝。原核心正回执核对成功可补齐正向链接（完全读回原请求，不重发）。只有已匹配退款屏障下从未领取的 PENDING，或有 TRACKED 且无 active 的 UNKNOWN，再加真实核心空查询，才确认 NOT_GRANTED。活跃或遗留不明执行为 WAIT_EXECUTION，空查不完成责任；已有 SUCCEEDED 却查不到回执为错误。已领取旧请求迟到提交后按真实原回执撤销。
- 购买撤销严格采用核心现有 Correction.Revoke，caller/account/grant/batch 均来自已验证原购买请求与回执，固定撤销 requestId=revoke-full:v1:+原购买 requestId，来源 recharge/refund/refundId，数量等于原购买整批。先查稳定原撤销回执，再按同原请求调用；原批次足量时全额撤销，核查请求与实际效果。核心原子不足拒绝时整笔不扣，保存 WAIT_COORDINATION 与真实 shortfall（available/pending/frozen/consumed/expired/revoked），不按账户总余额或可撤部分改小请求；其他批次和账户不会扣回，不产生负债。核心已记录的外部撤销分量仅为观察值，不自动归属于本退款。
- 独立充值 SQLite 记录 PurchaseReversal（NOT_GRANTED/WAIT_EXECUTION/WAIT_COORDINATION/REVOKED），未发或成功时该次责任为零，等待态原整批责任仍在，拒绝快照不等于部分扣回。成功结果保留原撤销 receiptId，并发等待/拒绝不能覆盖成功，冲突终态拒绝。已成功但缺原回执不能伪造。原购买状态不被改成退款状态。迁移只增表、不回填虚假执行证据。
- 营销按已匹配退款重新幂等建立支付事实 fence，读取已冻结选择（顺序按 campaignId）；从退款 ID 与活动 ID 长度前缀无碰撞生成现有营销可信纠错事件身份，原事实、订单、beneficiary 和账户均来自接受的原支付/订单。只使用现有 PersistentRewardCorrection.receive/reconcile/revokeFull、原批次请求与结果，不新增营销撤销语义。已确认未发（含预算拒绝）不给核心发放/撤销；未知活跃/不可证明返回 WAIT_EXECUTION，保留原计划、纠错事实及占用；真实成功才执行全额撤销。不足、过期、冻结等保存营销原 shortfall；成功撤销不恢复预算/次数，安全证明未发才按既有规则释放占用。
- 已经存在营销明确授权的部分撤销时，遵循既有 PARTIAL_REVOCATION_RECORDED 保护并报告原剩余责任，本入口不产生或执行部分授权、不自动撤销其余数量；正常的营销部分授权能力不改。各活动的业务不足不阻止其他活动或购买责任处理；三个数据库独立，不建立跨库原子或统一回滚。
- 此入口仅返回已观察的冻结营销选择，旧授权迟到受理在事实 fence 后只能 FAILED_FINAL，不产生新赠送；迟到的终止选择可在重放看到。未观察到营销选择不解释为整个跨库链路已结清。技术故障时原现金退款事实仍独立，必要时按原撤销身份重放。完整执行失败/回写中断恢复证据、跨领域只读对账、异常发现及阶段验收为 RCH-05C（包括 05A 记录的跨库间隙）；本批不声称生产可靠调度或全部故障恢复已验收。

## 实际 CI

[RED #368](https://github.com/valuetodays/points-core/actions/runs/51889368974) 新撤销类型/API 缺失预期 testCompile 失败；[GREEN #369](https://github.com/valuetodays/points-core/actions/runs/51889552218) 实测 754/754、零失败/错误/跳过（31.336s）；[Push #370](https://github.com/valuetodays/points-core/actions/runs/51889716344) 764/764（43.502s）；最终代码 [Push #371](https://github.com/valuetodays/points-core/actions/runs/51889858632) / [PR #372](https://github.com/valuetodays/points-core/actions/runs/51889891787) 765/765、零失败/错误/跳过（34.932s / 34.561s）。新增 15 Java 集成（12 三库、3 购买）+ 4 独立 JSON，原 746 项完整回归。积分核心生产代码不变。见 [05B 验收矩阵](../acceptance/recharge-rch-05b.md)。
