# REF-01 — 注册事实与直接邀请关系

依据 [DEC-68～77](../decisions/0012-referral-proposal.md) 全部已确认 A 和 [REF-00](REF-00.md)。基线确认 PR #70 合并 main `2f545483ed4f9b692ae60e2e4d442457c91587f5`，[Main #398](https://github.com/valuetodays/points-core/actions/runs/51896245436) 实测 783/783、零失败/错误/跳过（40.894s）。

## REF-01A 纯领域规则

- 独立 `io.github.valuetodays.points.referral.domain`，仅 RegistrationFact（权威注册身份、owner 类型+ID、原目标账户与积分 scale、微秒发生时刻、可选原 inviter owner）/RegistrationReceipt（不可变原事实、微秒首次接收时刻与可选原邀请人注册事实）/ReferralException。
- 显式 outcome：UNINVITED 无邀；WAIT_INVITER 原邀请人注册事实未到；BOUND 邀请人为不同 composite owner 且其真实注册发生严格早于受邀注册；SELF_INVITE 和 INVITER_NOT_EARLIER 为无效邀请但原注册成功事实独立保留。相同真实时刻不通过严格先后约束，不用收件顺序判断；连续直接关系不能创建环。证明必须精确对应原 inviter owner，不可复用相同 registrationId，错误证据拒绝。
- 只允许 WAIT_INVITER 按原事实显式 resolve 有效/无效证明；空证明保持待核对，终态重放返回原 receipt，不补绑、换绑、级联或改原注册/收件；原 inviter 注册事实作为证据可追溯。无邀及自邀不能附加邀请人证明。原邀请人自身是否受邀不影响其可信注册身份，关系只指直接邀请人。注册事实不证明目标积分账户已验证或到账。
- 类型不涉及真实来源认证、双层幂等、防止同 owner 重复注册、储存或并发；这些由 REF-01B 在实际应用入口/SQLite 验证。本阶段测试夹具提供已知权威注册事实，不执行真实注册、账户开户、支付、营销或积分操作。只新增 referral 纯领域生产代码与测试运行器，无 core/marketing/recharge 生产改动。

## 对应范围

[REF-01A 验收](../acceptance/referral-ref-01a.md)覆盖 REF-S001/002/006/007/008 的纯领域部分；REF-S003/004/005 及关系的真实持久化、并发和来源授权均为 REF-01B，不用单元测试假装已通过真实 SQLite。

[RED #400](https://github.com/valuetodays/points-core/actions/runs/51896380990) 预期缺新类型 testCompile 失败；未执行 13 个新增测试。[GREEN #401](https://github.com/valuetodays/points-core/actions/runs/51896474325) 实测 796/796、零失败、错误、跳过（40.795s）；最终新增 9 Java + 5 JSON，最终实测及合并/Main CI 见 [PR #71](https://github.com/valuetodays/points-core/pull/71)。

## REF-01B 后续

只增独立 SQLite 持久化、可信来源校验、source+messageId/registrationId 双层幂等、owner 类型+ID 唯一注册、真实原 proof 与回执、先注册请求后等待匹配与重开/并发、回滚和原接收时间。显式核对待 inviter 的记录，既有 terminal 不重新解析。禁止使用后到事实改变原归因，不实现首充资格、营销受理或退款。 
