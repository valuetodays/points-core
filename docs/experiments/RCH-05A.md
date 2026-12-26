# RCH-05A — 可信退款事实与正向履约阻断

状态：实现及测试完成；最终合并/Main CI 见 [PR #65](https://github.com/valuetodays/points-core/pull/65)。
依据 [DEC-66/67](../decisions/0011-recharge.md)、[RCH-00](RCH-00.md)、[RCH-03](RCH-03.md)、[RCH-04](RCH-04.md)。基线 main `9ee0e65b1da1292f231daf9b7e52139733e5dbd0`，[Main #356](https://github.com/valuetodays/points-core/actions/runs/51887515646) 实测 730/730。

## 05A 实现边界

- RefundFact 为可信适配器提供的退款成功事实（权威 refundId、原 paymentId、精确 Money 与真实发生时间），非退款指令；先核验来源、身份及时间。充值独立 SQLite 持久保存原事实、首次收件时间、匹配结果和 source+messageId 别名；同权威退款 ID 或消息身份必须完全一致，冲突拒绝，新消息同事实复用记录。
- 已接受原支付、实付金额/币种/scale 完全相等且退款不早于原支付才匹配；不存在原支付保留 WAITING_PAYMENT，原支付异常、金额不符、时间异常及另一笔独立全额退款分别保留异常记录，不触发正向阻断或自动撤销。每原支付唯一 MATCHED；退款不修改原支付、订单快照、首次首充判定。早到记录与原付款受理在同一充值写事务完成关联，按原收件写入顺序匹配，WAITING_PAYMENT 仅一次转换，重放读当前匹配结果而原事实与首次收件时刻不变。
- 新购买领取与退款关联由同一充值 BEGIN IMMEDIATE 写事务串行。PENDING/UNKNOWN/SUCCEEDED 是购买事实，不将退款转换成购买失败。退款后禁止新的核心 grant；仍可查原请求，真实正回执经核验可保留/补齐原到账链接。已经领取且跨库执行中的旧请求允许迟到提交; UNKNOWN 空回执只说明当前查不到，不判定未发、不释放责任、不提交新的 grant。旧 RCH-03 UNKNOWN 没有活跃执行证明，本批仍保守保留。
- 正常已付款退款在充值写事务内先使用营销领域独立写事务持久建立原业务事实级 fence（payments/paymentId），然后提交退款记录；营销领取、恢复及首次计划受理与 fence 共用营销 SQLite 写串行化。单一事实命中的所有活动均被封闭，不影响独立事实。已验证但尚未受理的事件与 fence 竞争：fence 在先的新选择直接 FAILED_FINAL，未占用、未领取；原已领取的计划不得仅因 fence 或空查询释放占用。已成功原回执可只读重放。该 fence 只是可信上游阻断，并非营销纠错或撤销授权。
- 退款早于付款时，不存在合法的充值营销事实；付款及早到匹配在充值事务中一起可见，正式桥接及其可信来源授权拒绝该付款新的营销受理。正常退款后桥接同样拒绝新受理，已有营销记录独立保留。
- 两独立数据库没有跨库原子提交：正常退款确认成功才表示两屏障都已生效；营销写入失败时接收事务报技术失败并由可信适配器重放，不据此宣布货币退款失败；若营销 fence 已提交但充值写入失败，fence 保守保留、按原退款事实重放。独立持久重试、故障间隙的自动恢复、全量对账属于 RCH-05C；本批不是生产级可靠投递，不承诺在确认事务失败前已经完整记录退款。禁止以缺失 receipt 作为未发依据。
- RCH-05A 不实际退款、不执行任何积分撤销、不改变核心生产代码、不自动清理 UNKNOWN、释放营销预算/次数、跨批次扣回或恢复首充。RCH-05B 实现独立原购买积分/营销赠送的撤销及不足责任；RCH-05C 异常恢复和只读对账；RCH-06 整体验收。无新增业务 DEC。

## 实际 CI

[RED #358](https://github.com/valuetodays/points-core/actions/runs/51888053874) 因缺少新退款类型、服务及 fact fence API 产生预期 testCompile 失败，未执行新增测试。[GREEN #359](https://github.com/valuetodays/points-core/actions/runs/51888234595) 实测 737/737、零失败、错误、跳过，Maven 30.338s。[Push #360](https://github.com/valuetodays/points-core/actions/runs/51888383654) 追加并发及独立 JSON 后 744/744、零失败、错误、跳过，20.061s。[Push #362](https://github.com/valuetodays/points-core/actions/runs/51888526914) / [PR #363](https://github.com/valuetodays/points-core/actions/runs/51888532872) 最终代码实测 746/746、零失败、错误、跳过（48.419s / 19.137s）；新增 12 Java（11 三库退款集成、1 购买竞争）及 4 独立 JSON，730 原测试完整保留。见 [05A 验收矩阵](../acceptance/recharge-rch-05a.md)。
