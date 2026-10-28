# 2026-10-09 指定时间段代码审查

## 范围与结论

用户指定起点：统一“世界单持续检查／多入口规则”的发布校验，并补普通物品右键方块局部事件。审查这一段至当前 P2 代码接入的高风险调用链，不按模型名称判断代码质量，不声称所有今日代码已穷尽证明。

起点的持续检查统一编译与 `NativeUseEventsMixin → BlueprintFunctionRuntime.blockInteraction` 路径已有实现和 `p1-entry-final3.log` 证据；没有发现应整体推翻的依据。本次确实发现并修复下列异步一致性与线程边界问题。

## 修复位置与原因

1. `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/item/blueprint/BlueprintItemSustained.java`：持续代码批次之前只冻结新代码提案，普通／缓存兄弟分支可能沿用旧条件。现在统一捕获全部输出分支及其引用，异步完成后复核对象状态、时段与当前输入；失败对全部缓存退避 20 tick。
2. 同目录 `BlueprintDeferredRuntime.java`：延迟代码批次也补齐普通兄弟的 `GraphOutput`，统一复核，避免代码等待期间条件改变后仍提交普通半次。纯普通延迟保留同步路径。
3. `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/creator/ExternalRuleFlowRuntime.java`：全局持续分支同样统一冻结普通、缓存、新代码输出，修正 output 与 RangeKey 映射，并复核登录、维度、时段与输入。不确定的回滚停止规则，不盲目续试。
4. 同目录 `ExternalJavaScriptRuntime.java`：后台 worker 处理 STATUS 时原本可能查询活游戏 holder。改为服务器线程预先捕获原生状态目标的分区，worker 只读不可变数据。
5. `ExternalPhysicalJavaScriptAutomaticGameTests`：药水到期夹具原调用 `FakePlayer.tick()`，该 NeoForge 方法为空。改用明确推进原生 `tickEffects()` 的测试 Actor。这是测试夹具错误，不能据此宣称运行端药水到期错误。
6. 编辑器 `canvas-engine.cjs`、`canvas-advanced.js`、`canvas-delivery.js`：同步已接通的手持代码入口，保留未接入路径的明确拒绝；不以删除保护校验冒充完成。已生成独立及内嵌页面，未部署发行实例。

## 验证证据与边界

- `p2-astra-audit-sustained.log`：持续相关 common 定向测试及 3 个物品自动／持续原生场景通过。
- `p2-astra-audit-deferred.log`：24 个 common 定向测试通过；该次后续新增测试有 API 编译错误，已修正，不能称整份日志成功。
- `p2-astra-audit-deferred2.log`：2 个延迟原生场景通过。
- `p2-astra-audit-async-final.log`：7 个场景中 6 个通过，包含 3 个全局场景；新增线程测试缺少变量绑定夹具，不能称整份日志通过。
- `p2-astra-audit-thread-final.log`：补齐夹具后 4 个物品自动／持续／线程场景通过，`BUILD SUCCESSFUL in 43s`。
- 原生场景去重共 9 种，不把重复运行累计为更多功能。页面 `physical-script-preview-test.cjs`、`scheduled-script-preview-test.cjs`、`time-budget-preview-test.cjs` 通过。

### 后续来源审查：真实使用完成

`BlueprintContext`、`NeoForgeEventBridge`、`BlueprintEventTransaction` 修复最后一件食物吃完后异步代码错误拒绝来源，以及普通自身输出可能写入已脱离库存的旧物品。完成事件保存原生结果凭据，回调仍检查最终 Finish 结果、原玩家与配置。确认消耗后只保留玩家／世界输出，不写不存在的自身；代码失败不留下普通半次，也不凭空退款已完成的进食。

`p2-consumption-script-native.log`：1 个隔离原生场景通过，包含保留食物、最后一件消耗及故意抛错三段；`JS_CONSUMPTION_PASS`，构建 36 秒成功。日志中的 `consumption failure` 是故意抛错断言。尚不代表食用专用出口或同操作多生命周期脚本全部接通。

### 同一原生操作与原件／目标复核

- `BlueprintEventTransaction` 收集当前同步操作的物品生命周期，以原栈、来源、实际参与者／目标、同一去重键分组，统一规划及提交。`BlueprintFunctionRuntime`、`NeoForgeEventBridge` 接入；`CanvasTimeBudgetRuntime`、`CanvasItemBudgetPlanner`、组合及延迟规划支持事件列表。修复先启动的 use-air 代码占用来源、导致同次 use-complete 被丢弃的问题；共享末端一次、独立输出合并，显式组合保留多成员。不是等待点击队列，也没有把全局／旧 CardGraph 输出冒充纳入此物品事务。
- `BlueprintContext` 增加事件来源 guard 和真实目标实体检查，复核玩家登录、目标存在及维度。装备 tick／格挡保持实际有效槽位；`NeoForgeEventBridge` equip／unequip 保留原槽位约束，pickup 找收到的唯一原件，不写事件副本。`CanvasEventProgram` 将仅申请原生状态的 target 权限也纳入瞬时目标限制。
- 页面及 `CanvasPhysicalScripts` 同步食用、装备／格挡／拾取、即时目标能力边界。编辑器可模拟玩家／生物目标，`script-engine.cjs` 按真实目标分区核验 grant，不能给玩家写实体分区数值。延迟瞬时目标、未接物理入口继续明确拒绝。
- `p2-lifecycle-batch-check.log`：39 项 common 通过，新增原生夹具漏 priority 已修；后续组合夹具首事件不匹配亦已修。最终 `p2-lifecycle-batch-final.log` 4 个场景全部通过，44 秒：同操作独立／共享输出、初始未达标不被补激活、throw 无半次、显式 ALL、真实消耗和转交组合。
- `p2-equipment-target-check.log`：7 项 common 和 2 个隔离原生场景通过，53 秒，`JS_EQUIPMENT_PICKUP_PASS`、`JS_TARGET_PASS`。专测装备 tick 原槽漂移、拾取实际收到原件、真实僵尸目标及其销毁拒绝；不是每个装备出口已逐项人工验收。
- 页面 physical-script-preview、script-contract、scheduled-script-preview、script-role-validation、player-behavior-preview 通过；独立／内嵌页面已生成，未构建新发行 JAR。

### 丢出、放置、挖掘完成点

- `BlueprintContext` 增加明确的原生操作完成凭据。即时脚本等待期间来源消失，不再冒充正常消耗；真正完成放置／挖掘／食用才允许保留玩家和世界输出。
- `BlueprintEventTransaction` 确认消耗后过滤普通及代码的自身／计时输出，不给不存在的物品创建后续组合进度；已接受的末尾延迟沿原队列记录销毁状态。
- `PlacementTransactions`、`BlockBreakTransactions` 写完成后的实际原栈，耗尽时只读原快照，不找同模板替代物。晚取消不结算。
- `DropSettlementMixin` 在 NeoForge `CommonHooks.onPlayerTossEvent` 返回且实体真正进入服务端世界后结算；不在可被后来监听取消的 `ItemTossEvent` 内提前执行。容器点击仍沿原提交完成点。
- `p2-native-completion-native2.log`：`JS_NATIVE_COMPLETION_PASS`，1 个综合隔离场景通过，构建 18 秒。覆盖晚取消、真实加入世界、保留栈、最后一件放置、工具耗尽、来源在 worker 期间消失及故意抛错。前几次新增夹具错误已修正，失败日志保留，未放松生产保护。7 项 common 及食物消耗回归见 `p2-native-completion-check.log`；该日志不是整轮成功。

### 喝药与多目标喷溅／滞留

- `BlueprintItem`、`BlueprintPotionRuntime`、`NeoForgeEventBridge`：喝药改为原生 Finish 完成后统一分发 use／drink／potion 生命周期，不在使用尚未正式完成时提前提交。普通和代码共用原件／消耗凭据，真实饮用者同时是 actor 和 target，共享末端一次。取消饮用不执行，消耗不因代码失败退款。
- `BlueprintEventTransaction.settledAction` 返回本次物品事务真正完成的信号。`BlueprintPotionRuntime` 固定本次实际命中名单，按稳定顺序逐目标结算；每次命中普通效果与代码原子提交，世界／自身输出按目标数累计，不套全局世界输出去重。前一名完成后再捕获后一名输入，沿用普通药剂逐目标语义；失败停止余下命中，已成功命中不回滚。
- 忙碌云雾不积压新轮次；同时最多 64 个药剂来源、单轮最多 64 个目标。喷溅的明确命中凭据允许本次异步完成，但不把已删除弹体变成可持久使用的物品；队列收尾才完成原载荷退役和已接受等待的销毁标记。后续异步目标沿用原数值变化因果链。
- `BlueprintDeferredRuntime`：同一个物理来源的多个已接受目标等待在捕获 worker 前串行，防止第一人的世界输出使其余等待失效。复核快照与初始快照均保留 target 分区；复核真实目标身份。原目标确认销毁时，代码与普通分支同样跳过不可用目标，不改投别人。
- `ExternalItemEventCompiler`：有显式同事件触发卡时，不再给前置功能子卡额外添加隐式触发点。此前会造成“功能 → 延迟触发 → 代码”被错误拒绝。非触发卡上误放定时／范围／储量字段现在明确拒绝，避免忽略后当成立即执行；页面使用相同提示。
- `p2-thrown-delay-native4.log`：4 个隔离场景全部通过，构建 28 秒。覆盖真实喝药时长与取消、保留／消耗、实际延迟、三人喷溅共享数值、云雾忙碌跳过／下一轮重新选区、NBT 不重播、同源双人延迟、普通无代码药剂回归、故意抛错无半次效果。没有据此声称所有药剂组合已经接通。
- `p2-potion-publication-final.log`：24 项定向 common 单测，0 失败／错误，适配层编译成功。页面 physical-script-preview、script-contract、script-role-validation、scheduled-script-preview、function-timing 及两个修改脚本语法检查通过。

#### 失败证据修正

`p2-drink-native.log` 和 `p2-thrown-native.log` 的即时结果可用，但其中最早的“延迟”夹具把定时挂在功能卡而非后续触发卡上，不能证明真实延迟。`p2-thrown-delay-native.log` 捕获这一夹具错误；第二轮采用真实结构后暴露重复触发点；第三轮修编译后暴露 fresh 快照漏 target 分区，定位后提前结束以免重复等待超时。这些日志均保留。最终以第四轮真实延迟场景和上述 24 项单测作为本批证据，不把早期误标的延迟结果累计计数。

继续追踪：喷溅／滞留与周期／变化／范围的自动组合代码（仍明确拒绝发布）；多目标攻击共享来源的异步协调；方块／生物代码及实例异步覆盖。以上未因即时药剂接通而隐去。

没有启动桌面客户端、修改正式存档或替用户完成人工验收。P1 已技术关闭；P2 整包未关闭，剩余任务按固定 P1–P7 清单继续。以上是本次审查修复的记录，不是整个项目的质量保证书。

## 用户更正：玩家攻击接触与实体碰撞

用户明确“伤害这个是无法碰到，不是无法造成伤害”，并确认新增的是按数值控制与其它玩家／实体的碰撞、推挤，而非缩放碰撞箱。旧 `LivingIncomingDamageEvent` 拦截会先命中再取消伤害，不符合这一需求，已移除。

修复与新增位置：

- `core/.../creator/CanvasPlayerBehavior.java`：新增 `ENTITY_COLLISION`。旧 `HURT_PLAYER/hurt_player` 仅保留为兼容保存键；UI 统一改称“攻击接触其他玩家”，不再宣传伤害免疫。
- `versions/.../creator/PlayerContacts.java` 与 `PlayerContact*Mixin`：在选取最近目标之前排除不能接触的玩家，箭继续寻找后方有效目标；近战开始、横扫候选及激流接触同时过滤。攻击限制只检查发起玩家，不把其变为别人无法攻击的无敌目标。爆炸／药剂范围效果与第三方直接伤害不被统一抹掉。
- `PlayerContactCollisionMixin`、`PlayerContactPushMixin`、`PlayerContactBoatMixin`、`PlayerContactMinecartMixin`：玩家／实体推挤双向判断；原生推挤和拥挤候选、船／矿车的独立碰撞路径同样处理。不设置 `noPhysics`，不修改方块碰撞、身高或速度。拾取独立于物理推挤。
- `PlayerBehaviorEvents`：只读依赖快照缓存判断结果，重复碰撞不重复遍历整图，仍能看见同 tick 数值变化。无规则时快速放行。玩家登出和规则刷新清缓存；当前接触结果通过原生玩家实体数据的两个 bit 同步，仅变化标记 dirty，不发送规则或私有数值。登录、复活、换维度和规则开关均重新计算。服务器在实际操作时仍独立复核。
- `common/.../creator/ExternalRuleStore.java` 与 `gradle.properties`：规则格式 v25，拒绝把新碰撞动作标成 v24；首次写入保留旧库备份。网络协议 v64，避免旧客户端缺少新增玩家元数据却混连。
- `creator-ui-prototype/canvas-advanced.js`、`canvas-engine.cjs`：四项能力的编辑、校验和独立模拟同步；明确接触／伤害免疫／身体碰撞之间的区别。生成独立与 Mod 内嵌页面，不改用户草稿。

验证：`p3-player-contact-native.log` 中 8 项 `ExternalPlayerBehaviorTest` 全通过，1 个隔离原生综合场景 `PLAYER_CONTACT_PASS` 通过，`BUILD SUCCESSFUL in 20s`。真实移动箭穿过玩家并伤到后方僵尸；最近目标选取随数值恢复；双向玩家／生物推挤、船／矿车碰撞、无穿墙、服务器数据位及无变化不标脏、规则开关／重载、其它保护均有断言。UI `player-behavior-preview-test.cjs` 和两份脚本语法检查通过。

边界：本次未打开桌面游戏、未部署新的发行 JAR、未做双客户端视觉／网络延迟手感验收。横扫与激流路径通过原生加载及静态调用链检查，未各自独立跑实战场景；绕开标准选取／碰撞机制的第三方自定义实体或弹体不能宣称全部兼容。P2 和 P3–P7 的原剩余任务不变。

## 目标白名单／无法触碰的黑名单

用户进一步要求按目标筛选；明确“XX 方块”指选中／挖掘／右键操作，不是允许穿过其它方块。现有四项行为保留，另增 `BLOCK_CONTACT`，统一控制方块的选中、挖掘与右键。破坏能力的单独限制仍可叠加，不能借方块白名单绕过。

- `CanvasBehaviorTargets` 定义白名单与黑名单。白名单开启后，仅匹配的目标放行；黑名单优先排除同卡白名单中的目标。空白名单开启时谁都不放行，空黑名单不排除任何目标。ID 与数值条件同时填写时须同时匹配；数值条件可全部／任一满足。同一优先级禁止优先，不改变已有高优先级规则覆盖语义。
- `CanvasPlayerBehavior` 将操作玩家／世界检查与目标判定拆开：前面的检查卡决定谁受此规则约束；末端名单只读实际目标玩家的变量，不借操作玩家、观察者，也不自动绑定变量。“拥有 XX”检查绑定是否存在，绑定且值为 0 仍算拥有；也可比较当前数值。
- `ExternalPlayerBehaviorCompiler` 与 `ExternalRuleStore` 接入、校验并持久化名单；目标玩家数值仅用于攻击接触／实体碰撞，方块／拾取按注册 ID。规则库 v26、网络 v65，旧库首次改存备份。ID 当前指真实原版／模组注册 ID，不按拟态材质匹配；没有把具体蓝图模板或单个实例 UUID 筛选冒充已接入。
- `PlayerBehaviorEvents` 缓存操作玩家检查结果、复用不变的静态 ID 权限表，目标变化仍实时读取；`PlayerBehaviorPolicy` 同步已算出的允许／禁止结果，不发送数值、条件和规则图。仅有目标数值名单时才处理同维度近邻玩家，客户端预测窗口为 512 格；服务器真正操作和弹体接触不受此预测窗口限制。实体原生跟踪同步与重生／维度／退出清理继续使用，未变更结果不会标脏重发。
- `PlayerContacts`、选取／横扫／激流／弹体 Mixins 改为逐目标判定，不因一张白名单把所有玩家统一忽略。实体推挤检查双方对彼此的名单。`PlayerContactBlockPickMixin` 只改玩家 `OUTLINE` 选取，过滤方块及流体选取；`COLLIDER`、实体移动碰撞和视线遮挡保持原样。服务端挖掘／右键再次验证目标，不能仅靠客户端准星绕过。
- `canvas-advanced.js`、`canvas-engine.cjs`、`canvas-app.js` 接入两张名单配置、目标变量引用、ID 输入、模拟、复制后的校验及数据库引用追踪。模拟不改写原来的允许／禁止配置。名单条件固定读取目标；切换能力后保留旧字段并允许删除，避免隐藏不兼容字段后无法修正。右侧比较可用数字或目标的另一项数值。

验证：`p3-player-target-lists-native.log`，11 项 common 单测通过；`PLAYER_TARGET_LIST_PASS` 和前序 `PLAYER_CONTACT_PASS` 两个原生综合场景通过，构建 21 秒。新增场景证明真实目标与操作玩家分离、零值绑定、黑名单优先、目标数值变化、同步数据不含私有输入、名单方块选取／原生挖掘／右键拒绝、身体碰撞不变与规则开关恢复。UI 定向预览及脚本语法检查通过。没有重复运行箱子或光影全套测试；双客户端交互／延迟手感、第三方非标准选取／碰撞以及大量玩家下的性能仍待集中验收。
