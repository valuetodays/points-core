# REF-02 — 注册及首充邀请资格

依据 [DEC-68～77](../decisions/0012-referral-proposal.md)、[REF-00](REF-00.md) 与 [REF-01](REF-01.md)。本阶段仅资格及原触发身份，不涉及实际营销受理、奖励数值或积分交易。

基线 PR #72 合并 main `8595bf8d20e469483a303dbe90ae75be2f0924b2`，[Main #413](https://github.com/valuetodays/points-core/actions/runs/51897720976) 810/810、零失败、错误及跳过（36.008s）。

## REF-02A 注册资格

- 可信来源及原注册事实由 REF-01 保证。内部 qualify(registrationId) 不接受 caller 提供的关系、owner、账户、时间、资格或 proof。只读持久关系，只有 BOUND 可以生成正向注册触发；无邀、无效或 WAIT_INVITER 不生成。若 inviter 晚到，仍先按 REF-01 显式 resolve 原关系，再显式 qualify；不扫描、不自动重绑。find(registrationId) 只观察已持久正向资格，即使 BOUND 也不自动生成；未知注册明确错误。
- 独立 referral SQLite 增加 referral_registration_qualification，仅原受邀 registrationId 主键和外键。原权威事实/已固定 proof 不变，因此角色快照可以从同库事实确定性派生，无重复存储奖励状态。BEGIN IMMEDIATE 同事务确认关系/唯一资格；同 ID 重放不重建。旧 REF-01 库 CREATE IF NOT EXISTS 添加表，不改原表或默认为已生成资格。
- 注册事实身份固定 factDomain=referral.registration，事实 ID 为 INVITER:registrationId 与 INVITEE:registrationId；role 前缀是固定互不相交的字面量，原 registrationId 为不规范化的完整后缀，包含冒号也无歧义。黄金向量：受邀注册 b，两个身份分别 (referral.registration, INVITER:b) / (referral.registration, INVITEE:b)。原注册 ID 为 INVITEE:x 时，INVITER:INVITEE:x 与 INVITEE:INVITEE:x 仍唯一；不拆分用户给定后缀。后续首充使用独立事实域，不复用注册 ID。
- 两角色携带各自原注册事实（composite owner、account、pointScale、原注册 ID）；触发 occurredAt 均为原受邀发生时间（微秒），不是收件、资格生成、恢复时刻。多受邀者各自资格，直接链不派生二级角色。资格不是奖励资格最终满足活动、账户有效、营销授权或到账的证明；REF-03 再通过真实核心账户校验和营销桥接。
- [RED #416](https://github.com/valuetodays/points-core/actions/runs/51899468089) 预期缺服务 testCompile 失败，8 个新测试未运行。[GREEN #418](https://github.com/valuetodays/points-core/actions/runs/51899535131) 818/818、零失败、错误及跳过（34.560s）。最终 9 Java + 4 JSON；最终实测见 [PR #73](https://github.com/valuetodays/points-core/pull/73)。[验收矩阵](../acceptance/referral-ref-02a.md)。

## REF-02B 真实首充资格

- 内部 qualify(paymentId) 只接受原权威支付 ID。读取充值库真实回执及原订单 owner；不接受 caller 提供的 owner、金额、是否首充、注册 ID 或付款时间。未知支付明确错误；非 ACCEPTED/非 first 拒绝，不留正向观察。原付款 owner 类型+ID 精确匹配 REF 注册身份，付款真实发生不得早于受邀注册；无需购买积分到账或先生成注册奖励资格。原首充无邀/无效或早于注册均不允许第二笔替代。
- 独立 SQLite referral_first_recharge_observation 以原 paymentId 为主键，保存 WAIT_REGISTRATION（尚缺可信注册）、WAIT_INVITER（待关系核对）、NO_INVITATION、INVALID_INVITATION、BEFORE_REGISTRATION 或 QUALIFIED；关联原注册 ID 外键（仅 WAIT_REGISTRATION 可空），合格注册唯一约束。显式 resolve 后 qualify 重放更新等待，终态不重写；find 只读历史观察。CREATE IF NOT EXISTS 拓展旧库。角色事实由真实不可变付款和原关系确定性派生，不存储重复奖励状态。
- 黄金向量 paymentId=p：factDomain=referral.first-recharge，factId=INVITER:p / INVITEE:p，原 paymentId 完整不规范化后缀。原实付 amount/currency/scale/occurredAt 与双方原注册 account/scale 保留，支付账户不作为奖励目标；注册触发域 referral.registration 独立。两角色事件时间均为原支付发生时间。
- 已匹配退款新 qualify 返回 REFUNDED（没有正向角色事实），不删除/修改历史资格，find 历史不是授权；后续支付仍非首充。未匹配退款不等同已退款。充值只读快照在 REF 写事务前关闭，故与并发退款之间存在观察窗口：不承诺跨库全局原子门禁，真实营销受理仍需当前权威退款校验及 REF-04 组合 fence；本阶段无任何营销授权、到账或撤销。测试退款 fixture 仅无操作 fence，不声称营销屏障已验收。
- 基线 [Main #421](https://github.com/valuetodays/points-core/actions/runs/51899874511) 823/823；[RED #424](https://github.com/valuetodays/points-core/actions/runs/51907314641) 预期 testCompile；[GREEN #426](https://github.com/valuetodays/points-core/actions/runs/51907415677) 831/831、零失败、错误、跳过（33.306s）。最终 8 Java + 3 JSON，实际回归见 [PR #74](https://github.com/valuetodays/points-core/pull/74)，[验收](../acceptance/referral-ref-02b.md)。

## REF-02C 资格阶段整体验收

仅增加自动化测试、场景和文档，无生产代码变化或新增 DEC。基线 Main #431 834/834。10 Java + 2 JSON 在真实独立 SQLite 上验证：
- SQL trigger 故障（首条 INSERT 与待匹配 UPDATE）、REF 写事务回调末尾抛错回滚，付款仍为真实首充，显式重放恢复原身份；旧库缺观察表时重开补建，不自动生成资格。
- 两个真实充值订单跨账户同时成功付款，只有一个 first；重复 qualification 双实例收敛到一行，非 first 无资格。原关系 resolve 与 qualification 竞争，观察只能为 WAIT_INVITER 或 QUALIFIED，显式重放收敛。
- 退款先到由 RCH 原合约匹配；金额错退款不阻断资格；真实 MATCHED 已提交即使 fence 抛错、ack 缺失仍阻断当前资格。历史资格和注册资格各自保留。
- 在 RCH 只读快照结束、REF 写事务开始之前确定性提交真实退款，旧快照可以记录历史 QUALIFIED（不是营销授权），新的 qualify 返回 REFUNDED，历史 find 不篡改。这是已声明的跨库观察窗口，不能声称已完成 REF-04 的屏障。
- 自邀终态不能被后续付款替代；原付款/受邀注册微秒边界和含冒号 ID 的两个角色键在重开后完全一致。

[PR #434](https://github.com/valuetodays/points-core/actions/runs/51908566326) 846 项中 845 通过、1 error（首次 trigger fixture 初始化遗漏），补齐实际仓储初始化，不修改生产逻辑或弱化断言。最终实测见 [PR #75](https://github.com/valuetodays/points-core/pull/75)，[阶段验收](../acceptance/referral-ref-02.md)。

REF-03 负责账户验证、可信营销双角色受理及真实积分到账；REF-04 负责组合退款 fence、旧授权竞争及真实撤销。资格结果永不作为独立营销授权；本阶段未实现退款纠错/营销履约、后台调度或跨库全局事务。

回归补充：[Push #427](https://github.com/valuetodays/points-core/actions/runs/51907603747) / [PR #428](https://github.com/valuetodays/points-core/actions/runs/51907608003) 834 项中 833 通过、1 失败、0 错误/跳过，REF-02B-02 的 expected 遗漏 inviter 自身 register 返回 UNINVITED（步骤 8），导致序列错位；补齐该独立断言，未修改生产逻辑或删减场景。最终实测见 PR #74。
