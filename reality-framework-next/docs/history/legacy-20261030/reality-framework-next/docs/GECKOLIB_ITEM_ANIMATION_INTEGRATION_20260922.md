# 时间装置：GeckoLib 接入说明

日期：2026-09-22。实现位置：`reality-framework-next`。Minecraft 1.21.1 / NeoForge 21.1.250 / Java 21。

## 本次交付

已给原生物品 `reality:timepiece` 接入 GeckoLib 4.9.3 的物品渲染器、骨骼动画、服务端触发接口和 Reality 事件动作。支持主手、副手；资源保留第一、第三人称左右手显示变换。展开状态保存在物品自身数据中；动画停止后回到保存的展开或收起姿态。

当前几何和贴图是接入验证用的旧草稿，**不是已经完成的《耻辱 2》时间装置模型**。展开、收起、启动也是测试动作，不是提取的原作动画。后续可以在 Blockbench 中制作正式 GeckoLib 模型并替换资源。

没有添加时间穿越、窥视、右键格挡或自动按键行为。玩法仍由 Reality 的规则及调用方决定。

## 安装与试用

交付目录提供 Reality JAR 和 `geckolib-neoforge-1.21.1-4.9.3.jar`。二者都放进 Minecraft 1.21.1 NeoForge 实例的 `mods` 目录，替换该实例原有 Reality JAR，避免同时保留两个 Reality 版本。联机时服务端及客户端都使用本次版本及 GeckoLib；网络协议已由 8 升至 9。

进入允许命令的测试世界，执行：

```mcfunction
/give @s reality:timepiece
```

选中物品，按 F 放入副手，再执行：

```mcfunction
/realityanimation @s offhand open
/realityanimation @s offhand close
/realityanimation @s offhand activate
/realityanimation @s offhand stop
```

命令需要权限等级 2。`mainhand` 可测试主手。`stop` 停止临时动作并回到当前保存的静止姿态，不是暂停在某一帧。

## 由你的 Mod 调用

服务器线程中的 Java 入口：

```java
ItemAnimationService.play(player, InteractionHand.OFF_HAND, "open");
```

服务拒绝未知片段、普通物品和数量不为 1 的物品堆。调用方负责权限和目标玩家解析。

Reality 事件规则已增加 `PLAY_ITEM_ANIMATION`，会进入服务器动作执行器。规则目标应选玩家，例如 `EXECUTOR`，不应选 `HELD_ITEM`。动作结构：

```json
{"type":"PLAY_ITEM_ANIMATION","key":"offhand","numberValue":0,"textValue":"open"}
```

Java 工厂为 `ActionDefinition.playItemAnimation("offhand", "open")`。旧事件规则编辑器可枚举此动作；新的浏览器卡片编辑器尚未增加专用动画节点。本次不宣称已完成新的图形配置入口。

## 模型资源与后续替换

资源均在 `versions/neoforge-1.21.1/src/main/resources/assets/reality/`：

- `geo/item/timepiece.geo.json`：几何和骨骼。
- `animations/item/timepiece.animation.json`：骨骼动画。
- `textures/item/timepiece.png`：贴图。
- `models/item/timepiece.json`：`builtin/entity` 渲染入口和左右手显示变换。

控制器名称 `mechanism`；片段名称为 `animation.timepiece.idle_closed`、`idle_open`、`open`、`close`、`activate`（后四项同样以 `animation.timepiece.` 开头）。更换资源时保留这些名称，或同步修改控制器。

`tools/build-timepiece-gecko.cjs` 仅用于重建测试草稿，会覆盖相应几何和动画资源。正式美术开始后不要运行它。旧静态生成器已加保护，避免覆盖已接入的动画物品入口和贴图。静态草稿留存在 `evidence/timepiece/static-draft.model.json`。

目前只支持注册为动画物品的 `reality:timepiece`。把普通蓝图物品的外观改成怀表，不会把该物品自动变成 GeckoLib 物品。物品复制时 GeckoLib ID 可能随数据被复制；现有隔离检查针对独立创建的物品实例。

## 验证边界

构建、纯 Java 测试、真实服务端 GameTest 与真实客户端渲染分别记录在 `evidence/geckolib-integration/`。客户端使用隔离的 `run-timepiece-smoke` 目录，直接调用 Minecraft 物品渲染器，检查 GUI、第一人称左右手、第三人称左右手，并采样动画骨骼角度变化。该自动检查不等同于进入世界后的实际持握构图验收，也不等同于双客户端网络同步验收。

第一轮服务端回归曾出现原有物品形态测试的临时文件替换错误；失败日志保留为 `server-first-attempt.log`，不能用后续成功覆盖这段证据。第一次客户端运行停留在首次启动引导页，之后修正了测试入口。

正式圆形镜片、机械细节、原作动作节奏、副手遮挡范围、真实联机下刚拿到物品时的同步时序仍需后续专项制作/验收。

## 依赖来源

- 源码：https://github.com/bernie-g/geckolib
- 固定 Modrinth 版本：`Grwn5rUB`，GeckoLib 4.9.3，NeoForge 1.21.1。
- 下载：https://cdn.modrinth.com/data/8BmcQJ2H/versions/Grwn5rUB/geckolib-neoforge-1.21.1-4.9.3.jar
- 原始依赖 SHA-512：`8dfa5f8c57224a5e34e5098367ea9819ca6dc9c11357cd3062c16da3455c8bd1a483098af7383debc4b9ce8e4d7ab3fdc799b415644eb829da83eb72a7335dfd`。
- GeckoLib JAR 单独随包提供，保留上游 JAR 原始内容及许可信息。
