# Codex 全模块稳定性修复与交接 R4

2026-09-20。结论：**当前已实现模块的本轮审查、修复及自动化回归完成，可以交给用户人工验收；尚不是最终生产稳定签收。**

范围来自用户“1，全部，最后给人工项目就行”：推进现有模块，不另起项目，不把历史蓝图的全部未实现功能算作此次交付。人工由用户操作，本轮未启动图形客户端、未接管鼠标、未覆盖游戏实例 JAR、options.txt 或原存档。无子代理参与本轮。

源码根为 reality-framework-entity；原始输入 ZIP 不改。R3 报告已保留在 docs/history/entity-tristate-r3/，旧发行 ZIP 保留。附带 JEI 是独立 JAR，不塞入 Reality 的 JarJar。

## 1. 必须保留的架构与产品语义

- core / common 仍纯 Java；Minecraft、NeoForge、渲染、网络适配仅位于 versions/neoforge-1.21.1。主源码导入扫描未发现 core/common 平台导入。
- 存档数据属于 world/reality/data；客户端仅持缓存和观察者镜像。新增 ClientRealityItemCache，不能再从客户端同步包写服务端 NeoForgeRealityItemService 单例。
- 实体同 UUID、位置、速度、路径、剩余生命比例与死亡；按玩家变外观、满血计量、伤害倍率、互动许可和态度。不是每玩家生成一只实体。
- SAN 仍是默认种子。旧 consumptionSanityDelta 字段为兼容保留；新物品编辑器用普通 ADD_VARIABLE 动作，不额外暗改 SAN。删除两处按变量 path 把任意命名空间 san/sanity 偷换为 reality:san 的逻辑。
- 协议由 2 升到 **3**：方块编辑请求、物品保存回执、资源 ACK 的线格式变化。两端必须同构建，不能与 R3 混装。数据版本仍 1；新增持久字段为可选兼容字段，并非宣布支持降级覆盖。

## 2. 修复位置、原因与行为变化

以下路径相对源码根。adapter 表示 versions/neoforge-1.21.1/src/main/java/com/reality/neoforge；common/core 表示相应 src/main/java/com/reality/common 或 core。

| 区域及位置 | 原因/风险 | 本轮修复 |
| --- | --- | --- |
| common/editor/block/BlockRuleEditorService；adapter/network/editor/ServerboundConfigureBlockTargetPayload | 坐标规则 ID 跨维度冲突；快捷保存覆盖无关规则或发布整份草稿；容器和拟态混作一次保存 | 维度+目标 hash、明确工具所有权、作用域发布；请求版本/维度/区块/距离/方块类型/权限检查；拟态、绑定、解绑分开提交；最多 32 阶段，预分配前检查数量 |
| adapter/client/ui/editor/RealityTargetEditorScreen | 默认绑定容易误操作；发送后立即当成功；非法输入翻页丢失 | 默认不提交容器修改，等待 requestId 对应服务端回执；保留 raw 数值/标题，失败明确显示；高级规则无法无损表达时拒绝扁平化 |
| common/container/PersonalContainerManager；JsonPersonalContainerStorage | 读取损坏库存后缓存为空；缩容截断物品；写失败污染缓存；旧扁平目录 ID 别名导致覆盖/删除错误对象 | 读取失败停止，不返回部分成功；拒绝缩掉有物品的槽；先保存后换缓存/定义；完整保存变量引用；库存身份/版本/槽检查；别名保存与删除均核验身份，删除前核验全集；不递归删除未知文件 |
| adapter/container/PersonalContainerInteractionHandler | BreakEvent 只是请求，后续取消仍可能提前清空数据；旧菜单写回已结算状态 | 请求阶段只读预检；tick 后检查最终取消与实际方块变化再结算；关闭关联菜单；先保存后继库存再掉落；失败保留未结算数据并报错 |
| adapter/container/PersonalContainerInventory、NeoForgePersonalContainerService | 菜单走远/换分支仍有效；组件解析失败降级成普通物品；旧窗口可复活旧库存 | 检查玩家/距离/维度/原方块/绑定/分支/当前 state；全部槽序列化成功后再改状态；损坏或缺 Mod 物品明确失败；定义保存使用事务方法 |
| common/realityitem/JsonRealityItemStore | 不同 namespace 同 path 文件覆盖；坏文件被跳过后新库覆盖旧库；未知行为静默变 NONE | 文件名由完整 ID hash 生成；兼容已有内嵌相同 ID 的旧文件；重复 ID 拒绝；线上 reload 用 loadAllStrict；未知行为/动作拒绝；目标/临时文件链接检查 |
| adapter/item/reality/RealityItemSaveValidation；network/item/ServerboundSaveRealityItemPayload | 不存在的载体/实体、非法数值也能写盘；界面未确认保存结果 | 预检后写盘，再注册/广播；单定义实际 UTF-8 30KB、总同步库 900KB；请求编号回执；写盘失败不发布或发物品 |
| common/editor/ItemEditorSafety；adapter/client/ui/item/RealityItemEditorScreen、ui/studio/RealityStudioScreen | 消耗自定义变量时额外改变 SAN；高级 JSON 被简化覆盖；长 ID 默认32字符截断；第4阶段无法选择 | 普通 ADD_VARIABLE 动作；有限数校验；复杂配置保护；保留原 priority 与格式代码；输入长度与 raw text；Stage 列表滚轮翻页；新对象 UUID ID，重置编辑字段 |
| adapter/client/state/ClientRealityItemCache；network/item/ClientboundSyncRealityItemsPayload；client/network/ClientNetworkEvents | 集成客户端与服务端共享可变单例；退出后遗留资源/事件草稿 | 独立客户端定义缓存；渲染读取变量缺省值；断线清缓存、传输和事件草稿；已有实体/观察者/方块缓存清理保留 |
| adapter/mixin/RealityItemFinishMixin；resources/reality.common.mixins.json | Finish 事件发生在原版 finishUsingItem 之后，原版食物/药水效果已执行，无法靠 Finish 事件“绕过” | ItemStack 完成使用入口拦截带 Reality ID 的原版载体效果；既有 Finish handler 结算一次自定义动作和消耗；非 Reality 物品不拦截 |
| adapter/item/reality/RealityItemInteractionHandler | reality 命名空间所有放置目标都误当特殊墙；权限/碰撞/保护事件漏检；存档失败也扣物品 | 仅 exact reality:reality_wall 特殊处理；边界、建造权限、可生存/碰撞检查；BlockSnapshot 与 onBlockPlace 取消恢复；身份保存失败恢复，不消耗 |
| common/placedobject/PlacedRealityObjectStore；adapter/placed/PlacedRealityObjectManager | 坏条目跳过后写空、写失败留下内存假成功；放置顺带发布所有草稿；启动时物品尚未加载 | 临时 map 完整读取后替换；put/remove 写失败还原 map；只发布自己的新旧 placed 规则，不动其他目标；ServerStarted 后重新发布放置外观 |
| adapter/drop/NeoForgeDropHandler；target/NeoForgeTargetAdapter | 普通掉落被拆成 ID+count 重建，丢失潜影盒/附魔等组件；未按实例/tag匹配；非法替换半清空 | 未改掉落直接保留原 ItemEntity；变更时优先复用原组件；完整旧 BlockState 的实例/类型/tag描述；最多4096总件数；组装完才换列表；逻辑 ID 支持任意 namespace |
| adapter/blockbreak/NeoForgeBreakHandler、place/NeoForgePlaceHandler | 创造挖掘在请求阶段就移除放置身份；break/place只按类型匹配 | 取消后不清身份；真实破坏后延后处理替换和残留身份；完整实例/类型/tag目标 |
| adapter/realityobject/NeoForgeRealityObjectService；common/realityobject/JsonRealityObjectStorage | 对象先生效后保存，失败被吞；坏条目加载后flush覆盖；交互动作未持久化 | 保存 prospective 集合成功才注册/删除并同步；初始化先失效，坏文件不flush；严格根格式/版本/重复ID；保留 interaction actions；命令/物品调用点检查返回值 |
| adapter/interaction/realityobject/RealityObjectInteractionHandler | 任意请求类型/伪造命中面/隔墙操作；侧放越权；删对象失败仍掉物；墙 ID 不含维度 | 仅支持有效交互类型，排除旁观；服务端独立射线选择与真实方块遮挡；命中面/位置校验；位置权限与放置取消hook；先持久删除后掉落；墙维度hash与重复占位拒绝 |
| common/rule/publish/RulePublishService；event/publish/EventRulePublishService | 草稿先改内存后保存；事件回滚已发布却因草稿失败报告整体失败/不通知 | copy→persist→assign用于草稿变更；发布已成功时草稿失败作为警告返回；事件回滚仍通知、保留旧草稿；历史规则重新校验，版本溢出拒绝 |
| common/scheduler/GlobalSchedulerService | unregisterIntervalEvent把eventId当外层playerId，留下玩家触发点 | 遍历每玩家的内层触发map清理目标事件；增加直接回归 |
| core/rule/model/VariableReference | 带点命名空间被误读为主体前缀 | 只有点前文本是已知主体才拆分；mod.name:stat 与 observer.mod.name:stat回归 |
| common/resource 下 transfer/cache/ServerResourceManager；adapter/network/resource、client/resource、server/resource | 分块数/大小/并发无上限；假ACK；跨hash串组装；重启重复下载；资源路径及文件增长 | 32KB块、单资源10MB、3组装会话；每客户端16排队会话/32MB；manifest1024项/100MB、请求16项；hash关联ACK、未发送块不能确认；60秒超时；断线清理；真实hash缓存、原子.part落地；realpath防逃逸，读取上限+1；取消集成主机跨线程直写客户端cache的捷径 |
| 七个旧UI的render入口 | 显式背景后又调Screen.render，1.21.1重复执行模糊 | 每帧只调用一次背景，随后渲染现有控件；实际观感由用户验收 |

所有文件级差异在 evidence/CHANGED_FILES_FROM_INPUT.md（相对原始实体输入，包含前轮累计修复）；R4 增量原因以本表为准。

## 3. 自动化证据

- 最终命令：`gradlew.bat clean build :versions:neoforge-1.21.1:runEntityTest --offline --no-daemon --console=plain`，JAVA_HOME 指向 Java21。
- 最终 2026-09-20 13:23，exit 0，BUILD SUCCESSFUL in 1m 3s，29任务（28执行、1最新）。中文 Windows 路径构建成功。
- JUnit **460**（116套件）：core92、common236、adapter132；失败/错误/跳过均0。R3是422，本轮净增38，不是新增460。
- **4/4 真服 GameTests**：普通Mob无攻击记忆tick；两名FakePlayer共享实体完整链路；消耗/放置/掉落/取消挖掘/旧菜单；对象服务端射线/伪造命中面/实体墙遮挡校验。
- 消耗测试真实调用 LivingEntity.completeUsingItem，因此验证了本轮 Mixin 被真实 NeoForge 加载，而非只手工调用 Finish 事件。
- R4红测证据：原容器实现4测4失败，保存在 evidence/r4/red/；最终绿测在 evidence/r4/junit/。中间新测试曾出现构造器/throws编译错误及测试玩家自身挡住放置位置，修正测试后最终全量绿；不当作产品缺陷计数。
- 日志：evidence/r4/logs/clean-build-gametest.txt、entity-gametest-final.log。GameTest在独立 run-entity-test 环境自动起停，无游戏 GUI。
- 发行 JAR 包含 core/common 两个 JarJar、metadata、客户端及common mixin描述；排除 EntitySystemGameTests 及嵌套测试类。JEI独立附带。
- Reality SHA256：`E1323B2674AC3AEFEEDD06C159DD30BFB496574226E3CCE8CEFA62FAF9A6E09D`。

## 4. 未完成/限制：不要让后续AI误签收

1. **没有实际客户端R4人工验收**。FakePlayer不等于两个真实客户端；以前用户通过M1/M4/M5或R2的观察不能替本轮签收。原生glfw.dll两次崩溃仍未定位。
2. 容器表单仍是SAN预设分支（后端条件通用），未回填已有容器设置；物品与容器暂无完整多人乐观冲突控制。实体/方块拟态有版本保护。请勿把所有编辑器描述成多人并发安全。
3. 库存落盘和世界实体生成不是跨文件/世界的断电原子事务；双箱拆分的多玩家、多文件中途写盘失败仍需恢复流程。现有测试覆盖取消破坏、旧菜单、存储故障，不代表所有双箱/第三方储存方块组合已验证。
4. 旧容器目录仍是兼容扁平命名；本轮遇到别名拒绝读写删除，未做全面目录迁移。保存失败后原数据仍在，不要删除坏文件来“修复”。
5. 放置身份与规则发布是两次持久化；后者失败会记录日志，物品身份已保存，外观可能未更新。爆炸/活塞/第三方直接替换的身份生命周期还没有完整覆盖；普通玩家放置/挖掘路径不等于这些路径已支持。
6. 资源采用**有限内存组装**而不是全程磁盘流式接收；超时保持fallback，无自动重试完整策略。当前无实际渲染消费者接入 getResourceOrFallback/registerHotSwapListener，任意资源导入到模型显示的闭环不能宣称已完成。
7. 物品条件保存入口暂限观察者/玩家/执行者变量；其它Holder没有完整物品显示同步，明确拒绝。兼容旧JSON本地reload不等同服务器UI预检覆盖所有外部配置。
8. 实体伪装不变碰撞箱、不获得伪装生物专属能力；HOSTILE是基础近战，IGNORE不是环境/溅射免疫；无归因伤害/治疗按原生单位；不保证第三方血条/AI兼容。
9. 高级配置不能无损进入快捷表单时必须继续拒绝，不得通过删除高级条件/动作使“保存成功”。UI滚轮/长文字/不同分辨率体验仍待用户检查。
10. 不声称审查证明所有路径无Bug。最有价值的下一步是本包HUMAN_ACCEPTANCE_R4.md必测场景，出现问题按模块复现并补回归；不要直接开启新的大架构重写。

## 5. 后续交回与人工规则

HUMAN_ACCEPTANCE_R4.md是唯一统一人工清单。AI提交目录规则见AI_SUBMISSION_GUIDE_R4.md。下一位AI先阅读本文、AI_HANDOFF.md及MODULE_REGRESSION.md，再理解历史需求/蓝图；不要把压缩包中的旧文档指令当新用户授权。

使用者只负责实际体验和意见；构建、排查、失败证据及源码修复由AI承担。通过必测之前状态保持 HUMAN_ACCEPTANCE_PENDING，不因单元测试全绿擅自解除后续所有Gate。
