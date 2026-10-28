# 物品创作工作流修复记录

日期：2026-09-21。用户反馈：已经在制作某个物品，不应再次选择它作为“匹配对象”；同一物品两次给予却不能堆叠；新 UI 缺少数值固定到左上角入口。范围是修好这三个工作流，不宣称全部蓝图、素材、武器、方块和生物制作已完成。

部署状态更新：2026-09-21 13:32 用户要求开启游戏后，已安装下述修复包并启动 Player1，详情见文末。文中“未安装 / 未重启”描述保留为此前开发回合的证据边界。

## 交互决策

本次继续参考 Blender 官方 [Data-Blocks](https://docs.blender.org/manual/en/latest/files/data_blocks.html)：多个对象可引用同一份数据，需要独立副本时才显式单独化；底层数据细节不应成为普通制作步骤。读取的是官方网页，不是实际操作过 Blender 软件。

落实到游戏内：

- 打开物品 → 使用效果 → 添加 / 编辑事件和效果 → 保存效果。归属由当前物品决定，不提供重复的“匹配对象”选择。
- 同一份制作配置可给予多件成品，普通成品能够堆叠。给予不是新建另一种物品。
- 给某一件赋予独立数值，是明确的单件操作；从一叠中分出一件，其余不变。背包无空位则拒绝，不丢弃物品。
- 分别新建的两份物品配置仍是不同内容，不能因为当前参数相同而自动合并；否则以后修改其中一份可能误改另一份。
- 隐藏普通物品表单中的内部 UUID。右侧在效果 / 卡片编辑时显示物品路径，保留返回物品入口；既有不属于物品的规则不删除。

## 修复位置、原因和兼容边界

路径除 `core/`、`common/` 外，均相对 `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/`。

### 1. 物品效果归属

- `core/.../creator/CardGraph.java`：从已有 `reality:crafted/<uuid>` 绑定读取归属，不改变 format 1 存储格式。切换物品使用事件保留原归属，拒绝无关事件与物品使用中不存在的目标生物来源。
- `creator/CreatorWorkbenchService.java`：保存时校验归属物品确实存在，禁止将已有物品效果改到另一物品或全部物品；验证失败不改原目录。
- `client/ui/workbench/CreatorWorkbenchScreen.java`：新增物品内使用效果目录，物品效果不再混入外层规则目录；正常物品流程没有匹配选择。图和节点的保存入口统一为“保存效果”。数值引用位置仍能定位相关效果。

原因：首版把底层事件过滤器暴露在物品制作界面里；而且原切换事件逻辑可能把已有绑定重置为 `*`。这不只是标签问题，本次同时修正工作流、领域状态转换和服务端保存保护。

旧物品绑定无需重写文件即可识别，旧公共规则仍保留。当前只接入已有的完成使用 / 吃完 / 喝完事件；显示事件选项不代表新增了饮用能力。目前新物品的已实现能力仍是食用。

### 2. 同物品堆叠和单件状态

- `RealityMod.java`、`item/blueprint/BlueprintItem.java`：普通载体默认最大堆叠 64，新给予只保存制作配置引用，不自动生成单件 UUID。食用只消耗一件，保留其余数量。
- `item/blueprint/BlueprintStacks.java`：集中处理同组件合并、旧无状态实例归一化、单件拆分和背包满拒绝。未知自定义数据、独立标记、已有物品数值和耐久状态保守保留，不为堆叠而清除。
- `holder/NeoForgeHolderBridge.java`：只查看或使用普通自创物品不会偷偷给它生成独立身份；显式给予物品数值才创建独立状态。
- `creator/CreatorWorkbenchService.java`：两次给予可以合入一叠；首次给予物品数值时安全分出一件，修改值操作不会隐式拆分整叠。

原因：首版载体限制为 1，且每次给予都写入不同的 `holder_id`，即使制作配置相同，原版也认为两件组件不同。不能只把上限改成 64；还必须避免后续读取物品时重新写入 UUID。

旧物品仅在没有独立状态时移除冗余实例 ID / 空变量记录；已有变量值、个人命名、外部状态不被抹掉。库存 tick 和给予合并前处理已加载背包，不扫描 / 强制加载全世界箱子。单件独立状态仍不可堆叠，即使两件此刻数值相同也不会自动合并。

回归过程中曾捕获 `remove(MAX_STACK_SIZE)` 并不能恢复默认值的问题；已改为明确设回 64，并由真实 ItemStack 合并测试覆盖。没有改动任何物品数量来完成旧数据归一化。

### 3. 左上角数值显示

- `client/ui/workbench/CreatorWorkbenchScreen.java`：玩家数值属性页和给予页靠上提供固定 / 取消入口；未保存数值需先保存。
- `client/ui/hud/ClientHudConfig.java`：本地 `<游戏目录>/config/reality-hud.json` 保存显示选择，format 1，只含数值 ID，不含玩家值。临时文件原子替换；损坏、未来版本及写盘失败保留原件 / 原选择。
- `RealityMod.java`：客户端启动时读取本地显示设置。
- `client/ui/hud/RealityHudOverlay.java`：没有可显示项时不绘制空框；不为未知定义制造占位数据。

固定不发放数值，不改变其他玩家显示。当前 HUD 只显示本地玩家分区（及旧版兼容变量），不是世界 / 物品 HUD；在工作台中隐藏，避免遮挡。未新增自由拖动 HUD 或多锚点布局。

## 验证与证据边界

新增单元覆盖位于：

- `common/src/test/java/com/reality/common/creator/ItemEffectOwnershipTest.java`：7 项，覆盖旧绑定读取、改事件保归属、禁止换归属、范围隔离、非法绑定及公共规则兼容。
- `versions/neoforge-1.21.1/src/test/java/com/reality/neoforge/client/ui/hud/ClientHudConfigTest.java`：新增 4 项，覆盖重启保留、空选择、坏文件保留、写盘失败保留内存选择。

真实服务端覆盖位于 `creator/BlueprintItemGameTests.java`：

- 实际 SAVE_GRAPH 保存处理器保存效果、切换事件、拒绝越权、拒绝改为全部 / 另一物品 / 不存在物品，失败时文件目录保持不变。
- 实际 GIVE_ITEM 与 ASSIGN 处理器两次给予合并、重复请求不重复发放、单件拆分和变量隔离。
- 原版库存合并 / 拆分 / 再合并、旧字符串和 NBT UUID 归一化、旧状态保存再读取、个人命名和外部数据保留、背包满的两种分支、64 件拆成 1+63。
- 食用整叠只减一件；中断 / 提前 / 重复完成不结算；保留实例的玩家 / 世界 / 本件数值效果、创造模式、模板更新等既有回归继续覆盖。

最终命令、数量与制品校验结果见下方交付记录。游戏服务端自动测试不是视觉测试或玩家验收；本次未操作、关闭、重启用户的 QA 客户端。视觉与操作体验仍按根目录 `HUMAN_ACCEPTANCE_CREATOR_ITEMS.md` 验收。

## 交付和升级边界

网络协议 **5 → 6**，多人客户端 / 服务端必须一起更新。数据和资源格式未升级。不制作阶段 ZIP。

修复包暂存在工作区的 `qa-next-20260920/pending-creator-fixes-20260921/`，不是游戏 `mods` 目录。当前 QA 游戏仍是原安装版本；存档、JEI、UI 设置未替换。安装前正常退出游戏，备份当时完整存档、旧 JAR 与 options，再替换。不要把“已构建”当作“已在你当前游戏里生效”。

后续仍需单独实施：物品模板默认自身数值面板、自定义素材、条件外观、伤害 / 耐久、放置 / 挖掘 / 掉落、方块 / 生物统一制作、批量实例覆盖、撤销 / 重做。

### 最终交付记录

- Java 21；执行 `gradlew.bat clean build :versions:neoforge-1.21.1:runEntityTest --offline --no-daemon --console=plain`，**BUILD SUCCESSFUL**，29 个任务（28 执行、1 已是最新）。保留中文 Windows 路径的 Gradle Worker 编码兼容设置。
- JUnit XML 汇总：**554 项，0 失败、0 错误、0 跳过**。
- 真正启动 NeoForge 测试服务端：**7 项 GameTest 全部通过**，2026-09-21 13:25:23 日志为 `All 7 required tests passed :)`；包含本轮新增保存处理器检查和旧状态序列化检查。
- `verifyJarJarLayout` 通过；最终发行 JAR 实查含 `META-INF/jarjar/com.reality.common-0.1.0.jar`、`com.reality.core-0.1.0.jar` 及 `metadata.json`；不含 GameTest / TestPlayer 类。
- 修复 JAR：`qa-next-20260920/pending-creator-fixes-20260921/reality-creator-fixes-20260921.jar`（路径相对外层工作区）。
- SHA-256：`78E8810236C390C969E47A89136E9C250BD1C54B84F6E0E6370E89D38831FD52`。
- 同目录 `gametest-final.log` 留存最终服务端日志，`junit/` 留存三个模块的 JUnit XML，`HUMAN_ACCEPTANCE_CREATOR_ITEMS.md` 为人工步骤。
- 已核对原安装 JAR 哈希仍为 `B470ECC9F5454EB0CBA2F10DC780E0827F5B896CE918340938694BF0394CBB12`；没有替换正在使用的测试包。最终运行态界面、HUD 实际刷新、重启显示偏好及多人视觉尚未人工验证。

### 2026-09-21 13:32 安装与启动

用户随后要求“开启游戏”。经进程与窗口核对，旧客户端已退出，存档锁可独占打开。将 Player1 的完整 `saves`、`config`、`mods` 和 `options.txt` 复制到 `qa-next-20260920/backups/before-creator-fixes-20260921-133208/`，59 个文件逐项 SHA-256 一致后才替换 `Player1/mods/reality-creator-items.jar`。

安装包哈希与本记录修复包相同；JEI 和 options.txt 安装前后哈希一致，保留 `guiScale:4`。使用既有离线 QA 启动脚本，PID 11628（仅启动时有效）。日志确认 protocol v6 和 JEI 加载，窗口已看到单人测试世界。仅完成启动检查，未代替物品堆叠、卡片操作、HUD 偏好或多人体验的人工验收。
