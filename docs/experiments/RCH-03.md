# RCH-03 — 购买积分发放及异常恢复

状态：实现及 GREEN 测试完成，最终合并/Main CI 见 [PR #63](https://github.com/valuetodays/points-core/pull/63)。
依据 [DEC-59/63](../decisions/0011-recharge.md)、[RCH-00](RCH-00.md) 及 [RCH-02 阶段验收](../acceptance/recharge-rch-02.md)。基线 main `fe4ee41122c8ad47220aaa7b3b0c688b579d205f`，[Main #340](https://github.com/valuetodays/points-core/actions/runs/51835258058) 实测 701/701、零失败、错误、跳过。

## 实现及不变量

- RCH-02 合法支付受理、首充及消息身份同一 SQLite 写事务内增加独立购买计划；异常付款不建立计划。记录冻结权威 paymentId、原目标账户、积分最小单位和 scale、稳定 requestId。老 RCH-02 数据库首次创建购买表时，仅从已 ACCEPTED 的付款与原不可变订单快照回填 PENDING 计划，不读当前套餐、不发积分。
- 固定 v1 请求合同：caller=recharge-purchase、requestId=purchase:v1: + 全局唯一权威 paymentId、单 GrantItem nature=purchased、source=(recharge,purchase,paymentId)、立即永久、ANY 用途，精确原积分数量，原账户。此命名为实现约定，不是业务新决策；合同版本不得随重试改变。
- 内部 RechargePurchaseService 只接收 paymentId，须由可信业务执行方调用；不允许客户端指定量、批次、目标或请求身份。purchase 查询本地计划和确认链接，PENDING 表示尚未开始，UNKNOWN 表示未持久确认核心结果（含已知受限/关闭等未完成场景），SUCCEEDED 表示核对原真实核心回执后已保存 grantId、batchId。
- begin 在独立充值写事务提交 UNKNOWN 后才调用公开 GrantService.findGrant/grant。原回执存在则验证原请求、单批目标与已确认链接；不存在时仅重放同一不可变原请求，已 SUCCEEDED 而原回执缺失则报告错误，不重新发放。核心成功后二次充值事务记录确认链接；并发重放通过核心原 caller/requestId 幂等收敛且不覆盖已完成链接。
- 核心异常、账户受限/关闭、回写中断均不回滚为未付款。原账户恢复后可重试；不自动换账户或退款。UNKNOWN 的空查不代表最终未发。原确认链接矛盾不自动修补。
- 本批没有跨库原子事务、后台调度/自动重试、退款终止屏障或在途执行证明；RCH-05 必须实现退款与迟到核心提交的安全协调，不能仅以 UNKNOWN 空查宣告未发。未实现营销赠送联动，RCH-04 使用独立可信成功支付事实而非购买到账作为输入。未改积分核心或营销生产代码。

## 实际证据

[RED #342](https://github.com/valuetodays/points-core/actions/runs/51835918686) 因新 Purchase API 缺失产生预期 testCompile 失败（未执行新增用例）。[GREEN Push #343](https://github.com/valuetodays/points-core/actions/runs/51836064516)、[PR #344](https://github.com/valuetodays/points-core/actions/runs/51836078684) 实测 716/716、零失败、错误、跳过，Maven 27.519s / 28.841s。新增 12 项真实 SQLite Java 集成测试、3 项独立 JSON，原 701 项完整回归。见 [阶段验收矩阵](../acceptance/recharge-rch-03.md)。
