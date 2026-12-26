# REF-01A 注册事实及直接关系纯领域验收

依据 DEC-68～77，[实施记录](../experiments/REF-01.md)。只验纯领域判断，可信应用入口及真实 SQLite 在 REF-01B。

| 场景 | 本轮纯领域证据 |
|---|---|
| REF-S001 | immutableUninvitedRegistrationCannotBeBackfilled；JSON REF-01A-01 |
| REF-S002 | validDirectRelationFreezesOriginalAccountsAndProof；JSON REF-01A-05 |
| REF-S006 | selfInvitationInvalidButOwnerTypeIsPartOfIdentity、inviterMustBeStrictlyEarlierEvenIfProofArrivesLater、microsecondOccurrenceOrderingAndOriginalProofAreExact、registrationFieldsAndReceiptTimeValidated；JSON REF-01A-03/04 |
| REF-S007 | lateEarlierInviterResolvesOnlyOnceWithoutChangingReceiptTime、wrongInviterProofAndConflictingRegistrationIdentityRejected；JSON REF-01A-02 |
| REF-S008 | directChainNeverMakesGrandparentInviter、immutableUninvitedRegistrationCannotBeBackfilled；严格时间先后防环、终态 resolve 不变 |

基线 783；RED #400 为预期缺领域类型 testCompile，不宣称实际运行新增测试。新增 9 Java 与 5 JSON，最终实际回归及合并/Main CI 见 [PR #71](https://github.com/valuetodays/points-core/pull/71)。未验证真实来源授权、全局事实/owner 去重、SQLite 并发重开、实际资格/积分发放。REF-S003/004/005 及各关系持久化部分留 B。无新业务 DEC。
