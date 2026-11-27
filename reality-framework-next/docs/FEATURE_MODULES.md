# 功能模块与依赖边界

增改功能的工作流程与验证命令见 [开发指引](../CONTRIBUTING.md)，后续模块/公共入口变化同步维护本页。

Java 的 `creator` 业务代码和网页源码均按功能分区。功能模块是源码与接口边界，最终仍交付一个 `reality framework.jar`；不增加玩家需要安装的模组数量。

## 两个维度

- 平台层：`core` 是纯领域模型，`common` 是存储、编译与运行服务，`versions/neoforge-1.21.1` 负责游戏接入，`compat/neoforge-1.21.1` 负责其他 Mod 的适配，`script-worker` 是隔离的 JavaScript 进程。
- 功能层：每个平台内按业务分包；网页对应 `creator-ui-prototype/features/`。版本相关代码不进入 core/common，第三方适配不混入领域模型。

### 跨功能维护入口

| 修改内容 | 负责实现 |
| --- | --- |
| 物品、生物、方块按玩家条件求值 | core 的 `creator/content/ResolutionInputs` 冻结本次实际读取的值。各自的解析缓存持有键、计数和淘汰策略。物品手持和落地仍分别求值。 |
| 触发图、连续触发与计时存档 | `CanvasEventProgram` 调用 `CanvasEventGraphValidation` 和 `CanvasSequenceValidation`。common 的 `CanvasTriggerCodecs` 负责计时字段的精确整数读取和旧默认值。 |
| 内容指纹和保存 | `common/resource/ContentHash` 提供字节、UTF-8 文本和文件 SHA-256。`CreatorJson.canonical` 只排序对象字段，保留数组顺序。各业务继续决定参与散列的内容。`SafeFileWriter.retryAccessDenied` 供需要处理临时文件占用的保存路径调用。 |
| 建筑捕获、卡片选择与窥视 | 平台 `BuildingSceneService` 核对权限、维度、修订并提交，`BuildingCaptureTask` 按 tick 暂存扫描结果，`BuildingCardSelection` 描述每位玩家的优先级和排除区域。Sodium 反射入口在 compat 的 `SodiumPeekBindings`。 |
| 服务端事件与客户端编辑草稿 | 放置、破坏和掉落从 `NeoForgeRuleLifecycleManager.activeRules()` 读取已发布规则。客户端两类草稿由 `ClientDraftCache` 一次发布快照，保留各自的规则查询接口。 |
| 网络注册 | 从 `network/RealityPayloadRegistration` 开始。建筑协商在 `BuildingPayloadRegistration`，编辑器和规则消息在 `EditorPayloadRegistration`，调用顺序由总入口维护。 |
| 网页画板 | 连通分组和拓扑顺序在 `workspace/board-components.cjs`，服务端对应 `ExternalBoardComponents`。两端按连线、挂载和同组对象确定归属，选中单条规则时只构建该组；服务端仍校验整张画板。跨画板复制、重建归属和计时引用在 `workspace/board-clipboard.cjs`。玩家匹配和状态显示校验分别在 `player/player-identity.cjs` 和 `effects/status-presentation.cjs`。 |

## 功能目录

下表的 Java 路径相对各层的 `com/reality/<层>/creator/`，前端路径相对 `features/`。

| 功能 | Java 功能包 | 网页目录 | 主要职责 |
| --- | --- | --- | --- |
| 对象与内容 | `content` | `content` | 物品、方块、生物定义与实例、内容库、应用与撤销 |
| 建筑 | `building`、common 的 `building/cache` | `building` | 建筑快照、编辑、保存、切换与缓存。画板复制录制内容由 `BuildingCardCopy` 按存储切片完成，网页局部剪贴板由 `building-model.cjs` 生成。 |
| 玩家 | `player` | `player` | 身份、皮肤、背包、行为、显示及玩家规则生命周期 |
| 视听 | `media` | `media` | 图片、音频、视频、动画、BGM、语音与屏幕效果 |
| 效果 | `effect` | `effects` | 效果选择、目标解析、数值/属性/状态的事务执行与恢复 |
| 触发 | `trigger` | `triggers` | 事件、组合、定时、次数、延迟、随机与进度 |
| 数值 | common/platform 的 `variables` | `variables` | 数值目录、变更记录、数据库与游戏操作；core 通用数值类型仍在 `variable` |
| 规则 | `rule` | `workspace`、`conditions`、`world` | 规则索引、发布、启停、流程、条件与世界设置 |
| 脚本 | `script` | `scripts` | 脚本描述、生命周期与调用；执行器独立在 `script-worker` |
| 外观素材 | core 的 `appearance`、common 的 `assets` | `assets` | 外观契约、模型/贴图数据、发布资产及容量校验 |
| 编辑器 | `editor`、common 的 `authoring` | `workspace` | 请求回执、草稿、备份、作者源到规则的转换及画板编排 |
| 图与格式 | core/common 的 `graph`、common 的 `schema` | 各功能的纯逻辑模块 | 图契约、共享字段读取、持久化与传输 JSON、版本兼容检查 |
| 游戏渲染 | platform 的 `creator/render`，已有 `client/render` | 外观预览入口 | 开发验证入口与现有游戏渲染实现；Sodium 等适配继续放 compat |

已有按职责分好的 `client`、`network`、`item`、`entity`、`holder` 等目录保留，避免仅为换名字重排成熟的平台实现。

## 共享入口

- `schema.CreatorJson.JSON`：唯一共享创作 Gson 配置。原字段顺序、适配器注册顺序和非法输入行为保留，读旧数据不依赖物品库实例。
- `assets.VisualAssetBudget`：统一物品、方块、生物、玩家外观引用的容量与一致性校验；不再由物品存储类充当全局校验工具。
- `assets.AssetPayloads`：有容量限制的素材编解码、规范化、哈希和不可变字节对象；不认识画板，也不读写文件。`prepareModel` 先编码，再同步校验模型用途，最后检查容量。
- `assets.AssetBundle`、`assets.AssetSlots`：素材引用、类别与模型/贴图槽位契约。`PreparedAsset` 只能经编解码器创建，字节仍防御性复制，不能伪造已经通过生成几何校验的标记。
- `path.SafePathAncestors`：各存储共用的祖先目录保护，保留原有检查时机、异常和路径限制。
- `graph.DraftFields`：作者源共用字段读取，避免访问草稿编译器的内部方法。
- `player.PlayerRuleRuntime`：规则协调器通过此入口启动、刷新、停止玩家规则。内部事件类保持原访问级别，调用顺序未变。
- common 的 `rule.ExternalRuleCatalog`：目录展示、归属与唯一身份查询；只读、不缓存、不启停。一个逻辑 ID 的事件、视图和行为部分一起返回，重名仍要求使用 ID。
- 平台 `rule.BoardRuleControls`：服务端线程上的画板整体启停，成员沿 `ExternalRulePublication.attachBoardIds` 从保存状态派生；校验状态 revision，调用 `ContentApplicationStore.putAll` / `ExternalRuleStore.setEnabled` 批量持久化，混合目录失败恢复原开关。新组件的运行状态从现有画板取得，不读取草稿 enabled。网页及测试区统一发送 boardId；既有按 ID 管理接口保留。
  旧内容可能带有显式 `boardId: null`。整板查询跳过空归属记录，保留该内容本身及其运行状态。回归须包含旧目录记录与新画板同时存在时的应用、生成、启停和重新应用。
- 平台的 `content.ContentDefinitionValidation`：物品/放置方块定义、生物数值引用与原生注册表校验。调用者提供数值定义查询，并继续负责游戏线程、权限、会话复核和提交。
- 平台的 `rule.RulePublicationValidation`、`rule.RuleAssetPublication`：分别处理规则发布前检查与同步素材预算/发布。均为包内协作者，不持有服务器会话；`ExternalRuleService` 继续负责异步任务、会话校验、事务及启停。
- 网页 `assets/appearance-model.cjs`：统一外观的纯迁移，保留卡片身份、挂载、空槽与继承；活跃加载登记在 `ui-modules.json`。`canvas-appearance-cards.js` 只负责外观 UI 与操作，`ExternalAppearanceModules` 在私有编译副本中展开语义。
- `ItemBlueprint.Capabilities.maxStackSize`：物品定义的可选堆叠配置，缺省仍为 64；作者层由 `ExternalFunctions` 编译，被动子卡无事件出口。`ItemBlueprint.baseText()` 供实际物品基础名称／说明使用，停用自定义能力后不把名称还原成画板标签。
- 平台 `item/blueprint/BlueprintStacks`：独立身份、可堆叠标记及数量设置，不截断旧数量。`BlueprintStackCodec` 仅扩展具有 Reality 身份的物品 count，沿用原生组件编解码；`BlueprintStackTransfer` 负责大数量菜单转移与分配的安全整数计算。容器、菜单、掉落物及客户端拖拽预览的窄范围 mixin 接入它们；实体／背包写入仍在游戏线程，编解码不查世界或全局内容库。
- `ExternalContentPreparation`、`EditorOperation/Transfers/Reply`、`CanvasEffectPlanner/Selection/Recipients/Transaction` 分别承担内容准备、通信及效果执行，调用关系见 [创作与执行链](AUTHORING_PIPELINE.md)。

`authoring` 是有意保留的跨功能编排层：一次画板编译本来就可能涉及对象、外观、触发、玩家和效果。`ExternalAssetCompiler.prepare` 只选择画板引用并编排素材准备，返回 `AssetBundle`；素材存储、解码与传输直接使用 `assets` 契约，不再反向依赖作者编译器。功能包仍属于现有 Gradle 层级，不是独立装卸的子项目。`CanvasEventProgramCodec` 继续识别延迟任务记录，避免破坏既有存储兼容。

## 构建检查

`gradlew build` 和平台模块的 `check` 都执行 `verifyFeatureModules`：

1. Java 包名必须与路径一致，原 creator 根不能重新堆实现；功能包必须在明确清单中，无重复类型。
2. core/common/worker 不反向依赖游戏平台；core 不依赖 common/Gson/脚本引擎。
3. schema、graph、assets（含其子包）不反向依赖作者编排、内容存储和编辑器；禁止恢复旧的全局 JSON、素材预算或路径校验借用方式。
4. 玩家生命周期跨包调用经过 `PlayerRuleRuntime`。
5. 网页活跃模块必须在 `ui-modules.json` 中且文件存在，不重复、不漏装、不残留根目录旧副本。构建输入覆盖 `features/**`，功能文件变化会重新执行 UI 测试。

工具自身含正例及错误包名、旧入口、平台依赖、漏清单、重复旧实现等负例。原架构检查和发布 JAR 检查继续保留。


## 维护与注释

目录表用于找入口，不表示每个层都具有同名包。以表中说明和源码 package 声明为准；不要为补齐表格创建空模块。

源码注释应解释业务原因、线程归属、输入所有权、失效条件和恢复顺序。公开入口说明调用方还必须完成的校验；局部注释放在容易误改的分支前。不逐行翻译语法，不将某次测试结果写成永久保证。

本次关键注释分布：公共 authoring、效果事务、应用与草稿存储、建筑缓存编译、事件求值、平台建筑与物品、客户端光照／刷新／媒体以及网页请求与画板身份。其行为仍以实现和对应测试为准。

历史迁移与拆分证据由 [CHANGELOG](../CHANGELOG.md) 链接，不在本页重复测试数量和安装状态。

## 建筑采集与代码入口

- 创作室导入进度由 `BuildingCaptureTask` 按世界网格的 16×16×16 切片计数。网页状态栏透传服务端回执，使用 `scan.completedSections`、`scan.totalSections` 的切片口径。逐格保护检查只在整片扫描结束后推进进度，裁剪边缘算一片。回执保留原有方块计数字段供已有调用方读取。

- common `building/BuildingCaptureBuffer` 是服务器单线程采集游标与暂存入口。平台 `BuildingWorldCaptureReader` 在每轮导入时读取已加载区块，均匀切片直接暂存一个状态，混合切片按选区边界读取原生调色板；有独立坐标规则、原生功能方块映射及特殊区块读取行为时保留逐格检查。已记录的完整切片在补录时跳过。密集采集结果在后台由 `BuildingPreparedSlice` 直接按切片局部顺序编码。调用方负责读取原世界、保护过滤、revision 检查和最后发布。`finish` 只生成不可变 Recording，不执行游戏写入或保存。
- 普通区块的录入由平台 `BuildingWorldCaptureReader` 读取原生 `PalettedContainer`。平台访问转换仅开放本版本的调色板数据读取。完整且无排除位置的混合切片保存自己的紧凑索引副本和本地状态表。common 的 `BuildingPackedCapture` 处理原生 y/z/x 顺序与 RF 的坐标顺序。裁剪选区只读取所选的局部索引，全局调色板先通过 Minecraft 转为局部状态表。含独立坐标规则、原生功能数据映射或自定义区块读取的切片沿用逐坐标校验。[原生切片录入验证](../../deliverables/building-native-section-import-20261125/STATUS.md)
- 完成游戏内导入后，`BuildingSceneStore.prepareAfterImport` 标记待保存的版本。平台 `BuildingImportPresets` 将天空光索引和方块光分帧写入同一个 PAK。`BuildingLocalLight` 按已编码的完整切片推导方块光，客户端用已放置的切片及邻域校验。可选传输走 `BuildingBlockPresetPayload`。[大型建筑导入与验证](../../deliverables/building-large-import-presets-20261124/STATUS.md)
- `BuildingCellMap` 的紧凑合并按片校验坐标和范围，保持显式空气、缺失格、原始基准与写时复制。平台 `BuildingSceneService.CaptureTask` 保留所有扫描完成后一次提交，并对所有玩家的扫描暂存统一计量。
- common `BuildingDecodedCache` 只管理已准备切片的解压索引，压缩内容和坐标／palette元数据仍归不可变Slice。弱所有者与LRU防止关闭目录被缓存持有；并发读者可完成已取得数组，淘汰不丢编辑。平台 `BuildingMemoryConfig` 注册服务端 `reality-building-server.toml`，`buildingDecodedCacheMemoryMiB` 默认128 MiB、范围16～1024，全服共用；Service启动／tick设置预算，停止清空。新保存切片也转为可重解压表示，磁盘提交失败仍可重试。`Slice.localCells` 每片只获取一次数组，`ProjectionSlice.prepared` 直接查坐标摘要。配置与计量边界见[存储说明](BUILDING_STORAGE_AND_PLAY.md#解压缓存与内存预算)。
- `ProjectionSlice.localCells` 对可信完整均匀片直接填充结果；`BuildingProjectionCells.singleLayer` 证明同一底层切片及其自身空气覆盖后，只展开一次并按y行裁剪边缘。覆盖完整时 `Slice.localCells(section, missing)` 在展开时补空气，普通缺失坐标仍为null；不把未知/其他层的数据当空气。不同层和未支持的Map继续原合成/visitor，返回数组归调用方。对照和边界证据见[投影加速](../../deliverables/building-projection-speed-20261117/STATUS.md)。

## 高级代码卡

- 服务端入口 `ExternalJavaScriptRuntime` 负责捕获事件中的角色和数值，校验快照并在游戏线程提交效果。`JavaScriptWorldSession` 按世界管理脚本进程、启动、关闭、待完成请求及诊断，首次需要代码时才通过 compat 的 `KubeJsRuntime` 取得可选的 KubeJS／Rhino 引擎。
- `ScriptActionEffects` 将脚本结果翻译成画板效果。画板流程沿用捕获的角色和数值映射，全局规则只允许其原有的目标范围。两种入口共享转向、药水和数值效果的构造。触发玩家转向仍使用 `actor.setRotation(yaw, pitch)`。
- 高级代码卡的使用接口集中在 [JavaScript README](javascript/README.md)。网页 `features/scripts/script-engine.cjs.access` 仅在明确选用代码时将首行声明转为已有权限结构，后端仍沿 `ExternalJavaScriptCompiler` 与独立 worker 校验；不授予任意 Java／世界访问。

## 建筑容器独立库存

- common `BuildingScene.Config/Phase.inventoryMode`、网页 `features/building` 决定每卡共享／独立模式；复制、导入和旧数据默认值保持一致。
- 平台 `building/BuildingCardInventories` 管理按卡数据、作者基准、菜单会话和恢复。`BuildingSceneService.inventoryOwner` 只解析最高可见卡；`BuildingPlaySnapshots` 在独立恢复中跳过物理容器，调用独立仓库。
- `compat/SophisticatedBuildingInventoryCompat` 使用公开提供器和菜单API；`SophisticatedInventoryMessageMixin/OpenMixin` 补齐原生自定义消息的会话检查。可选客户端 `network/creator/BuildingInventoryPayload` 仅传菜单所需身份，不广播整个库存。客户端缓存随世界断开清理。
- `BuildingInventoryGameTests` 是带官方可选依赖的原生回归；`BuildingInventoryClientSmoke` 为隔离图形客户端自动验收，均不进入发布JAR。验证和边界见[建筑容器说明](BUILDING_STORAGE_AND_PLAY.md#容器数据共享与本卡独立)。

## 建筑外部编辑与 Axiom

### 建筑显示工作流

- 大批切片先由服务端核对当前玩家的建筑优先级、覆盖范围及世界中的功能方块。最高层拥有完整切片并带有已保存的 PAK 来源时，`BuildingCacheServer.useBulk` 可直接发送内容引用。稀疏来源只有在整片缺省值明确为空气时才携带补空气指令。`ClientBuildingCache.prepare` 在客户端工作线程校验哈希、解码、补齐和解析方块状态。边界缺口、依赖原世界的恢复和交互仍走权威路径。
- 客户端入服后通过可选通道通告当前服务器及存档范围内的磁盘缓存摘要。服务端仅对已经获准的目标切片使用摘要，命中时省略正文。实际读取失败会按原有权限和带宽预算补取。`BuildingAdmissionPayload` 记录客户端有空间时的接收进度，`BuildingProgressPayload` 继续确认实际应用完成，期间保留修复所需的序号。原协议客户端沿用原同步路径。

- 2026-11-15 撤回了保存整区亮度的 `prepared-light` 方案和当时的 `runtime-parallel-light` 候选。当前切片索引由 `BuildingDarkSkyPresets` 保存，区域计算见下文 `SpatialBuildingLight`。[当时的运行对照](../../deliverables/runtime-parallel-light-20261115/STATUS.md)


- 派生数据通过 common `BuildingPreparedExtras` 接入 `BuildingHybridStorage.preparePending`。先提交 MCA，原有 IO 执行器再生成并校验不可变 PAK。新编辑和关闭会取消过时的准备工作。此前使用 `BuildingPreparedLighting` 保存整区数据的隔离试验已归档。[历史测量](../../deliverables/building-hybrid-integration-20261114/auto-pak-light-20261115/STATUS.md)

- 显示方向和建筑优先级沿 `BuildingPendingSet` → 客户端应用 → `BlockVisualRefreshService` 刷新派发生效。四种方向使用同一生命周期，不复制四套光照引擎；高卡优先是调度优先，不是阻止低卡及邻域工作直到整张高卡显示完毕。
- `BuildingUpdateOrder.compareApplication` 组织准备及客户端写入：从下到上在同32格高度带内连续向上处理同列；近远模式在同32格距离带内连续向下处理同列，兼顾移动中的距离前沿与局部光照连续性；从上到下保留精细高度前沿。模型派发统一使用精细的 `compare`。建筑层和显式编辑优先于空间顺序。`BuildingScheduleMotion` 只在服务端主线程跟踪未完成的近／远队列，每20tick至多检查一次，移动满16格才触发重排；高低方向不增加移动重排。
- 近／远方向的服务端全量重排和客户端应用按本次观察位置预计算 `BuildingUpdateOrder.ApplicationKey`，减少比较期间重复开方和层级查询，不跨位置缓存排序键。上下方向保留便宜的直接高度比较，避免实测无收益的临时键分配。模型候选复用本轮已经计算的距离，四方向的排序、相同距离决胜规则与覆盖语义不变。
- `BuildingNearFirstWindow` 是平台内准备／刷新共用的近处发现入口：仅在已有队列中探测观察者所在片周围7×7×7个坐标，按层级和空间顺序选至多32片。服务端将这些成员并入原有准备窗口，保留旧前沿首片，窗口总长不增加；不会因玩家移动而扫描全建筑。128片以内的客户端小队列直接检查已有成员，不额外探测邻域。此入口只查成员，绝不加载区块、复制方块、启动新世界任务或突破原预算。
- `RefreshPriorityIndex` 为活跃任务维护按建筑层分组的全局高度／距离前沿。高度索引随成员直接更新；距离焦点按16格量化，每次查询至多迁移512成员，旧索引继续工作，运动合并到下一次迁移，不反复重启。128项刷新检查窗口包含最老任务、方向前沿和至少32项全局轮转机会，从近到远使用上面的近处发现入口跨过距离索引迁移空档；未协商方向的旧路径仍使用3×3×3邻域。不会扩大模型／光照预算。本次工作流与四方向回归见[近处优先记录](../../deliverables/building-near-workflow-20261117/STATUS.md)，早期对照见[省电模式记录](../../deliverables/building-four-orders-power-save-20261114/STATUS.md)。
- `client/render/block/BuildingLightChecks` 只记录原生波次涉及的切片和输入次数，不复制方块检查集合，不改变原生减光/增光顺序。仅在客户端主线程建筑应用内登记。`NativeVisualLightEngineMixin` 在完整波次边界转交切片集合；两种光照层和下一波独立持有 `ClientLightScheduler` 的就绪引用，发布后释放，换世界清空。普通输入继续进入同一原生队列，不能被建筑更新饿死。
- 隔离测试入口 `OuterGodBenchmarkSmoke` 以 `StructureFirstLight` 收集本轮结构产生的光照输入，在结构完成后交回原生引擎。该入口可按整座或按水平区域交付；运行环境、完成条件、稳定亮度对照与默认行为见[外神结构与光照时序试验](../../deliverables/building-structure-first-20261118/STATUS.md)。
- 同一飞行测试可通过 `BuildingLightCadenceTrial` 对照多核区域光照的提交时机。`RF_LIGHT_CADENCE` 仅在隔离客户端读取。结构完成取服务端传输结束、客户端应用完毕且结构采样相符的时点。方块光和天空光继续使用相同的工作线程与原版亮度对照。[测试分组与逐帧结果](../../deliverables/building-light-cadence-20261120/STATUS.md)
- 建筑与光照产生的模型刷新继续在客户端 tick 交给渲染器。近处候选在同一视点复用几何顺序，每次调度重查队列成员和优先级。
- 普通客户端采用“放置时安装已确认的预设，随后计算剩余光照”。`BuildingRefreshBatch` 接收每位玩家已有的建筑发送批次边界，`SpatialBuildingLight` 同时检查本地落块、原生回补和未交接的应用任务。方块光、天空光与接缝复算沿用区域工作线程。断线或换世界时释放旧任务。服务器短暂停发和单帧队列为空不会提前结束一个尚在发送的批次。
- 天空光使用建筑卡自带的恒暗索引。`ClientBlockLightPresets` 根据已落地的完整静态方块切片及周围 26 片核实发光条件。可证明亮度均匀时首次访问即可安装，复杂光场成功求解后按坐标与 27 片输入缓存，最多 4,096 个数组。输入变化或缺失时交回实时计算。外部方块光 PAK 仍供隔离对照使用。[默认客户端的验证](../../deliverables/building-presets-first-client-20261120/STATUS.md)
- 隔离外神测试中的 `OuterGodRuntimeLightSmoke` 使用本次变化集合，分批捕获当前输入、并行计算并与原生结果逐格比对。`OuterGodLightProbeSmoke` 独立保存和读取光照样本。两种测试通过不同入口启动，均未写入普通游戏的光照引擎。[运行方式](render-telemetry-runner.md#外神切换的独立光照试验)
- 按切片并行过滤原生传播方向的候选已归档于 [32 片同包实测](../../deliverables/building-section-light-20261119/STATUS.md)。比较这类改动时，固定结构线程与建筑片数，分别量出输入捕获、工作线程计算与交回、原生增减传播和最终可见的耗时。
- `BlockVisualRefreshService` 对自己或相邻切片尚未发布光照的非空气模型，最多等待8个客户端tick；没有完成也会给画面进展。原生最终光照通知再次进入同一合并/优先队列，不能用超时跳过最终刷新。空气清旧网格、初次构建后的最后一次失效、卸载与连接生命周期保持。
- 兼容能力由 `compat/sodium/SodiumMainWorld.supportsBuildingWorkflow` 集中判断，目前仅覆盖已审查的0.8.13+mc1.21.1。`deferredRebuild` 只识别已构建且当前不可见的切片：原生登记pending标记，真正构建仍由Sodium可见遍历安排。它与空气快登记共用每轮 128 项的候选窗口，沿用 Sodium 的可见模型调度。未知能力继续原路径。
- 正式默认接入上述交接；`-Tuning workflow` / `-Workflow` 保留为隔离诊断入口。被撤回的按显示方向拆分物理光照方案只在历史证据中，不接入默认。各方式允许性能差异，单次测试不能保证耗时相同。验证及负向指标见[工作流记录](../../deliverables/building-workflow-20261113/STATUS.md)。

### 零散修改与密集切换

- 生产入口为 `BuildingSceneStorage` → `BuildingHybridStorage`（格式4），通过平台 `BuildingMcaDeltas` 使用原生 RegionFile LZ4。`BuildingPreparedSlice`/`storage/BuildingPreparedPak` 保存预处理快照，完整覆盖的不可变切片可由 `ProjectionSlice.prepared` → `BuildingLayerCompiler`/`BuildingBulkSection` 直接复用；复杂或部分覆盖沿原合成。旧 `BuildingSceneDisk` 保留格式2/3读取与迁移。目录仍在既有IO线程完整验证后接管，当前不是完全惰性加载。
- `BuildingSceneStore.Entry.playing` 是游玩增量；`BuildingPlayChanges` 负责制作重基与指定卡恢复。平台 `BuildingPlaySnapshots` 保存原生容器／画／展示框恢复基准、按已加载列执行；`BuildingPlayExplosions` 处理有玩家来源的结构爆炸与原世界保护。网页 `interactionMode` 与作者单独编辑分开，恢复请求走现有版本／权限／提交入口。生命周期、共享库存、未加载列、恢复及DirectStorage边界见[建筑存储与游玩恢复](BUILDING_STORAGE_AND_PLAY.md)。
- `storage/BuildingFileReader` 默认普通IO，`WindowsDirectStorageReader` 是显式启用的Windows系统内存读取后端；官方DLL不内嵌。读取故障重读整批，取消不回退。没有Oodle或D3D12到OpenGL的GPU解压接入。

- 存储布局验证入口为平台测试 `BuildingStorageLayoutProbeTest` 与 `tools/measure-building-storage.ps1`，仅显式设置隔离fixture和新输出目录才运行。默认Layout测RegionFile读写；`-Mode Hybrid -SourceDirectory <已通过Layout的storage目录>`复用验证数据，比较同LZ4的索引PAK＋MCA、MCA＋MCA及预合成MCA，覆盖0/1/10/25/50%修改列。原生容器、合并写入及关闭后读回证据见[存储试验](../../deliverables/building-storage-layout-20261114/STATUS.md)；私有payload不是原版Chunk NBT，测试不进入正式JAR、不改变生产`BuildingSceneDisk`。Axiom继续通过RF编辑接口提交，不直接拥有RF存储文件。
- `-Mode Prepared`选择`BuildingPreparedStorageProbeTest`，同一隔离数据调用实际`BuildingSceneDisk.expand`、`BuildingLayerCompiler`和`BuildingCacheBlob`验证从源数据到可用缓存的链条；PAK预编译基准＋MCA增量对比全MCA未预处理NBT，并加同预处理MCA控制组。测试桥接保持生产类可见性，容器工具只有测试作用域协作入口；不把此离线数据准备计时当游戏启动/渲染计时。

- 旧格式建筑存档读取位于 `common/creator/building/BuildingSceneDisk`：draft／published 完整 Manifest Snapshot 相等时复用一次验证后的不可变 Recording；原始坐标包含性按已验证切片判断，稀疏片仍核对实际键。已验证v3的完整单调色板切片由 `BuildingCellMap.uniformSection` 紧凑表示，第一次真实编辑仅展开该片；Map查询／迭代和持久化格式保持。`common/path/SafePathAncestors` 对现存规范路径用一次 `toRealPath` 证明未重定向，缺失／重定向／失败回到原逐祖先校验，不跨调用缓存路径信任。启动测量与恢复证据见[启动优化记录](../../deliverables/startup-loading-20261114/STATUS.md)。
- `BuildingSceneStore.loadAsync` 在该存储已有的单 IO 线程读取并验证完整目录；`Loading.poll` 不等待，只有完成后才转交存储所有权。`Loading.close` 丢弃未接管结果、协作中断读取，不保存空目录、不等待旧 IO。`ExternalEditorService` 启动调用平台 `BuildingSceneService.startAsync`，服务端 tick 接管并自动应用玩家当时的条件；加载期间显示原始世界，建筑请求返回未就绪，不能编辑或覆盖尚未读出的快照。Sent/Load 记录继续保留，卸载、退出、换维度按既有生命周期清理；功能方块按已加载列在主线程协调，最多32列并检查2ms软预算，不强制加载远处区块。同步 `start` 仅供现有隔离回归重启；协议、存档、后台读取失败时的原件保护保持。见[后台加载记录](../../deliverables/startup-stage2-20261114/STATUS.md)。
- `BuildingSliceReadAhead` 由 `BuildingSceneDisk.readCells` 持有：大清单用两个低优先级线程预读，最多8份待取文本，每份最多256Ki字符；小清单和超大文件沿原流式路径。线程仅返回经过原路径检查的文本，解析、坐标校验及目录发布仍归存储IO线程；按清单顺序取得结果和异常，已验证引用不重复读取。关闭时由读取线程取消并等待其短期工作线程结束，服务端取消句柄不等待。128格及以上的稀疏磁盘切片由 `BuildingCellMap.sparseSection` 保留局部短索引，-1是未记录坐标，与显式空气不同；原始坐标包含性使用精确位图，首次真实编辑只展开该片。没有新增磁盘格式或跨会话路径信任缓存。实物结果、失败测试修正及剩余小文件瓶颈见[读取流水线记录](../../deliverables/startup-read-pipeline-20261114/STATUS.md)。
- 完整多状态及至少128格的稀疏切片读取复用调色板及短索引的不可变表示；稀疏索引的-1表示未覆盖，必须与显式空气区分。迭代、精确位置掩码、方块类型摘要都只包含实际成员，首次编辑回到既有桶式写时复制，其他切片继续共享；少于128格的稀疏片保留更小的原桶表示。原始坐标包含性用同片精确位图核对，缺失一格仍拒绝读取。持久化和legacy格式保持。
- `BuildingSliceReadAhead` 是存储读取线程的有界助手：大于等于64个引用的清单临时使用两个低优先级文件读取线程，待消费窗口8项、每份文本最多256Ki字符，超出回原流式读取。工作线程只验证路径并读文本；解析、坐标验证和目录接管仍由原存储IO线程按清单顺序完成。失败不按并行完成次序冒出；退出中断预读，等待线程退出发生在存储工作线程，服务器主线程不等待。源文件的每次路径校验保留，没有跨操作路径信任缓存。入口、收益、限制见[读取流水线记录](../../deliverables/startup-read-pipeline-20261114/STATUS.md)。

- `common/diagnostics/BuildingFlowTrace` 提供仅外神隔离测试可开启的逐切片JFR边界；`tools/BuildingFlowSummary.java`、`summarize-building-flow.py`、`BuildingFlowWaitStacks.java` 分别导出事件、关联等待与窗口占用、核对等待期间的主线程执行栈。普通启动关闭，不修改网络或存储格式。入口和指标限制见 [测量工具](render-telemetry-runner.md#逐切片等待与主线程阻塞)；证据见 [阻塞归因](../../deliverables/building-critical-path-20261112/STATUS.md)。

- `BuildingCacheServer` 的建筑编码执行器使用64项共享排队容量，对齐每玩家64项准备上限；活动世界的快照和提交前复核仍在服务器主线程，后台仅计算不可变快照。完成结果仍按会话、代际、当前任务及视图版本复核，断线/停止沿原取消入口。服务器在同一 tick 轮流派发每名玩家的就绪批次。每批检查至多 128 片，有实质进展就接下一批。已因回执或编码受阻的同一片到下一 tick 才再查。发送不按每玩家或全服毫秒数截断，字节与接收容量仍按会话核对。[外神往返实测](../../deliverables/building-dispatch-20261118/STATUS.md)编码并行度按设备可用逻辑处理器、队列长度和服务端 tick 耗时调节。原固定单线程版本的对照见 [准备流水线记录](../../deliverables/building-light-lookup-20261112/STATUS.md)。
- 未收到客户端方向偏好时，大规模切换（待改坐标>=100万）回到 `BuildingPendingSet.Order.SKY_FRONTIER`：水平48格内先按列自上而下，外部先完成较高层，再按水平距离与列顺序；小修改使用原距离顺序。已收到方向偏好的客户端使用上文四方向工作流。显式编辑始终优先，不更改覆盖范围/归属、切片内容或原生光照算法。`BuildingTransferTuning` 的其他试验档位仅在外神隔离测试启动参数下生效。
- `BuildingProgressPayload` 是可选完成通道，由网络线程将合法会话与已发送范围内的累计水位合并到 `BuildingProgressMailbox`；游戏主线程消费后释放接收窗口并ACK，不逐包投递游戏任务。客户端 `CacheProgressReceipt` 合并最新进度并有限退避重发；普通下载、清理和修复沿原准入，旧端沿READY。会话销毁释放邮箱，任何未完成USE/未确认FALLBACK仍拦住完成水位。
- 服务端 `observedColumns` 返回方法独占HashSet的只读包装，不共享可变watching集合、不做二次SetN复制。客户端 `NativeVisualLightEngineMixin` 仅为ClientChunkCache实例计量 `LIGHT_PROPAGATION`，集成服实例保持原调用；诊断指标区分结构提交、检查入队与原生传播，累计嵌套耗时不相加。
- `compat/sodium/SodiumMainWorld.visibility` 只读获取已审查版本Sodium的实际帧可见性，未知/不兼容与隐藏明确区分。外神画面测试等待实际可见网格、生成/上传和原生光照完成，并另外保留隐藏待更新计数；测试类不进入发布JAR。
- `BlockVisualRefreshService` 在同一128项检查窗口和同一刷新时间预算内，先发送普通配额，再补发已加载、当前原生切片全空气且首轮网格已完成的通知。空目标仍交给原渲染器移除旧非空网格；首轮网格尚未完成的任务不丢弃，世界卸载和失效合并保持。首轮网格完成后，在选择任务前恢复可见优先，仍发送最后一次失效通知。普通复杂模型的数量配额不扩大；`fastAirNotifications` 单独统计空片补发。

- `client/buildingcache/CachePersistenceReceipt` 随 `ClientBuildingCache.Warm` 保存已验证读取或成功原子落盘的本地回执，绑定实际 `BuildingDiskCache` 对象、内容 hash 和是否带高度索引。短期 offers/settled/tagged 淘汰不撤销它；IO 工作线程在真正写入前复核，新内容与索引升级仍走 `BuildingDiskCache.put`。回执不是世界状态或权限证明，不能跳过正常磁盘读取的内容校验；批准清理后撤销，连接清空或 Warm 淘汰后释放，每项保守计入 256 字节共享内存预算。回归与实物结果见 [缓存持久化记录](../../deliverables/building-persistence-20261112/STATUS.md)。

- `common/building/cache/BuildingSliceHeights` 为完整切片保存四种高度谓词的 16×16 局部顶端索引。数据不含世界位置、玩家身份或权限；内容 SHA256 与已解析调色板的谓词签名共同限定复用，损坏、旧版或谓词改变则从已验证 blob 重建。`BuildingDiskCache.readEntry/put(..., index)` 使用可识别的本地 RFD1 封装，将原 blob 和摘要在同一个 `.rfc` 中原子写入，避免额外小文件；旧裸 blob 可读，网络内容及其 SHA256 不变。旧客户端不认识新本地封装时会按已有流程重新下载；建筑卡正式存档格式不变，服务器批准清理仍删除同一 hash 文件和归属记录。
- `ClientHeightmapUpdates` 用弱关联登记实际已应用 section 的高度索引。移除顶端时先检索切片摘要并跳过空切片，未知或失效片最多逐格检查当前片内状态，找到结果后通过版本层 `BuildingHeightmapAccess` 写入原生高度存储。原生方块写入、整列包、卸载及换世界使相关索引失效；缓存未命中保留当前世界检查，不额外加载远处区块。索引约 1280 字节/完整缓存片，计入原共享解码预算；待存摘要也计入原 16 MiB 待写额度，弱关联不额外固定摘要、区块或世界。
- 结构 PAK 包含建筑切片与按卡保存的全黑天空光索引。读取旧文件或缺少索引时，结构照常加载，派生索引由原有保存流程补齐。[建筑存储与索引失效](BUILDING_STORAGE_AND_PLAY.md#建筑卡的全黑天空光切片)
- `ClientBuildingCache.finishRepeatedBeforeQueue` 在创建 USE/manifest 任务、解码或查询结构差异前检查当前世界的有效已应用哈希；只要没有旧写入未完成且目标 hash 相同，即完成累计水位登记，不占应用队列。已应用哈希最多保留 32768 项，仍在原生更新、卸载和世界变化时撤销。`ClientBuildingScenes.apply` 遇到仅覆盖归属改变的原生 light 包，也使旧证明失效。相同内容继续共用原有内容寻址文件；不能把“曾缓存过这个目标”当成“当前世界已应用”。`IndexDiagnostics` 区分摘要构建、磁盘恢复、查询命中及入队前重复跳过。见 [切片索引与跳过记录](../../deliverables/building-slice-index-20261112/STATUS.md)。
- 已应用哈希的私有 `AppliedHashes` 在客户端线程维护维度/区块列索引；原生整列包、卸载及 `INVALIDATE_COLUMN` 只删除该列成员。逐片失效、32768项访问顺序淘汰、断线/世界清空同步清理索引；索引不保留解码数据，不生成应用正确性的额外证明。修改入口限定为 `put/remove/clear`，不得绕过它们修改集合视图。记录见 [长帧修复](../../deliverables/light-frame-budget-20261113/STATUS.md)。
- 观察列查询的 `BuildingScene.Flow.entry` 直接选择原顺序的首个起点，不逐列创建全部起点列表；`BuildingCellMap.Slice.containsBox` 借用自身不可变坐标摘要，按x/z行核对包含两端的y区间，避免只为判断覆盖而生成空气投影和复制位图。投影内容、流程选择、未捕获坐标语义保持原有定义。`BuildingBulkSection.prepare` 沿用 `BuildingCacheBlob.palette()` 已去重结果，不再为4096格重复构建集合；编码字节与哈希算法不变。
- 高度图维护在原生计数及全部调色板都证明整列仅含原版空气时，直接将四图置为最低建造高度，不逐柱向下找顶端；未知或特殊模组空气保留原版扫描。该证明读取已加载客户端列，不加载远处区块。
- 完整且均匀的原版 air/cave_air/void_air 目标在共享应用预算内比较。反向从普通空气填入建筑时，客户端解码线程为完整目标准备方块差异和光照检查位图。应用时核对当前调色板里的每一种状态都是原版普通空气，并检查切片版本及原生修改。位图实际分配的容量纳入内存缓存预算。清空至少 64 格、填入至少 512 格时可尝试整片写入。把填入阈值也降到 64 格的试验在返回飞船时观察到边界余光，现仅供隔离测试。[放置与硬件对照](../../deliverables/building-placement-20261118/STATUS.md)
- `client/buildingcache/ClientHeightmapUpdates` 在密集原生调色板替换后更新高度图。每列首次完整校准四种原生高度图，后续仅对真实变化的 x/z 竖列调用原版 `Heightmap.update`，每种图每竖列至多一次；顶端移除由原版向下扫描最终调色板。原版整列包、卸载、世界/连接切换会清除校准记录；记录按真实 chunk 身份核对，弱引用最多 8192 列，淘汰只使下次重新校准。普通逐格写入继续由原版维护四图。光源、光照及模型刷新保持原路径，失败恢复仍完整重建。按需开启的 `HEIGHTMAP_UPDATE` / `SKY_SOURCE_UPDATE` 为 `STRUCTURE_APPLY` 内嵌计时，不能重复相加。
- `ClientBuildingCache.queueProgress` 的 READY 是累计完成水位。新的较高水位成功进入可靠队列后，才合并较低的待发/重试 READY，不再等待旧 READY 的 ACK；未完成 USE、未确认 FALLBACK 仍限制水位。迟到 ACK 按消息身份匹配，队列满保留旧重试，每 tick 检查完成水位，每秒 40 条控制限速保持。对应回归、外神模型测量与交付见 [高度图与进度优化记录](../../deliverables/building-heightmap-progress-20261112/STATUS.md)。

- `creator/building/BuildingBulkSection` 是批量切片的数据准备器。普通任务单片待改少于 512 格时沿既有逐格路径；整个待发任务不少于 32768 格时，单片不少于 64 格可进入批量路径，避免大型稀疏模型退回大量逐格处理。使用 128 片调度窗口、每名玩家最多 64 个后台准备任务，普通快照默认取消每 tick 数量限制；完整单一原版空气快照不占普通片数额度，仍共享网络字节及接收窗口限制。编码执行器在独立切片积压时扩容，所有玩家仍共享64项有界队列。客户端实际变化较少时仍由 `ClientSectionReplacement` 退回逐格写入。调度窗口可以跨不相邻区域，不扩大建筑卡授权范围。诊断启动参数 `reality.buildingBulkSendPerTick` 默认 0（数量无上限），正数指定片数；它不绕过其他预算。客户端现已改为共享配置控制结构处理入口；`reality.buildingApplySectionsPerTick` 仅在隔离外神试验中作为覆盖参数，-1跟随共享配置、0无数量限制。原 32/64 与无数量上限及硬件对照见 [本批记录](../../deliverables/building-uncapped-20261112/STATUS.md)。
- `BuildingCacheServer.useBulk` 复用已有有界编码执行器。原生调色板只在服务端线程复制；后台只读取快照与不可变投影。发送前复核视图 revision、功能方块/动态外观保护与未覆盖原生坐标的精确状态，准备失败回到原路径。离开覆盖时恢复原生状态，不写原始世界。
- `BuildingScene.ProjectionSlice.localCells` 返回调用者持有的 x/z/y 数组；隐式空气通过范围位图填充，避免生成每格世界坐标字符串。非内部不可变切片返回 null，调用方保留原 `visit` 语义；公共存储格式不变。
- 缓存请求保留原二进制结构，初次 READY 的 `bulk-window-v1` 标记协商批量窗口；后续同标记 READY 的 sequence 是已处理 USE 的累计水位。服务器未确认的普通批量 USE 最多 128，包含空气的总量最多 192；`BuildingCacheRequest.MAX_PENDING_USES` 描述既有客户端 256 项上限，保留 64 项给其他请求。客户端每 tick 在本 tick 结构应用后检查完成水位并沿现有限流/确认/重试流程发送；普通下载/清理/修复控制请求仍限制在每秒 40 次；双方支持上述独立 BuildingProgressPayload 时，完成水位走合并槽，不占该额度，旧端仍用 READY。未完成应用及未确认修复始终阻止水位越过。未协商的旧客户端继续原分发路径，旧服务器可按原 READY 行为确认并忽略水位。
- 冷 USE 可在现有 data 字段携带压缩内容，客户端仍校验 SHA256 和解码。内联数据与旧 offers 元数据分离，限制 256 项/16 MiB；普通 HAVE 回执保留 1024 项上限并让位于修复与进度消息。主线程结构应用和模型刷新沿既有时间预算，不因分发加速无上限堆积。
- 本次实施和实物验证状态见 [批量替换记录](../../deliverables/building-bulk-transfer-20261111/STATUS.md)。前台画面终点与后台数据终点分开报告。
- common 的 `ProjectionSlice.uniformCell(section)` 仅对内部不可变描述符证明完整覆盖的同一种状态；部分范围、混合状态与不匹配区段返回 null。区段归属通过已验证分组中的一个键判断，不在主线程生成整片位置摘要。`BuildingBulkSection.uniform` 区分建筑全覆盖和原生恢复；`BuildingCacheServer` 最多保留 128 种均匀编码，命中仍检查当前玩家视图、原生保护和发送预算，不缓存权限结论。
- `BuildingProjectionMap.difference` 可跳过最高层都证明完整覆盖、同状态且非 legacy 的切片；该层覆盖了下层全部像素与归属。退出覆盖和原生恢复不能借此跳过。客户端 `ClientBuildingScenes.cachedRange` 对完整 blob 本 tick 实际处理的连续区间批量更新归属，未访问区间保留原值；全量校验与普通 `setBlock` 回调保留。对应同档位测试与整列装载方向见 [32 片优化记录](../../deliverables/building-air-switch-20261111/STATUS.md)。
- 客户端将网络 blob 的校验与解码交给容量 32 的后台队列。已命中的本地 blob 由有序 IO 线程读取并校验，随后交给同一解码队列。队列满时，IO 线程可就地完成自己已经读取的条目。`BuildingTransferWorkers` 同时用于客户端解码和服务端编码。各从一个线程起步，每积压四项可以增加一个，单池上限为可用逻辑处理器数除以四并限制在 1 至 8。客户端依据自动分配开关及帧负载，服务器依据平滑 tick 用时；负载过高或队列清空并闲置约 20 tick 时退回一个。客户端的切片差异和静态光学判定使用同一快照，同一条带版本的回调返回。常规 `Block` 和 `AirBlock` 中形状和发光均为静态者可后台判定；其他方块在实际世界核查。光照传播与写入由原生引擎完成。可应用结果不等待可选缓存写入；待存压缩字节另设最多 8192 项/16 MiB 的队列，每 tick 最多提交 8 项，并给磁盘读取/清理留 4 个执行队列槽。超过总上限时保留热缓存，后续引用可重试；不限制磁盘总量。队列都检查连接代际，断线关闭并释放内存；所有实际世界应用仍在客户端线程。`StorageDiagnostics` 分别报告磁盘执行任务、待存数量/字节、完成、繁忙拒绝和失败计数，不是待应用方块数量。吞吐阶段计数、磁盘队列与实物终点见 [本轮记录](../../deliverables/building-throughput-20261111/STATUS.md)。
- `BuildingCacheBlob.palette()` 返回不可变调色板，`paletteIndex(local)` 为 1 起始索引、0 表示缺格，位序和存储字节不变。客户端 Warm 按调色板解析并保留少量状态引用，沿用 blob 的格子索引，不另存 4096 引用数组。`MemoryDiagnostics` 给出条目数、预算估算与引用部分估算，不等于整个游戏的常驻内存。`ClientRenderConfig.buildingCacheBytes()` 读取 `reality-render-client.toml` 的 `buildingCacheMemoryMiB`，默认 256 MiB、可设 16～1024 MiB，为全部切片共享的解码缓存预算，按需占用；不改变磁盘、原版区块、模型或显存预算。缩小配置时在客户端 tick 沿原 LRU 淘汰。见 [轻量通道与缓存记录](../../deliverables/building-light-lane-20261111/STATUS.md)。
- `network/creator/BuildingAirBatchPayload` 是可选 `air-batch-1` 通道；只有对端声明支持才将相同维度/内容哈希/覆盖归属的完整原版空气目标合并，每包最多 64 片，各片仍保留自己的 sequence 与失败恢复身份。普通协议、磁盘格式不变。新通道服务端最多 960 个未确认空气任务，客户端最多 1024 个；普通任务保留原上限，旧客户端仍用前述 192 总窗口。准备、原生保护、字节限流不放宽；同一发送调用内刷新批次，在普通包、原生失效和渲染结束标记之前发送，不跨 tick 保留旧视图。
- `ClientBuildingCache.receiveAirBatch` 和 `receiveReferences` 在创建应用任务之前检查会话、维度、顺序、未完成的旧写入、缓存身份与已加载的调色板。对完整且种类一致的原版空气，`cachedSectionIfChanged` 只更新需要改变的建筑归属。需要改块的切片进入正常队列，实际清除一片占用一份客户端替换额度。`AirDiagnostics` 区分实际清除、归属和入队前完成。[空气切离与移动帧时间](../../deliverables/building-air-cadence-20261118/STATUS.md)

### 外部编辑接入

- `compat/.../AxiomBuildingCompat` 只适配已核对的 Axiom 6.1.3 边界。本地主机的缓冲粘贴由 Axiom Dispatcher 直接提交，按服务端单人主机 UUID 识别并调用 Axiom `hasPermission`；其他玩家及单方块网络操作仍使用 `canUseAxiom`，不得依玩家名或客户端标志借用本地主机身份。
- Axiom 缓冲入口的第三参数为输出选区。非 null 时在返回前按非 EMPTY 请求坐标填充，沿用原接口在实际写入前登记坐标的语义。精确 MethodHandle 查询避免为此解析客户端渲染方法。排队编辑持有 section key 与 `PalettedContainer.copy()` 快照，输出选区可由调用方立即关闭。空输出选区、关闭后提交及源缓冲复用由真实 Axiom 原生回归覆盖，见 [本批记录](../../deliverables/axiom-live-paste-20261110/STATUS.md)。
- Axiom EditorUI 使用旁观者模式。`AxiomBuildingCompat.spectatorEditor` 核对适配版本、创作权限及 Axiom 的编辑器、旁观模式和批量建造权限，权限 API 元数据按类缓存。`BuildingSceneService.editingMode` 将该模式用于卡片选定、扫描、每 tick 的锁定保持及外部批次提交校验。普通放置入口仍按自身游戏模式处理。
- `BuildingExternalEdits` 沿既有分片准备、提交前校验、撤销队列与退出取消流程处理。当前建筑卡、维度、范围、玩家隔离及原始世界保护在各阶段继续校验。手动退出、权限撤回、切入生存模式、断线与换维度沿原生命周期释放编辑。
- `BuildingPlacementItemMixin` 在实际 `ItemStack.useOn` 的方块物品入口调用 `BuildingPlacement.useOn`，覆盖共享方块交互返回 PASS 后继续放置的路径。该入口复用玩家使用／放置权限及 `recording` 的身份、范围判断，再调用现有结构事务。原生交互已消费操作时继续由原生方块处理，失败校正当前观察者显示。模组专有非 BlockItem 放置入口按对应兼容模块处理。
- 显式 Axiom 粘贴按区块列准备。`BuildingEditChunks` 在服务端线程登记临时 FULL 区块票据，通过每 tick 的 `getChunkNow` 等待原生异步加载，全服最多同时等待两列，单列等待上限 600 tick。申请前检查范围、世界边界与建造权限，加载后重新检查身份及 revision，读取真实原始值后才准备修改。每列完成、失败、取消、断线及服务停止均释放票据。全部列完成后一次提交建筑快照。
- 失败批次仅保留分片画面校正，`busy` 和状态 `blocking` 允许立即退出及切换。有效批次按提交顺序运行，校正队列让位给新的有效操作。网页 `bExternalBusy` 读取此状态，`bCompleteRequest` 在读取失败或超时后继续现有状态轮询。对应验证见 [Axiom 远处粘贴与锁定修复](../../deliverables/axiom-unloaded-paste-20261110/STATUS.md)。
- `BuildingExternalEdits.tick` 在共享 8 ms 软预算内轮转处理可运行任务，等待区块的玩家让出本 tick。准备阶段按分片复用不可变 BlockState 对应的 Cell，等待期间检查会话／revision，加载完成后复核逐格权限。一次超过 4096 格的显式粘贴提交新投影快照，通过既有分片差分及组合缓存更新显示，原生应用阶段只处理新功能坐标及被修改的已有 backing。小批次保留精确逐格覆盖。投影刷新失败会使相关视图待重试，已提交的功能更新继续处理。测试与测量见 [粘贴吞吐修复](../../deliverables/axiom-paste-throughput-20261110/STATUS.md)。
- 网页 `building/studio-buildings.js` 的自动读取使用 `bRefreshRuntime` 更新工具栏和设置区操作按钮，保留画板、连线和输入框 DOM。`bActionPending` 区分后台读取与用户操作，用户在读取途中发出的操作沿现有 followup 队列执行。复制确认导致作者数据变化时才重绘相应画板内容，扫描／上传进度和失败仍显示。
- 建筑画板复用普通画板的 `rf-c-context`、`rf-c-toolbar`、`rf-c-layout` 样式，设置面板由 `rf-b-inspector` 承载。卡片新增走 `building-canvas.js` 的既有右键菜单。`reload` 从网页桥接进入 `BuildingSceneService.execute`，复用配置校验、范围初始化及 `recordLive`，仅对已应用建筑生效，并保留启停和个人锁定。

## 同画板多建筑结果

- `BuildingScene.Config.selectAll` 返回所有条件可达的末端建筑卡，按建筑卡 `Phase.priority` 降序、检查卡优先级降序、深度降序、ID 升序排列。沿同一路径已被后续建筑取代的前序卡不重复生效；旁支结果共同生效，空检查及未连接卡保持不生效。`select` 只用于明确的单卡编辑默认目标，不可用于正常游玩选卡。
- `BuildingSceneService.selections` 优先处理个人编辑或预览，再按实际覆盖该位置的建筑卡优先级合成。`Config.priority` 属于起始建筑，`Phase.priority` 属于后续建筑。一个结果沿旧快速路径；多个结果通过 `Recording.cardLookup/cardProjectionSlices` 仅声明各自范围和保存内容，起始建筑作为共享底层只合成一次。显式空气覆盖低层；非空白卡的未保存位置透出底层。`Selection.cardOnly` 参与投影缓存和增量更新身份。
- 检查器只有一个“建筑卡优先级”。新建的起始建筑和后续建筑都取 `Integer.MIN_VALUE`，检查卡默认 0。已有卡沿用保存的数值。当前选区与上次完整记录不同时，检查器提供恢复当时两角坐标的操作，使用后仍需应用。客户端替换、光照和网格刷新消费合成后的同一内容与排序。
- 网页 `activePhases` 显示所有生效结果，`activePhase` 保留给旧网页兼容。开启单独编辑模式后只锁定本人选中的一张，切换查看不录制；退出恢复多卡。选中卡片不改变游戏模式。
- 新可选 `building-layers-1` / `BuildingLayerPriorityPayload` 支持最多 64×33 层的有界排序提示；旧 `building-order-1` 通道保留，旧客户端超过第64层的提示并为同级，内容覆盖仍由服务端正确合成。正式建筑存档、内容包、内容 hash 和已有缓存清单格式不变；超过原清单层数仍走既有完整内容同步。
- 本次源码、测试和交付边界见 [多卡修复证据](../../deliverables/building-multi-card-20261113/STATUS.md)。

## 建筑范围与自然加载

- `BuildingScene.Recording.selectionLookup` 解析当前坐标，空白卡范围内未保存的格子为该卡的空气。`selectedCells`、`cardCells`、`visitSelected` 仍枚举已有存储坐标，用于保存、复制和既有调用方。
- `projectionSlices(phase, observedSections)` 为观察到的切片补充空气覆盖。组合时也包含 `storedSections` 中已有图层的切片，保证尚未观察到的重叠空白卡仍遵守优先级。`BuildingProjectionCells` 保存临时范围描述，禁止写入原始世界快照。相同存储切片和覆盖范围的描述可比较复用。`needsObservedColumn` 排除范围外及已完整保存的列，移动时仅新增需要覆盖的列。
- `BuildingCellMap.Slice.containsKey` 复用已有哈希桶查询。部分存储切片补空气时，每个坐标的成员检查直接定位桶，避免继承 `AbstractMap` 的逐项遍历。
- `BuildingProjectionCells` 复用不可变存储切片的位置位图计算范围重叠。所属切片不匹配和通用 Map 沿用逐项校验，修改后的存储切片重新建立派生汇总。
- `BuildingPendingSet.prioritizeChanges` 只将本观察者队列中已有的编辑切片提到前面。普通放置、破坏和 Axiom 大批提交共用此入口，新增观察列后的距离排序保留未完成编辑的优先级，完成、取消观察和清空时释放该标记。服务端共享发送预算按实际发送耗时扣除，投影重建完成后仍能推进发送。
- 客户端 `ClientBuildingCache.Warm` 在后台解码时派生完整切片的统一方块状态及覆盖归属位图。应用时若客户端实际调色板与目标状态精确一致，通过 `ClientBuildingScenes.cachedSection` 一次替换该切片的光照归属。部分覆盖、原生更新失效或已经开始逐格应用的任务继续使用既有应用入口。相同状态快捷路径的测量与验证见[早期实测](../../deliverables/axiom-paste-refresh-20261110/STATUS.md)。
- `ProjectionSlice.sparseChanges` 对空气默认域相同、原始存储与覆盖一致的空白卡比较有效保存坐标。两个非入口空白卡还要求入口层及范围相同。完整显式 `minecraft:air` 切片由既有类型汇总确认，其他空气状态按具体状态比较。范围变化、新增原始捕获或大型非空气例外继续使用完整切片差分。验证与吞吐记录见[空白切换修复](../../deliverables/building-switch-throughput-20261110/STATUS.md)。
- 编辑、查看、应用和 Reload 直接选择并保存卡片，不遍历空白范围，也不请求加载远处区块。`ChunkWatchEvent.Sent` 登记已观察列与待补发列，在该玩家的 tick Post 中统一刷新视图和入队，沿原缓存、光照和渐进刷新链路更新。同 tick 取消观察的列被排除，离线、换维度和服务停止释放待处理记录。显式“导入范围内建筑”继续分批读取真实世界，未加载区块会使整次导入失败，已有卡片保留。
- `ProjectionSlice.positionMask()` 提供可独立修改的 section-local 位图，位序为 `(x & 15) << 8 | (z & 15) << 4 | (y & 15)`。空白覆盖按矩形行设置位段，存储切片缓存派生位置位图。平台 `BuildingProjectionMap` 合并各层掩码，`BuildingPendingSet.addSectionMask` 复制新输入并沿已有复制后写入规则合并，使覆盖索引与队列消费保持隔离。大范围、部分边界及 32 视距事件测量见 [区块观察回归](../../deliverables/axiom-live-paste-20261110/watch-lag/SUMMARY.md)。
- `BuildingSceneService.refreshLoadedBackings` 在区块自然加载后按当前记录核对功能方块。`functionalCandidatesInColumn` 从该列的存储切片取候选，`BuildingNativeBackings.validateTypes` 可在远处区块未加载时校验已有功能数据类型冲突，实际安装仍校验已加载状态。异步应用提交时重新核对已加载候选，撤销／删除沿原所有权与库存恢复入口执行。上述入口由服务端主线程调用。

## 客户端建筑切片替换

- 双方协商 `building-source-files-1` 后，服务端通过 `BuildingBulkSection.authorizedInputs` 根据玩家视图、卡片优先级和实际区块筛选输入。`BuildingSectionInputs` 编解码矩形或逐状态的归属掩码。`BuildingReferenceBatchPayload` 批量发送坐标、顺序和哈希。客户端按文件重建或复用本地调色板。旧客户端沿原有协议接收区段。
- `BuildingDiskCache.readEntry` 在端点与世界各自的目录核对内容哈希。本地文件可同时保存已编译的结果，校验失败时按源文件重建。磁盘线程按序读写，独立解码线程准备不同的切片。归属标签与获准清理也在磁盘线程上。Windows 本地盘打开文件时检查重定向，其他支持的路径沿用 Java 读取。
- `Offer.current` 在玩家请求源文件和实际发出数据时分别检查其当前视图版本、所有者。收包与放置回执只推进传输。物品触发使用服务端实际事件物品，玩家和世界变量从服务端状态读取。
- `ClientSectionReplacement.Prepared.fromPalette` 将已解析的状态转换为原版坐标顺序，容器方块、稀疏切片依旧走各自的处理路径。支持 `owned-air-pipeline-v2` 的双方分别记录接收进度和放置完成进度，普通与空气窗口各自计数。断线、维度判定与原生修复使用同一会话。
- `BuildingUseHistory` 按会话保存修复所需的区段、序号和哈希。接收回执释放发送窗口，放置完成回执将相应序号加入有序的可淘汰集合。维护 4096 条历史记录时，直接取最旧的可淘汰项。尚待客户端确认的区段保留修复信息。
- `buildingRefreshSectionsPerTick` 决定客户端每 tick 可提交的建筑切片数，默认 16，可填写任意非负 int。实际清除方块与放置共用这个额度，0 允许消费全部就绪工作。旧配置中的 `buildingStructureApplyMillis` 由配置校正移除，用户的片数和其他设置保留。[16、32 片的切换与清除](../../deliverables/building-air-cadence-20261118/STATUS.md)

- `ClientRenderConfig.sections()` 是前台／后台共同的处理入口片数，保留旧键 `buildingRefreshSectionsPerTick`，0 表示取消数量上限。`ClientBuildingCache.applySectionsPerTick()` 在 tick 开始读取此值交给共享 `TickWorkBudget`，帧间续接不重领额度。`BlockVisualRefreshService.admittedBuilding` 标识已进入结构处理的结果及其光照／邻片刷新，它们不再领取第二道刷新片数额度；断线／卸载／消费清理，首次模型未完成时保留最终刷新。独立视觉规则仍使用同一配置值。旧后台键由 ModConfigSpec 校正移除，不覆盖用户主额度。刷新服务检查原生模型和光照是否就绪。`processTickScheduled` 按每轮 128 项连续派发就绪通知，数量额度耗尽或本轮没有进展时返回。原来的 `buildingRefreshDispatchMillis` 已移除。实测与限制见[本轮证据](../../deliverables/refresh-shared-budget-20261115/STATUS.md)。

- `creator/building/BuildingUpdateOrder` 定义建筑调度的四种空间顺序；`ClientRenderConfig.buildingOrder()` 对应 `reality-render-client.toml` 的 `buildingUpdateOrder`，默认 `TOP_DOWN`，另有 `NEAR_FIRST`、`FAR_FIRST`、`BOTTOM_UP`，配置界面显示中文。先按原有个人覆盖／画板优先级／ID形成的层顺序，再在同层按空间顺序处理；空间顺序不改变重叠内容；同画板多结果按下节的多卡契约合成。预算保持原配置。
- 可选协议 `building-order-1`：`BuildingOrderRequest` 只传枚举偏好，`BuildingScheduling` 按玩家连接保存单槽邮箱，服务端线程首次立即接收、后续最多每20tick更新。`BuildingPriorityPayload` 在对应内容前发送维度、代际和最多1024条区段层次提示，沿既有玩家／全局字节额度。旧端不支持此通道时保留原同步路径，原内容协议、hash和建筑存档不变。
- `BuildingSceneService` 在切换、自然观察列、缓存重发／回退、编辑校正后标记排序，服务端tick合并执行一次；`BuildingPendingSet` 的坐标位图仍可共享，调度优先级只属于当前观察者。原生恢复保留离开层的优先级，显式编辑优先。`ClientBuildingCache` 每tick至多对有界应用队列排序一次，保留已有Use、部分进度、版本校验与取消语义，排序时间记录在客户端应用耗时中。
- `client/refresh/ClientBuildingSchedule` 只保存最多65536项提示，按维度／代际校验，卸载按列清理，换世界和断线清理。`RefreshPriorityIndex` 仅索引活跃刷新队列，让后来到达的高层越过低层积压；每轮最多128个候选，保留久候任务名额与未完成首次网格检查。没有强制等整张卡全部结束的屏障；原生光照、Sodium编译上传的完成顺序可能交错。无建筑优先任务时仍使用其他显示刷新设置。定点、原生与大建筑移动验证见 [本批证据](../../deliverables/building-order-priority-20261113/STATUS.md)。
- `client/buildingcache/ClientSectionReplacement.Prepared` 在已有缓存解码／组合工作线程中，基于解析后的不可变方块状态准备完整调色板及原生编码。额外保留容量计入现有内存缓存预算。
- `ClientBuildingCache.tick` 持有现有 Use 的代际、版本和取消生命周期。目标完整覆盖、当前与目标均无方块实体并达到上述变化格数阈值时，调用 `ClientSectionReplacement.apply` 在客户端主线程通过 `PalettedContainer.read` 原位提交，保留切片和容器身份。部分覆盖、低于阈值的修改及原生变更污染的任务使用逐格路径。
- 完整的无方块实体切片在工作线程写成原版顺序的 4,096 格索引，同时统计各种方块状态出现的次数。客户端收到新内容时可并行生成多个独立切片；同一内容哈希复用一份不可变结果。提交时一次复制位数组，各区段独立持有可写存储与调色板。原生计数器按已知次数更新方块与流体；原生改块、其他来源的区块及逐格路径使用各自已有的计数方式。[单线程与六线程对照](../../deliverables/building-section-writers-20261118/STATUS.md)
- 每片提交后更新高度图、天空光源及变化位置的光照检查。`BlockVisualRefreshService.indexSectionReplacement` 重新登记该片视觉规则类型，周边刷新通过既有批次捕获和优先队列合并。旧调色板快照用于提交异常恢复。调用必须处于客户端世界及现有 section application 批次中。
- `ClientSectionReplacement.snapshot` 在所属线程捕获调色板：均匀切片新建独立单值容器，混合切片沿用原生深复制。MC 1.21.1 的 `SingleValuePalette.copy()` 返回自身，而原位 `read()` 会修改它；直接使用 `PalettedContainer.copy()` 会让旧状态/后台快照跟着替换变化，漏掉光照检查并破坏回滚。替换前旧值、异步差异输入和预备切片副本统一使用此入口。证据见 [光照与快照修复](../../deliverables/building-light-batching-20261112/STATUS.md)。
- `ClientLightScheduler` 记录每轮客户端光照的检查、降低、增加及发布耗时。运行时按原生顺序处理完这轮，再提交光照数组并通知模型刷新。建筑放置仍使用每 tick 设置的片数。实际游戏取消原来的 3／2／2.5 ms 时限。`buildingCacheSmoke` 单独注入 3／2 ms，以便在传播途中测试编辑与卸载。切换耗时与长帧代价见[32 片实测](../../deliverables/building-section-light-20261119/STATUS.md)。
- 光照活动波次跨帧保留检查迭代器，新的检查进入下一波。`ClientLightWorkQueue` 按先进先出处理，每页 64 KiB。已消费的页可以复用。每个队列空闲时最多保留 1 MiB。主世界光照引擎有四个队列，每个活跃的分区工作线程另用两个自己的队列。
- `SpatialBuildingLight` 从建筑实际放置接收光照检查。客户端继续放置其他区域的同时，`BuildingLightRegion` 合并同一区域的变化，`BuildingLightVolume` 在独立线程上用原生引擎计算方块光和天空光。任务读取完整高度与相邻列，所需区域互不相交时可以同时计算。客户端核对区块、光照层和期间发生的编辑，再发布结果并通知模型刷新。
- `ClientSectionDifference` 在已有的切片工作线程上比较原版静态方块的光学属性。自定义发光实现和动态形状在客户端提交时读取。`ClientHeightmapUpdates` 使用解码线程准备的四种列顶高度，仅在当前切片变空且旧顶位于其中时向下查找。区域任务捕获原版天光入口的压紧数组，后台按需展开。`BuildingLightSnapshots` 按字节核对相邻任务可共享的亮度快照，工作队列清空或会话切换后释放缓存。[移动往返、帧时间和分配记录](../../deliverables/building-main-thread-allocation-20261120/STATUS.md)
- `BlockVisualRefreshService` 复用相邻刷新的不可变坐标。`SectionRefreshOrder.forDispatch` 每批统一排序已就绪的建筑任务与常规刷新，再按现有常规名额选出本批次，保留四种方向、建筑优先级和防饥饿顺序。
- 当前切片变为空气时沿用原版光照层的分配和释放。区域任务从最终方块和天空入口求解，核对快照后发布。若工作线程确实遇到依赖现场的光学状态，`SpatialBuildingLight` 默认将目标按影响范围分开。只有包含这类状态的整列及其水平相邻八列中的目标交给 `BuildingLiveLightRepair` 在客户端主线程修正，其余目标连同独立邻域在后台继续求解。无法分开的区域沿用原有现场修正。两个分支共用原任务的切片占用，完成、失效和快速切回按原会话处理。该行为可用于预制或现场光照。[分列与原方式的移动 FPS、亮度对照](../../deliverables/building-fps-live-repair-20261120/STATUS.md) · [移动切入与返回的亮度核对](../../deliverables/building-light-correction-20261120/STATUS.md)
- 隔离试验用 `BlockLightShell` 在建筑的实际六个面向内标一层 16 格厚的实时方块光，包括棱和角。内部叠卡从自身占用区向外扩 16 格。实时标记优先于同一位置的预制方块光。标记可跨原版切片，稀疏形状及无法核对的几何交给现场计算。
- `BuildingBlockLightIndex` 的 RBL2 目录保存边界、每片可直装的位置和结构提交标识。选中建筑时，`BlockLightPakTrial` 读包并核对已放置的结构。`BlockLightMask` 在共用的原版数组内合并亮度。客户端可先安装已就位的位置，区域线程同时处理动态区域和天空光。实验通过隔离运行器启用。[固定几何、整卡 PAK 和移动切换的证据](../../deliverables/building-light-correction-20261120/STATUS.md)
- `BuildingDarkSkyPresets` 在结构 PAK 中按卡片存储全黑切片索引。`BuildingSceneService` 通过可选的 `BuildingSkyOrderPayload` 通知该观看者，并在后台合包完成后补发。`BuildingLightVolume` 在不可变的合成快照上调用 `PortableSkyReplay`，直接使用已核实的全黑亮度，其余区域在现有光照线程上计算。[全黑切片的独立核对、随机高优先级小卡和移动切换](../../deliverables/building-portable-dark-sky-20261120/STATUS.md)
- 面对加载中的边缘，`SpatialBuildingLight` 按目标列检查完整计算范围。`BuildingLightRegion.newNativeInputs` 跟踪已经交给原版的边缘编辑。新改动按输入列失效，整批切回仍交还原有检查并释放占用。[同坐标原版复算和整区亮度核对](../../deliverables/building-portable-dark-sky-20261120/STATUS.md#邻区未齐时的方块光修复)
- 对需要在真实世界读取模组状态的列，`BuildingLiveLightRepair` 将 SKY 和 BLOCK 分到两个可用帧计算，最后一起提交。等待期间只暂存一列，相关邻区变化、区块卸载或新任务覆盖都会让它重新核实。无天空光维度直接求方块光。[分帧后的移动帧时间](../../deliverables/building-portable-dark-sky-20261120/STATUS.md#现场修复分帧)
- `BuildingLightOptics` 在后台快照中找出少量依赖现场的方块，由客户端主线程读取其遮光和发光值，提交前复核。可准确表示的输入交给原有区域光照线程，依赖特殊形状或读数不一致的输入保留现场求解。邻区未齐时，`BuildingLightSeams` 会在建筑任务完成后复查已加载区块的交界，让原版补齐两类光照。[移动切换与亮度核对](../../deliverables/building-optical-inputs-20261120/STATUS.md)
- 客户端的 `TickWorkBudget` 记录当前 tick 已完成的切片。启用帧间应用时，`ClientBuildingCache` 按当前画面在游戏 tick 中的位置分批使用配置数量。同一帧重复进入共用已用数量，配置为 0 时可立即应用全部已就绪的切片。[外神与飞船的帧时对照](../../deliverables/building-optical-inputs-20261120/STATUS.md)
- 完整切片从普通空气替换为稀疏方块时，`ClientBuildingCache` 在实际切换时核对目标调色板。已有高度索引与方块的遮光判断一致时，`SparseSectionFill` 直接读取对应的列高。其余可独立算的切片由 `SectionWorkBatch` 将同一轮就绪的最多八片一起派给既有解码线程，轮末立即派发余数。渲染线程复核原位置后提交。方块实体、现场光学数据和相邻方向形状继续走各自的原生处理。整列中只有当前切片含普通方块时，`ClientHeightmapUpdates` 可由完整索引校准四张高度图。客户端渲染优先级表直接使用网络已有的切片坐标键。[外神往返、调度粒度和逐核实测](../../deliverables/building-runtime-workers-20261120/STATUS.md)
- `PreparedSkyLight` 在本 Mod 为建筑创建的独立光照引擎上按当前直射入口填充所需切片。屋檐和洞口继续按原版规则传播。`OuterGodSkyOnlyComparison` 单独记录入口扫描、直射填充、传播与发布，核对显式与隐式亮度。[天空光分项](../../deliverables/building-light-correction-20261120/STATUS.md#天空光独立计时)
- 天空光预制试验使用 `SkyLightPak` 保存原版计算出的整列亮度并按内容去重。`SkyLightGeometry` 核对当前列及相邻列的透光、形状、天光入口与非空切片。命中的列通过现有区域任务安装，未命中的列与其邻区继续走现场计算。`SkyLightPakTrial` 在切卡时按本机测量选择读包或现算，中途换卡、退出世界时使未完成的旧读取失效。[玻璃、侧窗、整卡读包及实机切换](../../deliverables/building-sky-pak-20261120/STATUS.md)
- `ClientBuildingCache.continueApplication` 在帧开始时继续提交世界修改，与同一客户端 tick 共用 `TickWorkBudget` 的剩余片数。暂停、断线或换世界会停止续接。JFR 客户端提交记录带有 `clientTick`、实际消耗的片数及其中的 `airClears`，可以按 tick 汇总，包括中间的帧回调。
- `ClientRenderConfig.sectionReplacement()` 对应 Mod 配置 `buildingSectionReplacement`，默认开启。整片提交保留原版切片和调色板容器的身份，客户端主线程统一更新计数、高度和通知。`SectionApplyDiagnostics` 记录成功整片次数、实际变化格数和提交耗时。
- `ClientSectionDifference` 比较主线程复制的调色板快照和不可变目标。使用已有解码队列并为内容解码保留四个槽。回调验证代际、世界、当前任务、进度和原版变更。稀疏路径只访问差异坐标，密集路径复用同一差异。匹配的空气切片更新归属，实际清除方块按片数调度。`STRUCTURE_DIFF` 独立记录后台与同步比较。
- 开发验证：`BuildingCacheClientSmoke` 的 `-PbuildingCacheWholeView` 检查 128 片全景上传后的实际帧，数据应用和完整画面分别计时。`OuterGodBenchmarkSmoke` / `tools/run-outer-god-benchmark.ps1` 在带标记的独立副本中调用真实 Axiom 粘贴与建筑卡 preview，保存命令、源码哈希、逐轮结果及截图；发布包排除这些工具类。`-MultiCards` 改用玩家条件触发两张实际亚空间卡，附加四种顺序和飞船优先级反转诊断；只改隔离副本的优先级，记录内容参考、变化格数、目标格采样和JFR顺序，入口与边界见 [测量工具](render-telemetry-runner.md#同画板多卡与刷新顺序)。原版世界状态、建筑卡存储、客户端数据与画面完成是不同验收点，不能用某一阶段的改善代替整体改善。见 [全景复核](../../deliverables/building-visible-switch-20261110/STATUS.md) 与 [外神实物测量](../../deliverables/outer-god-benchmark-20261110/STATUS.md)。
- 建筑移动切换的性能验收使用 `run-outer-god-benchmark.ps1 -MultiCards -Motion -MotionMode collision -Hardware`。每种刷新方向各记录切入和切回，帧、硬件、线程和服务端 tick 共享从请求到画面完成的时间窗口。相机实际位移、遮挡、前台占比及本次结果见[四方向移动对比](../../deliverables/building-four-directions-20261118/COMPARISON.md)。
- 实物工具 `-DataOnly` 的数据终点只等待目标应用与全量数据校验，不把未使用的后台下载计入替换耗时，也不输出画面结论；每轮另等存盘/缓存写入结束并记录时间。`-SwitchOnly` 保留副本中已粘贴的卡，测一次从另一卡切回；`-SwitchCycle` 保留模型，测切回、切离、再次切回。正常模式仍测粘贴、切离、切回及画面。预取实验已从生产路径撤回，源码和测量结果保留在对应证据目录。
- `NativeVisualLighting.process` 等原生光照传播及接收数组提交完成，再处理本次开始时已登记的个人视图修复位置。新到位置留给下次处理。光照包通过 `LightPacketSections` 合并 sky/block 及两种 empty 掩码，限定合法高度并扩展上下相邻切片；`ClientBuildingScenes.visitRepairs` 只重检这些高度的 3×3 列归属，输入位图不改。实际原生数组对照、峰值及尾部测量见 [光照分帧记录](../../deliverables/light-frame-budget-20261113/STATUS.md)。

## 条件周期与画板诊断

- core `trigger/CanvasConditionalInterval` 是条件从关闭到开启后的纯计时状态机；`CanvasConditionalClocks` 识别直接前置检查／范围的普通周期，按程序、参与者和目标隔离。注册表由一个实际对象及配置持有，游戏主线程每 tick `begin → sample → finish`；未观察到的目标取消，卸载、换持有人或重载不补发旧周期。
- 全局 `rule/ExternalRuleFlowRuntime` 对稳定数据库前缀复用 `CanvasConditionGates` 的变更订阅；动态前缀读取实际快照。物品、方块、生物、药剂沿各自既有自动入口使用同一计时器，不增加磁盘轮询。普通无条件来源仍用既有稀疏调度；来源功能卡及连续多触发步骤不重解释为这个独立条件周期。
- 网页 `triggers/conditional-clocks.cjs` 提供相同开始／取消计算，`canvas-conditional-clocks.js` 绑定模拟对象；预览不消耗到点输入，模拟事务提交才记入已消费 tick。它们在 `ui-modules.json` 登记。
- 网页 `workspace/graph-diagnostics.cjs` 从既有图校验生成独立组件内的问题和节点／连线定位；`canvas-diagnostics.js` 绘制卡片、子卡、流程及设置区提示。确定错误红色，可能冲突黄色；卡片只标问题节点及其折叠宿主，上游只标相关连线，无法定位的流程问题只保留文字提示。修复后重新计算，不把诊断标记写回作者图，不改变游戏校验。
- `player-rules.cjs` / `player-inventory.cjs` 的 `playerDisplayIssue`、`playerBehaviorIssue`、`playerInventoryIssue` 对单个连通组件返回 `{kind,message,a?,path?}` 或 `null`，保留检查卡身份；原 `*Error` 入口仍返回相同校验文字或 `null`，供发布与求值使用。

## 限时属性与清理入口

- core `creator/effect/TimedAttributeState`：不可变基础值／临时层计算，按来源和卡片身份刷新，独立到期；`CanvasNativeAttributes` 统一范围与动作校验。
- common `creator/schema/TimedAttributeSchema`：识别规则多入口、物品／放置方块／生物、实例和作者源中的限时能力；新格式拒绝伪装为旧格式。`CanvasEffectPlanner` 沿现有 `Holders.statusSource()` 传递来源。
- 平台 `holder/TimedNativeAttributes`：服务端主线程应用、实体 NBT、原生效果 tick 及玩家替换恢复；沿用 `NativeRuleStatuses.refresh` 的来源失效刷新，不新建全世界扫描。
- 平台 `holder/PlayerEffectReset`、`command/EffectResetCommands`：单目标清理／恢复与命令树；继承 `/reality` 现有权限。完整 reset 仅重置属性编辑器支持的原生基础属性及生命／饥饿度，不删除自定义数值定义或世界数据。
- 网页 `features/effects/native-statuses.cjs`：1.21.1 原版效果目录与瞬时分类，供面板和图校验共享；模块注册于 `ui-modules.json`。

## 玩家死亡拦截

玩家行为的「死亡」动作由 `PlayerBehaviorEvents.interceptDeath` 在服务端同步判定。命中禁止后取消原版死亡，生命归零时设为 1 点以阻止后续死亡计时。随后将 `death_intercepted` 和当事玩家交给画板，作者可自行连接回血、切换个人数值等效果。普通死亡使用 `die`。接线示例见[玩家死亡拦截](AUTHORING_PIPELINE.md#玩家死亡拦截)。

## 物品事件对玩家的效果

- common `authoring/ExternalTimedPlayerBehavior` 复用玩家计时行为解析；`ExternalItemPlayerEffects` 负责编译物品事件的背包与玩家显示输出。物品入口不再由网页 `player-rules.cjs` / `player-inventory.cjs` 误选成持续玩家规则。
- core `CanvasPlayerInventoryAction` 保存来源身份、卡片和既有背包方案；common `PlayerInventoryTarget` 通过 `CanvasEffectPlanner` 规划，传递可信 `RuleEffectSource`，与行为／显示一起参与现有事务。
- 平台 `PlayerInventoryEventSelection` 仅提交每名玩家最后选中的事件方案及代际，原 `PlayerInventoryRules` 在安全边界合并持续规则并切包。来源失效返回持续规则或原背包，不删除银行物品。
- `PlayerRuleRuntime.refreshContentEffects` 是内容启停／撤销时的服务端生命周期入口，刷新行为、显示来源并检查背包；内部事件存储不另建跨功能清理路径。
- `PlayerActions.canStartUse(player, stack, hand)` 在原生 `ItemStack.use` 之前校验本次动作。自定义物品由 `BlueprintItem.startUseAnimation` 按当前形态与手位只读分类，使用顺序与 `BlueprintItem.use` 保持一致；不得用空闲时的默认食用动画误判盾牌／书籍／饮品，也不得先建立会话再拦截。持续使用和完成阶段继续复核实时行为权限。
- `ItemPlayerEffectsSchema` 识别新增执行能力，物品库版本 52、定义快照版本 24 拒绝旧格式夹带新能力。原始作者草稿继续可编辑；修复前已应用版本须重新应用才获得新增输出。
- `ItemBlueprint.eventVisualAssets` 收集事件皮肤，参与目录预算、发送清单和实例素材授权；`ContentDefinitionValidation` 单独验证后续显示／交互所需数值，不能把它们变成吃东西时必需的目标。
- 网页 `media/canvas-media.js` 的 `cMediaTypeEditor` 在设置面板第一项独立渲染，按子卡 ID 编辑；参数折叠不控制类型选择。

## 范围与编辑上下文

范围相关入口在 core `trigger/CanvasRegion` 与网页 `conditions/conditions.cjs`。每条轴的两端都是整数时按完整方块格判断，任一端为非整数时按连续坐标判断。合并、交集、排除共用这一判定，范围事件继续复用 `CanvasRangeTransition`。

新建范围的维度由 `conditions/canvas-range.js` 经现有 `RFEditorRequests` 请求 `reality-current-context`。打包宿主校验来源后访问 `/api/context`，平台 `ExternalEditorClient` 在客户端线程读取当前维度，沿用创作权限与会话检查。该 GET 属于 `EditorOperation.CURRENT_CONTEXT` 本地只读操作。回执填入仍为空的同一范围，过期节点与手动填写受保护。草稿校验允许显式未完成范围的空维度，执行校验仍要求有效维度。

## 音效处理与声音类别

- core `media/AudioEffectTypes` 集中定义 27 类参数规格；`AudioEffectChain`、`AudioEffectSettings` 保存有界的纯参数。v1 保留旧 5 类／8 段，v2/v3 最多 16 段／2 个算法混响；v3 新增 `AudioImpulse` 与 `AudioAutomation`，最多 1 个卷积／3 个频谱阶段／64 个关键帧；`CanvasGameSoundEffect` 定义类别、语音方向和优先级。原版播放通道仅接受原生增益／低通／高通。无字段维持旧内容身份，空音效链为显式原音。
- common `media/AudioEffectProcessor`、`AudioPcmProcessor`、`PcmPitchShifter` 为每条流持有独立历史；v2 浮点串联后统一量化。`AudioBiquad`、`AudioDynamics`、`AudioSpatialEffects` 分别实现滤波、动态与延迟／混响；`media/dsp/` 包含 Apache 2.0 的 JSyn 适配与 MIT 的 Nayuki FFT／NARA-WPE 适配，只有算法，无合成器、设备和后台线程。处理器由所属音频线程串行调用。`GameSoundControlState` 按客户端、来源、通道、类别与语音方向选择租约，条件续期不抢相同优先级，到期／停用恢复。`schema/AudioEffectChainCodec`、`AudioEffectSettingsCodec` 严格读参数，`AudioEffectsSchema` 统一九类存储的能力版本检查。
- `authoring/ExternalAudioEffects` / `ExternalVoiceEffects` 编译参数；持续效果复用范围／条件与 `ExternalScreenEffects` 门控，游戏执行仍走现有媒体事务和来源生命周期。协议版本为 107，双方需更新；音效链内的 version=2/3 标识分代能力，不额外改变九类外层存储版本。
- 平台 `client/media/GameSoundCategories` 在声音线程识别原版分类和 Reality 音轨；`GameSoundFilter` 只管理 MC Channel，使用 OpenAL 上下文＋source 标识，避免串入独立语音设备。只有设置变化才重设原生过滤，不解码全部游戏音频。
- compat `SoundPhysicsFilterMixin` 适配 Sound Physics Remastered `1.21.1-1.5.1`，在其设置直达声过滤后合成最新贡献，不改辅助混响通道，不保存／复用它的可变滤波器句柄。撤销本 Mod 过滤时恢复其最新参数。其他版本未作此接口验收。
- compat `voice/VoiceAudioProcessor` 同时处理发言与收听；范围覆盖可选发言、收听或两者，与语音卡对应方向的处理叠加。两端历史独立；接收流还按说话者／通道独立；不改变收发许可、不强制开麦。
- 网页 `media/audio-effects.cjs` 统一预设、参数、类别和方向校验；`canvas-audio-effects.js` 提供导入／导出与编辑。`prfpset-import.cjs` 是独立纯数据 XML 检查／转换，`canvas-prfpset-import.js` 提供声道选择、参数补全、替代和报告；全部登记在 `ui-modules.json`。离线 CLI `tools/convert-prfpset.cjs` 复用同一转换器。JSON 是参数预设，不执行脚本，不加载 VST 或第三方二进制插件。精确兼容范围、开源出处与例子见 [音效预设](AUDIO_PRESETS.md)。

- 高级 DSP：`AudioSpectralStage` 统一 Hann WOLA 与固定延迟，`AudioSpectralVoice`、`AudioSpectralDenoise`、`AudioDereverb`、`AudioConvolution` 实现各处理器；`AudioAdvancedDynamics` 与 `AudioParameterTimeline` 实现动态与有界曲线。均为每流状态，音频线程串行调用。
- `AudioProcessedPcmStream` 只在有限媒体补偿延迟；`AudioPcmProcessor` 接收绝对播放偏移。`AudioPlaybackLevels` 由解码线程写 RMS 格、播放线程读取；`AudioMediaDynamics` 在播放线程执行末尾外部侧链，`AudioSidechainBus` 只交换有过期时间的本地电平。不要在预读时发布未来电平。
- `canvas-audio-advanced.js` 管理 IR 与关键帧，`audio-preprocess.cjs` 负责 WAV 校验／重采样和有限 WSOLA。`media-import.cjs` 写入实际变速后的素材时长；视频不变速。新增模块已登记 UI 清单。网络单动作和语音链 JSON 上限 128 KiB；大型原子媒体批次沿用 NeoForge 原生分包，不拆散同步组。


## 物品周围的玩家

- core `trigger/CanvasItemArea` 保存半径和全局／可视／建筑卡筛选，`ItemBlueprint.areas()` 按真实事件 ID 关联。common `authoring/ExternalItemAreas` 负责草稿编译。物品主流程的定时触发选择“物品周围的玩家”，前置检查读本物品数值，效果选择“目标玩家”。半径始终参与判断，每名玩家独立计时，离开后取消未完成周期。
- 平台 `item/blueprint/ItemAreaRuntime` 在服务器线程索引实际持有、掉落和标准 `Container` 方块实体的直接槽位。容器变更和自然区块加载驱动发现，每 tick 发现最多 512 槽，并在槽位间检查约 2 ms 预算。来源轮转在来源之间检查约 4 ms 预算，单次效果沿现有事务执行。发布代际变更、移除、换槽及停用后重新复核来源。
- `ItemAreaContext` 为本物品／世界和范围目标提供快照。全局模式允许原始世界箱子被建筑覆盖后继续生效；建筑卡模式使用 `BuildingSceneService.areaSelected` 的个人选卡和覆盖范围；可视模式还检查该玩家能看到该实际容器类型。
- `ItemAreaVisibility` 每 4 tick 向每玩家发送至多 128 个候选坐标，`client/media/ClientItemAreaView` 使用当前相机视锥回执。回执绑定玩家、代际和维度，未知、重复和过期来源被拒绝，移动中的旧位置失效。此处可视语义与隔墙发光一致，使用视锥及区块加载状态。协议 109，联机双方均须更新。
- 网页模块 `triggers/item-area.cjs` / `canvas-item-area.js` 已登记 `ui-modules.json`。离线测试区模拟全局半径及数值条件，可视与建筑关联需要游戏输入。
- 当前入口面向物品主流程，包括带放置子卡的物品。独立方块库生成载体的方块数值、嵌套物品容器和第三方私有库存需要后续适配。区块自然加载后参与发现。复杂事件组合、脚本和延迟须由现有事件入口配置，此范围入口接受独立周期及目标玩家效果。

## 屏幕动画

- 「视听卡 → 屏幕效果 · 滤镜」在独立客户端后处理链中调整已经渲染好的世界颜色。色调默认为白色，目标饱和度 0 为灰度、1 为原色、2 为增艳。强度在原画与目标颜色之间混合，支持原有数值映射、触发计时、续期和渐变。多个滤镜按加入顺序合成为一个颜色矩阵。动画、暗角和界面在其后绘制。资源重载、离开世界或渲染目标变化时释放或重建相关 GPU 资源。
- `WorldColorFilter` 和 `WorldColorFilterMixin` 接入 1.21.1 世界后处理结束到 HUD 开始之间。协议为 110，联机双方同时更新。已有暗角和图片效果沿用原有存档形状。[理智与恐惧配置示例](../../deliverables/screen-filter-20261125/使用说明.md)

- 动画是独立视听子卡。网页 `media/media-animation-import.cjs` 将 GIF、动态 WebP、APNG 或按文件名排序的 PNG 序列转换为现有 RFM1 无声音轨帧包。保留完整透明画布和留白，逐帧尺寸一致；原动画帧时长采样为固定 FPS。沿用 10 MiB、180 秒、最高 30 FPS、1280×720 及每帧 1 MiB 的素材预算。导入依赖浏览器 ImageDecoder，PNG 序列可走 createImageBitmap。
- core `media/CanvasAnimationLayout` 保存屏幕像素宽高、九种锚点和像素偏移。`ExternalMediaActions` 编译为带可选像素布局的媒体动作，`ClientMediaPlayback` 按实际窗口和 GUI 缩放换算。视频继续使用屏幕百分比。动画结束由播放完成、循环和规则通道控制。
- `schema/AnimationLayoutSchema` 为九类内容／作者源／实例存储识别新布局。旧内容的可选字段保持省略，旧动作的行为签名保持兼容。复用已有素材哈希、授权、下载、解码、上传 GPU 和播放清理入口。
- 本批验证记录见 [物品范围与动画](../../deliverables/item-area-animation-20261105/STATUS.md)。


## SceneEntry 场景演出

- 视听类型 `scene_entry` 为独立子卡，使用 `sceneAnimation` 与 `sceneMode`，填写 `shot/发布名称` 或 `clip/片段目录`。`ExternalMediaActions` 编译为 `CanvasMediaAction.scene`，动作限播放及停止本来源。沿用目标玩家与黑名单入口。
- `compat/neoforge-1.21.1/.../sceneentry/SceneEntryMediaBridge` 按用户提供的 SceneEntry v1 接口读取可选 API，校验在线身份、服务器线程及客户端 `sceneentry:animation_v1` 频道。适配类和会话状态位于 compat，无新增编译依赖。
- `SceneEntryMediaRuntime` 在 `PlayerMediaEvents` 已提交 outbox 的 tick 末发送。每次播放生成 UUID，`SceneEntrySessions` 按玩家保存当前来源与播放 UUID。发送失败保留旧归属，同次 UUID 重复请求被合并；新播放替换旧镜头。来源停用、撤销、代际失效和服务停止发送对应停止请求，断线释放记录。
- SceneEntry v1 播放结果由客户端反馈给玩家，桥接返回值只表示请求已下发。每名玩家同一时刻一个日常镜头。动画及 BBS Film 由地图包预装到每个客户端，使用 SceneEntry 的 Esc 退出操作。当前接口没有目录枚举、资源分发、完成回执、循环或禁止 Esc 参数。
- `AnimationLayoutSchema` 同时识别本批像素动画与场景演出，使用本批新增的存储版本门禁。验证及交付记录见 [SceneEntry 接入](../../deliverables/scene-entry-media-20261106/STATUS.md)。

## 实物选取快捷键

- F8 通过 `RealityKeyMappings.BIND_HELD_KEY` 调用 `ExternalEditorClient.openNative("held")`。权杖右键空气后点“打开外部编辑器”走 `ExternalEditorClient.open()`，进入世界草稿。权杖对方块的选取仍由 `NativeObjectBindings` 在服务端验证。每次从游戏打开编辑器都重新确定本次目标。
- `canvas-native-binding.js` 将带 `itemLocator` 的手持选取交给 `canvas-instance.js`。`ExternalItemInstanceEditor` 在服务端复核玩家、槽位、数量和当前实物，`NativeItemBoard` 提供初始外观。应用只修改所选物品或整叠的 RF 规则。旧的纯身份回执仍能重读。
- 精妙背包识别使用自身库存 UUID；已有适配版本范围不变。可选 placement mixin 只保持已绑定实例的移动身份。未知Mod双形态不声称已适配。
- 用户只要求撤销“原生公共背包”，未撤销快捷键。该公共开关、shared写操作、建筑库存例外、缓存排除和历史位置保护均不恢复；旧绑定记录内相应字段被忽略。建筑独立/共享规则照常执行，选取不改变库存归属。
- `canvas-instance.js` 将手持实例和世界草稿分别保存。实例编辑时可以从左栏浏览世界内容库、数值数据库，再返回手中这件。窥视的数值选项来自世界数据库，应用时只把引用的定义带入实例。[游戏及网页回归](../../deliverables/f8-held-editor-20261119/STATUS.md)

## 窥视与按观看者隐藏

- 物品或方块对象连接“效果卡 → 窥视”。`ExternalPeekCompiler` 在发布副本上将窗口绑定到该对象，沿用已有窗口的数值覆盖、模型部件和素材校验。原画板继续保存为效果卡。
- `BuildingSceneService.PeekView` 单独选择观看条件下的建筑层，`PeekBuildingCache` 将差异限定在该窗口。`PublishedMeshPeek` 与 `PeekApertures` 负责手上或已放置物体的透光面。已绑定的怀表在表盖打开时使用表盘。
- “效果卡 → 实体隐藏”单独定义目标和能看见目标的观看者。目标可按当前目标、游戏名／UUID 或玩家数值选择。`ExternalPlayerViewCompiler` 编译“随条件”显示以及卡内观看者条件。`PlayerDisplayEvents` 处理玩家规则的计时和永久触发。`PlayerViewTracker` 按观看者、目标逐对求值。
- 客户端依据同一判定处理该玩家的模型及原版移动、进食等可归属的声音和粒子。`PlayerFeedbackOrigin` 在服务端标明产生声音或粒子的玩家，`ClientPlayerViewRenderer` 校验维度、实体 ID 和 UUID。同位置的其他玩家可以正常发出声音和粒子。

## NPC 行动与交互

- `EntityAttitudeHooks` 按玩家判定敌对、中立、友善。中立读取最近实际伤害者。驻守和巡逻由 `NpcRouteGoal` 保存每只生物的驻点与下一路点；战斗通过原生目标调度打断路线。
- `ExternalNpcInteractions` 编译对话、选项、交易和玩家／世界数值条件。`NpcInteractionRuntime` 在接收实际右键后发送玩家专属聊天选项。选择时再次校验距离、视线、选中的生物状态和数值条件。交易先核对付款和可用背包空间，再一次提交改动。
