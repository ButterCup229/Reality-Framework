# CODEX 审查与修复记录 — T18 / Gate 2.5

## 审查结论

**状态：`PARTIALLY_IMPLEMENTED`。**

T18 的通用领域模型、条件、事件分发、基础定时器和受限脚本 AST 已经存在；但当前版本尚未把完整的 T18 规则/脚本定义接到正式的服务器持久化、发布和运行链路。因此不能解除 **Gate 2.5**，更不能把“UI 能打开”或“全工程能编译”说成创作者功能已完成。

已确认保留：T00 的三层工程边界、T01 的普通 VariableDefinition/SAN 语义、T02 玩家存档、T05/T08 已有规则模块都没有被重做或删除。

## 本次发现并已修复

| 问题 | 风险 | 修复位置 | 修复结果 |
| --- | --- | --- | --- |
| 物品 Holder 用 `System.identityHashCode` | 重启后失效；同类物品可能串状态；无法支持剑的 kill_count | `NeoForgeHolderBridge.java`、新增 `NeoForgeItemStackVariableHolder.java` | 不可堆叠物品改用自身 `CUSTOM_DATA` 中的 UUID 与变量表。复制物品继承一个值快照后会获得独立运行期 UUID；堆叠物品明确不作为“伪逐件 Holder”。 |
| PLAYER Holder 另建内存 Map | T18 事件中的 SAN 与原有 HUD/UI/存档不是同一份值 | 新增 `NeoForgePlayerVariableHolder.java`；`RealityMod.java`；`NeoForgePlayerStateManager.java`；`PlayerVariableState.java` | PLAYER Holder 直接转接 T02 `PlayerVariableState`，继续使用已有 clamp、同步和 world/reality/data 玩家存档。reset 也会同步客户端。 |
| 通用 Holder/Action 接受 NaN 或 Infinity | 异常值可污染事件、持久化或网络后续路径 | `SimpleVariableHolder.java`、`ActionDefinition.java`、`AutoBindingDefinition.java` | 拒绝非有限输入；新增回归测试。玩家变量仍由已有 `VariableDefinition` 完成 clamp/NaN 回退。 |
| 复杂 selector 没有真实解析时悄悄回退为观察者 | “影响所有玩家/实体”的规则可能错误修改触发者 | `EventDispatcher.java`、`VariableHolderService.java`、`RealityMod.java` | 删除错误回退；无适配器解析时返回空目标。实现已材料化 PLAYER Holder 的 `ALL_PLAYERS_WITH_VARIABLE`；实体按类型/标签/半径仍明确待接入。 |
| 击杀/完成使用没有事件去重；完成使用不区分吃/喝 | 一次事件可能多结算；无法配置 ON_EAT/ON_DRINK | `EventContext.java`、`EventDispatcher.java`、`NeoForgeEventBridge.java` | 增加有上限的 occurrence 去重键；击杀和完成使用使用稳定键。Finish-use 额外分发 `ON_EAT_COMPLETE` 或 `ON_DRINK_COMPLETE`。新增 PLAYER_JOIN 与 WORLD_LOAD 基础桥接。 |
| ACTIVE_PLAY_TIME 登出时清零 | 玩家重连即可规避“在线满 N 秒/小时”的 interval | `GlobalSchedulerService.java` | 登出仅停止计时，不删除累计值；新增重连回归。 |
| Script AST 直接修改 Holder | 脚本可绕过正式 Action/变量校验路径 | `RealityScriptAst.java`、`SandboxedScriptEngine.java` | `x =` / `+=` / `-=` 现在编译为 typed `SET_VARIABLE` / `ADD_VARIABLE` Action；执行结果只交出动作清单，必须由服务器的同一 Action pipeline 执行。补上源码/行数上限与未闭合 block 拒绝。 |
| Script UI 把会话内字符串称作“保存脚本” | 创作者会误以为已发布且服务器会执行 | `RealityScriptEditorScreen.java` | 文案改为“本地暂存（未发布）”，明确不发送服务器、不生效。 |
| EventRuleStore 保存时丢弃 Condition | 保存后重启/读取会静默把多变量条件删除 | `EventRuleStore.java` | 当前 JSON schema 还不能完整序列化 condition/script 时，拒绝写入而不是破坏数据；新增回归测试。 |
| 物品目标的附魔 Action 只会附到玩家主手 | `HeldItem` 目标的附魔动作实际无效 | `NeoForgeActionExecutor.java` | Item Holder 目标直接取得实际 `ItemStack`，附魔属于原版持久性附魔 scope；PLAYER 目标仍使用主手。 |

## 本次自动化与静态验证

执行环境：Java 21，Gradle offline。

```text
.\gradlew.bat clean build --offline --no-daemon --console=plain
BUILD SUCCESSFUL
JUnit XML 汇总：185 tests, 0 failures, 0 errors, 0 skipped
24 actionable tasks: 24 executed
verifyJarJarLayout PASS：发行 JAR 含 metadata、common 与 core nested JAR
```

额外静态检查：`core/src` 与 `common/src` 中没有 `net.minecraft`、`net.neoforged` 或 `com.mojang` 导入，三层解耦仍成立。

注意：普通 JUnit Worker 不具备完整 FML 注册表，不能当作真实游戏来构造 ItemStack；物品 CUSTOM_DATA 的真实存档/复制验证因此列为下方游戏 smoke 的必测项，而不是伪称普通单测已覆盖。

客户端启动 smoke 已执行：NeoForge 1.21.1 开发客户端列出 `Reality Framework 0.1.0 (reality)`，并记录了客户端 Reality 目录、网络通道、HUD/key mapping 的注册及 `Common setup complete`。启动检查结束后已正常关闭客户端。此证据只证明模组能加载到主菜单；没有进入世界、没有点击 T18 UI、没有执行 Event/Script 人工案例。

## Gate 2.5 仍然阻塞的内容

这些不是小缺陷，任一项都不应被文档掩盖：

1. **正式定义链路未接通。** `EventRuleStore` 尚未由 `RealityMod` 生命周期加载并注册到 `EventDispatcher`；现有创作者 UI 也不能创建/发布 T18 的 Event、Condition、Selector、Action 定义。
2. **高级脚本仍是预览/本地暂存。** 没有服务端权限校验、草稿持久化、发布、重启恢复或服务器事件执行入口；不能称为可用的 Advanced Script 功能。
3. **完整 T18 持久化未完成。** Item 的不可堆叠变量已物理写在物品上；但 ENTITY、WORLD、REALITY_OBJECT 通用变量及 scheduler 累计时间没有正式存储/migration/dataVersion 方案。
4. **事件覆盖仍不完整。** 已接入 kill、damage、damaged、use/eat/drink finish、interval、player join、world load。`ON_BREAK_COMPLETE`、`ON_PLACE_COMPLETE`、`ON_PICKUP`、`ON_EQUIP`、`ON_UNEQUIP`、`ON_INTERACT`、`PLAYER_LEAVE`、`DAY_CHANGED` 仅有领域枚举或尚未接 Hook，不能在 UI 中宣称可用。
5. **selector 覆盖仍不完整。** `ALL_PLAYERS_WITH_VARIABLE` 只对在线且已材料化的 PLAYER Holder 可用；`ENTITIES_BY_TYPE`、`ENTITIES_BY_TAG`、`RADIUS` 需要 NeoForge 实体查询适配器，当前安全地返回空结果。
6. **动作覆盖有边界。** Potion、damage、heal、kill、物品持久性附魔已有 adapter；视觉 model/texture/glow/visible 仍只是 M3 接口日志，没有实际渲染/碰撞 Hook。
7. **人工体验尚未执行。** 本次没有声称完成 T18 的游戏内创作者与玩家操作测试，也没有以旧文档中无证据的“Gate 2 已人工验收”作为依据。

## 下一阶段正确的完成顺序

详见根目录 `M2_5_REVISED_EXECUTION_PLAN.md`。简要顺序是：先补齐正式 schema + server draft/publish/persistence，再把 published definitions 加载到 dispatcher/scheduler，之后接高级脚本的受权发布/统一 Action pipeline，最后补全 Hook/selector 并做真实游戏验收。

## 人工验收（完成阻塞项后必须执行）

1. 创建 SAN 定义和 Player auto-bind；新玩家默认 100，改值、退出重进后不被覆盖。
2. 用 10 秒 `ACTIVE_PLAY_TIME` 测试 interval；在线到阈值才 -1，离线不继续，重连后累计不丢。
3. 给两把不可堆叠测试剑设置 `kill_count`；分别击杀、背包移动、退出重进、复制后分别验证不串值。
4. 用 `Executor.SAN < 20 AND HeldItem.kill_count >= 5` 验证条件真/假两侧；动作只影响正确目标。
5. 用 Finish-eat / Finish-drink 验证各只结算一次；普通 use 不误当 eat/drink。
6. 验证创作者草稿、发布、重启恢复；普通玩家无法伪造发布或 Action。
7. 用 World x 的安全脚本和带 tag 的测试实体，验证 x=0 不执行、x=1 只影响目标 tag；无效草稿可保存或提示但 publish 必须拒绝，旧 published script 继续运行。

## 给后续 AI 的边界

- 不要新建平行 RuleEngine、平行 PlayerState 或“脚本专用”变量修改器；所有发布后的动作都进入现有 `EventDispatcher` / `ActionDefinition` 流水线。
- 不要把 stackable ItemStack 伪装成逐件持有变量。若将来要支持，必须先设计合并/拆分的确定性语义与迁移。
- Event/Script 持久化 schema 要包含 `dataVersion`；发布和草稿要隔离，写入保持原子性，未知字段保留或明确迁移。
- 只有真实服务端与游戏操作完成后，才可以将 T18 标记为 `IMPLEMENTED_AND_VERIFIED` 或解除 Gate 2.5。
