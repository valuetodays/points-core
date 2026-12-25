# MKT-06 阶段验收：可信纠错、原批次撤销与跨域对账

依据 [MKT-06](../experiments/MKT-06.md)、[DEC-43～57](../decisions/0010-marketing-proposal.md)、[DEC-25～30](../decisions/0007-correction.md)、[场景计划](../experiments/MKT-00.md)、[MKT-05 验收](marketing-mkt-05.md)。使用 Java 25、真实独立 SQLite、现有核心公开应用契约。下列场景编号是业务验收映射，不等于测试数量。

| 场景 | 自动化证据 | 验收边界 |
|---|---|---|
| S063 纠错早于原通知 | MKT-06A-01；correctionBeforeOriginalBlocksOnlyTargetAndPersistsAcrossReopen | 持久关联，后到命中计划不补发、不占用，其他叠加奖励独立 |
| S064 原奖励未知先核查 | correctionFindsCommittedGrantAndNeverReleasesSuccessfulOccupation / correctionLookupFindsCoreCommitEvenWhenOriginalAttemptMarkerSurvives / correctionDoesNotTreatLegacyUnknownAsEmptyProof | 原请求查真实成功，空查询且可能迟到/无跟踪不释放 |
| S065 未到账安全终止 | MKT-06A-02/03；correctionBlocksPendingExecutionAndReleasesOnlyAfterAuthoritativeLookup / correctionWithLiveAttemptCannotReleaseOrStartAnotherAttempt | 持久阻断后明确未到账才释放一次；活跃执行不误释放 |
| S066 原奖励全额可撤 | MKT-06B1-01；fullRevocationOnlyOriginalBatchAndPreservesBudget | 原 grant/batch/数量、真实核心撤销及唯一回执，不影响其他积分 |
| S067 原批次不足 | MKT-06B1-02/03；consumedShortfallPersistsExactComponentsWithoutTakingOtherAssets / frozenShortfallNeverReleasesReservationAndExpiredShortfallNeverTakesOtherAssets | 消费、冻结、失效状态分量，整额拒绝，不生成负债或自动部分追回 |
| S068 明确授权部分撤销 | MKT-06B2-01/02；approvedPartialRevocationsAreExactIndependentAndLeaveResponsibility / partialAuthorizationRequiresTrustedSourceExactTargetAndPositiveMatchingUnits | 独立可信授权、原因/主体/账户、精确数量、真实部分撤销及剩余责任；非运营审批产品 |
| S069 并发、重复、写回失败 | concurrentAuthorizedAmountsDoNotOverRevokeAndPreserveExactResponsibility / coreRevocationCommitSurvivesMarketingWriteFailureAndReopen / partialCoreCommitRecoversOriginalReceiptAfterMarketingWriteFailure / partialAuthorizationRequiresRecordedFullShortfallAndDeduplicatesFacts | 同键不重复，两个真实并发执行不超原批次；失败后明确以原身份查找或重放 |
| S070 成功不返还活动配额 | fullRevocationOnlyOriginalBatchAndPreservesBudget / successfulFullRevocationDoesNotResetOnceFrequency / approvedPartialRevocationsAreExactIndependentAndLeaveResponsibility | 已发历史 SUCCEEDED 不变，预算与次数仍计入 |
| S071 回执缺失或矛盾 | auditMissingGrantAndWrongGrantLinkNeverClaimsVerifiedDelivery / auditUnrecordedPartialCommitAndTamperedLinkWithoutRepair / auditDetectsMissingRevocationReceiptAndDoesNotIssueIt / auditUnknownCommittedGrantIsNotARepairOperation / auditDetectsUntrackedCoreRevocationEvenIfGrantReceiptMatches | 发放未验证不报告为验证到账；营销与真实 core 撤销量独立输出；只读异常，不隐式补发、补记或撤销 |
| S072 重开、历史、运营核对 | MKT-06C-01/02；auditEarlyCorrectionAndConfirmedCancellationWithoutMutatingPlan / auditReopenRetainsFrozenVersionAndOccupationAfterSuccessfulCorrection / auditEarlyCorrectionWrongAccountReportsAnomalyButDoesNotBlockLegitimateReward / auditPartialAndFullReceiptHistoryAndExactOriginalBatchTotals；MKT-01～05 已有版本/资格/预算/预览测试 | 明确单笔奖励快照、冻结版本、纠错与回执、已确认量和实际量的核查；已有配置预览不发放，综合运营查询留 MKT-07 |

## 证明边界

- 对账为明确事实 + 活动 ID 下的只读查询，将原记录与真实核心回执及原批次累计撤销量交叉检查。MATCHED 表示一致，不是已结清或已偿债，不表示可撤余额。独立读库可能观察到并发暂态差异，应在静止窗口复核；不提供跨域原子快照、全库自动扫描、自动修复、外部核心孤儿发放枚举。
- 部分授权由可信适配器核实，不预留积分。未确认成功的核心提交不计入营销已确认责任；实际授权/退款/撤销通过原有明确入口，未引入复杂审批、自动补偿或远程分布式机制。
- 不修改核心生产代码；不声明生产部署、真实外部来源授权或吞吐保证。MKT-07 仍待整体场景验收/运营契约核查。

## CI 证据

A、B1、B2 的实际 RED/GREEN 与主分支证据见实施计划和 Issue #20。C 基线 [Main #282](https://github.com/valuetodays/points-core/actions/runs/51813574628) 639/639；[RED #284](https://github.com/valuetodays/points-core/actions/runs/51815035110) 646，新增 7 预期不通过（2 failures、5 errors、0 skipped）；[GREEN #285](https://github.com/valuetodays/points-core/actions/runs/51815179620) 646/646，零失败、错误、跳过，Maven 26.195s；追加 4 Java 边界回归，最终 PR/Main CI 见 PR 与 Issue #20。主分支回归通过后，本阶段在上述明确范围完成验收。
