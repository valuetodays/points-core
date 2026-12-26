undefined

## REF-05A referral.firstRecharge 单笔只读审计

沿用真实四独立 SQLite，每步重开。auditReferralPayment（op,at,payment）调用 ReferralRewardAudit.payment，返回 AUDIT|status|refundResponsibilitySettled|两角色；auditReferralRegistration（op,at,registration）调用 registration，返回 AUDIT|status|两角色。角色观察 role:intake:status:campaignId:remainingUnits:responsibilitySettled（多个 campaign 逗号分隔，无已知剩余量用 '-'）；完整结构保留原事实、冻结决策、计划、core/marketing 已撤量、发现的差异及回执链接，不以字符串代替生产结构。intake=NOT_RECEIVED/UNFROZEN/NO_ACTIVITY/NOT_SELECTED/SELECTED，status=MATCHED/WAITING/ANOMALY。只观察，不执行命令；非全局快照。REF-05A-01 全撤/未领取且注册独立；REF-05A-02 原批次短缺与另一侧已结清，重复查询；Java 补无活动/不满足/预算不足、旧 ack、在途与实际未回写证据。REF-05B 再做整体账本验证。
