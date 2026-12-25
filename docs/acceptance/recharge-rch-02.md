# RCH-02 可信支付事实阶段验收

依据 [RCH-02](../experiments/RCH-02.md) 与 [DEC-61/62/64](../decisions/0011-recharge.md)。为业务参考实现的功能验证，不是实际支付系统上线验收。最终合并/Main CI 见 [PR #62](https://github.com/valuetodays/points-core/pull/62)。

| 场景 | 验证结果 | 直接证据 |
|---|---|---|
| RCH-S007 | 合法付款确认，订单 PAID，核心真实余额仍为零 | PersistentRechargePaymentTest.exactPaymentConfirmedAndCancellationForbidden；JSON RCH-02-01 |
| RCH-S008 | 非可信来源无记录，真实币种/金额/scale 不符分别保留异常、不计首充 | unauthorizedAndMismatchedFactsDoNotConfirmOrder；RCH-02-02 |
| RCH-S009 | 同消息、同事实不同消息、重开连接重放原回执 | twoIdentitiesReplayAndConflictsPersistAcrossConnections；sourceScopesMessagesButNotAuthoritativePaymentIdentity；RCH-02-01 |
| RCH-S010 | 改金额/订单/时刻/支付身份冲突，消息来源独立而权威支付身份全局唯一 | twoIdentitiesReplayAndConflictsPersistAcrossConnections；sourceScopesMessagesButNotAuthoritativePaymentIdentity；RCH-02-01 |
| RCH-S011 | 实际窗口内支付虽迟到仍有效，保留历史取消事实 | lateNotificationUsesOccurrenceAndPreservesCancellation；RCH-02-03 |
| RCH-S012 | 截止或取消边界、早于创建、未知订单、第二笔独立合法付款分别记录异常、不产生正常履约 | outOfWindowUnknownAndSecondPaymentAreSeparateFacts；RCH-02-02/03 |
| RCH-S013 | 独立连接并发每单仅一笔匹配；已付款不得取消；原消息写入失败时付款和首充均回滚 | concurrentConfirmationsHaveExactlyOneMatchAndOneFirst；messageFailureRollsBackPaymentAndFirst；exactPaymentConfirmedAndCancellationForbidden |

另验证 DEC-64：firstIsAcceptedOrderNotOccurrenceAndAcrossAccounts；并发两个订单恰一个首充、晚到更早事实不重排（RCH-02-03）。退款后不恢复首充资格的实际退款组合验证留 RCH-05。

实际 [RED #335](https://github.com/valuetodays/points-core/actions/runs/51834704384) 为新接口缺失的预期 testCompile 失败；[GREEN #336](https://github.com/valuetodays/points-core/actions/runs/51834867679) / [PR #337](https://github.com/valuetodays/points-core/actions/runs/51834886103) 实测 701/701，零失败、错误、跳过。新增 9 Java、3 JSON，原 689 项全部保留。已验证持久化、原回复与事务回滚，不证明真实支付身份、实际收款、生产消息可靠性、余额到账或退款。

下一阶段 RCH-03：在独立充值域以原订单和已接受付款为输入冻结稳定核心发放请求，调用已有核心公开契约，验证原回执与恢复；RCH-04 再使用独立充值成功事实接入现有营销域。
