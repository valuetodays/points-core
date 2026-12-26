# REF-02B — 真实首充资格阶段验收

依据 DEC-71～75，覆盖 REF-S010～013 的真实支付匹配与稳定两触发语义。REF-02C 补故障、并发及完整阶段验收。

| 验收项 | 可执行证据 |
|---|---|
| 真实 ACCEPTED/first=true，无购买到账亦可资格，原账户/金额/时间 | realFirstPaymentUsesOriginalRoleAccountsAndTriggerTime、REF-02B-01 |
| 跨账户不同订单仍只认首个有效付款，不能重排替代 | differentAccountSecondPaymentNeverQualifies、paymentEarlierThanRegistrationIsNotReplacedBySecond、REF-02B-01 |
| 异常付款不发资格，严核 composite owner、原注册时间 | paymentUnknownOrAbnormalDoesNotCreateQualification、sameIdDifferentOwnerCannotUseAnotherRegistration、paymentEarlierThanRegistrationIsNotReplacedBySecond |
| 支付先到、原注册及 inviter 晚到、显式重放与只读历史 | earlyPaymentWaitsForOriginalRegistrationAndExplicitProof、REF-02B-02 |
| 注册/首充事实域分离、原 paymentId 稳定角色身份 | realFirstPaymentUsesOriginalRoleAccountsAndTriggerTime、REF-02B-01 |
| 合法 MATCHED 退款拒绝新正向资格、历史保存、后续不恢复首充 | matchedRefundBlocksNewPositivePreservesHistoricalQualification、refundBeforeQualificationDoesNotCreatePositive、REF-02B-03 |

真实 core/recharge/referral 独立 SQLite，核心开户仅夹具，未实际货币交易、购买履约或营销奖励；测试退款使用无操作营销 fence，不是实际屏障验收。资格/历史观察不等同营销授权，退款与 qualification 并发存在跨库快照窗口，真实屏障 REF-04。其他领域生产代码无变更。

[RED #424](https://github.com/valuetodays/points-core/actions/runs/51907314641) 预期 testCompile 缺实现；[GREEN #426](https://github.com/valuetodays/points-core/actions/runs/51907415677) 831/831、零失败/错误/跳过（33.306s）；最终新增 8 Java + 3 JSON，预期 834，实际最终 CI 与合并见 [PR #74](https://github.com/valuetodays/points-core/pull/74)。

回归补充：[Push #427](https://github.com/valuetodays/points-core/actions/runs/51907603747) / [PR #428](https://github.com/valuetodays/points-core/actions/runs/51907608003) 834 项中 833 通过、1 失败、0 错误/跳过，REF-02B-02 的 expected 遗漏 inviter 自身 register 返回 UNINVITED（步骤 8），导致序列错位；补齐该独立断言，未修改生产逻辑或删减场景。最终实测见 PR #74。
