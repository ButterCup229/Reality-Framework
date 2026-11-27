# M2.5 / T18 修订执行计划与验收规则

## 目标

把当前已存在的通用 Variable / Event / Action / Script 基础，收束成创作者实际可以安全配置、发布、重启后仍生效的系统。完成后，普通 GUI 与高级脚本共享同一份服务器权威执行链。

本计划不替代 M3 的视觉渲染工作；皮肤、模型、碰撞等视觉/实体 Reality 效果继续在 M3+ 接入。

## 阶段 A — 先完成数据模型和正式存储

交付：

1. `EventDefinition`、Condition Tree、TargetSelector、ActionList、Script 的 versioned JSON schema（包含 `dataVersion`，Script 另含语言/schema 版本）。
2. Draft 与 Published 独立存储、原子写入、未知/旧数据迁移或明确拒绝策略。
3. WORLD / ENTITY / REALITY_OBJECT Holder state 的实际持久化边界；对 item、copy、split、merge 制定一致策略。
4. Scheduler GAME_TIME / ACTIVE_PLAY_TIME 的重启策略：持久化或明确“服务器重启重置”的产品规则，不能隐含。

自动验收：保存/重载不丢 condition、selector、action 或 script；老数据行为明确；写失败不替换旧 published 数据。

人工验收：关闭服务器后重开，已发布 Event 与 Script 状态仍能被创作者查看且未丢字段。

## 阶段 B — 服务器权威发布与执行接线

交付：

1. server startup 加载 published Event/Script，注册到 `EventDispatcher` 与 `GlobalSchedulerService`。
2. OP/creator 权限下的 save draft / validate / publish / rollback 网络协议；所有请求在服务端重新校验。
3. Script 的 AST action 通过同一 Action validator/dispatcher 执行；不允许客户端直接写 Holder 或调用游戏 Action。
4. Event/Script trace：只记 debug 所需的 id、duration、selector count、actions/errors/budget，避免默认磁盘日志爆炸。

自动验收：普通玩家网络伪造发布被拒；坏 script 可保存草稿但不能 publish；旧 published 脚本在坏草稿存在时继续运行。

人工验收：创作者在 UI 中完成 draft -> validate -> publish -> restart 后仍生效；普通玩家只能查看允许的数据。

## 阶段 C — 补齐事件、selector 与 Holder 语义

交付：

1. Hook：break complete、place complete、pickup、equip、unequip、interact、player leave、day changed；明确事件 instance key。
2. Selector adapter：entity type、tag、radius；设 selector 上限和 trace，绝不全世界每 tick 扫描。
3. 变量范围策略：所有 Holder 的 definition/binding 与 SET/ADD/RESET/CLAMP 统一，Item/Entity 不可绕过范围或 NaN 保护。
4. Item：不可堆叠 NBT 路径写 game smoke；若要支持 stackable，先设计可验证的 merge/split 承继规则。

自动验收：事件 exactly-once、condition false 不 action、目标不匹配不误伤 observer、range/NaN 行为一致。

人工验收：两把剑、吃/喝、复合条件、all players selector 和实体 tag selector 在单人与 LAN 中分别验证。

## 阶段 D — 正常 UI 与高级脚本 UX

交付：

1. Normal GUI：Variable Binding、Event、Global Event、Condition、Selector、Action 编辑及当前支持度提示。
2. Advanced GUI：服务器执行警告、草稿/发布状态、错误定位、不能表达时标 Advanced Only。
3. 普通 GUI 生成的 IR 和 Script AST 最终都是同一 publish/runtime 模型；不强制 script 反向还原为 GUI。

人工验收：非技术创作者无需 Java 代码，可完成“SAN 每在线 10 秒 -1、吃完苹果 +10、剑杀怪 kill_count +1、低 SAN + 高 kill_count 后剑附魔/玩家 buff”。

## Gate 2.5 放行标准

只有全部满足才解除：

- 数据正式持久化且发布/草稿隔离；
- PLAYER / ITEM / ENTITY / WORLD 的承诺范围真实可用且已文档化；
- Event -> Condition -> Selector -> Action 可由服务器加载的定义驱动；
- Script sandbox、预算、validation、server publish 和同一 Action path 都可用；
- 关键事件和 selector 有 exactly-once / 性能边界；
- 完整自动测试通过；
- dedicated server 或 integrated server 的关键 smoke 已实际运行；
- 创作者与玩家的人工案例均通过并记录证据。

在此之前保持 `PARTIALLY_IMPLEMENTED`，不能仅凭 build 或 UI 截图放行。
