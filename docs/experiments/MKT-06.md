# MKT-06：可信纠错、撤销与营销对账

依据 [DEC-53～54](../decisions/0010-marketing-proposal.md)、[营销场景 S063～72](MKT-00.md)、[MKT-05 验收](../acceptance/marketing-mkt-05.md)。基线 main `664d3f630c7c1bf05a71f1b00cc67f90e34d0da4`，[Main CI #264](https://github.com/valuetodays/points-core/actions/runs/51808106730) 608/608，零失败、错误、跳过。关联 Issue #20。业务规则不变，以最小场景驱动；不修改积分核心生产代码。

| 批次 | 范围 |
|---|---|
| A | S063～65：可信纠错接收和原奖励关联；早到防补发；未发安全终止、UNKNOWN 先核对原核心 |
| B | S066～68、S070：使用既有核心撤销契约关联原批次；仅全额可撤自动执行，否则待协调；明确授权部分撤销、成功占用不回补 |
| C | S069、S071～72：纠错重放与撤销责任对账、跨域异常、阶段验收；不引入复杂工作流 |

## A 实现约束

- 专用 v1 可信业务事件类型 `reward.correction.confirmed` / 事实域 `reward-correction`，具有独立消息/纠错事实身份；明确文本 originalDomain、originalFact、campaign，沿用原事件受益人和账户。来源由既有受信任适配器授权（包括对原事实及受益人的权限），不得由客户端布尔标记冒充可信来源。普通奖励受理拒绝此专用类型/域。每个纠错事实指向一个具体原奖励；多活动/受益人分别明确关联，决不隐式扩大撤销范围。此为内部应用契约，不是外部支付退款 API。
- 收件/消息别名和纠错关联同一 SQLite 写事务，目标允许尚未出现；已存在原事实时必须匹配受益人、账户，否则事务回滚。早到且后续身份不匹配的记录保留、不会影响他人奖励，异常归 C 对账。提前纠错命中最终选中计划则保存 FAILED_FINAL，不占预算/次数，不改变互斥胜者或补选候补；无入选计划不制造奖励。
- 接收纠错先持久化阻断开始/恢复提交，已有成功链接允许查询原回执。未发终止使用独立 reconcile 步骤：先同一 SQLite 写锁检查已记录纠错及原计划；无可能在途提交才可持久化 FENCED，随后查询真实核心原请求。若查到成功核对原请求/回执并补记 SUCCEEDED，即使旧执行标记尚在；无回执且存在活跃/历史未跟踪执行，则保留 UNKNOWN 和占用，不自动重放或清理标记。已证实空查询且有屏障才 FAILED_FINAL、释放一次。预算不足和既有最终状态不复活。原核心已成功的奖励仍是 SUCCEEDED，撤销留 B。
- 不承诺混合版本、多进程异步核心提交或外部绕开履约协议的安全；不自动扫描原事实、重试或撤销，不引入队列/脚本/补偿引擎。调用者负责再次调用 reconcile 处理待核查奖励。
- RED [CI #266](https://github.com/valuetodays/points-core/actions/runs/51809460033)：616 项，原 608 通过、新增 8 预期不通过（4 failures、4 errors、0 skipped）；GREEN [CI #267](https://github.com/valuetodays/points-core/actions/runs/51809620390) 616/616，零失败、错误、跳过，Maven 17.375 秒。补充 4 Java 边界回归，最终 PR/Main CI 见 PR 与 Issue #20。
