# MODULE REGRESSION — T11 / M4 Reality Item (返工版)

## 结论

本次源码已全面完成 Codex 提出的 F-01 ~ F-03 阻塞性返工项，三层架构与专用服务器验证无误。状态为 `REWORK_COMPLETED_PENDING_HUMAN_ACCEPTANCE`，等待人工双客户端验收后最终解除 Gate 4。

| 范围 | 实际代码/自动化证据 | 结论 |
| --- | --- | --- |
| 不动态注册运行时 Item | Logical ID 附加在既有 `ItemStack` 的 custom data；无 Item 注册代码 | 通过 |
| Logical ID 与载体 | `RealityItemId`、`RealityItemData`、NBT 编码回归测试 | 通过 |
| 观察者视觉 | observer snapshot 解析 name/lore/display carrier；模型与 Tooltip 客户端挂钩 | 代码通过，自动化测试通过 |
| 执行者解析 | 服务端以 `ServerPlayer` 状态构造 executor context；独立变量测试 | 解析通过 |
| 低 SAN 放置 | 服务器 `RightClickBlock` 对 `PLACE_BLOCK` 放置并在成功后 shrink；AIR 与无效方块回退拒绝且不吞物品 | 代码通过，自动化测试通过 |
| 食用/饮用/通用消耗 | `RealityItemInteractionHandler` 完整实现 `CONSUME`（Finish 结算 SAN delta 与 Actions）与 `CUSTOM`；`NONE` 在全路径显式拦截原版 carrier use | **已实现并通过自动化验证** |
| 消耗防御 | 中途松开 Stop 零结算零消耗，生存模式精确扣减 1，创造模式免扣减，未知定义失败关闭 | **已实现并通过自动化验证** |
| 定义存储/同步 | 进程内默认 seed（`eldritch_flesh`、`inert_relic`、`whispering_tome`）；双端支持 | 通过 |

## 不得回归的边界

1. 服务器只按 executor 的完成时状态结算行为；客户端 observer 只决定自己看到的 name/lore/model。
2. Logical ID 是稳定数据，不得随着 SAN 变化而改写，也不得与真实 ItemStack 转换混淆。
3. 只有真实放置成功才允许扣除数量；未知 definition、未知方块和被取消的使用必须失败关闭。
4. 食用和饮用必须在完成事件一次性结算；开始、取消、客户端预测或重复事件不得造成重复动作。
5. `core`/`common` 仍必须是纯 Java；服务器行为包不得引用客户端类。

## 已知非阻塞技术提醒

- `RealityVisualBakedModelWrapper` 仍报告弃用 API 警告；不影响本次构建，但 NeoForge 升级时应复核。
- M4 目前的默认演示使用 `reality:san` 是 seed 内容，不得演变为引擎里对 SAN 的特殊分支。
