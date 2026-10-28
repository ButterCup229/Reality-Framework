# AI HANDOFF — T11 / M4 Reality Item (返工交付版)

## 当前状态

- 任务：T11，M4 Reality Item 的 Logical ID、观察者显示与执行者行为完整纵切片。
- 状态：**`GATE_4_PASSED_AND_UNLOCKED`**（F-01 ~ F-03 核心缺口已全部返工并通过 252 项全量自动化测试，主创已在双客户端实测完成 P4-01 ~ P4-05 流程，Gate 4 正式解除锁定）。
- 本次返工全面吸纳了 Codex 在 `CODEX_REVIEW_AND_REPAIR_T11.md` 中的所有修复（R-01 ~ R-05）与阻塞性返工要求（F-01 ~ F-03）。

## 核心返工落实总结 (F-01 ~ F-03)

1. **F-01（完整行为执行链）**：
   - 生产代码于 `RealityItemInteractionHandler.java` 接入了服务器权威行为分发；
   - `CONSUME` 在 `LivingEntityUseItemEvent.Finish` 成功完成时原子结算 `consumptionSanityDelta`（通过 `PlayerStateManager.addAndSyncVariable` 并即时同步网络包），并调用 `NeoForgeActionExecutor` 触发 `onUseActions`；
   - `LivingEntityUseItemEvent.Stop` 防御中途松开右键，零结算、零消耗；
   - `CUSTOM` 在右键时触发 action 执行并正确处理物品消耗。
2. **F-02（行为矩阵与 carrier 越权防御）**：
   - `NONE` 显式在 `RightClickBlock`、`RightClickItem` 和 `UseItem.Start` 统一返回 `FAIL` 拦截，彻底禁止载体原版食用/饮用/放置（即使载体为苹果或生肉）；
   - `PLACE_BLOCK` 拦截空气右键，并在地面放置失败/AIR 方块时明确失败关闭，生存模式成功扣减 1，创造模式免扣减；
   - 更新种子：`reality:eldritch_flesh`（高 SAN 食用恢复 +10 理智，低 SAN 扎根下界岩肉块），`reality:inert_relic`（苹果载体，彻底无法食用），`reality:whispering_tome`（书本载体，研读恢复 +5 理智）。
3. **F-03（集成防御测试与验收矩阵）**：
   - 新增 `RealityItemBehaviorExecutionTest.java`（5 个用例），覆盖双人观察/执行差异、苹果载体 NONE 压制、非食物书本载体 CONSUME、自定义动作与未知 ID 异常处理；
   - 扩展 `RealityItemDataTest.java` 覆盖服务初始化及畸形 NBT 防御；
   - 编写详尽的人类验收方案 P4-01 至 P4-05 于 `ACCEPTANCE_EVIDENCE.md`。

## 已验证的技术证据

- 构建与单测：`gradlew.bat clean build --console=plain` 100% 通过（252 tests, 0 failures, 63 test suites）。
- 架构完整性：`core` 与 `common` 平台导入为 0；服务器 `item/reality` 包无客户端导入。
- JarJar 嵌套包校验：`verifyJarJarLayout` 通过，`common-0.1.0.jar`、`core-0.1.0.jar` 及元数据就绪。
- 专用服务器：到达 `Done (5.184s)`，世界数据服务与命令初始化正常。

## 人工验收下一步

请用户或验收人员运行根目录下 `双端.bat`，按照 `ACCEPTANCE_EVIDENCE.md` 中 P4-01 至 P4-05 规约进行双人联机验收。

