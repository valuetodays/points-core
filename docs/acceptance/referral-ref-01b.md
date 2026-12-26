# REF-01B — 注册事实与直接邀请持久化验收

依据 DEC-68～70、72～73、76（[确认决策](../decisions/0012-referral-proposal.md)），在 REF-01A 纯领域规则基础上验证 REF-S001～008 的应用/持久化部分。测试使用真实独立 SQLite 文件和可信测试时钟/来源策略，不实际注册用户、开户或支付。

| 场景 | 可执行证据 |
|---|---|
| REF-S001 无邀不可补绑 | REF-01B-01、ownerUniquenessIsCompositeAndCannotRetroBind |
| REF-S002 有效直接邀请与重开 | REF-01B-02、explicitLateProofSurvivesReopenAndReplay、knownEarlierDirectProofDoesNotUseGrandparent |
| REF-S003 非可信来源拒绝、不能查询重放 | REF-01B-01、trustedSourceAndTwoIdempotencyKeys |
| REF-S004 双层幂等、完整原事实冲突 | REF-01B-01/02、trustedSourceAndTwoIdempotencyKeys、conflictingOriginalFieldsAndInvalidTimeDoNotReserveMessage |
| REF-S005 composite owner 唯一及并发 | REF-01B-01、ownerUniquenessIsCompositeAndCannotRetroBind、concurrentOwnerConflictAndMessageConflict |
| REF-S006 自邀与相同/非更早时间无效，原注册保留 | REF-01B-03、invalidInvitationsKeepRegistration、REF-01A 原时间边界 |
| REF-S007 晚到证明显式核对、重复及并发重开 | REF-01B-02、explicitLateProofSurvivesReopenAndReplay、concurrentAliasesAndExplicitProofConverge |
| REF-S008 只保存直接关系、严格时间防环及无补绑 | knownEarlierDirectProofDoesNotUseGrandparent、REF-01A 原规则及 REF-01B-01/03 |
| 故障原子性 | rejectedMessageWriteRollsBackNewFactAndAlias、failedProofUpdateDoesNotLoseWaitingFact |

真实 SQLite 双实例 BEGIN IMMEDIATE 串行化竞争，唯一索引最终保护消息与 owner；SQL trigger 注入原事实/别名和 proof 回写异常，验证重开后没有半提交、新请求可重试。时间精度保留微秒。原证明只从可信已持久事实读取。夹具不替代生产身份认证，source 必须由可信内部适配器提供。

基线 [Main #405](https://github.com/valuetodays/points-core/actions/runs/51896759641) 797/797；[RED #408](https://github.com/valuetodays/points-core/actions/runs/51897301490) 预期 testCompile 缺新接口，不声称新测试已执行；[GREEN #410](https://github.com/valuetodays/points-core/actions/runs/51897399262) 806/806、零失败、错误、跳过（37.238s）。最终新增 10 Java + 3 JSON，最终实际 CI 与合并证据见 [PR #72](https://github.com/valuetodays/points-core/pull/72)。

本轮不验证账户身份与 scale 实际有效、有效注册/首充资格发出、营销受理、奖励到账、退款纠错、生产可靠投递；这些保留 REF-02～05。无其他领域生产代码变更或新增业务 DEC。
