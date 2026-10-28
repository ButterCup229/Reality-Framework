# Reality Framework 实体系统稳定化：修复与交接

本轮基于 2026-09-19 收到的实体系统 ZIP；这是当前实体系统的交接入口。根目录其他 T00—T18、T11 等历史审查报告不是本轮验证结果。输入中的实体蓝图是方案参考，不是已经实现的功能清单。

## R3：修复三态按钮“关→继承”闪退（2026-09-20）

本轮新读取10:44:32真实客户端崩溃：RealityEntityEditorScreen.cycle第227行自动拆箱null，调用来自第152行“允许右键”按钮；发光按钮共用helper。旧写法`b == null ? true : b ? false : null`在false→null路径抛NPE。这是上一版遗漏的循环边界，不是用户配置错误，也不是JEI拖放错误。

- 修复位置：versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/ui/editor/RealityEntityEditorScreen.java，cycle方法改显式if，保持null/true/false含义，不改数据或网络协议。
- 直接回归：同模块src/test/java/com/reality/neoforge/client/ui/editor/EntityEditorTriStateTest.java（新增4测试），反射调用实际screen的helper，测试全部入口和10轮循环。旧代码4测2失败；修复后全通过。
- 数据语义回归：common/src/test/java/com/reality/common/editor/entity/EntityRuleEditorServiceTest.java新增测试，9种glow/interaction组合，null不写覆盖，false明确保留，编译/读取不丢三态。
- 最终clean build + runEntityTest：exit0，35秒，29任务（26执行/3最新），422 JUnit / 110套件、2/2 GameTests；全部失败/错误/跳过为0。evidence/r3/red/为刻意保存的修复前失败，不是最终测试失败。
- 成品SHA256：23F77AB819583B11C6EE544EFA0DE44B409DE1A38721F64C270BCD5D49F49A08。保留JEI；R1/R2输出不覆盖，R2根报告先归档到docs/history/entity-jei-r2/。

本轮不启动游戏、不自动操作UI、不自动替换隔离实例的旧JAR。实际点击回测由用户做：两个按钮各完整循环三态，保存“关”和“继承”后重开核对。不能把旧版成功启动写成新版人工回归。

两次原生glfw.dll崩溃仍未定位。官方issue #2803的维护者后续讨论只支持“AttachThreadInput可能导致不兼容”这一排查方向，不证明本机调用了该API。未修改第三方DLL、系统驱动、安全/隐私设置。详见evidence/r3/CRASH_AND_REGRESSION.md。

## R2 增量修复与验收分工（历史，2026-09-20）

用户已改为自己操作人工体验，Codex负责代码/构建/自动化/打包。保留当前游戏和guiScale4，不再自动抢鼠标、强制重启或覆盖运行中JAR。

| 位置 | 原因 | 改动与证据 |
| --- | --- | --- |
| versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/ui/editor/EntityEditorLayout.java（新增）及RealityEntityEditorScreen.init | 当前GUI尺寸下原编辑器占满宽度，JEI没有可用侧栏，虽加载却不便选材料 | 有JEI且宽度足够时预留112 GUI像素；编辑器上限500，窄屏保护；实际427×240 GUI下侧栏、输入、保存同屏。 |
| 同模块src/test/java/com/reality/neoforge/client/ui/editor/EntityEditorLayoutTest.java | 布局取决于有无JEI和窗口大小，需防回归 | 新增4项测试：小窗侧栏、大窗上限、无JEI居中、过窄降级；全部通过。 |
| 同模块src/main/java/com/reality/neoforge/compat/jei/RealityEntityGhostIngredientHandler.java | 仅判断visible可能向已禁用字段提供拖放目标 | 目标要求visible且active，不接收等待服务器/高级规则保护中的字段；本项未冒称已做GUI禁用态自动化。 |
| 同上 | 自动拖动失败不能凭静态代码猜原因 | 可选系统属性reality.debug.jeiDrag默认false，开启后记录解析/目标/接收，重复悬停去重。用户手动尝试后两次accepted minecraft:sheep；自动手势为何没完成未定位，不改正确实体转换逻辑。 |
| artifacts/、INSTALL_JEI.md、THIRD_PARTY_NOTICES.md、licenses/JEI-MIT.txt | 原runtimeOnly只让开发环境加载JEI，单独Reality发行包不会替用户安装JEI | 独立附带19.21.0.247原始JEI JAR及MIT许可；不进JarJar，不成为核心依赖。 |
| scripts/package-entity-release.ps1 | 原脚本绑定R1文件名/hash；直接复用会混旧包或拒绝新包 | 显式revision/已验证hash参数，白名单只收入本轮两JAR；生成源码ZIP和纯安装ZIP，拒绝覆盖历史输出。 |
| 根交接文档和evidence/r2/ | R1曾写413测试、未装发行实例，不能沿用为本轮现状 | 新增4测试后总417/109套件；2/2真服；正式发行实例启动和JEI同屏已观察。R1根文档先复制到docs/history/entity-stabilized-r1/。 |

最终clean build于约10:42完成，exit0，39秒，29任务（28执行/1最新）。最终JAR SHA256为E95F5942559D03ACC324697E2782CF26F076BCCB186C55EC661F0888A77DA355。详细原始XML/日志及证据范围见MODULE_REGRESSION.md和ACCEPTANCE_EVIDENCE.md。

保留问题：两次glfw.dll原生崩溃尚未定位，双实际客户端未完成。不要把新的手动JEI接收日志扩大成全部实体交互/追击/双端通过。QA启动脚本也不是已验收的一键启动器，未随交付附带。

以下修复表是R1稳定化基础，仍保留在当前代码；R2没有全面重写实体逻辑。

## 用户已确定的规则

- 保留同一个真实实体 UUID、位置、移动路径、速度和死亡结算。
- 玩家可以看到不同外观、名称、发光、满血数值，以及受到不同伤害、拥有不同右键权限。
- 生命共享剩余比例：A 满血 100、B 满血 200，A 有效伤害 50 后分别剩 50/100；B 再有效伤害 50 后分别剩 25/50。
- 可以主动追击 A、忽略 B。优先稳定实体系统并接好变量、规则、事件、物品。
- 原有配置是可重建的测试配置，不提供旧实体编辑格式迁移；但新版本正常编辑仍不得误删无关规则或提前发布无关草稿。

## 修复位置和原因

下列 Java 路径以各模块的 src/main/java/com/reality 为起点。

| 修复 | 主要位置 | 原因与结果 |
| --- | --- | --- |
| 局部发布事务 | common/common/rule/publish/RulePublishService.java 的 publishScoped | 原实体保存会删除同目标全部规则并发布整个草稿。现在使用已发布版本校验、仅替换编辑器归属集合；不发布其他草稿，拒绝本目标未发布的高级修改。 |
| 编辑领域模型 | common/common/editor/entity/EntityRuleEditorService.java | 个体和类型分离；完整身份 SHA-256 生成稳定 ID；显式三态布尔；保护无法往返的高级条件/动作/定时配置；上限 32 阶段。 |
| 网络保存与回执 | versions/neoforge-1.21.1/neoforge/network/editor/ServerboundConfigureEntityTargetPayload.java、ClientboundEntityEditorResultPayload.java | 解码先限制长度和数量，提交前校验权限、版本、变量与注册实体。非法输入不回退为 SAN；服务端确认才报告成功。 |
| 编辑 UI | versions/neoforge-1.21.1/neoforge/client/ui/editor/RealityEntityEditorScreen.java | 两个作用范围各自保留草稿，增加战斗/态度页和超时/冲突提示。实机发现背景被 Screen.render 再次绘制、导致标签模糊，改为单次背景后绘制控件。 |
| 属性优先级 | common/common/entity/EntityRuleResolver.java、EntityRuleIndex.java | INSTANCE > GROUP/TAG > TYPE > GLOBAL，同层按既有优先级。逐属性取首个明确值，false 不再被当成未配置。只索引相关属性，不逐帧扫描全规则。 |
| 上下文 | common/common/entity/EntityEvaluationContext.java、versions/neoforge-1.21.1/neoforge/entity/EntityRealityService.java | 服务端读取 observer/player_self、target/holder、world/global，包含实体类型标签、真实时间/光照。实机发现新玩家默认 SAN 没有落入稀疏 snapshot，改为按 Holder.has/get 延迟读取默认值；实体/世界缺失变量仍是缺失，不补成零。 |
| 共享生命 | core/core/entity/SharedEntityHealth.java、versions/neoforge-1.21.1/neoforge/entity/EntityCombatHooks.java | 原生 Health/MaxHealth 是唯一比例。玩家攻击在伤害减免阶段后换算为原生单位；对玩家伤害倍率在减免前应用。无满血覆盖时不干预玩家攻击。保留超额伤害，不重复 kill。 |
| 主动区别对待 | versions/neoforge-1.21.1/neoforge/entity/EntityAttitudeHooks.java | 保留原生 AI，增加有条件的单一近战追击 Goal。拒绝 IGNORE 目标，变量变化后释放目标；右键通用与特定交互都由服务端拒绝。实机绵羊崩溃证明不能无条件读取 Brain.ATTACK_TARGET，现先检查记忆已注册，并加入真服回归。 |
| 每玩家同步 | versions/neoforge-1.21.1/neoforge/entity/EntityProjectionTracker.java、network/entity/ClientboundEntityProjectionPayload.java | 仅对玩家已跟踪的实体同步解析结果，不广播私有 Holder 变量。每 5 tick 轮询最多 64 个实体，只发送变化；离开跟踪、换维度、登出清理。 |
| 客户端生命周期/显示 | versions/neoforge-1.21.1/neoforge/client/state/ClientEntityProjectionCache.java、client/render/entity/*、mixin/client/EntityGlowMixin.java | 清理换世界/实体移除缓存。每只真实实体独立伪装模型；渲染成功后才取消原模型，失败限频记录并回退。发光只覆盖渲染查询，不修改真实同步标志。血量以附加名称显示。 |
| 零值存在性 | versions/neoforge-1.21.1/neoforge/client/state/ClientObserverStateCache.java | 首次赋值 0、从 snapshot 移除变量都触发监听，避免条件缓存遗漏。 |
| JEI | versions/neoforge-1.21.1/neoforge/compat/jei/EntityIngredientConverter.java、RealityEntityGhostIngredientHandler.java、RealityEntityScreenHandler.java | 刷怪蛋转为实体类型而非物品 ID；普通材料拒绝。屏幕未初始化时不向 JEI 报告 0×0 几何。 |
| 召唤扣物品 | versions/neoforge-1.21.1/neoforge/item/reality/RealityEntitySpawner.java、RealityItemInteractionHandler.java | 两个生成入口复用位置/注册/碰撞/边界检查，addFreshEntity 真正成功才扣 1 个物品。其他 Mod 取消生成时不扣物品、不报成功。 |
| 平台隔离和资源 | versions/neoforge-1.21.1/neoforge/item/tool/CreatorToolItem.java、client/ui/editor/CreatorToolScreens.java、assets/reality/models/item/creator_tool.json | Minecraft 客户端操作移入客户端桥；补上原来缺失的权杖模型。 |
| 测试种子 | versions/neoforge-1.21.1/neoforge/rule/NeoForgeRuleLifecycleManager.java | 不再在空规则集启动时自动添加 M6 石头变钻石测试规则；清空后的世界不再被重新污染。保留其他旧模块，不宣称其全部重审。 |

上表使用“模块/包内路径”简写，例如 common/common/entity 指 common/src/main/java/com/reality/common/entity；versions/neoforge-1.21.1/neoforge/entity 指该版本模块 src/main/java/com/reality/neoforge/entity。

## 后续 AI 必须知道的边界

1. 不增加第二套 HP 数据库。原生回血、环境伤害和无玩家归因的 DAMAGE/HEAL/KILL 动作继续使用原生单位；规则事件的 damage_amount 仍是实际原生结算量，不冒充玩家显示单位。
2. 本轮不更改玩家自己的原生最大生命，不把每玩家外观大小变成每玩家碰撞箱。模型变化后仍使用真实实体碰撞和射线命中。
3. HOSTILE 是普通 Mob 的通用近战追击：32 格筛选最近合格玩家，排除创造/旁观，初次需要视线；导航倍率统一 1.0。有原生攻击属性时使用原生攻击，无攻击属性的被动生物采用 2 点基础近战伤害，再走玩家倍率。NoAI 实体不追击。
4. IGNORE 是不将该玩家作为攻击目标，不是免疫爆炸、溅射、已经飞出的投射物或任意其他 Mod 自定义攻击。特殊 Brain/Boss/第三方实体不承诺全部兼容。
5. 吸收护盾和护甲仍由原生伤害管线处理；显示附加血条是原生生命比例，不把吸收盾计入分母。不要宣称任意第三方血条 Mod 自动显示本框架数值。
6. 客户端只收自己的解析结果。高密度场景按轮询预算延迟刷新；未做万人/高密度性能验收。一个玩家跟踪超过 64 只时可能超过 5 tick 才轮到某只。
7. 外观“空白”为继承，不表示强制清除低优先级名称/模型。发光、交互有继承/开/关三态；态度还有显式原版 DEFAULT。
8. 实体编辑器不平铺高级多条件规则，发现无法往返的自有规则会保护性禁用编辑。当前界面无独立优先级输入，新增阶段序号越后优先级越高；高级编辑可管理优先级。
9. 协议版本升为 2。客户端和服务器必须同一构建，不混装旧协议包。program/data/resource 版本未冒充新里程碑版本。
10. GameTest 类 EntitySystemGameTests 仅供开发，发行 JAR 排除该类；测试在 run-entity-test 独立世界，不在用户存档里自动执行。
11. 本轮未实现完整物品—方块—实体—掉落身份闭环、专属恐怖怪物 AI、复杂交易重写或全 Mod UI 重构。不得把输入蓝图写成已完成能力。

## 验证与后续验收

最新执行结果以 MODULE_REGRESSION.md、ACCEPTANCE_EVIDENCE.md 和 evidence/ 为准。静态检查、JUnit、GameTest、实际客户端 UI 和双人真人体验分开记录。

玩家验收重点：同一 UUID 的两种外观/满血、共享比例与一次死亡、追 A 放过 B、切换变量即时变化、重进世界保留配置。创作者验收重点：个体与类型互不覆盖、保存反馈明确、错误不覆盖旧规则、三态设置可以重新打开。

## 来源

- 原 ZIP：reality-framework-entity-system.zip
- 原 SHA-256：F29889ABCCAFB7FF689FD227BCF0E72BDC55DE6AF909185277E7483E3D414A9F
- 原 ZIP 未修改。实现位于独立 reality-framework-entity 目录。
