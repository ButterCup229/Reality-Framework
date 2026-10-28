# 第一条对象制作流程：独立可食用物品

日期：2026-09-20。范围：用户确认 UI 调研后，实施“独立物品 → 外观 → 食用能力 → 保存 → 给予 → 使用”。不扩张为全部能力已完成。

历史记录提示：下面的“不可堆叠、给予时生成实例 ID、协议 5”等描述是首版行为，已由 2026-09-21 修复替代。最新行为及验证见 [工作流修复记录](CREATOR_WORKFLOW_FIXES_20260921.md)，人工步骤见工程根目录 `HUMAN_ACCEPTANCE_CREATOR_ITEMS.md`。

## 产品与 UI

沿用 Blender 的库 / 当前内容 / 详情分工和 Unity 按组件配置属性的思路，保持三栏，增加物品库、模型预览与可附加食用能力；普通参数放属性页，不把每一个数字变成卡片。数值、规则、物品分别保留草稿，切页与缩放不清空。规则菜单补入逻辑物品身份，并可从物品基本信息创建专属“吃完”规则。

这不是复制 Unity / Blender 的操作系统，也不是自定义模型编辑器；本轮外观来自已注册的普通静态物品模型。专用渲染器物品不出现在选择列表。条件外观、素材导入、方块和实体能力继续按总计划推进。

## 分层与为什么没有扩展旧表单

- `core/creator/ItemBlueprint.java`：不可变领域定义。逻辑 UUID、外观引用、名称说明、能力组；`Food` 独立且可不附加。不复用旧 `useType` / SAN 增量。
- `core/creator/FoodSettlement.java`：安全数值结算。不限制配置到原版食品强度；只限制实际原生饥饿条与饱和条。使用大类型中间值避免整数溢出。
- `common/creator/ItemBlueprintStore.java`：世界 `reality/data/creator-items.json`，format 1。逐定义 CAS 冲突检测、写盘成功后才发布内存、原子替换、独立随机临时文件、损坏 / 未知格式 / 非普通路径拒绝覆盖。
- `creator/CreatorWorkbenchService.java`：权限、保存、给予、同步和快照。背包满拒绝，不掉地、不覆盖；请求 ID 按玩家去重。会话记录达 8192 时拒绝新给予而非淘汰防重记录。
- `item/blueprint/BlueprintItem.java`：真实载体为 `reality:crafted_item`，不可堆叠；自定义数据 `reality:blueprint_id` 指向定义，`reality:holder_id` 标识新给予的实例。保留原有物品变量组件结构，不与旧 `reality:item_id` 混用。
- `client/state/ClientItemBlueprintCache.java` 与 `network/creator/ItemBlueprintsPayload.java`：公共定义的客户端只读快照，登录及保存时同步、离服清空。不读取集成服务端可变 registry，也不把世界文件存到客户端缓存。
- `client/render/item/RealityItemBakedModelWrapper.java`：只换普通模型，不调用原载体的食用、药水、放置逻辑。
- `client/ui/workbench/CreatorWorkbenchScreen.java`、`ItemBlueprintDraft.java`：物品工作区、参数草稿、保存冲突 / 超时提示；给予只允许已保存版本。
- `event/NeoForgeEventBridge.java`：物品事件匹配 `reality:crafted/<uuid>`。完成许可一次性消费；保留物品的效果写回实际结果栈，不写到 NeoForge 传来的历史副本。

以上 adapter 路径相对 `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/`。`core` 未增加 Minecraft / NeoForge 导入。旧物品、旧规则和旧 UI 不删除、不静默迁移。

## 行为与边界

饥饿恢复量为 int（可负数），饱和恢复量为有限 float、表示直接增加量；时间是正 int 刻，UI 以秒输入且必须精确为 0.05 的倍数。超出机器类型、NaN、无穷或无法表示的时间明确报错。实际原生条仍为饥饿 0–20、饱和 0–当前饥饿；没有暗中把配置本身改成 0–20。

开始使用由当前定义判定；服务端记录实例、定义和开始时刻。未到时间、换手 / 换物品、松手、没有能力、定义中途改变都不结算。成功完成只结算一次，创造模式不消耗；普通生存玩家按配置决定是否消耗。新物品不继承苹果 / 金苹果等载体的隐藏行为。现有同身份物品实时使用新能力与外观；库存中的名称说明最多延后约 1 秒更新，未打开的箱子库存不做全世界扫描。

首次实现容量：最多 128 定义，公共同步 JSON 不超过 256,000 字节；这些是有明确错误的工程容量，不是玩法数字限制。暂不提供定义删除和实例属性覆盖。新给予的两件物品变量相互独立；创造复制沿用当前 ItemStack 的快照语义，不是新的模板创建。

网络协议已升至 **5**。协议 4 的运行实例没有被热替换；多人需要一致更新。

升级前应正常退出游戏并备份完整存档与旧 JAR。本轮新增注册物品 `reality:crafted_item`；创建该物品后如果回退到不认识它的旧版，不能仅换回旧 JAR，应同时恢复对应的升级前存档备份，否则 Minecraft 可能丢弃未知物品。此次未对当前 QA 存档做升级或回退。

## 验证与证据边界

- 最终执行 `gradlew clean build :versions:neoforge-1.21.1:runEntityTest --offline --no-daemon --console=plain`：成功，29 个任务（28 执行、1 已是最新）；包括 JarJar 布局检查。
- 最终 **543 项 JUnit，0 失败 / 错误 / 跳过**，比此前三栏基线增加 31 项。涵盖配置、极端数字、安全结算、保存冲突 / 错误保留、网络、缓存隔离、草稿及输入解析。
- `runEntityTest`：6 项真实 NeoForge 服务端 GameTest 全通过；包含旧 5 项以及本轮独立批次 `independent_edible_item_workflow`。
- 新服务端测试通过真实保存 / 给予处理器、真实 ItemStack 使用完成与 NeoForge 完成事件链；逐真实服务端刻推进使用计数，验证权限、背包满、防重复、持久化、实例变量隔离、中断 / 提前 / 重复完成、创造保留、金苹果外观不附加效果、三类变量写回与模板更新。不是鼠标操作或客户端视觉测试。
- 开发 GameTest 类从发行 JAR 排除。核心和通用模块仍以 JarJar 嵌套分发。
- 未操纵用户的鼠标 / 键盘，未重启其游戏，未改 QA 存档、JEI 或 `guiScale:4`。客户端视觉、面板舒适性及多人显示仍待人工验收，不以服务端通过代替。

人工指南：`HUMAN_ACCEPTANCE_CREATOR_ITEMS.md`。本轮不生成阶段 ZIP。

## 待安装制品

暂存：工作区 `qa-next-20260920/pending-creator-items/reality-creator-items-20260920.jar`，不在游戏 `mods` 目录中。

SHA-256：`B470ECC9F5454EB0CBA2F10DC780E0827F5B896CE918340938694BF0394CBB12`。

最终服务端测试记录：同一暂存目录 `gametest-final.log`。JUnit XML 仍在各模块 `build/test-results/test/`，HTML 在 `build/reports/tests/test/`。

### 2026-09-21 部署补充

按用户“开启游戏看看”请求，确认 QA 进程已退出、存档未占用后，备份全部存档（42 文件逐项 SHA-256 一致）、options.txt 和旧版 JAR 到 `qa-next-20260920/backups/before-creator-items-20260921-111846/`。安装相同哈希的新包为 `Player1/mods/reality-creator-items.jar`；旧包移出 mods，JEI 保留。使用既有启动脚本启动，PID 16980（仅当时有效）。窗口截图已看到物品库、泥土预览和食用能力入口；日志确认世界及 JEI 加载。未进行鼠标键盘输入，也未将此启动检查算成人工完整验收。
