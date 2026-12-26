# REF-02A — 注册邀请资格验收

本批覆盖 REF-S009 以及 REF-S013 的注册触发、稳定角色及多受邀者部分。首充及两触发独立的完整验证留 REF-02B/C。基于真实独立 referral SQLite，非真实用户注册或积分交易。

| 验收项 | 可执行证据 |
|---|---|
| BOUND 一次持久资格、双方原账户/scale、原时间、重放/重开 | REF-02A-01、boundRegistrationProducesTwoOriginalRoleFacts |
| 不存在、无邀、自邀、时间无效、不可信无正向资格 | REF-02A-03、unknownAndTerminalNonBoundFactsNeverQualify、lateInvalidInviterDoesNotProducePositiveQualification |
| 邀请人晚到须显式关系核对，读不生成资格 | REF-02A-02、waitingRequiresExplicitRelationshipResolutionAndOriginalTime |
| 多受邀者、直接链、composite owner、含冒号身份无冲突 | REF-02A-04、separateInviteesAndDirectChainDoNotShareRoleIdentity |
| 原子失败及重试、关系已存在且不被回滚 | qualificationWriteFailureRollsBackAndCanRecover |
| 双 SQLite 实例并发仅一持久资格、resolve/qualify 竞争 | concurrentQualificationConvergesAcrossRepositories、explicitResolutionRacesQualificationWithoutPrematurePositive |
| REF-01 旧库原关系及证明保留、新表非自动资格 | upgradeExistingReferralDatabasePreservesRegistrationAndProof |

资格持久化只写一个原注册主键标记；固定角色事实由原已验证关系确定性生成。不验证实际账户有效性，不实际调用营销，不执行任何积分发放，也不实现充值资格、退款或可靠调度；不修改其他域生产代码。

基线 [Main #413](https://github.com/valuetodays/points-core/actions/runs/51897720976) 810/810；[RED #416](https://github.com/valuetodays/points-core/actions/runs/51899468089) 预期缺服务 testCompile；[GREEN #418](https://github.com/valuetodays/points-core/actions/runs/51899535131) 818/818、零失败/错误/跳过（34.560s）。最终新增 9 Java + 4 JSON（预期 823），最终实际回归、合并及 Main CI 见 [PR #73](https://github.com/valuetodays/points-core/pull/73)。
