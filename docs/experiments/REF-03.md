# REF-03：可信双角色营销联动

依据 [DEC-68～77](../decisions/0012-referral-proposal.md) 与 [REF-00](REF-00.md)。基线 [PR #75](https://github.com/valuetodays/points-core/pull/75) 合并 main `d947f9e16350fcce1d15a24c5361ed5f144c25f7`，Main CI #437 实测 846/846，零失败、错误及跳过。

| 批次 | 实施范围 |
|---|---|
| REF-03A | 原注册/首充资格读取、各角色真实原账户归属及精度、可信 schema/事实/受理、重放及匹配退款后新受理拒绝 |
| REF-03B | 真实营销活动选择、固定及首充实付比例、原计划/时间窗口、预算/次数、核心真实独立到账 |
| REF-03C | 两角色独立失败和恢复、跨库故障/并发及阶段验收 |

## REF-03A

仅 referral 新增桥接。两个独立 schema，版本 1；认证 source 固定 referral。factDomain 分别 referral.registration 与 referral.first-recharge，factId 为角色名（INVITER/INVITEE）+ 冒号 + 原受邀 registrationId 或 paymentId（原 ID 不拆分、不归一化）；messageId 为 referral:v1:factDomain:factId。subjectId 为原注册或付款 ID；beneficiaryId 使用 owner type 和 ID 的长度前缀无碰撞编码，与充值桥一致。原注册发生或付款发生时间不变。共同属性 role、registrationId、beneficiaryRegistrationId、pointScale；首充另有 paid（原实付 long 最小单位）、currency、scale（币种精度）、first=true，使用明确 FIRST_RECHARGE_BINDING，注册无支付绑定。上述是 DEC 已确认语义的实现命名，不是新业务决策。

桥接仅接受已持久化的原资格，不隐式 qualify/resolve。真实 AccountService 验证角色的原 accountId、composite owner、pointScale；未开户/归属或单位不符只影响该角色，无自动开户/换账户；受限/关闭身份可受理，后续履约由核心规则负责。受理入口用经过验证的真实账户 scale；营销属于可信内部调用，不向不可信外部直接暴露 source/scale。授权重新从各权威库重建完整 envelope 并比较，不凭 caller 声称、角色或金额授权。匹配退款后首充桥接及授权拒绝新受理；原注册独立。

本批未创建活动或履约/撤销，仅验证真实营销受理和幂等，无活动是合法结果。退款读取与营销持久受理之间仍有跨库窗口；**读检查不是持久化 fence**，不证明空回执等于未发。REF-04 负责真实屏障及原批次纠错。无 core/recharge/marketing 生产代码修改，无新增 DEC。

RED [#440](https://github.com/valuetodays/points-core/actions/runs/51912552161) 预期缺 ReferralMarketingBridge，testCompile 失败。8 Java + 2 独立四库 JSON；最终 GREEN、合并及 Main CI 证据见 [PR #76](https://github.com/valuetodays/points-core/pull/76)。

## REF-03B

基线 PR #76 合并 main `c6bfcb073fdc7cfb643df68841a7f092e0cdff08`，[Main #445](https://github.com/valuetodays/points-core/actions/runs/51913068551) 实测 856/856、零失败/错误/跳过（32.893s）。本批直接复用 REF-03A 的可信桥、PersistentCampaignAdministration/PersistentRewardIntake/PersistentRewardFulfillment 及真实 GrantService，使用四独立 SQLite，不新增任何生产代码或业务 DEC。组合根测试注册两个 schema 与仅首充的可信 payment binding，按活动配置 role 条件、精度、固定或比例策略、次数、预算和有效期。注册不能配置支付比例；首充可配置固定或可信原实付比例；示例奖励与金额仅为测试数据。采用原活动计划及核心回执，不重算、不随首次受理之后发布的新活动补发。某一侧不符合、预算不足或无活动不阻断另一侧。

[RED #448](https://github.com/valuetodays/points-core/actions/runs/51913956781) 实测 858 项，856 通过、2 error（JSON 新 campaign action 尚未接入）。[GREEN Push #449](https://github.com/valuetodays/points-core/actions/runs/51914123475) / [PR #450](https://github.com/valuetodays/points-core/actions/runs/51914127986) 863/863、零失败/错误/跳过（29.339s/38.717s）。最终 6 Java + 2 JSON（预期 864 项），最终两轮及 Main 实测见 [PR #77](https://github.com/valuetodays/points-core/pull/77)。本批完成实际角色奖励、原批次与原发生时刻期限、真实回执、重放、首充门槛、迟到、预算、受益人频控、无奖励及注册比例配置拒绝。独立履约失败、跨库恢复和并发仍留 REF-03C；退款持久 fence 及原批次撤销 REF-04，不将当前正向受理视为退款屏障。

## REF-03C — 独立履约恢复与整体验收

基线 PR #77 合并 main `585b4c53a9d1d5ea7b284e3b40d94fc81da3e55f`，[Main #453](https://github.com/valuetodays/points-core/actions/runs/51914515839) 864/864、零失败/错误/跳过（46.764s）。本批继续复用真实四独立 SQLite 与原生产应用接口，仅扩展测试组合、场景及验收文档，不新增业务 DEC 或生产代码。

[RED #456](https://github.com/valuetodays/points-core/actions/runs/51917132336) 866 项：864 旧通过、2 新 JSON 缺 transitionReward/recoverReward 动作。 [GREEN Push #457](https://github.com/valuetodays/points-core/actions/runs/51917354019) / [PR #458](https://github.com/valuetodays/points-core/actions/runs/51917360195) 874/874、零失败/错误/跳过（49.129s/45.831s）。最终 11 Java + 2 JSON（预期 877 项），最终 CI、合并及 Main 见 [PR #78](https://github.com/valuetodays/points-core/pull/78)。

- 角色原账户未开户、归属/精度错误或限制/关闭独立处理；晚开户不会换目标/原发生时刻；已领取但调用失败仍保存 UNKNOWN 及预算，恢复原请求。空核心查询仅为当前未观察到，不表示结清或终态未发。
- 真实 SQLite trigger 注入一侧受理插入失败、核心 batch 写入失败（含 header 原子回滚）、核心已经提交后营销 completion INSERT 失败及 completion INSERT 后状态 UPDATE 失败（营销 link 回滚）。其他角色正常发放，重开显式恢复并比对核心原始回执、批次、预算及余额。
- 四并发角色受理/领取、同一角色并发恢复，原身份/计划和主键保持唯一。互斥活动胜者及原 revision 不因后续发布变化；币种或支付精度配置错误仅拒绝受影响角色受理，其他角色可发。

整体验收见 [REF-03](../acceptance/referral-ref-03.md)（REF-S014～019）。本批未引入生产级可靠调度或跨库原子交易；匹配退款后的两个邀请角色持久 fence、旧计划/领取竞争、历史 ack 约束及实际原批次撤销仍留 REF-04A/B；单笔对账及全面验收留 REF-05。
