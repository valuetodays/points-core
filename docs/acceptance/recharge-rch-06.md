# RCH-06 — 充值域首期整体功能验收矩阵

依据 [RCH-00](../experiments/RCH-00.md)、[DEC-58～67](../decisions/0011-recharge.md)、[RCH-06 验收实施记录](../experiments/RCH-06.md)。本阶段为首期领域能力自动化验收，不是支付系统或生产发布。各阶段矩阵保留完整测试方法及历史 CI，不将 32 项业务场景等同测试数量。

| 场景 | 核查对象 | 自动化证据 |
|---|---|---|
| RCH-S001 | 固定商品与订单原快照 | [01](recharge-rch-01.md)，RCH-06 组合 |
| RCH-S002 | 正量、币种、scale、精确整数 | [01](recharge-rch-01.md) |
| RCH-S003 | 调价/下架旧订单不改 | [01](recharge-rch-01.md)，originalContractFullRefundLedgerAndNewPurchaseAfterReopen |
| RCH-S004 | 创建幂等与冲突 | [01](recharge-rch-01.md) |
| RCH-S005 | 目标账户授权、状态、owner/scale | [01](recharge-rch-01.md) |
| RCH-S006 | 取消、过期、重放 | [01](recharge-rch-01.md) |
| RCH-S007 | 可信付款确认与到账独立 | [02](recharge-rch-02.md)，RCH-06 组合 |
| RCH-S008 | 非可信拒绝、金额币种/scale 异常隔离 | [02](recharge-rch-02.md) |
| RCH-S009 | 双层重放、重开 | [02](recharge-rch-02.md)，RCH-06 组合 |
| RCH-S010 | 事实/消息冲突 | [02](recharge-rch-02.md) |
| RCH-S011 | 有效窗口内迟到付款 | [02](recharge-rch-02.md) |
| RCH-S012 | 超窗/取消/第二笔/未知订单异常 | [02](recharge-rch-02.md) |
| RCH-S013 | 并发仅一笔确认、已付不可取消 | [02](recharge-rch-02.md) |
| RCH-S014 | 真实核心单批永久购买及原链路 | [03](recharge-rch-03.md)，RCH-06 组合 |
| RCH-S015 | 原发放重放及竞争 | [03](recharge-rch-03.md)，RCH-06 组合 |
| RCH-S016 | 提交前/后故障按原身份恢复 | [03](recharge-rch-03.md) |
| RCH-S017 | 受限/关闭、付款不回滚、恢复 | [03](recharge-rch-03.md) |
| RCH-S018 | 购买和营销两原批次独立 | [04](recharge-rch-04.md)，RCH-06-01/02 |
| RCH-S019 | 无活动/资格/预算不阻止购买 | [04](recharge-rch-04.md)，RCH-06 后续非首充 |
| RCH-S020 | 同 owner 首充唯一、跨账户、迟到不重排 | [04](recharge-rch-04.md) |
| RCH-S021 | 营销/购买分别恢复与原计划重放 | [04](recharge-rch-04.md) |
| RCH-S022 | 营销首次收件窗口与原赠送期限 | [04](recharge-rch-04.md) |
| RCH-S023 | 两原批次全撤、原链路与重复不扣 | [05A](recharge-rch-05a.md)、[05B](recharge-rch-05b.md)、RCH-06-01 |
| RCH-S024 | 非可信、错关联、金额/币种/scale、部分货币退款与冲突 | [05A](recharge-rch-05a.md)、[05B](recharge-rch-05b.md) |
| RCH-S025 | 购买消费/冻结不足，其他批次不扣 | [05B](recharge-rch-05b.md) |
| RCH-S026 | 赠送消费/过期/冻结不足、独立撤销、预算/次数不恢复 | [05B](recharge-rch-05b.md)、RCH-06-02、frozenGiftRemainsFrozenAndOriginalPurchaseCanBeReversed |
| RCH-S027 | 早到退款及匹配、正向阻断 | [05A](recharge-rch-05a.md)、[05C](recharge-rch-05c.md) |
| RCH-S028 | 并发/未知/迟到正回执与安全未发证明 | [05A](recharge-rch-05a.md)、[05B](recharge-rch-05b.md)、[05C](recharge-rch-05c.md)；故障屏障边界见下 |
| RCH-S029 | 两独立库撤销回写故障、按原回执恢复 | [05C](recharge-rch-05c.md) |
| RCH-S030 | 已退款不恢复首充 | [05A](recharge-rch-05a.md)，RCH-06 两个后续充值组合 |
| RCH-S031 | 只读对账、未知/差异/责任区分 | [05C](recharge-rch-05c.md)，RCH-06-01/02 |
| RCH-S032 | 套餐→订单→模拟付款→双发放→消费/全额退款→原批次撤销和账本对账，重开及全回归 | RechargeEndToEndAcceptanceTest、RCH-06-01/02、最终 CI |

### 完整组合的独立结果

| 场景 | 核心账本 | 充值退款责任 |
|---|---|---|
| 原 1000+200 全撤 | 2 GRANT、2 REVOKE、余额 0；历史余额 1200；重复无新增交易 | MATCHED、已结清 |
| 赠送已消费 50（原赠送 200） | 2 GRANT、1 CONSUME、1 REVOKE；原赠送可用 150、已消费 50、原购买撤销 1000 | MATCHED、未结清，赠送原整笔责任 200 |
| 后续购买 | 原退款重放不扣新订单积分，首充不重置，新价原合同保持独立 | 原退款责任独立 |
| 赠送冻结 70 | 2 GRANT、1 FREEZE、1 REVOKE；余额 130、冻结 70，无释放或赠送部分撤销 | MATCHED、未结清，赠送原整笔责任 200 |

核心 LedgerService.audit 为独立账本重放与生产投影核对；每一组合实际 PASS 才接受。原 653 和 778 基线保留，最终 CI 实际证据见[PR #68](https://github.com/valuetodays/points-core/pull/68)。

### 验收边界

已确认首期规则的自动化业务场景及正常成功屏障行为按矩阵验证；并未证明跨库原子性或生产级无遗漏阻断。营销 fence 失败时已冻结/旧验证事件可能领取，真实回执保留并显式恢复、纠错；待确认屏障或未知执行不结清。不自动退款、部分追回、跨批次扣款、释放冻结或负债；对账不修复历史。实际支付渠道、自动调度、生产可靠投递、邀请推广均不在本次范围。
