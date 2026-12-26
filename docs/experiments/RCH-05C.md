# RCH-05C — 退款异常恢复、跨域只读对账和阶段验收

依据 [DEC-66/67](../decisions/0011-recharge.md)、[RCH-05A](RCH-05A.md)、[RCH-05B](RCH-05B.md)。基线 main `1ab5138b8d81b20643910ad9b211fe404d03f472`，[Main CI #375](https://github.com/valuetodays/points-core/actions/runs/51890284883) 765/765。最终合并及 Main CI 证据见 [PR #67](https://github.com/valuetodays/points-core/pull/67)。

## 恢复协议

- 正常 MATCHED 退款保留 05A 的营销事实 fence → 充值匹配记录提交顺序：充值 writer 中先准备原可信退款及消息；营销 fence 成功后提交充值事务。营销技术异常捕获后仍提交可信退款及消息，提交后向调用者报告技术异常，绝不把真实货币成功改为失败。
- 新增独立 `recharge_refund_fence` 记录，只有真实营销 fence 调用成功后才在独立充值事务记录确认。旧库不伪造 ack。正常 `confirm` 返回 MATCHED 表示两屏障已成功建立；`refund` 仅查询真实货币事实/关联结果，不表示屏障或责任完成。早到事实先 WAITING_PAYMENT；有效原付款到达时同事务关联并挡住购买/新营销桥接，但仍需显式恢复 fence/ack。
- 同可信消息/相同退款身份重放或内部 `resumeFence(refundId)` 只对持久 MATCHED 事实幂等执行 fence 与 ack，不修改首次收件、不发放、不撤销、不执行资金操作。若营销 fence 已完成而 ack 写失败，同事实可以再次确认。若本地事务自身失败，仍须由可信上游保留并重放原事实；不存在跨库原子事务或自动投递/后台调度。旧版本孤立 fence 只表示阻断，不证明存在可信退款，可对账发现并由原可信退款重放。
- 故障时 MATCHED 本地事实立即阻断新购买领取及新的正式营销桥接/授权；若独立营销 writer 尚未成功建立 fence，已冻结计划或旧已验证事件可能在该技术间隙被领取。此时不能报告完整阻断或未发/已结清，保留实际正回执，恢复 fence 后按原批次纠错。正常成功确认后的新领取仍禁止。无跨库全局锁，不引入基于超时自动清除在途执行的方案。
- 复用 05B 两个撤销入口，核心提交后本地回写失败以固定原请求查原回执并补齐；实际 SQL trigger 注入独立充值、营销库写失败，重开后验证核心不重复扣减。无自动部分撤销、跨批次扣减或负债。

## 只读单笔对账

`RechargeRefundAudit.audit(paymentId)` 返回订单/支付、原购买意图及结果、退款事实列表、两屏障、购买原批次实际已撤量、逐营销选择的现有 PersistentRewardAudit 报告与差异。支付按实际发生时间核对订单窗口，paidAt 为接收时刻；验证原请求、grant/batch/receipt 链接、原退款金额与身份、营销事件及退款纠错身份、实际核心撤销量。无匹配付款/退款异常、孤立 fence、缺失或矛盾回执、未回写真实撤销均显式报告，不能凭查询空结果证明未发。按现有保守证明核查购买 NOT_GRANTED，营销复用现有持久纠错和只读审计；不生成新授权、不修复或重放任何写操作。

- MATCHED：已观察记录一致；不一定全撤。例如原批次不足且已保存 WAIT_COORDINATION。
- WAITING：关联、屏障确认、真实执行/纠错结果未完成或未经证明。
- ANOMALY：事实或回执矛盾、异常支付/退款、已提交未回写等；异常优先。
- responsibilitySettled 独立布尔量：仅无等待/异常、匹配退款及两屏障、已证明购买未发或原全额撤销、原营销各选择已证明未发或原数量实际全部撤销时为 true。不把原批次不足当作已结清，不把未发现营销选择当成跨库绝对快照。报告为逐库观察，运行中变化可造成瞬时差异，静止后重查；不是全库/支付渠道对账。

## 实际验证

[RED #377](https://github.com/valuetodays/points-core/actions/runs/51891567354) 缺新 API 预期 testCompile 失败；[Push #378](https://github.com/valuetodays/points-core/actions/runs/51891791213) 775 项，765 通过、10 失败（paidAt 错误按发生时间比较）；按已定义订单投影修正，不弱化断言。[GREEN #379](https://github.com/valuetodays/points-core/actions/runs/51891950730) 777/777，零失败/错误/跳过（21.375s）。最终版本共 10 新 Java 三库集成及 3 独立 JSON（预期 778 项，最终实测见 PR #67）。[验收矩阵](../acceptance/recharge-rch-05c.md)。下一步 RCH-06 整体功能验收，尚未进行邀请域。
