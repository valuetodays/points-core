# REF-03A — 原资格到可信营销受理（子阶段）

依据 [REF-03](../experiments/REF-03.md)、DEC-72～75。目标是受理门禁，非整个 REF-03 的发放验收。

| 验收项 | 自动化证据 |
|---|---|
| 两角色独立账户、原归属、原精度、稳定原事实、重放不改变受理 | ReferralMarketingBridgeTest、REF-03A-01 |
| 原账户缺失可显式开户后恢复，不影响另一侧；错 owner/scale 不替代目标 | ReferralMarketingBridgeTest、REF-03A-01 |
| 受限/关闭账户身份仍可受理；实际核心履约独立 | ReferralMarketingBridgeTest |
| 真实首充金额/币种/精度、原付款时间和独立奖励目标，注册与首充事实域分离 | ReferralMarketingBridgeTest、REF-03A-02 |
| 不隐式生成资格；完整 canonical envelope 权威核验并拒绝篡改 | ReferralMarketingBridgeTest |
| 已匹配退款后首充不能新受理，注册不受影响 | ReferralMarketingBridgeTest、REF-03A-02 |
| 无活动结果不产生积分发放 | ReferralMarketingBridgeTest、REF-03A-01/02 |

RED #440 为预期缺类；实际 GREEN/合并/Main 证据见 [PR #76](https://github.com/valuetodays/points-core/pull/76)。本批部分覆盖 REF-S013～017、020，活动配置、金额门槛、时间窗口、预算/频控、真实履约和恢复分属 REF-03B/C；完整退款 fence/领取并发及撤销留 REF-04。账户与退款读取不是跨库原子屏障，不接受空查询作为未发证明。没有生产级投递或支付能力。
