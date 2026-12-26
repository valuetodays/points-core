# RCH-04 — 充值与营销赠送联动

状态：实现及 GREEN 测试完成；最终合并/Main CI 见 [PR #64](https://github.com/valuetodays/points-core/pull/64)。
依据 [DEC-64/65](../decisions/0011-recharge.md)、[RCH-00](RCH-00.md)、[RCH-03](RCH-03.md)。基线 main `31590603ce9224e47d8f744cb75d7c80022255b7`，[Main #347](https://github.com/valuetodays/points-core/actions/runs/51836439614) 实测 716/716。

## 实现契约

- RechargeMarketingBridge 是充值域到现有营销公开受理的内部桥接；只接收权威 paymentId，读取已持久接受的付款与不可变订单快照。不等待购买积分到账，不读取套餐当前价格或积分数量作为实付金额。异常、未知付款不能形成营销事实。
- 复用营销既有 v1 结构化事件协议：source=recharge、eventId=recharge:v1: + paymentId、factDomain=payments、factId=paymentId、eventType=payment.confirmed、schemaVersion=1；subjectId=原订单 ID，beneficiaryId 以长度前缀无歧义编码 OwnerRef(type,id)，accountId=原账户。属性 paid 为实付 long 最小单位、currency、scale 为显式 long、first 为同事务冻结的首充布尔；发生时间为付款事实 occurredAt，不是通知、领取或积分到账时间。目标积分 scale 取原订单。权威支付 ID 必须在该接入域唯一。
- 桥接提供与原充值快照精确一致的 EventSourceAuthorization，须与已认证来源配合；拒绝外部伪造金额、目标、身份及异常付款。不是网络认证或信任客户端标签的机制。集成方可与其他业务来源授权组合，现有营销公开 schema 注册及运营配置保持不变。
- 同一付款任何通知重放均形成相同消息及事实身份，营销自身持久化原受理、资格、计划和执行回执，重复不重算。无原受理时按真实首次收件时间检查 DEC-45；营销相对有效期依 DEC-49 从发生时间计算，不延长。
- 购买与赠送使用原独立核心请求：购买由 recharge-purchase 执行 purchased/recharge；赠送由既有营销履约执行活动配置的 gift/marketing。均由真实核心统一记账，任何一方失败不改变另一方状态。桥接仅受理，不自动调用购买或赠送发放；赠送使用现有 PersistentRewardFulfillment。
- 三个独立 SQLite 库，无跨库原子事务、自动后台可靠投递或退款后阻断提交。营销受理失败用原 paymentId 重试；若首次成功受理已超过窗口仍正常拒绝该活动。RCH-05 增加退款原事实及正向履约安全屏障。积分核心与营销生产代码未变化。

## 实际 CI

[RED #349](https://github.com/valuetodays/points-core/actions/runs/51886940292) 预期缺少桥接类型导致 testCompile 失败；首次 [Push #350](https://github.com/valuetodays/points-core/actions/runs/51887052331) / [PR #351](https://github.com/valuetodays/points-core/actions/runs/51887061353) 执行 730 项，729 通过、1 error、零失败/跳过：无条件活动夹具错误携带 ruleSchema，现有校验报 INVALID_CONFIG。仅修正夹具无条件时不传 ruleSchema，未修改营销生产校验或弱化断言。[GREEN #352](https://github.com/valuetodays/points-core/actions/runs/51887166912) / [PR #353](https://github.com/valuetodays/points-core/actions/runs/51887170845) 实测 730/730、零失败、错误、跳过（21.801s / 32.854s）。新增 10 Java 三库集成测试、4 独立 JSON；原 716 项回归保留。见 [验收矩阵](../acceptance/recharge-rch-04.md)。
