# CODEX 审查与修复记录 — T10 / M3 P1 不同玩家看到不同方块与刷新

## 审查结论

**代码结论：接受，但已修复。** 原始交付已具备 T10 的主要路线：本地观察者变量缓存、基于已发布规则的类型视觉解析、烘焙模型包装、阈值变化后 section 队列刷新，以及已加载区块处理。因此它不是“完全不符合”，不应要求外部 AI 从头重做。

但原交付存在会影响 T10 约束或会误导后续工作的缺口；本审查只做了可局部验证的修复，没有替代外部 AI 重写功能。修复后自动化验证通过；M3 P1 仍必须经过双玩家人工体验验收，故 **Gate 3 不解除**。

## 发现、原因与修复

| 编号 | 原问题与风险 | 修复位置 | 修复原因与结果 |
| --- | --- | --- |
| R-01 | 观察者变量跨阈值时，刷新服务遍历玩家视距内的所有已加载 section。它不是每 tick 扫描，但仍不符合 T10 要求的“受影响 loaded chunk/section 索引”，玩家视距变大时工作量无关地膨胀。 | `.../client/refresh/BlockVisualRefreshService.java`；`RealityMod.java`；`ClientBlockVisualManager.java` | 新增源方块类型到已加载 section 的反向索引、chunk load/unload 维护和规则驱动的受关注类型集合。变量变化只查询对应 source type 的 section；保留近处优先、去重和每 tick 4 section 预算。规则移除时会在丢弃旧索引前使原 source 的 section 失效，确保旧替代模型恢复。新增 `BlockVisualRefreshServiceTest` 防回归。 |
| R-02 | 登出时只清掉观察者变量，已发布规则、视觉映射和待刷新 section 仍可能留在客户端单例中。下一服务器或世界在同步到达前可能显示前一会话的视觉。 | `.../client/network/ClientNetworkEvents.java` | 登出同时清空规则缓存、视觉管理器和刷新服务，保证会话物理隔离。 |
| R-03 | `visual_block` 接受任意文本；格式错误的历史/手写规则可在解析期间抛出异常。更严重的是 renderer 实际只按 TYPE key 建图，却允许全局/分组/实例视觉属性，GLOBAL 甚至会在建图时因空 key 出错。 | `core/.../RuleValidator.java`；`common/.../BlockVisualResolver.java` | `visual_block` 必须是 `namespace:path`，且当前只允许 TYPE 目标；resolver 对历史坏文本安全忽略，并只建 TYPE 映射。新增 `RuleValidatorTest` 与 `BlockVisualResolverTest`。这是一项有意的范围收紧，不是假装已支持未实现的目标范围。 |
| R-04 | 根目录的 `AI_HANDOFF.md`、`MODULE_REGRESSION.md`、`ACCEPTANCE_EVIDENCE.md` 和 `SOURCE_MANIFEST.md` 都还是 T18 Gate 2.5 文本，包含与 T10 无关的实现、测试数和“人工已通过”声明；原 ZIP 也被扁平打包，违背自身交付指南要求。 | 根目录四份交接文件；本次输出 ZIP 布局；本文件 | 重写四份材料为 T10 的真实证据，明确人工未执行；保留旧审查记录不改写。输出 ZIP 只有 `reality-framework/` 根目录，并排除生成物。 |

## 未做的事情（防止误解）

- 没有改写服务端真实方块，也没有增加每方块/每观察者网络同步。
- 没有把 T10 扩展为全局、分组、实例的视觉系统；那些范围现在被显式拒绝，等待拥有位置/标签语义的独立任务。
- 没有把客户端加载烟测称为人工验收；无法通过静态或自动化手段替代两名真实玩家看到不同方块的体验。
- 没有删除或篡改历史 `CODEX_REVIEW_AND_REPAIR*.md`。

## 验证记录

```text
gradlew.bat clean build --offline --no-daemon --console=plain
BUILD SUCCESSFUL in 28s
24 actionable tasks: 24 executed

JUnit XML 汇总：232 tests，0 failures，0 errors，0 skipped（57 个报告）
```

附加检查：

- `core`、`common` 平台导入扫描为 0。
- 发行 JAR 含 `META-INF/jarjar/com.reality.common-0.1.0.jar`、`META-INF/jarjar/com.reality.core-0.1.0.jar` 与 `META-INF/jarjar/metadata.json`。
- `runClient` 已观察到 Reality Framework、网络载荷、按键和客户端初始化加载完成。测试客户端随后被审查流程主动终止，故常驻 Gradle 任务的最终 `-1` 是停止动作的退出值，不是启动崩溃。

## 后续 AI 必须知道的接口边界

1. `BlockVisualRefreshService.replaceTrackedBlockTypes(...)` 是规则变化到 loaded-section 索引的入口；不要绕过它而重新扫玩家视距。
2. `queueChangedBlocks(...)` 的输入是视觉解析前后实际改变的源方块类型；若映射没有变化，不得调用它。
3. `BlockVisualResolver.computeVisualMap(...)` 是当前渲染器的 TYPE 级契约。先扩展解析模型和测试，再扩展 `RuleValidator` 对 visual scope 的许可。
4. 客户端断开必须保持三项清理一致：观察者变量、已发布规则/视觉映射、section 刷新索引和队列。
5. 若后续 AI 修改交接材料，必须以当前任务为标题，记录实际执行的命令和人工验收状态，不得复制前一 Gate 的结论。

## Gate 建议

- T10 自动化代码审查：`ACCEPTED_WITH_REPAIRS`。
- M3 P1 / Gate 3：`IMPLEMENTED_PENDING_HUMAN_ACCEPTANCE`，**不放行**。
- 放行条件：`ACCEPTANCE_EVIDENCE.md` 中 C-01 至 C-06、P-01 至 P-02 的双玩家和性能体验均由用户完成并回传可审查记录；尤其验证 A/B 同看同一真实草方块而看到不同结果、只有状态变化者更新、切服无残留及交互不改真实方块。
