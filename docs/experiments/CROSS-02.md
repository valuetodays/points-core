# CROSS-02 — 跨领域退款竞态、恢复与首期整体验收

基线 PR #83/main `a4b49192a1ee6d3fdd3526af1f3cc34a3d3a1dcc`，[Main #499](https://github.com/valuetodays/points-core/actions/runs/51930675548) 911/911、零失败/错误/跳过（44.494s）。依已确认 DEC-01～77，不新增业务规则。

## 场景与最小测试设计

- CROSS-02-01：沿用 CROSS-01 同账户真实四 SQLite。三个独立 worker 真实调用 RechargePurchaseService.fulfill、PersistentRewardFulfillment.fulfill（充值赠送和邀请人）；测试代理只在真实领取事务提交后、调用核心前阻塞，各自使用有界 latch，主线程确认匹配退款及三屏障。原购买、赠送、邀请人均 WAIT_EXECUTION；未领取邀请对象可证 NOT_GRANTED；新正向领取均被阻断。释放旧 worker，真实核心授予提交而 RCH/MKT SQL trigger 拒绝结果回写；各 attempts 正常收尾。双方只读对账显示 ANOMALY，不结清；按原退款重试，修复原授予关联并撤销原批次。注册批次保持不变，A50/B100，独立账本及历史余额核查。
- CROSS-02-02：正常四类原积分到账并退款；实际原购买/充值赠送/邀请人撤销核心提交后分别注入真实 SQLite 业务写回故障。查真实核心撤销原请求回执、业务回执未记；邀请对象独立撤销，两域对账均 ANOMALY 且重复观察不修复；移除故障后显式重放恢复原回执，不发生重复扣减，A50/B100。
- 早到、局部 fence/ack 失败、冻结、过期及旧版本 UNKNOWN 等继续复用 RCH-05、REF-04/05 与 CROSS-01 已验收证据，不重新实现生产能力。

不修改任何生产 Java，不新增数据库 schema、API、补偿器或 DEC。测试代理不持跨库事务、不模拟支付通道、不以空查询证明确定未发。全量测试必须通过后才合并，Main CI 亦必须通过。

[RED Push #501](https://github.com/valuetodays/points-core/actions/runs/51931663438)：913 项，原 911 通过，2 新 JSON 预期缺 raceCrossClaims/faultCrossReversal 动作（0失败、2错误、0跳过，49.440s）。

最终 CI 与 Main 证据在 [PR #84](https://github.com/valuetodays/points-core/pull/84)，[首期总体验收](../acceptance/cross-domain.md)。
