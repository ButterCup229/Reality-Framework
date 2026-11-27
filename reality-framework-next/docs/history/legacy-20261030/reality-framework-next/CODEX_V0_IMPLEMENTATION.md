# V0 实施与交接：数值归属、工作台、数值卡片

2026-09-20。实施根 `reality-framework-next`，基于保留的 R4 副本。**这是重建第一批，不能作为全部重建验收通过。**

## 用户追加确认及实际实现

允许设置“什么情况下给予玩家数值”。本批实际实现：事件 → 条件 → 首次给予；已有数值不覆盖。区分已拥有、尚未拥有、值为 0。用户用 tag 作类比，不是要求复制其命令、存储或 UI。

卡片的玩家目标目前是本次事件的执行玩家；手动给予可选在线玩家。任意目标选择器、区域触发、数值改变触发仍待后续，不把六种事件说成所有触发均完成。

已实现范围：

- PLAYER / ITEM / BLOCK / ENTITY / WORLD 分区。旧定义为 LEGACY，界面称“旧版待分类”，不按名称推断归属。错误分区不能写入对应目标。
- 上下限分别可选，新建默认不启用。允许负数、大的有限小数；不按原版玩法范围限制。整数采用现有 64 位表示能力，越界明确拒绝；工作台拒绝 NaN / 无穷大，旧领域接口保留 NaN 回退默认值兼容。
- 数值库的中文名称、自动内部 ID、归属筛选、名称搜索、初始值、上下限、说明。定义不等于给予。
- 可给在线玩家、全局世界、自己的不可堆叠主手物品给予初始值；已有值不重置，修改已有值单独操作。自动给当前全体和未来加入玩家的设置持久保存。
- 数值详情显示新版卡片使用位置，**尚未统计旧规则 / 模板引用**。
- O、editor、studio 和工具全局 / studio 入口切到新版全屏工作台。表单滚动、卡片拖动、画布平移缩放、端口连线、断线 / 删卡、未保存离开确认、服务端保存回执、基本冲突保护。
- 数值比较、已拥有、尚未拥有、全部 / 任意、首次给予玩家、增加 / 减少、设置已有值。各卡片独立选来源，单图可同时读写玩家 / 世界 / 本次物品 / 目标生物。
- 已接完成使用、吃完、喝完、玩家造成伤害、玩家击杀、玩家加入六种事件。可按原版物品 / 生物类型过滤，通过列表搜索选择，不需手写 ID。
- 条件读本图开始时快照；效果依赖按拓扑顺序，同级按卡片创建顺序。拖动位置和连线列表顺序不影响执行。首次给予后连加减卡可在一次计划内执行。
- 先预检整图写入再执行，缺少必要效果目标时不写一半；运行错误尝试恢复旧值及“未拥有”状态。**不是跨文件崩溃安全数据库事务**，回滚失败会记录 suppressed exception。

## 修改位置与原因

以下 core、common、adapter 分别指各自 `src/main/java/com/reality/core`、`.../common`、`versions/neoforge-1.21.1/src/main/java/com/reality/neoforge`。

| 位置 | 原因与边界 |
| --- | --- |
| core `variable/VariableDomain`、`VariableDefinition` | 分区必须是服务端约束；自选上下限不等同机器存储容量 |
| core `creator/CardGraph` | 有限容量、无环、引用 / 分区校验、确定性顺序、条件给予 |
| common `creator/CardGraphEngine` | 多目标快照与写入预检；缺失不当 0；给予幂等；失败恢复 |
| core `holder/VariableHolder`、`SimpleVariableHolder` | `removeExplicit` 区分“取消拥有”和“重置默认值”，用于给予回滚 |
| common `creator/CreatorWorkspaceStore` | 有版本的目录、修订号冲突、磁盘先于内存、损坏不清空 |
| common `editor/variable/JsonVariableDefinitionStorage` | 定义格式 1 → 2；旧数据不猜类型；首次修改前留 `.v1-backup` |
| common `playerstate/PlayerVariableState`、`holder/DefinitionConstrainedVariableHolder` | 目标类型校验，避免物品 / 世界数值混入玩家 |
| adapter `creator/CreatorWorkbenchService` | 权限、保存、给予、查询、事件执行、最近记录，服务端停止时释放实例 |
| adapter `network/creator/*Payload` | 有界请求 / 回执；单次正文上限 24000 UTF-8 字节，大图明确提示拆分 |
| adapter `client/ui/workbench/CreatorWorkbenchScreen` | 编辑草稿、连接画布、服务器确认，不以本地点击当保存成功 |
| adapter `network/NeoForgeNetworkHandler`、`storage/NeoForgePlayerStateManager`、`holder/NeoForgePlayerVariableHolder` | 新玩家变量仅显式拥有时同步；查询 / 移除 / 持久状态保持一致 |
| adapter `context/EvaluationContextHelper`、`collision/ServerCollisionValidator`、`item/reality/NeoForgeRealityItemService`、`client/render/item/ClientRealityItemVisualService` | 旧循环不能把所有定义当玩家值；缺失的新数值不注入默认值 |
| adapter `event/NeoForgeEventBridge` | 适配层统一交新版图和旧引擎；使用以实际完成事件接入 |
| adapter `client/ui/hud/RealityHudOverlay` | 工作台不叠旧 HUD；不显示非玩家 / 未拥有的新值；无上限不显示 Double.MAX_VALUE |
| `gradle.properties` 和定义 codec | 协议 3 → 4；新增字段不能让旧端误解 |

## 数据与迁移

- 新图 / 自动名单：`world/reality/data/creator-workspace.json`，格式 1。
- 数值库：`world/reality/data/variable-definitions.json`，格式 2；旧格式读为 LEGACY，首次修改前备份为 `variable-definitions.json.v1-backup`。
- 玩家运行值沿用每玩家文件；世界值沿用 `world_variables.json`；物品沿用 DataComponents 的 `reality:variables`。
- 客户端仅当前页面快照，不保存权威世界数据。新工作台请求 / 回执只向管理员提供。
- 同一变量 ID 不允许原地换分区；新图拒绝 LEGACY，不默默归类。完整迁移向导未实现。
- 图使用修订号，定义比较编辑前内容；冲突不静默覆盖。图冲突需退出编辑、刷新重新打开；差异合并 UI 未完成。
- 旧三项 seeds 保留兼容；SAN 不进入新卡片引擎的专用分支。

## 最终验证

命令：`gradlew.bat clean build :versions:neoforge-1.21.1:runEntityTest --offline --no-daemon --console=plain`，Java 21。

- 退出 0，BUILD SUCCESSFUL，44 秒，29 任务（28 执行、1 up-to-date）。
- JUnit：core 97、common 248、adapter 135，共 **480**；0 失败 / 错误 / 跳过。比 R4 增加 20 项。
- 真实 NeoForge 服务端 **5 / 5** required GameTests 通过：旧 4 项加 `CreatorWorkbenchGameTests.scoped_cards_on_real_damage_and_conditional_grant`。
- 新集成测试经真实伤害事件验证世界 + 物品条件、条件给予、多目标扣值、条件不满足不执行、另一玩家不被改；经登录事件总线验证自动 / 条件给予、重复给予不重置；非管理员请求拒绝；玩家 / 世界 / 图磁盘重载。**不是两名真实联网玩家的人工测试。**
- 新单测：可选上下限 / 溢出 / NaN、错误归属、三个目标、缺失预检、环 / 断线 / 分区、执行顺序、回滚、给予 / 0 语义、目录冲突 / 损坏、旧格式备份、codec / UTF-8 上限 / 快照 round-trip。
- JarJar 检查纳入 check/build；发行 JAR 含 core/common 及 metadata，两个 GameTests 类排除。
- 静态搜索 core/common 主源码无 Minecraft / NeoForge 导入或适配层引用。
- 日志：`evidence/v0/clean-build-and-server-tests.log`；JUnit 原始证据：三模块 `build/test-results/test/TEST-*.xml`。初次开发构建曾因旧 codec 负例 fixture 缺新字段失败，补齐协议 4 后已重新 clean 全量验证。
- 本批没有打开或替换旧客户端，没有新版 UI 点按、中文输入、GUI 缩放、真实双人并发编辑证据。**不宣称人工验收通过。**

发行 JAR：`versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar`。
SHA-256：`6FE91BA357A4BF839E8FC881D8E291D5E84925208C8E784FAB61814046A722DF`。

## 未完成及下一位 AI 的边界

1. 旧对象 / 实体 / 规则专用入口仍在，本批只替换主要全局入口；不是所有页面统一完成。
2. 模板库、100 实例批量更新 / 字段覆盖、容器多分支、放置 / 回收身份继承尚未重建。
3. 完整食物 / 伤害 / 耐久 / 硬度 / 独立禁止破坏 / 自定义掉落、地面物品变化、模型贴图动画尚未接新工作台。
4. ITEM 仅原有不可堆叠实例，不擅自把一叠物品改成一个。完全消耗后没有 Holder 的物品不是可写目标。
5. BLOCK / ENTITY 可建定义，图可引用 ENTITY，但实例给予 UI 尚未接上；不能把定义存在当对象能力完成。
6. 事件过滤目前按原版类型；独立 Reality 模板逻辑 ID 要在对象库接入，载体 ID 不是模板身份。
7. 世界是存档全局，各维度共享，尚非每维度值。
8. 事件运行值沿用正常存档 / 退出保存；没有逐事件多文件事务，没有断电恢复验证。
9. 不改变用户 GUI scale 掩盖布局问题；保留旧工程、原档、正在运行客户端。
10. 保留三层及服务端权威；不做同目标按观察者切换实体 / 方块类别；硬度数字和独立不可破坏开关必须分离。

下一批建议：可复用对象模板 + 卡片上下文，再接物品能力及放置 / 掉落身份。无需用户学习 ID、代码或配置文件。
