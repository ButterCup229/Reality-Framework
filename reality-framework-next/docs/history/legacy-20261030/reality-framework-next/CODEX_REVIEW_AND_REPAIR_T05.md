# CODEX 审查与修复报告 — T05

## 结论

原交付**不通过** T05 的任务边界：它有条件与动作原型，却缺少任务要求的抽象目标范围、逐属性合并、可追溯结算和加载顺序独立性；同时提前实现了规则文件、自动 Tick 副作用、即时开关命令与关闭集成服务器认证。

本包已完成修复。**T05（规则结算底座）通过，可进入 T06；M2/Gate 2 仍未完成，不应提前向玩家发布自动恐怖规则。**

## 修复项目

| 原问题 | 修复位置 | 原因与结果 |
| --- | --- | --- |
| 无 GLOBAL/TYPE/GROUP_OR_TAG/INSTANCE 范围模型 | `core/.../rule/model/Target*.java` | 加入平台无关的 key、描述符、选择器和范围优先级；没有 Minecraft 导入。 |
| 规则只能整体执行 action，无逐属性继承 | `RuleDefinition.java`, `common/.../RuleEngine.java` | 新增属性覆盖，按范围→priority→order→ID 逐属性结算。未修改属性保留基线。 |
| 无创作者可解释来源 | `RuleResolution.java`, `RuleTraceEntry.java`, `PropertyOverrideTrace.java` | 返回每条规则的命中/跳过理由、每个属性的应用/被覆盖情况及最终来源。 |
| 结果可能受注册/JSON 读取顺序影响 | `RuleEngine.java`, `DefaultRuleRegistry.java` | 结算显式排序；注册表输出也按 ID 稳定排序。 |
| NaN/Infinity 可进入测试用上下文 | `SimpleEvaluationContext.java` | 拒绝非有限变量和非法光照。 |
| 未经发布就自动扣 SAN、施加药水、写 `rules.json`、命令即时 toggle | 删除默认种子、JSON 存档、NeoForge Tick manager 与规则命令 | 这些能力属于 T06/T07/T08 的生命周期与适配工作；撤回后不会在新存档偷偷影响玩家。 |
| 交付额外把集成服务器认证设为 false | `RealityMod.java` | 删除非任务安全降级；M1 的已有 LAN/权限机制保持不变。 |
| 交接文档把 T04/T05 内容混在一起，并把 T06 指向错误的阶段内容 | `AI_HANDOFF.md`, `MODULE_REGRESSION.md`, `M2_REVISED_EXECUTION_PLAN.md` | 改为清晰的实际状态、验证证据和接续顺序。 |

## 验证

```text
gradlew.bat clean build --no-daemon --console=plain
BUILD SUCCESSFUL
24 actionable tasks: 24 executed

JUnit: 102 tests, failures=0, errors=0
JarJar: common/core nested jars and metadata present
```

还执行了静态边界检查：`core`、`common` 无 `net.minecraft`、`net.neoforged`、`com.mojang` Java 引入；不存在已撤回的 `NeoForgeRuleManager`、`JsonRuleStorage`、默认自动规则、`/reality rule` 或 `setUsesAuthentication(false)` 调用。

NeoForge 开发服务器也已实际启动到 `Done`：Reality 的世界目录和玩家变量服务正常初始化，日志只注册了既有 `/reality variable` 命令，未注册规则执行器。该测试没有做 UI/玩家体验断言，临时世界已从交付目录移除。

## 给下一位 AI 的不可回退约束

- 条件和变量引用必须保持通用；SAN/Fear 不能获得引擎特殊分支。
- 规则存档只能在 T06 的版本化发布边界内恢复；未发布草稿不可写入玩家体验。
- 平台对象只由 T07 adapter 转换为 `TargetDescriptor`，不要反向把游戏对象放入 core/common。
- T08 必须把 `RuleResolution.trace` 给创作者看；“显示的来源”和“玩家最终体验”需做端到端测试。
- T18 在 Gate 2.5 才扩展 Holder、事件/动作调度与脚本沙箱，不提前引入脚本执行。
