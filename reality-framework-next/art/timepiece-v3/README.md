# 裂隙时间装置 V3 — 实机参考复刻

当前工程已更新至 V3.2：三片镜片加宽并保留窄缝和金属边；715 个立方体，15 个骨骼；镜片总高 : 轮盘外径为 2.5 : 1。当前修改说明见 `docs/TIMEPIECE_V32_PROPORTIONS.md`，下方 V3 初版的验证数字和使用限制保留为历史记录。

本版在 Blockbench 5.1.6 中通过本地 MCP 建模、制作贴图、骨骼和动画。使用用户提供的《耻辱 2》实机截图，以及本地视频《当年这一关惊艳了多少人.mp4》作为主要参考。视频来源：https://www.bilibili.com/video/BV1CH4y1M7E4/

这是为 Minecraft/GeckoLib 重新制作的可编辑模型，不是提取的原游戏资产；尺寸、转速和部分被视频遮挡的动作是参照画面制作的近似值。前一版圆镜概念已废弃，保留在 `art/timepiece-v2`，不要把它当作本版。

## 文件

- `rift-timepiece.bbmodel`：可直接用 Blockbench 打开，内嵌 512×512 贴图。714 个立方体，15 个骨骼。
- `timepiece.geo.json`：由 Blockbench Bedrock 几何导出，兼容本项目 GeckoLib 4；几何标识为 `geometry.reality.timepiece`。
- `timepiece.animation.json`：六段运行时动画。
- `timepiece.png`：颜色和透明镜面贴图。
- `mcp-construction-plan.json`：初始搭建计划，仅作记录；最终工程还包含镜像校正、加宽机芯金属带、曲面补片和视频节奏修订，以 `.bbmodel` 为准。

工程采用 Bedrock 骨骼格式是为了导出 GeckoLib 能读取的几何和动画，并不表示它是基岩版 Mod。对应游戏仍为 Java 版 MC 1.21.1 / NeoForge 21.1.250 / GeckoLib 4.9.3。

## 造型

三片长短不等的尖角多边形镜面、独立铰链、左侧小表盘、倾斜的大口径护圈、宽金属带与部分球壳、镂空内转环、中央轴、层叠安装框架、螺丝、握持框及侧拨片。

镜面采用带透明轮廓的薄片与单独的细边框，不是普通矩形实心板。正反面 UV 已校正；镜片在 `mirror_left`、`mirror_center`、`mirror_right` 三组中，供后续玩法渲染接入。

## 动画

名称均以前缀 `animation.timepiece.` 开头：

| 名称 | 时长 | 行为 |
| --- | --- | --- |
| `idle_closed` | 4 秒循环 | 镜面收起姿态 |
| `idle_open` | 4 秒循环 | 镜面展开姿态 |
| `core_spin` | 2.4 秒循环 | 外转环、内转环、中央轴及表针持续转动 |
| `open` | 0.4 秒 | 三片镜面快速弹开，轻微回弹 |
| `close` | 0.6 秒 | 镜面折回收纳 |
| `activate` | 0.55 秒 | 核心启动转动、拨片与主体小幅回弹 |

`.bbmodel` 另外有 `animation.timepiece.preview_demo`，把运行时动作串为 4.8 秒的展示动画，方便直接在 Blockbench 播放；它不包含在 Mod 的运行时动画 JSON 中。

游戏内有两个独立控制器：`core_motion` 始终播放机芯循环，`mechanism` 控制开合/启动。因此收着镜片、展开、收起和启动期间，球形机芯都继续运动。`stop` 停止临时开合/启动动作并回到保存姿态，不会停掉球体循环。

视频中能观察到收起时机芯持续转动，以及快速展开的整体节奏。切换装备遮挡了完整的镜片收起过程；转动轴、相位、转速与收起曲线没有原始骨骼文件可对照，属于目测拟合，不能称为逐帧 1:1 复刻。

## 游戏使用

安装包 `mods` 目录中的两个 JAR 放入 MC 1.21.1 NeoForge 实例，替换旧 Reality JAR，避免重复安装；若已有同版本 GeckoLib，不需要重复放入。联机两端都使用这版 Reality 和 GeckoLib，Reality 协议为 9。

```mcfunction
/give @s reality:timepiece
```

选中怀表后按 F 放入副手，然后：

```mcfunction
/realityanimation @s offhand open
/realityanimation @s offhand close
/realityanimation @s offhand activate
/realityanimation @s offhand stop
```

命令需要权限等级 2。玩法仍由 Reality 规则驱动；本次没有新增时间穿越或镜面里的另一场景渲染。现有 `PLAY_ITEM_ANIMATION` 动作/API 沿用上一轮接入。

## 验证

- 完整 build 成功；现有 JUnit 报告总计 647 项、零失败（未变更模块使用 Gradle 缓存）。
- 最终服务端 13/13 GameTests 通过，含副手动画桥接与状态保存。
- 真实 MC 客户端独立测试界面渲染 310 帧；GUI、第一/第三人称左右手共五种上下文均有开合/启动骨骼运动。
- 对五种上下文分别检查球体在展开、收起、启动期间的持续运动，15 组均通过。
- Blockbench 记录 97 帧联合动画预览；相邻 96 组画面均不同。
- 未完成真实玩家进入世界后的副手构图和多人同步体验验收。展示图/GIF 是 Blockbench 视口录制；Minecraft 对照图来自实际物品渲染器的测试界面。

## 后续编辑

直接编辑 `.bbmodel`，保留运行时动画名称和相应骨骼名称。外形和透明贴图需要一起修改；镜面轮廓不是靠普通立方体边界裁切。

旧的 `build-timepiece.cjs` / `build-timepiece-gecko.cjs` 不应再用于生成正式资源，已设置覆盖保护。`timepiece-v3-plan.cjs` 是初始构建记录，不会替代 Blockbench 最终工程。
