# Codex 审查与修复记录 — T07 + T08

## 结论

**接受但已修复。** T08 是 T07 的源码超集；已在 T08 工作副本中完成合并审查。架构、JarJar、自动化测试、客户端启动和专用服务器启动均通过。因为本会话无法取得原生 Minecraft 窗口的自动化控制权，C3 的创作者/玩家实际操作尚不能宣称完成；因此 **Gate 2 暂不解除**，等待 `AI_HANDOFF.md` 中的人工体验清单通过。

## 审查范围和事实

- 对照：`T07-目标ID和目标选择.md`、`T08-规则追踪和编辑器整合.md`、外部交付 handoff 与回归说明。
- `core`/`common` 静态扫描没有 `net.minecraft`、`net.neoforged` 或 `com.mojang` 导入。
- T07 的方块 TYPE/INSTANCE/tag、跨维度身份、实体 UUID 预留和结构化解释均存在并有自动测试。
- T08 的界面、服务端权限、网络 payload、RulePublishService 委托和 Trace 链路存在；没有 JSON 编辑器替代 UI。

## 修复项

| 问题 | 修复位置 | 修复原因 |
| --- | --- | --- |
| 未打 tag 的目标在 `GROUP_OR_TAG` 下会把 type key 当 tag，生成永远不命中的规则。 | `common/.../RuleEditorService.java`; `RealityRuleEditorScreen.java` | 现在必须使用真实捕获 tag 或创作者显式输入 tag；新增回归测试。 |
| `validateCandidate` 没有调用完整 `RuleValidator`。 | `common/.../RuleEditorService.java`; `RuleEditorServiceTest.java` | 现在 UI 前置校验与服务器领域规则一致，包含属性键长度等限制。 |
| 编辑器把坏的 priority/order/threshold 静默改为默认值，坏的变量输入可能在校验前抛错。 | `RealityRuleEditorScreen.java` | 明确提示并拒绝保存；合法的未保存表单规则会实时加入预览。 |
| 无权限用户仍能点击列表的启禁用、复制、删除。 | `RealityRuleEditorScreen.java` | 三类写按钮按客户端权限禁用，服务端 OP 2 检查继续作为权威防线。 |
| 负数回滚版本可能进入 T06 存储路径；多创作者写入后只有发起者刷新草稿。 | `ServerboundRollbackRulesPayload.java`; `ServerRuleEditorHandler.java`; `RuleEditorNetworkPayloadTest.java` | payload、UI、服务器均拒绝负数；草稿更新同步给在线创作者，普通玩家不接收草稿。 |
| T07 `TargetSelectionService` 没有接入实际 UI，规则屏幕会在无真实目标时伪造草方块。 | `RealityRuleEditorScreen.java` | UI 现直接使用该 service；捕获控件可左/右键，且无世界目标时拒绝建立“假目标”规则。 |
| 四个启动脚本写死外部交付者的 `D:` 工程位置。 | `启动游戏.bat`、`启动客户端1_Player1.bat`、`启动客户端2_Player2.bat`、`双开联机测试.bat` | 改为 `%~dp0`，解压到任何目录后仍可启动当前工程。 |

## 验证

```text
gradlew.bat clean build --offline --no-daemon --console=plain
BUILD SUCCESSFUL in 28s; 24 actionable tasks

JUnit XML totals: 152 tests, 0 failures, 0 errors, 0 skipped
JarJar: META-INF/neoforge.mods.toml; common/core nested jars; metadata.json
Client smoke: NeoForge 1.21.1 loaded Reality Framework, registered keys/HUD/network.
Server smoke: server reached “Done”; initialized world/reality, PlayerStateService, RulePublishService v0.
```

## 给下一位 AI 的边界

- 不要将草稿直接当作已发布规则，也不要绕过 `RulePublishService` 写 JSON。
- 玩家端只观察发布结果；创作者草稿只能发给通过 OP 2 的创作者。
- T18 才扩展通用 Holder/事件/动作/脚本；不要在这里加入硬编码 SAN 效果或每 tick 全世界扫描。
- 人工 C3 未通过前，不要把 Gate 2 标记为完成。
