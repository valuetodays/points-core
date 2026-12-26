# REF-04 阶段验收 — 首充退款屏障及原奖励纠错

依据 DEC-75/77、[REF-04 实施](../experiments/REF-04.md)、[REF-04A 验收](referral-ref-04a.md)。使用真实独立 REF、RCH、MKT、CORE SQLite；可信全额退款事实不是执行货币退款。

| 场景 | 验证 |
|---|---|
| REF-S020～022 | REF-04A 三持久 fence、早到/重复/故障、竞态与原领取、显式恢复 |
| REF-S023 | 原双角色独立纠错、原注册余额不变；角色实际 grant 与 revoke 分开记录，重复重放原结果 |
| REF-S024 | 原批次已消费，保持原全额待协调责任，不扣注册或其他批次；另一侧独立 REVOKED；冻结/过期补充见 REF-05B |
| REF-S025 | 原匹配退款不恢复首充或删除关系；其他付款隔离，REF-02C-01 与 refundOfLaterPaymentDoesNotFenceOriginalFirstPayment；综合证据 REF-05B-01 |
| REF-S026 | 未领取与在途 UNKNOWN 区分，真实回执迟到或核心撤销后营销回写失败可显式恢复；旧 ack 不足，必须实际三个 fence |

独立 JSON REF-04B-01/02 与 Java 测试覆盖上述后四项。既有 RCH/MKT/CORE 生产契约未修改；不自动执行部分撤销、不产生负债、不重置首充资格、不取消邀请关系。不承诺跨库事务，未建立全库自动对账或后台补偿。REF-05 才统一只读追溯和邀请域整体验收。

基线 [PR #79](https://github.com/valuetodays/points-core/pull/79) Main #469：890/890。RED [#472](https://github.com/valuetodays/points-core/actions/runs/51923532984) 必需类型缺失预期失败。最终 CI、Main 及测试实测统计以 [PR #80](https://github.com/valuetodays/points-core/pull/80) 证据为准。
