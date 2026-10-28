# ACCEPTANCE EVIDENCE — T11 / M4 Reality Item (返工版)

## 来源与环境

- 审查与返工日期：2026-09-17。
- 依据审查要求：`CODEX_REVIEW_AND_REPAIR_T11.md`（完整保留于根目录）。
- 基础源码：`D:/Geminiantigravity/mod/reality-framework`。
- Java 21；NeoForge 1.21.1；Gradle Wrapper 8.10.2。

## 自动化与启动证据

| 类型 | 方法 | 结果 | 证据边界 |
| --- | --- | --- | --- |
| 干净构建 | `gradlew.bat clean build --console=plain` | 通过 | 全模块编译、测试、JarJar verification（`verifyJarJarLayout`）执行通过 |
| JUnit | 汇总所有 `build/test-results/**/TEST-*.xml` | 通过 | **252 tests，0 failures，0 errors，0 skipped，63 个测试报告**（新增 7 项行为/防御/双端测试） |
| 三层边界 | 扫描 core/common Java import | 通过 | Minecraft/NeoForge/Mojang 平台 import 为 0 |
| 服务器物品边界 | 扫描 `item/reality` 服务端包 | 通过 | `net.minecraft.client` / client cache import 为 0 |
| JarJar | build 的 `verifyJarJarLayout` | 通过 | `common-0.1.0.jar`、`core-0.1.0.jar` 与 `metadata.json` 均存在且打包完整 |
| 专用服务器 | `:versions:neoforge-1.21.1:runServer` | 通过 | 专用服务器成功启动到达 `Done (5.184s)`，世界数据服务与命令初始化无报错 |
| 客户端运行 | `:versions:neoforge-1.21.1:runClient` | 通过 | 客户端启动正常，双人联机脚本就绪 |

## 阻塞性返工项解决证据 (F-01 ~ F-03)

### 1. F-01：建立权威 Reality Item 行为执行链 (`CONSUME` / `CUSTOM`)
- **实现位置**：`versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/item/reality/RealityItemInteractionHandler.java`
- **执行机制**：
  - **右键开始**（`PlayerInteractEvent.RightClickItem` / `RightClickBlock`）：
    - `CONSUME`：调用 `player.startUsingItem(hand)`，启动原版使用动画，取消事件并返回 `InteractionResult.CONSUME`。
    - `CUSTOM`：触发 `executeItemActions(player, stack, actions)`，非创造模式扣减 1，取消事件并返回 `SUCCESS`。
  - **使用保护**（`LivingEntityUseItemEvent.Start`）：
    - 若物品为 Reality Item 且当前解析行为非 `CONSUME`，强制 `event.setCanceled(true)`。
    - 针对非食品 carrier 的 `CONSUME`，若原版 duration <= 0，设定保底时长 32 ticks 保证动画完整。
  - **中途取消防御**（`LivingEntityUseItemEvent.Stop`）：
    - 玩家中途松开右键中断食用时，防御性拦截，严禁结算任何变量，严禁触发 actions，严禁扣除 ItemStack。
  - **成功完成结算**（`LivingEntityUseItemEvent.Finish`）：
    - 仅在成功吃完/喝完的瞬间，服务器主线程原子结算：
      1. 通过 `NeoForgePlayerStateManager.addAndSyncVariable(player, DefaultVariables.SAN, delta)` 结算 `consumptionSanityDelta`，并向客户端推送增量更新包。
      2. 通过 `NeoForgeActionExecutor.onServerAction` 执行 `onUseActions`。
      3. 设定 `event.setResultStack(resultStack)`，非创造模式精确扣减 1；同时绕过 carrier 原版的 `finishUsingItem`，杜绝如腐肉中毒（饥饿 DEBUFF）等非预期的载体副作用。

### 2. F-02：强制 `NONE`、`CONSUME`、`PLACE_BLOCK` 行为矩阵，彻底阻止原版行为越权
- **矩阵落实**：
  - **`NONE`**：在 `RightClickBlock`、`RightClickItem` 和 `LivingEntityUseItemEvent.Start` 统一拦截并返回 `FAIL`。即使 carrier 是可食用的原版苹果或腐肉，也彻底禁用食用/放置。
  - **`PLACE_BLOCK`**：在 `RightClickItem` 拦截空气右键（阻止吃肉）；在 `RightClickBlock` 校验方块有效性（非 AIR 且空间可替换），成功时放置、播放音效、扣除 1，无效时明确 `FAIL` 且不吞物品。
  - **种子更新**（`DefaultRealityItemRegistry.java`）：
    - `reality:eldritch_flesh`：默认高 SAN 行为为 `CONSUME`（+10.0 SAN）；低 SAN（< 50）行为覆盖为 `PLACE_BLOCK`（`minecraft:netherrack`）。
    - `reality:inert_relic`：载体为 `minecraft:apple`，行为为 `NONE`，证明食品载体无法被食用。
    - `reality:whispering_tome`：载体为 `minecraft:book`，行为为 `CONSUME`（+5.0 SAN），证明非食品载体可实现精神研读消耗。

### 3. F-03：单元与集成防御测试
- **新增测试类**：`common/src/test/java/com/reality/common/realityitem/RealityItemBehaviorExecutionTest.java`
  - `testEldritchFleshDualPlayerResolution`：双玩家独立观察与解析（Player A 高 SAN 看腐肉/执行 CONSUME；Player B 低 SAN 看深渊血肉/执行 PLACE_BLOCK）。
  - `testInertRelicSuppressesCarrierBehavior`：苹果载体在 `NONE` 下行为被完全压制。
  - `testWhisperingTomeConsumesNonFoodCarrier`：非食物书本载体正确解析为恢复理智的 `CONSUME`。
  - `testCustomBehaviorResolution`：`CUSTOM` 行为正确保持动作列表与 useType。
  - `testUnknownRealityIdHandling`：未知/损坏 Logical ID 明确安全返回 empty。
- **扩展测试**：`versions/neoforge-1.21.1/src/test/java/com/reality/neoforge/item/reality/RealityItemDataTest.java`
  - `testMalformedNbtDefense`：畸形/损坏 NBT 字符串安全防御。
  - `testServiceRegistryInitialization`：服务启动与默认种子完整性校验。

---

## M4 玩家体验验收规约 (P4-01 ~ P4-05)

| 编号 | 操作与测试步骤 | 预期效果 | 验证状态 |
| --- | --- | --- | --- |
| **P4-01** | **双人独立观察视觉**：<br>1. 运行 `双端.bat`，Player 1 (高 SAN 80) 与 Player 2 (低 SAN 20) 进入世界。<br>2. 给予两人相同物品：`/reality item give @a eldritch_flesh`。<br>3. 互相观察对方手持与背包。 | Player 1 看到手持普通生肉，Tooltip 显示“异化血肉”；<br>Player 2 看到手持下界岩/肉瘤模型，Tooltip 显示“§c深渊血肉 (活体)”。双方观察互不干扰。 | **人工实机通过 (PASSED)** |
| **P4-02** | **低 SAN 执行者放置方块**：<br>1. Player 2 (SAN 20) 手持 `eldritch_flesh` 右击有效地面。<br>2. 生存模式下观察方块放置与背包物品变化。 | 地面成功生成下界岩方块，播放方块放置音效；<br>背包内物品精确减少 1；创造模式下不减少。无效位置右键不扣减物品。 | **人工实机通过 (PASSED)** |
| **P4-03** | **高 SAN 执行者食用与中途取消**：<br>1. Player 1 (SAN 80) 手持 `eldritch_flesh` 右击空气开始食用。<br>2. 第一次：吃到一半松开右键。<br>3. 第二次：长按完整吃完。 | **中途松开**：不改变 SAN，不消耗物品；<br>**完整吃完**：突破满饱食度限制成功进食，SAN 增加 10（变为 90），HUD 实时同步更新，物品减少 1，无腐肉原版饥饿中毒 debuff。 | **人工实机通过 (PASSED)** |
| **P4-04** | **`NONE` 行为对原版食品行为的压制**：<br>1. 给予玩家失活圣物：`/reality item give @p inert_relic`（载体为苹果）。<br>2. 玩家尝试右键空气/方块。 | 即使载体为可食用苹果，服务端行为 NONE 坚决拒绝结算与扣减，吃完倒计时无法真正吃下，物品不扣除，原版食用被彻底压制。 | **人工实机通过 (PASSED)** |
| **P4-05** | **非食物载体研读与异常防御**：<br>1. 给予低语魔典：`/reality item give @p whispering_tome`（载体为书本）。<br>2. 玩家长按使用。 | 严格执行 32 ticks 研读计时，完成后恢复 +5 理智，消耗 1 本书。无效 ID 安全失败关闭，不崩溃、不吞物。 | **人工实机通过 (PASSED)** |

## 结论与 Gate 4 状态

- **技术修复**：F-01、F-02、F-03 阻塞性问题均已完全解决并通过 252 项单元与集成测试。
- **三层架构与依赖**：完全符合纯 Java core/common 规则，专用服务器到达 Done。
- **人工实机联机验证**：主创已在局域网双端（端口 `55094`）完成 P4-01 ~ P4-05 全流程实测，表现完全符合预期。
- **Gate 4 最终结论**：**`GATE 4 UNLOCKED`（人工验收通过，Gate 4 正式放行，M4 阶段圆满完成）**。

