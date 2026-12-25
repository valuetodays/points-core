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


## B1：全额原奖励撤销及不足待协调

基线 [Main #270](https://github.com/valuetodays/points-core/actions/runs/51809938666) 620/620，main `1730291aa64aa70202bd80a7ef93cf4ee1967e16`。按 DEC-28～30、DEC-51、DEC-53，将 B 分 B1（全额撤销与不足）和 B2（明确授权部分撤销）。B1 覆盖 S066、S067、S070 的全额路径；B2 不改变 B1 原则。

- 先复用 A 的可信纠错关联与原核心回执核查；未发、未选中、未取得可信纠错均不能进入已发奖励撤销。单批奖励撤销仅调用既有公开 GrantService.revoke，原发放 caller、账户、grantId、batchId 和精确原始数量，稳定请求为 revoke-full:v1: 加原奖励请求 ID；不随纠错消息、活动修订或调用次数变化。SourceRef 引用原 grantId。禁止自行挑选其他积分。
- 核心在同一事务判断全额可撤并执行。若核心返回结构化不足，营销保存该次拒绝的原批次 available/pending/frozen/consumed/expired/revoked 数量分量及原请求量，状态 WAIT_COORDINATION；不部分撤销、不释放冻结、不自动退款、不产生负债。仅将确定的 RevocationRejected 作为不足，其他异常仍传播，不伪造结论。
- 成功保存真实 core revoke receipt ID，状态 REVOKED；原发放 SUCCEEDED（历史核心回执不改）、活动预算及频次继续计入。营销写回失败后仅以相同原撤销请求查找或重放，验证回执原请求及实际效果；已记录成功但核心回执缺失则明确报错。成功不被并发不足结果覆盖。SQLite 保存的是最新不足快照或最终成功引用，而非每次尝试历史；调用者可显式再次核查全额撤销，若合法退款/释放使原批次全额可撤才会成功。不引入自动扫描/重试或审批引擎。
- B1 不接受部分数量、部分授权或撤销其他资产。B2 专门处理部分授权和剩余责任；C 做营销对账及阶段验收。
- [RED #272](https://github.com/valuetodays/points-core/actions/runs/51810962485) 627 项，620 原通过、7 预期不通过（4 failures、3 errors、0 skipped）；[GREEN #273](https://github.com/valuetodays/points-core/actions/runs/51811096187) 627/627，零失败、错误、跳过，Maven 21.818s。再补 3 Java 边界回归，最终 PR/Main CI 见 PR 与 Issue #20。无积分核心生产代码修改。


## B2：明确授权部分撤销与剩余责任

基线 [Main #276](https://github.com/valuetodays/points-core/actions/runs/51811460486) 630/630，main `81fb320d894ba0c70ea7d8c17775dcf3418eb05e`。DEC-28～30、DEC-51、DEC-53；S068、S070 部分路径，S069 的基础重放。

- 仅在原奖励已发、可信纠错存在且已记录 B1 全额不足后，受信任适配器可提交独立事实 `reward.correction.partial-authorized` v1 / `reward-partial-authorization`。显式 originalDomain、originalFact、campaign、正整数 units、匹配 scale、非空 reason；事件 subjectId 为授权主体，source 为经过现有授权端口校验的来源，受益人和账户必须匹配原奖励。适配器负责识别真实授权及权限，不能以普通业务事件或任意客户端标志冒充；本轮不实现运营审批 UI。单次部分数量严格小于原发放数量，且不超过营销已确认剩余责任。收件、消息别名、授权数量和关联同一事务，原授权事实不允许覆盖；不同合法授权独立执行。
- 授权不占用或冻结积分，允许存在多个未执行授权。实际提交使用原 caller/account/grant/batch、精确授权量及稳定 `revoke-partial:v1:` 加长度前缀授权事实身份，SourceRef 引用授权事实；先查询同键真实撤销回执，已记录成功但核心回执缺失拒绝。核心不足整笔拒绝，返回真实结构化异常，不自动缩减、追扣其他资产、退款、释放冻结或改用新授权。未获成功回执的授权仍未确认执行，可显式以原身份重试；不主动扫描或重试。
- 成功保存每条授权唯一核心回执 ID，原受理/发放/预算/频次保持不变。responsibility 查询为原奖励数量、营销已确认撤销量（全额成功或累计各成功部分回执，不重复计数）、剩余责任；它不是可撤余额，也不把尚未持久化的核心提交冒充已确认。写回失败可通过原授权回执恢复；营销与核心差异及全量异常对账留 C。B1 的全额不足快照为历史观测，并非实时责任；部分成功后不再用原 full 请求尝试新的数量，剩余部分必须明确授权。既有 full 成功回执仍可查。
- [RED #278](https://github.com/valuetodays/points-core/actions/runs/51813078772) 636 项，630 原通过、6 预期不通过（4 failures、2 errors、0 skipped）；[GREEN #279](https://github.com/valuetodays/points-core/actions/runs/51813252079) 636/636，零失败、错误、跳过，Maven 24.577s。追加 3 Java 边界回归，最终 PR/Main CI 见 PR 及 Issue #20。原核心生产代码不变。


## C：只读跨域对账及阶段验收

基线 [Main #282](https://github.com/valuetodays/points-core/actions/runs/51813574628) 639/639，main `0a79c2763047578cb69f57e9e5a72a37bd5ae486`。DEC-53～54、S069、S071～72；A/B 业务行为保持不变。

- `PersistentRewardAudit.audit(fact,campaignId)` 面向一笔明确原奖励，营销侧使用同一 SQLite 只读事务读取原收件、冻结选择（包含版本/条款）、完成链接、纠错事实、全额记录与独立部分授权及成功引用；不领取、加屏障、写回、补发或撤销。随后通过核心公开 findGrant、findRevocation、revocable 核对原请求、回执和原批次真实累计撤销量。未选中、早到纠错、计划待确认分别保留原状态。报告 MATCHED（记录一致而非必然已全部撤销）、WAITING（待原通知/确认/纠错执行）、ANOMALY（发现差异），包含原发放是否经真实回执验证、营销记录撤销量与核心实际撤销量（无法观察时为 null）以及可定位问题。营销记录数不被当成已验证余额。
- 检查核心发放缺失、未写回、原链接或请求不符；纠错先到但账户不符；全额/部分撤销回执缺失、未写回、请求或回执矛盾；按已知确定性请求查得的真实撤销量与原批次累计撤销量不符（如绕过营销协议直接撤销）。差异只报告，原状态及占用不改变，运营可另行通过 A/B 已有明确入口恢复。
- 营销和核心各自一致读，不是跨库原子快照；并发履约可能产生暂时差异，静止窗口重查。按明确奖励键调用，不包含全库调度扫描、跨库自动修复及无营销标识的核心孤儿发放枚举；存储异常不伪造一致结果。MKT-07 更广的运营接口与综合组合验收仍独立。
- [RED #284](https://github.com/valuetodays/points-core/actions/runs/51815035110) 646 项，639 原通过、7 预期不通过（2 failures、5 errors、0 skipped）；[GREEN #285](https://github.com/valuetodays/points-core/actions/runs/51815179620) 646/646，零失败、错误、跳过，Maven 26.195s。追加 4 Java 回归，最终 PR/Main CI 见对应 PR 与 Issue #20。[MKT-06 验收矩阵](../acceptance/marketing-mkt-06.md)。核心生产代码不变。
