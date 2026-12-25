# EXP-05 — 冻结、分次结算、释放

## 基线与决策

main `f30c64bc738d0e3ed60c9a081cda95f90c1a3d1d`，[Main CI #33](https://github.com/valuetodays/points-core/actions/runs/51705457628) 123/123。
规则与 72 个候选场景见 [Issue #9](https://github.com/valuetodays/points-core/issues/9)，DEC-19～24 已确认。

## 实现契约

- `freeze(Freeze)`：沿用即时扣减的资格及排序策略；返回预留标识、原始分配和余额快照。
- `act(Action)`：模式 PARTIAL、FINAL、RELEASE；PARTIAL/FINAL 共享 SETTLE 幂等域，RELEASE 独立。先查原成功回执，后校验预留归属与剩余量。FINAL 原子执行结算和余量释放。
- `reservationView(id)`：使用核心观察时间查询原始预留、各分配累计量、OPEN/CLOSED（由剩余量计算）和 overdue。读取不写流水。业务鉴权由调用方承担。
- 历史查询：`findFreeze`、`findReservationAction`；保留现有即时消费、发放、过期回执。
- 新增账户及批次冻结数量；可用、待生效、冻结、消费、逻辑失效互斥。到期释放直接追加失效效果，普通扫描只登记未登记的非冻结余额。
- SQLite 追加四类事实表，不改原有流水；在 BEGIN IMMEDIATE 单事务中提交。冻结总量按**每个分配当前剩余**后求和，避免累计反复冻结/释放超出 64 位。

不实现外部任务调度、自动超时解冻、退款、管理员跨调用方操作、生产数据库迁移及性能基准。

## 实验记录

| CI | 结果 |
|---|---|
| [RED #35](https://github.com/valuetodays/points-core/actions/runs/51708178447) | 132 项，123 旧测试通过，9 项新增测试因未实现接口预期失败；0 跳过 |
| [GREEN #36](https://github.com/valuetodays/points-core/actions/runs/51708360186) | 132/132 通过，0 失败、错误、跳过 |
| [扩充回归 #37](https://github.com/valuetodays/points-core/actions/runs/51708630884) | 155/155，0 失败、错误、跳过；19 个 JSON 场景、4 个 SQLite 集成测试 |
| 最终边界补测 | 4 个 SQLite 集成测试已提交，待 CI |

## 验收映射（首轮，组合场景）

JSON 运行器 `reservation.sequence` 不使用生产结果生成预期；每步均在真实 SQLite 中执行，重新打开服务，比较独立预设结果。批次快照自动校验守恒。

| 测试 | 覆盖主题及候选场景 |
|---|---|
| JSON S002/S005/S006/S009/S012/S014 | 冻结、守恒、用途、待生效/过期、账户/单位及幂等 |
| JSON S018/S022/S025/S028/S031/S035/S036 | 分次结算、跨批次逆向释放、全释放、FINAL 全结、超额、策略变化、独立预留 |
| JSON S038/S041/S043/S048/S052/S057 | 全冻结到期、混合释放、多次到期登记、期限、容量、释放幂等 |
| ReservationServiceTest 首批 9 项 | 多批次、即时消费隔离、分次/FINAL、过期与释放交叉、零 FINAL、期限、归属、幂等、容量、回滚、并发冻结 |
| ReservationServiceTest 加强 4 项 | 并发 FINAL/释放、同身份并发及扫描、冻结第二明细故障、结算第二明细故障、旧账本重开 |

| ReservationServiceTest 最终补测 4 项 | 全语义字段身份冲突、冻结/即时消费竞态、FINAL 过期失效写入故障、查询无副作用、多预留多批次历史大数 |

候选场景与测试并非一对一；通过组合场景与断言覆盖首阶段主要契约。最终补测仍待 CI，不以测试数量代替独立验收。实现使用可信时钟假设，未执行生产部署或负载基准。
