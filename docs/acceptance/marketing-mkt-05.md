# MKT-05 阶段验收：真实积分发放、恢复与安全终止

依据 [MKT-05](../experiments/MKT-05.md)、[DEC-43～57](../decisions/0010-marketing-proposal.md)、[场景计划](../experiments/MKT-00.md)、[MKT-04 验收](marketing-mkt-04.md)。验收为 Java 25 + SQLite 真正跨营销/核心公开应用契约的本仓库实现，不是外部支付或邀请产品、生产交付保证。独立 JSON 位于 [scenarios/marketing](../../scenarios/marketing)。

| 场景 | 自动化证据 | 验收范围 |
|---|---|---|
| S055 核心调用未知 | reward-recovery-before-core / committed / account、RewardFulfillmentTest | 领取后中断、真实 core 提交后营销失败、未开户拒绝持有 UNKNOWN；按原请求查询及重放。非真实网络超时/远程异步接口 |
| S056 营销受理写入失败 | SqliteRewardRepositoryTest、RewardFulfillmentTest.intakeRollbackLeavesNoExecutableSelectionAndNoCoreGrant / failedClaimWritePreventsCoreCall | 真实 SQLite 注入受理/领取写入故障，回滚、不存在可发指令、核心零批次；移除故障后原请求仅发一笔 |
| S057 未开户/状态限制 | reward-fulfillment-missing-account、reward-recovery-account、RewardFulfillmentTest.restrictedAccountRemainsUnchangedUntilExplicitCoreRestore | 未开户、受限失败保持占用，不擅自开户、恢复状态或换账户；权威核心明确开户/恢复后原请求恢复。核心 CLOSED 门禁保留原回归 |
| S058 核心成功后营销落回执失败 | RewardFulfillmentTest.failedCompletionWriteLeavesRealCoreGrantAndUnknownOccupation / recoverCommittedCoreAfterMarketingWriteFailureAndReopen、reward-recovery-committed | 核心真实单笔成功、营销引用事务失败无半记录，重开查原回执并精确核对，不重新赠送 |
| S059 多执行器重试 | RewardFulfillmentTest.concurrentRecoverersOfClaimWithoutCoreGrantShareOneRealReceipt | 六个并发执行器，固定原请求，实际同一核心回执、一交易及一营销完成记录；非吞吐测试 |
| S060 暂停后已有奖励待发 | RewardFulfillmentTest.changedCampaignAndPauseDoNotChangePreviouslyFrozenRequest | 已受理旧指令按原数量、账户、绝对期限继续履约，不按新版重算 |
| S061 指令过期 | reward-termination-unclaimed / returned / inflight、RewardFulfillmentTest | 持久化屏障先于核心查证，真实成功补记、不释放；可证明未发才终止。时间边界，不延长；遗留 UNKNOWN/活跃标记保守保留 |
| S062 邀请双方一方失败 | reward-business-invitation | 两个可信受益人事实，同邀请关系引用；邀请人实际到账，被邀请人未开户失败，正式开户后独立原请求恢复，双方各一真实批次、账本 PASS；不是邀请关系认定系统 |

## C 综合业务回归

| 独立场景 | 核心断言 |
|---|---|
| reward-business-registration | 拒绝未授权来源；同消息及事实别名重放；同受益人换账户不绕过 ONCE；跨受益人预算不足不发。实际永久 gift 100 最小单位、唯一批次、原 core 回执，其他账户为零，账本 PASS |
| reward-business-recharge | 可信 CNY scale=2，首充条件、门槛 100，比例 3/2 按最小单位向下取整、单次上限 250，独立不同受益人首充事实。实际赠送 151 和 250，第三名整额预算不足；购买基础 500 单独用 purchase caller/source 发放，不由营销生成。固定事件相对 30 日绝对截止，重放不延长；可用余额 651/250/0，视频合格 651、其他用途 500，真实批次 2/1/0、账本均 PASS |
| reward-business-invitation | 同上 S062，第二受益人失败不撤回或重发第一受益人，恢复后各 100 最小单位、各 1 批次 |
| Java 边界补测 | S056 受理故障无核心交易，重开后原事实恰好一笔；S057 已受限不自恢复、不换账户，正式恢复后完成原奖励 |

上述具体数量、门槛、活动、来源授权均为测试夹具，不是新的业务统一配置。测试执行时钟单调递增；事件时间不随履约/重放改变。

## 证明边界与下一阶段

- 原计划不可变、真正核心发放与恢复；所有 core 访问经现有公开应用契约，没有营销特例或直接改核心表。真实核心调用使用本仓库同步 Java/SQLite；未验证远程超时、异步提交、混合执行器版本、分布式事务、吞吐及真实支付/邀请方授权。
- 未知不能直接当失败；过期可证明无活动执行及后续提交已封闭才查询、确认终止。历史无跟踪及崩溃遗留标记不按时间强清；升级前停止旧执行器。状态和记录不能被当成外部证明。
- S063～72 的纠错、撤销、补偿责任、营销对账报告与异常发现自动化留 MKT-06。此处核心账本 PASS 不等于营销全量运营对账。无外部可靠消息、运营 UI、生产准备宣称。

## CI 证据

基线 [Main #258](https://github.com/valuetodays/points-core/actions/runs/51806430819) 603/603，main 5448e6586dff6b7609c0cd054d43a2f71ba6addb。C 新增 2 Java + 3 JSON。首次 [CI #260](https://github.com/valuetodays/points-core/actions/runs/51807535936) 608 项中 607 通过、1 失败、零错误/跳过：充值夹具在实际发放后将查询时钟退回先前时点导致余额和对账断言失败，非生产代码缺陷。修正时钟单调递增及不同受益人首充事实后，[CI #261](https://github.com/valuetodays/points-core/actions/runs/51807703287) 实测 608/608，零失败、错误、跳过，Maven 14.979 秒。C 为既有 A/B 功能验收，不制造未实现 RED；A/B 的真实 RED/GREEN 见实施计划。最终 PR / Main CI 见对应 [Issue #20](https://github.com/valuetodays/points-core/issues/20) 与 PR。通过主分支回归后 MKT-05 在上述范围结项。
