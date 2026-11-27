# CODEX 审查与返工记录 — T11 / M4 Reality Item

## 结论

**本次结论：返工后重新提交，M4 不放行。**

原交付不是空壳：它实现了 Logical ID、ItemStack carrier、观察者视觉解析、执行者规则解析和低 SAN 放置方块的初步路径，因此我没有替外部 AI 全盘重写。我修复了能局部验证的服务端分层、名称显示、无效放置和测试缺口。

但 M4 的明确必交项“use behavior、edible/drinkable、consumption”没有形成可执行的服务器行为系统。生产代码只分发 `PLACE_BLOCK`；`CONSUME` / `CUSTOM` 永远不执行，`NONE` 也会漏回原 carrier 的原版行为。该缺口影响产品核心而非实现细节，必须由任务承担者完成返工。

## Codex 修复项

| 编号 | 原问题 | 修复位置 | 结果 |
| --- | --- | --- | --- |
| R-01 | 服务端 `NeoForgeRealityItemService` 同时导入 `Minecraft` 和 `ClientObserverStateCache`。交互事件在专服执行时不应依赖 client-only 类，存在分发/链接风险。 | `item/reality/NeoForgeRealityItemService.java`；新增 `client/render/item/ClientRealityItemVisualService.java`；模型/Tooltip 调用点 | 服务器 service 只保留 registry、resolver 和 executor 行为；视觉解析只在 client package 加载。专服最终到达 `Done`。 |
| R-02 | 无效方块 key 的 registry lookup 会得到 AIR；原逻辑可能把 AIR 当放置成功并 shrink ItemStack。 | `item/reality/RealityItemInteractionHandler.java` | AIR 明确失败关闭，不扣物品。 |
| R-03 | Tooltip 在原 carrier 名后添加逻辑名，玩家同时看到“腐肉”和 Reality 名称，不符合 name/lore 的观察者显示。 | `client/ui/tooltip/RealityItemTooltipHandler.java` | 第一行替换为 observer-resolved display name，lore 继续附加。 |
| R-04 | 原平台测试只验证 null；没有 logical ID 写入/读取回归，也没有 executor/observer 区分测试。 | `RealityItemData.java`、`RealityItemDataTest.java`、`RealityItemResolverTest.java` | 新增纯 NBT codec roundtrip（不覆盖无关 custom data）和 observer 95/executor 10 的行为解析测试。 |
| R-05 | `AI_HANDOFF.md`、`MODULE_REGRESSION.md`、`SOURCE_MANIFEST.md` 仍写 T10；`ACCEPTANCE_EVIDENCE.md` 还携带不属于 T11 的 M3 人工结论。 | 根目录交接文档 | 改为 T11 的实际证据、未完成功能和返工清单。 |

## 阻塞性返工项

### F-01：解析出来的行为没有完整执行

证据：`RealityItemUseType` 有 `NONE`、`PLACE_BLOCK`、`CONSUME`、`CUSTOM`，但生产代码对该枚举的唯一分支位于 `RealityItemInteractionHandler`，只处理 `PLACE_BLOCK`。`RealityItemBehavior.consumptionSanityDelta` 与 `onUseActions` 没有调用点。

影响：定义可以解析为 `CONSUME`，但游戏内没有任何效果；`CUSTOM` 也没有契约。这不满足 T11 的 use behavior 与 consumption。

返工要求：在服务器主线程建立单一的 Reality Item 行为执行链，覆盖开始、成功完成与取消；食用/饮用只在成功完成时结算一次，并向现有 action/变量系统提交结果。不要将客户端 tooltip/model 作为行为事实。

### F-02：`NONE` 与 carrier 原版行为矛盾

证据：默认 seed 的 low-SAN rule 解析为 `PLACE_BLOCK`，默认行为是 `NONE`，但 carrier 是原版 `rotten_flesh`，高 SAN 时依旧可按原版 FOOD 行为食用。服务端没有在右键/使用开始/完成路径按解析后的 behavior 拦截或允许该原版行为。

影响：游戏真正发生的行为不完全由 executor 的 Reality definition 决定，违反 M4 的固定产品原则。

返工要求：定义并落实 `NONE`、`CONSUME`、`PLACE_BLOCK` 的行为矩阵；对 food/drink 的 ItemStack 结果、返回容器物、创意模式、背包空间、取消与重复事件写测试。不可只靠某个演示 carrier “恰好能吃”。

### F-03：M4 验收和集成防御测试不存在

当前单测验证了领域解析和 NBT codec，但没有验证右键放置、物品数量、完成时状态、两位玩家对同一 stack 的不同视觉、无效 ID/fallback、取消食用或饮用。P4-01 至 P4-05 都不能称为通过。

返工要求：为每条关键行为增加可重复的测试；完成两客户端/一服务器的人类 P4 验收并把真实步骤、版本、结果写入本次交接文档。

## 验证证据

```text
gradlew.bat clean build --offline --no-daemon --console=plain
JUnit XML 汇总：245 tests，0 failures，0 errors，0 skipped（62 个报告）
```

- core/common 平台导入为 0；服务器 item package client import 为 0。
- 发行 JAR 含 `META-INF/jarjar/com.reality.common-0.1.0.jar`、`META-INF/jarjar/com.reality.core-0.1.0.jar` 和 `META-INF/jarjar/metadata.json`。
- 专用服务器到达 `Done`；最终客户端到达 Mod 初始化、网络、HUD 和声音引擎启动观察点。常驻任务随后被审查流程主动停止。

## Gate 建议

- 代码中可局部验证的部分：`REPAIRED_PARTIAL`。
- T11 / M4：`PARTIALLY_IMPLEMENTED`，**不接受为完成、不解除 Gate 4**。
- 下次提交前：外部 AI 必须完成 F-01 至 F-03，并将这份文件保留在根目录、新增自己的 T11 返工说明，而不是覆盖它。
