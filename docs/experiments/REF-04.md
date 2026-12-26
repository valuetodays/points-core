# REF-04 — 首充退款屏障与原奖励纠错

依据 [DEC-75/77](../decisions/0012-referral-proposal.md)、[REF-00](REF-00.md)、[REF-03](../acceptance/referral-ref-03.md) 及 [RCH-05C](RCH-05C.md)。基线 PR #78 合并 main `95ed2604d91274e12489db0dc27b98e535db1ddd`，[Main #461](https://github.com/valuetodays/points-core/actions/runs/51917762937) 877/877、零失败/错误/跳过（42.629s）。

| 批次 | 实施范围 |
|---|---|
| REF-04A | 可信匹配退款组合屏障、真实持久状态、提前与重复事实、旧 ack、授权/领取竞争、故障显式恢复 |
| REF-04B | 原首充双角色营销纠错、持久执行证据、原批次全额撤销、不足/未发/UNKNOWN 独立责任与重放 |

## REF-04A

### 组合与锁序

生产新增 `ReferralRefundFence`（实现既有 `Consumer<BusinessEvent.FactIdentity>`），应用组合根需将其实例传入现有 `RechargeRefundService` 的营销 fence 参数，实例使用与正向营销履约相同的 `RewardCorrectionRepository`。不修改 RCH/MKT/CORE 生产代码，也不引入新服务端、表或通用平台。只接受可信内部回调提供的原 payments fact（不是客户端 API）。固定按原 paymentId 生成并顺序持久化三个事实：payments/paymentId、referral.first-recharge/INVITER:paymentId、referral.first-recharge/INVITEE:paymentId。后两个复用 `FirstRechargeQualification.roleFactId`，完全保留不透明原 ID，不查询资格、关系、账户或是否已受理；非首充付款同样可建立其自身两个空角色屏障，不影响另一 paymentId。注册事实域绝不进入此组合。

RCH 正常路径仍在充值 writer 持有时先调用营销屏障，三次幂等营销 commit 后才提交充值 MATCHED；回调中不反向读 RCH/REF，无跨库原子承诺。复用既有 `fenceAndListCampaigns`（本批不使用选择枚举、未执行纠错）；任何技术异常立即退出，由 RCH 既有服务保存可信退款及消息并报告异常。已写入的屏障不撤销；未写入的屏障之间存在真实技术窗口，允许已经领取或既有计划在未围住的角色产生实际回执。显式重放原退款或 `resumeFence(refundId)` 重新尝试全部三个身份。不以 ack 跳过 callback；旧 recharge ack 可能仅表示当时配置的原 payments fence。 `status(paymentId)` 分别读三个真实营销持久 fence 并返回 payment/inviter/invitee/complete；单调观察不代表全局快照、不证明存在合法退款或原责任清零，必须与可信退款关联及充值 ack 分开核查。

### 早到、旧授权与原领取

早到退款 WAITING_PAYMENT 不建屏障；真实支付到达时由 RCH 同事务匹配，购买和正式新桥接/资格立即拒绝，不可能有先前合法的付款角色计划。显式 resume 为其补齐三持久 fence/ack；不能把 MATCHED 等同于三 fence 已写。正常退款后未领的 PENDING 和 UNKNOWN 不自动改终态，新的 fulfill/recover 被拒绝；之前已验证但尚未写入营销的事件若迟到受理，原营销持久 fence 令其选择 FAILED_FINAL 而非可执行奖励。原领取如果已经跨出营销事务，不能假定核心空查代表未发；保留 UNKNOWN/占用，真实迟到提交可回写原 SUCCEEDED，已成功回执仍可读取。REF-04B 才使用原批次与权威执行证据逐项纠错，禁止自动撤销注册或其它付款奖励、跨批次扣减或负债。没有实际货币退款。

### 自动化证据

[RED #464](https://github.com/valuetodays/points-core/actions/runs/51920852037) 缺 ReferralRefundFence 预期 testCompile 失败；[GREEN Push #465](https://github.com/valuetodays/points-core/actions/runs/51920939970) / [PR #466](https://github.com/valuetodays/points-core/actions/runs/51920944777) 实测 888/888、零失败/错误/跳过（43.193s/44.130s）。最终 11 Java + 2 JSON（预期 890 项），最终 CI、合并及 Main 见 [PR #79](https://github.com/valuetodays/points-core/pull/79)。[验收](../acceptance/referral-ref-04a.md)。REF-05 读模型与整体责任对账待实施。


## REF-04B

仅 REF 生产新增 `ReferralRefundReversal`。可信内部入口 reverse(refundId, role)，不接受目标账户、积分量、原批次 ID 或用户提交的纠错事件。读取持久 MATCHED 退款及对应 payment，要求 recharge ack 与三个真实 fence 均已完成；不完整应显式 resumeFence 后重放。只枚举该 paymentId 对应角色的原营销选择，使用原持久营销事件的 beneficiary/account/subject 和原退款 occurredAt，按 refundId、事实域、角色事实 ID、campaign 长度编码生成独立纠错 ID，由严格匹配的内部授权送既有 PersistentRewardCorrection.receive。注册、其他付款、购买及原充值赠送不在本服务目标内。两个角色分别调用，不跨角色事务；一个技术异常不回滚已成功的另一个，也不禁止显式处理另一个。

复用既有 reconcile/revokeFull：NOT_GRANTED（已证明终止或原预算不足）/WAIT_EXECUTION（在途或证据不足）/WAIT_COORDINATION（原批次全额不足或历史部分纠错）/REVOKED（真实原撤销回执已核实并持久记录）。空选择仅为目前没有原选择，不表示全局无积分责任；迟到受理可出现被 fence 终止的选择，显式重放可识别。空核心查询绝非独立未发证明；不从退款路径 submit grant，不自动部分授权、跨批次扣减或产生负债。原 grant 成功回执与 revoke 结果分别保留；真实核心撤销成功而营销结果写失败，以原请求 ID 查找并校验回执后补写。短缺保留全额责任和原短缺组件，不回滚可信退款。实际跨域读取不是全局事务。

[REF-04 整体验收](../acceptance/referral-ref-04.md)；RED #472、最终 GREEN/PR/Main 的实际日志证据见 [PR #80](https://github.com/valuetodays/points-core/pull/80)。

[GREEN Push #473](https://github.com/valuetodays/points-core/actions/runs/51923711980) / [PR #474](https://github.com/valuetodays/points-core/actions/runs/51923717069) 实测 896/896、零失败/错误/跳过（51.004s / 44.050s）。 最终补充独立短缺 JSON 和额外隔离断言；最终实测见 PR。
