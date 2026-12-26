# REF-02 — 注册及首充邀请资格

依据 [DEC-68～77](../decisions/0012-referral-proposal.md)、[REF-00](REF-00.md) 与 [REF-01](REF-01.md)。本阶段仅资格及原触发身份，不涉及实际营销受理、奖励数值或积分交易。

基线 PR #72 合并 main `8595bf8d20e469483a303dbe90ae75be2f0924b2`，[Main #413](https://github.com/valuetodays/points-core/actions/runs/51897720976) 810/810、零失败、错误及跳过（36.008s）。

## REF-02A 注册资格

- 可信来源及原注册事实由 REF-01 保证。内部 qualify(registrationId) 不接受 caller 提供的关系、owner、账户、时间、资格或 proof。只读持久关系，只有 BOUND 可以生成正向注册触发；无邀、无效或 WAIT_INVITER 不生成。若 inviter 晚到，仍先按 REF-01 显式 resolve 原关系，再显式 qualify；不扫描、不自动重绑。find(registrationId) 只观察已持久正向资格，即使 BOUND 也不自动生成；未知注册明确错误。
- 独立 referral SQLite 增加 referral_registration_qualification，仅原受邀 registrationId 主键和外键。原权威事实/已固定 proof 不变，因此角色快照可以从同库事实确定性派生，无重复存储奖励状态。BEGIN IMMEDIATE 同事务确认关系/唯一资格；同 ID 重放不重建。旧 REF-01 库 CREATE IF NOT EXISTS 添加表，不改原表或默认为已生成资格。
- 注册事实身份固定 factDomain=referral.registration，事实 ID 为 INVITER:registrationId 与 INVITEE:registrationId；role 前缀是固定互不相交的字面量，原 registrationId 为不规范化的完整后缀，包含冒号也无歧义。黄金向量：受邀注册 b，两个身份分别 (referral.registration, INVITER:b) / (referral.registration, INVITEE:b)。原注册 ID 为 INVITEE:x 时，INVITER:INVITEE:x 与 INVITEE:INVITEE:x 仍唯一；不拆分用户给定后缀。后续首充使用独立事实域，不复用注册 ID。
- 两角色携带各自原注册事实（composite owner、account、pointScale、原注册 ID）；触发 occurredAt 均为原受邀发生时间（微秒），不是收件、资格生成、恢复时刻。多受邀者各自资格，直接链不派生二级角色。资格不是奖励资格最终满足活动、账户有效、营销授权或到账的证明；REF-03 再通过真实核心账户校验和营销桥接。
- [RED #416](https://github.com/valuetodays/points-core/actions/runs/51899468089) 预期缺服务 testCompile 失败，8 个新测试未运行。[GREEN #418](https://github.com/valuetodays/points-core/actions/runs/51899535131) 818/818、零失败、错误及跳过（34.560s）。最终 9 Java + 4 JSON；最终实测见 [PR #73](https://github.com/valuetodays/points-core/pull/73)。[验收矩阵](../acceptance/referral-ref-02a.md)。

## REF-02B/C 后续（未实施）

REF-02B 读取实际充值 ACCEPTED/first=true、原订单 owner 与原支付时间、付款与注册身份；不信 caller 提交 amount/first 等。购买积分履约独立；按原付款 ID 的稳定首充双角色事实，注册触发独立。保留早到待核对，明确退款后的正向资格边界依照 DEC-71/75；不新造第二首充资格。REF-02C 验证跨独立 SQLite 乱序、幂等、重开、故障及阶段整体验收。营销桥接/真实核心到账及退款屏障分别留 REF-03/04。
