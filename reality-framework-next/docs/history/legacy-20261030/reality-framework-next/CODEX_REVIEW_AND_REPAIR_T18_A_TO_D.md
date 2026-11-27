# Codex 审查与修复记录 — T18 / Gate 2.5 阶段 A–D

## 审查结论

原始交付能够构建，但不能按原样放行：其交接文档和多处游戏内文字已损坏为 `?`，interval 调度把时间源从事件名称猜测且固定为 20 tick，普通脚本编辑器保存的事件匹配值通常不会命中实际 Minecraft 事件。以上会直接影响创作者操作与存档语义，不能只靠“209 个单测”掩盖。

本审查副本已修复并重新验证，当前建议状态为 `IMPLEMENTED_PENDING_HUMAN_ACCEPTANCE`。自动化与启动验收通过，但尚未完成创作者/玩家真实游戏操作，因此 **不解除 Gate 2.5，也不建议进入依赖其玩法体验结论的下一 Gate**。

## 发现、原因与修复

| 编号 | 原问题与影响 | 修复位置 | 修复理由 |
| --- | --- | --- | --- |
| R1 | `AI_HANDOFF.md`、`MODULE_REGRESSION.md` 以及脚本 UI/服务端提示存在大量 `?` 和控制字符。非技术用户无法理解交付或错误。 | 两份根文档；`RealityScriptEditorScreen.java`；`ServerEventRuleEditorHandler.java` | 全部改为 UTF-8 可读中文，并将报告结论改为与证据一致的状态。 |
| R2 | interval 通过 `eventId.contains("active")` 猜时间源，并统一注册为 20 tick；重启后只恢复活跃时间，不恢复上次触发位置。规则含义和实际保存不一致。 | `EventActionRule.java`；`EventRuleStore.java`；`GlobalSchedulerService.java`；`JsonSchedulerStorage.java`；`RealityMod.java` | interval 现在必须保存 `TimeSource + intervalTicks`；调度状态保存游戏/活跃时间和触发位置，恢复后不把旧规则重新归零。 |
| R3 | 发布服务读取或保存异常时会回退为空草稿；存在用空数据覆盖已有发布规则的风险。 | `EventRulePublishService.java` | 启动读取故障被记录为初始化失败；编辑、发布、回滚均失败关闭，直到管理员修复世界数据。 |
| R4 | 规则/动作入库前没有足够服务器端语义检查。错误资源 ID、错误 selector 参数、重复 interval ID 等可能进入发布版本。 | `EventRulePublishService.java` | 添加规则数/动作数上限、变量/selector/动作参数、interval 和重复项校验。 |
| R5 | 事件桥接把本地事件的匹配值当成自定义名称，而真实触发使用 Minecraft 物品、方块、实体 ID；高级 UI 默认保存 `local_*`，大多数规则不会触发。 | `NeoForgeEventBridge.java`；`RealityScriptEditorScreen.java` | 桥接层传递真实资源 ID；UI 默认 `*`，interval 使用明确事件名。 |
| R6 | 任务要求“普通 UI”，交付只给了高级单行脚本编辑，且无法直观看到 event、selector、间隔设置。 | `RealityRuleEditorScreen.java`；新增 `RealityEventRuleEditorScreen.java`；`RealityScriptEditorScreen.java` | 加入普通事件/动作表单、三组预设、最多两条件 AND/两动作；高级编辑器改为多行。复杂模式仍明确留给高级编辑器。 |
| R7 | 非玩家 Holder 的定义范围保护不完整，实体没有平台层持久化 Holder。NaN/范围保护可能在玩家之外失效。 | 新增 `DefinitionConstrainedVariableHolder.java`、`NeoForgeEntityVariableHolder.java`；更新 `VariableHolderService.java`、`NeoForgeItemStackVariableHolder.java`、`NeoForgeHolderBridge.java` | 非玩家和物品写入统一走 `VariableDefinition`；实体稀疏变量写入持久化 NBT。`REALITY_OBJECT` 平台映射仍未实现，已明确延期。 |
| R8 | 脚本含 `&&` 或 `||` 时可能先被当普通字符串比较；分发时条件/脚本失败没有面向诊断的结构化结果。 | `SandboxedScriptEngine.java`；`EventDispatcher.java` | 布尔运算优先解析；分发结果带内存执行轨迹和错误原因，不写高频磁盘日志。 |

## 新增或更新的回归覆盖

- interval schema 持久化与旧缺失配置拒绝；调度状态恢复后不立即重复触发。
- JSON 调度器完整 v2 状态读写和 v1 迁移行为。
- 发布服务面对损坏存储失败关闭，面对错误动作参数拒绝发布。
- 脚本两个变量的 `&&` 计算。
- 分发条件失败、脚本错误的诊断轨迹。
- 通用非玩家 Holder 的 clamp 行为。
- NeoForge 网络 payload 的 interval 时间源/间隔 round-trip。

## 独立验证结果

```text
gradlew.bat clean build --offline --no-daemon --console=plain
BUILD SUCCESSFUL
24 actionable tasks: 24 executed

JUnit XML：218 tests，0 failures，0 errors，0 skipped（52 个报告）
core/common 平台 import：0
```

发行 JAR 已检查，含：

- `META-INF/jarjar/com.reality.common-0.1.0.jar`
- `META-INF/jarjar/com.reality.core-0.1.0.jar`
- `META-INF/jarjar/metadata.json`

客户端和专用服务器均实际启动到 Mod 已加载/服务器 `Done` 的日志节点。专用服务器随后由审查流程主动终止，所以常驻 Gradle 任务以进程退出值 `-1` 收尾；这不改变“已到达 Done”的启动证据，也不被计作构建成功。电脑交互环境没有可操作的 Minecraft 窗口，因此没有把客户端启动冒充成 UI 人工验收。

## 仍需人工验收与延期项

完整步骤见 `ACCEPTANCE_EVIDENCE.md`。必须验证普通表单、苹果/武器的精确匹配、两条件两动作、OP 权限、坏脚本保留旧发布版本、重启持久化、双玩家隔离和目标选择器。

以下内容不是本次“已完成”部分：Reality Object 平台持久化身份、视觉模型/发光/皮肤动作、每观察者视觉效果、普通编辑器无限条件/动作列表。后续 AI 不得把这些项目写入 T18 已完成清单。
