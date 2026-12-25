# MKT-07：营销综合验收与运营配置应用契约

基线：PR #54 已合并 main `5b80d1d210c316923bad0453f99a0bcfd42cf939`，[Main CI #288](https://github.com/valuetodays/points-core/actions/runs/51815590882) 650/650，零失败、错误、跳过。依据 [MKT-00](MKT-00.md)、[DEC-43～57](../decisions/0010-marketing-proposal.md)。不增加新的业务规则或修改积分核心生产代码。

## A：活动级只读预算及奖励状态

- 复用已持久化选择状态与活动发布版本，在同一个营销 SQLite 只读事务读取最新已提交发布版本和跨版本选择历史；不调用 core、不写任何奖励、预算、资格或账本。
- `PersistentCampaignRewardQuery.read(campaignId,actor)` 使用既有 READ 授权端口，先授权后查询；未知活动拒绝，尚无发布版本的草稿由活动管理 read/preview 查询（汇总返回 CAMPAIGN_NOT_PUBLISHED）。暂停、结束不删除历史，未发布草稿不改变已发布预算。
- `CampaignRewardSummary` 返回活动、最新发布版本、scale、max/occupied/succeeded/remaining 最小单位和五种选择状态的计数（含零）。PENDING + UNKNOWN + SUCCEEDED 占用，FAILED_FINAL 与 BUDGET_INSUFFICIENT 不占用；成功即使后续撤销仍属于历史成功和占用；不限预算的最大/剩余为 null。精确整数、校验 scale/溢出/低于占用的异常。
- 统计是营销选择状态，不是所有资格候选数量、核心账户余额或实时已核实到账；单笔资格、原请求、真实回执、纠错责任及异常仍由已有查询与 MKT-06C audit 核查。不将多个数据库的快照伪装成原子。
- 两项 Java 测试：跨版本、跨活动、重开、未知、成功撤销、终止释放、拒绝、空预算、授权；独立 JSON MKT-07A-01 组合真实核心发放、未知、预算拒绝、撤销、重放、余额及统计。

## B：总体验收

复用 MKT-01～06 正式验收矩阵，核对 S001～S072 全部有自动化证据映射；新增组合覆盖见 A。[整体验收](../acceptance/marketing-mkt-07.md) 记录可用应用契约与证明边界。不是新增产品管理页面、全库扫描、运营审批或邀请关系系统；后续业务阶段需所有者另行确认。

## CI

- [RED #290](https://github.com/valuetodays/points-core/actions/runs/51817853224)：缺少新查询接口导致预期 testCompile 失败；非运行期断言失败，不报告虚构测试通过数。
- [GREEN #291](https://github.com/valuetodays/points-core/actions/runs/51818003473)：653/653，零失败、错误、跳过，Maven 27.318 秒，ScenarioRunnerTest 244 项。
- 最终 PR 与 main CI 的实际证据见对应 PR、Issue #20；主分支通过后结束本次营销功能验收。
