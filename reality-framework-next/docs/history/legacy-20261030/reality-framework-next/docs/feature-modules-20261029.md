# 功能模块与依赖边界

增改功能的工作流程与验证命令见 [开发指引](../CONTRIBUTING.md)，后续模块/公共入口变化同步维护本页。

本轮把原先平铺在 `creator` 包的业务实现拆到功能包，同时拆分网页源码。功能模块是源码与接口边界，最终仍交付一个 `reality framework.jar`；不增加玩家需要安装的模组数量。

## 两个维度

- 平台层：`core` 是纯领域模型，`common` 是存储、编译与运行服务，`versions/neoforge-1.21.1` 负责游戏接入，`compat/neoforge-1.21.1` 负责其他 Mod 的适配，`script-worker` 是隔离的 JavaScript 进程。
- 功能层：每个平台内按业务分包；网页对应 `creator-ui-prototype/features/`。版本相关代码不进入 core/common，第三方适配不混入领域模型。

## 功能目录

下表的 Java 路径相对各层的 `com/reality/<层>/creator/`，前端路径相对 `features/`。

| 功能 | Java 功能包 | 网页目录 | 主要职责 |
| --- | --- | --- | --- |
| 对象与内容 | `content` | `content` | 物品、方块、生物定义与实例、内容库、应用与撤销 |
| 建筑 | `building`、common 的 `building/cache` | `building` | 建筑快照、编辑、保存、切换与缓存 |
| 玩家 | `player` | `player` | 身份、皮肤、背包、行为、显示及玩家规则生命周期 |
| 视听 | `media` | `media` | 图片、音频、视频、BGM、语音与屏幕效果 |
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
- 平台的 `content.ContentDefinitionValidation`：物品/放置方块定义、生物数值引用与原生注册表校验。调用者提供数值定义查询，并继续负责游戏线程、权限、会话复核和提交。
- 平台的 `rule.RulePublicationValidation`、`rule.RuleAssetPublication`：分别处理规则发布前检查与同步素材预算/发布。均为包内协作者，不持有服务器会话；`ExternalRuleService` 继续负责异步任务、会话校验、事务及启停。
- 网页 `assets/appearance-model.cjs`：统一外观的纯迁移，保留卡片身份、挂载、空槽与继承；活跃加载登记在 `ui-modules.json`。`canvas-appearance-cards.js` 只负责外观 UI 与操作，`ExternalAppearanceModules` 在私有编译副本中展开语义。
- `ItemBlueprint.Capabilities.maxStackSize`：物品定义的可选堆叠配置，缺省仍为 64；作者层由 `ExternalFunctions` 编译，被动子卡无事件出口。`ItemBlueprint.baseText()` 供实际物品基础名称／说明使用，停用自定义能力后不把名称还原成画板标签。
- 平台 `item/blueprint/BlueprintStacks`：独立身份、可堆叠标记及数量设置，不截断旧数量。`BlueprintStackCodec` 仅扩展具有 Reality 身份的物品 count，沿用原生组件编解码；`BlueprintStackTransfer` 负责大数量菜单转移与分配的安全整数计算。容器、菜单、掉落物及客户端拖拽预览的窄范围 mixin 接入它们；实体／背包写入仍在游戏线程，编解码不查世界或全局内容库。
- 上轮的 `ExternalContentPreparation`、`EditorOperation/Transfers/Reply`、`CanvasEffectPlanner/Selection/Recipients/Transaction` 保留，并迁入对应功能包。

`authoring` 是有意保留的跨功能编排层：一次画板编译本来就可能涉及对象、材质、触发、玩家和效果。`ExternalAssetCompiler.prepare` 只选择画板引用并编排素材准备，返回 `AssetBundle`；素材存储、解码与传输直接使用 `assets` 契约，不再反向依赖作者编译器。功能包仍属于现有 Gradle 层级，不是独立装卸的子项目。`CanvasEventProgramCodec` 继续识别延迟任务记录，避免破坏既有存储兼容。

## 构建检查

`gradlew build` 和平台模块的 `check` 都执行 `verifyFeatureModules`：

1. Java 包名必须与路径一致，原 creator 根不能重新堆实现；功能包必须在明确清单中，无重复类型。
2. core/common/worker 不反向依赖游戏平台；core 不依赖 common/Gson/脚本引擎。
3. schema、graph、assets（含其子包）不反向依赖作者编排、内容存储和编辑器；禁止恢复旧的全局 JSON、素材预算或路径校验借用方式。
4. 玩家生命周期跨包调用经过 `PlayerRuleRuntime`。
5. 网页活跃模块必须在 `ui-modules.json` 中且文件存在，不重复、不漏装、不残留根目录旧副本。构建输入覆盖 `features/**`，功能文件变化会重新执行 UI 测试。

工具自身含正例及错误包名、旧入口、平台依赖、漏清单、重复旧实现等负例。原架构检查和发布 JAR 检查继续保留。

## 迁移与验证

本轮改动前的实体文件、哈希、Java/UI 路径映射及验证记录在 `../../deliverables/feature-modules-20261029/`。`final-java-moves.json` 为最终路径映射；`migration-audit.json` 与 `production-body-review.diff` 区分纯迁移和需人工复核的提取/委托。

新增共享 JSON 回归使用改动前文件提取的固定构建器作对照，对成功结果、序列化文本、具体异常类型和原因链分别比较。路径测试验证检查不写入文件以及拒绝目录重定向。原有用例不放宽断言，不为测试把生产内部存储钩子公开。

最终执行结果、跳过项、包内模块/网页哈希和安装状态以本轮 `STATUS.md` 为准。构建与隔离网页测试不等于已经运行多人游戏、做视觉验收或证明 FPS 提升。本轮主要改善职责和可维护性，没有承诺渲染性能收益。

后续职责拆分的源码备份、旧编解码器对照、完整回归与交付记录在 `../../deliverables/service-boundaries-20261029/`。保持输入校验与具体异常、模型编码/用途检查/预算的顺序；未重写建筑、渲染、协议或存储格式。该轮未改网页交互，浏览器交互验证沿用前一轮证据，是否重跑脚本以该轮记录为准。
