# REF-05 — 邀请推广域首期整体验收

依据 [DEC-68～77](../decisions/0012-referral-proposal.md)、[REF-00](../experiments/REF-00.md) 原矩阵，[REF-05](../experiments/REF-05.md)。基线 PR #81/main `6abe5ad2f8307300f58c93538262151851fe4409`，[Main #485](https://github.com/valuetodays/points-core/actions/runs/51925224355) 905/905。验收用真实独立 REF/RCH/MKT/CORE SQLite，各步骤重开，通过现有公开应用契约；不实际执行货币退款。

## 业务验收矩阵

| 原场景 | 业务范围 | 可执行证据 |
|---|---|---|
| REF-S001 | 可信无邀请注册记录原 owner、注册身份和时间，后续不能补绑 | [REF-01B](referral-ref-01b.md) |
| REF-S002 | 真实已注册 A 邀请 B 注册，有效唯一直接关系，可重开查证 | [REF-01B](referral-ref-01b.md) |
| REF-S003 | 非可信来源/伪造的请求拒绝，无有效注册或奖励 | [REF-01B](referral-ref-01b.md) |
| REF-S004 | 相同消息/同注册不同消息幂等，改 owner/邀约/原时间冲突，重开保持原记录 | [REF-01B](referral-ref-01b.md) |
| REF-S005 | 同 owner 不同账户/不同注册身份不能重新注册并绑定；并发竞争仅一有效关系 | [REF-01B](referral-ref-01b.md) |
| REF-S006 | 自邀及邀请人原注册不早于受邀注册为无效；真实注册保留不生成邀请资格 | [REF-01B](referral-ref-01b.md) |
| REF-S007 | 邀请人权威注册晚到，原邀请请求待核对，按真实时间匹配后仍唯一；无替代邀请人 | [REF-01B](referral-ref-01b.md) |
| REF-S008 | A 邀 B、B 邀 C 仅直接关系，不给 A 产生 C 的归因；环不成立，拒绝换绑/解绑 | [REF-01B](referral-ref-01b.md) |
| REF-S009 | 有效邀请注册产生一次注册触发；无邀/无效/待核对不产生正向资格 | [REF-02](referral-ref-02.md) |
| REF-S010 | 真实 ACCEPTED 且 first=true 的支付，与 B 的关系关联一次；购买到账失败不改变首充事实 | [REF-02](referral-ref-02.md) |
| REF-S011 | 异常付款、其他 owner、非首充或早于注册时刻不能成为该邀请的资格 | [REF-02](referral-ref-02.md) |
| REF-S012 | B 跨账户有效首充不新增资格；首充通知在关系前到达，显式重放按原支付及注册时刻匹配 | [REF-02](referral-ref-02.md) |
| REF-S013 | 触发重放不生成新角色身份，注册和首充事实分离，多受邀者各自独立 | [REF-02](referral-ref-02.md) |
| REF-S014 | 注册、首充可分别配置 A/B 活动（仅一方、双方或均无），不在 REF 硬编码点数 | [REF-03](referral-ref-03.md) |
| REF-S015 | 原付款可信实付比例/门槛、币种/scale 验证；首充未达活动门槛不以第二笔补发 | [REF-03](referral-ref-03.md) |
| REF-S016 | 原注册/付款发生时刻及首次营销受理窗口和奖励期限沿用既有规则；迟到不宽限 | [REF-03](referral-ref-03.md) |
| REF-S017 | 两个明确受益人事实和账户、各自真实批次，某一侧未开户/错归属/单位不符/受限不阻止另一侧，恢复不换账户 | [REF-03](referral-ref-03.md) |
| REF-S018 | 营销预算/频控/互斥选择及跨版本重放保持既有规则；同受益人多邀请受频控、不绕过预算 | [REF-03](referral-ref-03.md) |
| REF-S019 | 独立营销写失败、核心真实提交后回写丢失，恢复原请求且另一侧不重复发放 | [REF-03](referral-ref-03.md) |
| REF-S020 | 合法匹配首充退款阻断两角色新受理/领取，已有正向回执保留；异常退款不触发纠错 | [REF-04](referral-ref-04.md) |
| REF-S021 | 退款提前、旧验证事件及原领取竞争，待 fence 确认/原 UNKNOWN 不能凭空查结清；真实迟到核心结果仍纠错 | [REF-04](referral-ref-04.md) |
| REF-S022 | 组合 fence 中途失败、单库 ack 写失败、历史旧 ack 不假定新角色 fence，显式重放并核查各屏障 | [REF-04](referral-ref-04.md) |
| REF-S023 | 原首充双角色足量全撤并幂等，注册奖励/其他直接邀请/其他付款批次不扣 | [REF-04](referral-ref-04.md) / REF-05B-01/02 |
| REF-S024 | 一方不足（消费/冻结/过期）整笔不扣，另一方足量仍撤；不恢复活动预算/次数，不跨批次、不产生负债 | [REF-04](referral-ref-04.md) / REF-05B-01/02 |
| REF-S025 | 退款不恢复 B 首充，后续真实充值不能再次取得首充邀请奖励；原关系不删除 | [REF-04](referral-ref-04.md) / REF-05B-01/02 |
| REF-S026 | 两独立角色核心成功后回写异常恢复同原撤销身份，真实未发仅在持久屏障与执行证据支持时结清 | [REF-04](referral-ref-04.md) / REF-05B-01/02 |
| REF-S027 | 单笔关系、资格/支付/退款、各角色事实、计划/履约/核心回执及未完成责任只读核对，不修改历史 | [REF-05A](referral-ref-05a.md) |
| REF-S028 | 整体 A 邀 B、B 注册/首充、A/B 奖励、消费/退款/原撤销、B 邀 C 无二级奖励及后续充值隔离；真实四库重开、核心账本独立审计和 783 基线回归 | REF-05B-01/02、Java LedgerService.audit |

## 综合账本证据（REF-S028）

- REF-05B-01：A、B、C 注册与原直接关系；B、C 首充与购买积分、双角色注册及首充奖励。B 消费注册原批次、B 的原支付全额退款，原购买/首充两角色撤销、C 原相关奖励及后续 B 充值保持不变。B 后续不同购买账户付款非首充。六账户真实独立账本 audit（PASS）、交易数量、原单位、现时及历史余额，重复纠错不新增交易。
- REF-05B-02：原 inviter 已消费部分，不自动部分扣除或其他批次追回，责任全额待协调；另一角色及购买足量撤销。三账户真实 ledger audit（PASS）及历史余额。
- Java：真实冻结短缺后明确 release 才能按原批次重试，全责不自动取消、他侧独立撤销；过期短缺仍保留原责任及独立账本核查。无生产改动。

## 质量及范围

[RED #487](https://github.com/valuetodays/points-core/actions/runs/51927151933) 原 905 通过、2 新场景预期缺动作。新增 2 Java + 2 JSON；实际最终 Push/PR/Main CI、总测试数及耗时见 [PR #82](https://github.com/valuetodays/points-core/pull/82)。原 783 项基础全量回归保留。不承诺跨库原子快照或生产自动补偿、支付渠道、账户系统、现金、层级返佣、运行 SLA 或生产发布。后续跨领域综合业务场景另行验收。

[GREEN Push #489](https://github.com/valuetodays/points-core/actions/runs/51927361844) / [PR #490](https://github.com/valuetodays/points-core/actions/runs/51927368584)：909/909、零失败/错误/跳过（45.630s / 48.298s）。
