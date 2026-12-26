# REF-05 — 单笔只读对账与邀请域整体验收

依据 [DEC-77](../decisions/0012-referral-proposal.md)、[REF-00](REF-00.md) REF-S027/028、[REF-04](../acceptance/referral-ref-04.md)。基线 PR #80 main `196f18e432b7d219f9b481164755873a26471e82`，[Main #477](https://github.com/valuetodays/points-core/actions/runs/51924036432) 897/897、零失败/错误/跳过。

| 批次 | 范围 |
|---|---|
| REF-05A | 单笔 registration/payment 只读审计、角色原资格/计划/履约/回执/原退款责任与差异 |
| REF-05B | 四独立库综合业务与核心账本独立审计，REF-S001～028 整体验收 |

## REF-05A

`ReferralRewardAudit.registration(id)` 只读注册 receipt/直接关系/历史资格与双角色营销原事实；`payment(id)` 只读权威付款、订单、退款、付款 owner 对应注册关系、历史首充观察、三实际 fence 和 ack、两原首充角色。重用纯 canonical envelope（与实时授权分开）及原退款纠错事件身份，不重新校验/替换现有账户，不将退款后资格视为正向授权。只读逐库当前观察，不承诺全局原子快照；技术读取错误继续显式报告/抛出，而非假造一致性。

营销 `FactAudit` 在既有 query_only 事务内同时读取已冻结 qualification decisions；保留原 campaign/revision、资格 outcome/reason，不重新求值。未受理、未冻结、无活动（冻结决策为空）、未选中（保留实际资格决策；不从无选择臆造频控、互斥或零积分原因）、已选中和各实际 Selection.State 分开。复用 PersistentRewardAudit 的真实 core grant/revoke 查询、completion 与数量一致性。注册的奖励情况与首充退款责任各自独立。若正向资格存在但尚未受理，无退款时 WAITING；已匹配且三屏障完整时空选择只表示当前观察无原选择，不能将空核心回执视为未发证明。正常未退款时 refundResponsibilitySettled=false（不适用），状态 MATCHED/WAITING/ANOMALY 只反映当前观察。

退款责任结清要求真实 MATCHED 金额/身份、ack 和三个 fence，原事实及计划一致，原纠错身份与完整 envelope 一致；逐选择已证明终止未发/预算不足或真实原 grant 与完整撤销回执双端一致。原数量不足，保留待撤完整责任；核心已撤但营销未记录为 ANOMALY，保留两端数量，不给出确定剩余值（null）。不以空查当未发证明，不调用任何写操作或修复；显式操作仍走既有服务。无生产级调度、全库对账、真实支付退款、其他域写入或 CORE/RCH 生产更改。

[RED #480](https://github.com/valuetodays/points-core/actions/runs/51924568768) 缺类预期失败；[首轮 #481](https://github.com/valuetodays/points-core/actions/runs/51924808028) 902 项 1 失败，测试夹具原消费优先扣更早到期注册批次，纠正执行顺序而不改断言。最终证据见 [PR #81](https://github.com/valuetodays/points-core/pull/81)；[REF-05A 验收](../acceptance/referral-ref-05a.md)。

## REF-05B

基线 PR #81 main `6abe5ad2f8307300f58c93538262151851fe4409`，[Main #485](https://github.com/valuetodays/points-core/actions/runs/51925224355) 905/905、零失败/错误/跳过（27.369s）。[RED #487](https://github.com/valuetodays/points-core/actions/runs/51927151933) 907 项（905 旧测试通过，2 新 JSON 预期缺测试动作 fulfillPurchase）。

- REF-05B-01 四库真实服务：A 邀 B、B 邀 C。两人真实支付、购买积分、注册与首充角色奖励，B 在注册原批次消费，B 全额匹配退款后仅撤销其原购买及两原首充角色批次；C 的注册/首充奖励与付款、B 原注册奖励和后续第二付款独立。A 不取得 C 的二级归因。后续不同购买账户仍非首充。六账户 ledger audit 与交易数/原始数量及历史余额逐项核对。
- REF-05B-02 四库真实原 inviter 批次已部分消费，剩余积分不自动扣，仍保留全额待撤责任。另一角色与原购买独立撤销，三账户 ledger audit 与历史余额逐项核对。
- Java 真冻结/过期不足；原冻结保持，不自动 release。明确释放原冻结后按原 refundId/role 重放，全撤原批次并核对账本。原过期责任不自动终结。
- 只新增测试夹具动作，不变更已有生产代码/业务 DEC，不补偿、跨批次扣减或实际货币退款。恢复 PR #81 意外覆盖的场景契约旧内容，见 [场景契约](../design/scenario-contract.md)。[REF-S001～028 整体验收](../acceptance/referral-ref-05.md)；最终实测 CI（含原 783 基线完整回归）和 Main 见 [PR #82](https://github.com/valuetodays/points-core/pull/82)。

阶段结论为首期功能验收，不是生产接入认证；跨领域综合业务场景验收下一阶段。

[GREEN Push #489](https://github.com/valuetodays/points-core/actions/runs/51927361844) / [PR #490](https://github.com/valuetodays/points-core/actions/runs/51927368584)：909/909、零失败/错误/跳过（45.630s / 48.298s）。
