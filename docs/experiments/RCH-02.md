# RCH-02 — 可信支付成功事实、精确核对与幂等

状态：实现与 GREEN 测试完成，最终合并及 Main CI 见 [PR #62](https://github.com/valuetodays/points-core/pull/62)。

依据 [RCH-00](RCH-00.md)、[DEC-58～67](../decisions/0011-recharge.md)（本批 DEC-61、62、64）与 [RCH-01 验收](../acceptance/recharge-rch-01.md)。
基线 main `2bf9c0818f36d3d4fc1dc4b04ec69bfcd096b053`，[Main #333](https://github.com/valuetodays/points-core/actions/runs/51826864198) 实测 689/689，零失败、错误、跳过。

## 范围

- 内部 RechargePaymentService.confirm(source,messageId,PaymentFact) 入口；可信适配器传入已认证来源，必需显式来源政策，禁止客户端声明来源即视为可信。本库不执行支付、签名验真或外部渠道协议。
- PaymentFact 保留权威 paymentId（全局唯一）、orderId、精确实付 Money 与实际发生时间；PaymentReceipt 保留首次受理结果、首收时刻与 first。消息身份是 source + messageId；同事实重放原结果，重复不同消息补存消息关联；身份冲突不改写任何事实。
- 支付必须精确匹配订单不可变金额/币种/scale，且发生在 [创建, min(截止,取消))。可信未匹配事实保留 UNKNOWN_ORDER、AMOUNT_MISMATCH、OUTSIDE_WINDOW、SECOND_PAYMENT 异常；异常不形成正常履约或首充。分类顺序是未知单、金额不符、不在窗口、已存在合法付款。时间须为微秒精度，未来发生时间不是有效的已发生成功事实。
- 收件事务使用独立充值 SQLite 的 BEGIN IMMEDIATE，新增 recharge_payment、recharge_payment_message，部分唯一索引保证每单至多一个 ACCEPTED；异常订单号允许无订单关联。首充按同一 OwnerRef(type,id) 查询已有合法付款并在同事务冻结，两个独立账户不重复；先接受的合法事实优先，晚到更早实际发生时间不改变历史。
- 订单 PAID 是受理结果投影，paidAt 表示首收确认时间，不是实际支付时刻。实际时刻读取 fact.occurredAt；原 cancellation 事实不删除。有效窗口内付款迟到仍可确认，已接受付款禁止再取消；原订单快照未改。
- 本批不调用核心发放、营销受理或退款，不宣称已到账。冻结订单快照、支付身份、实际时间与 first 为后续 RCH-03 原发放请求和 RCH-04 营销成功事实的输入；持久化具体核心请求/回执、UNKNOWN 恢复、退款屏障，以及可靠事件交付均非本批实现。

## 证据

先提交 RED [#335](https://github.com/valuetodays/points-core/actions/runs/51834704384)，因预期新支付类型及 PAID 接口缺失导致 testCompile 失败（非已执行的失败用例）。[GREEN Push #336](https://github.com/valuetodays/points-core/actions/runs/51834867679) 与 [PR #337](https://github.com/valuetodays/points-core/actions/runs/51834886103) 实际 701/701，零失败、错误、跳过，Maven 28.051s / 33.596s。新增 9 项 Java + 3 项独立 JSON（含真实余额仍为 0），原 689 项回归保留。见 [RCH-02 验收矩阵](../acceptance/recharge-rch-02.md)。核心及营销生产代码未变。
