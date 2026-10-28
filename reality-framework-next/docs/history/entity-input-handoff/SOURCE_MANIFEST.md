# SOURCE MANIFEST — T11 / M4 审查返工版

## 来源与范围

- 原始交付：`D:/Geminiantigravity/mod/reality-framework-M4-T11.zip`。
- 原始 ZIP SHA-256：`E9949D94E71FF7B1F41EA6C1BD099A32F2ABEF9E42BAB502A5FF16EBBDC91251`。
- 任务依据：`reality-ai-dispatch-by-folder/05-M4-Reality-Item/T11-Reality-Item.md`。
- 本 ZIP 在独立审查副本上生成；原 ZIP 未被覆盖。

## 原交付的 T11 源码范围

| 层 | 主要内容 |
| --- | --- |
| core | `RealityItemId`、definition、visual、behavior、rule、use type 领域模型 |
| common | in-memory registry 与 observer/executor resolver |
| NeoForge server | ItemStack custom data、命令给物品/绑定、执行者解析、`PLACE_BLOCK` 交互 |
| NeoForge client | item 模型包装和 Tooltip 视觉显示 |

## Codex 限界修复 (R-01 ~ R-05)

- `NeoForgeRealityItemService.java`：移除客户端观察者解析，保持服务端安全。
- `client/render/item/ClientRealityItemVisualService.java`：新增只在客户端加载的观察者视觉解析。
- `RealityItemBakedModelWrapper.java`、`RealityItemTooltipHandler.java`：改用客户端解析器，Tooltip 替换逻辑名称。
- `RealityItemInteractionHandler.java`：拒绝 AIR fallback，避免无结果扣物品。
- `RealityItemData.java` 及 tests：分离可测试的 NBT Logical ID codec，验证不覆盖无关 custom data。
- `RealityItemResolverTest.java`：验证 executor 变量可与 observer 变量不同。

## 外部 AI 核心阻塞性返工 (F-01 ~ F-03)

- `core/realityitem/RealityItemBehavior.java`：新增 `custom(List<ActionDefinition>)` 工厂方法。
- `common/realityitem/DefaultRealityItemRegistry.java`：更新默认种子，`reality:eldritch_flesh` 默认行为明确为 `CONSUME`（恢复 +10 理智），新增 `reality:inert_relic`（苹果载体，行为 NONE 验证禁用食用）与 `reality:whispering_tome`（书本载体，研读恢复 +5 理智）。
- `common/realityitem/RealityItemBehaviorExecutionTest.java`：新增 5 项核心集成测试，覆盖双玩家独立感知与行为解析、载体原版行为压制、非食物载体精神消耗与自定义 Action 保持。
- `neoforge/item/reality/RealityItemInteractionHandler.java`：
  - 完整落实 `NONE`、`PLACE_BLOCK`、`CONSUME`、`CUSTOM` 的全生命周期交互分发；
  - `RightClickItem` 与 `RightClickBlock` 针对 `NONE` 与 `PLACE_BLOCK` 显式拦截并阻止 carrier 原版食用/放置；
  - `UseItem.Start` 强制取消非 `CONSUME` 物品的使用请求；
  - `UseItem.Stop` 防御中途松开，保证零结算与零消耗；
  - `UseItem.Finish` 原子结算 `consumptionSanityDelta` 与 `onUseActions`，非创造模式扣减 1 个物品并绕过原版载体有害效果。
- `neoforge/RealityMod.java`：暴露 `getActionExecutor()` 供交互处理器分发动作。
- `neoforge/item/reality/RealityItemDataTest.java`：新增服务默认种子校验与畸形 NBT 防御测试。
- 根目录保留 `CODEX_REVIEW_AND_REPAIR_T11.md`，更新 `ACCEPTANCE_EVIDENCE.md`、`AI_HANDOFF.md`、`MODULE_REGRESSION.md`。

完整审查意见见 `CODEX_REVIEW_AND_REPAIR_T11.md`。旧的 `CODEX_REVIEW_AND_REPAIR_T01.md` 至 `CODEX_REVIEW_AND_REPAIR_T10.md` 等均为历史记录，原样保留。

## 交付物排除项

本源码 ZIP 不含 `.gradle/`、`build/`、`run/`、日志、测试世界、缓存、下载依赖或发行 JAR。保留 Gradle wrapper 所需的 `gradle/wrapper/gradle-wrapper.jar`。
