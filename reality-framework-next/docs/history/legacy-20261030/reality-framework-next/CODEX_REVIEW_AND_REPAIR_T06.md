# CODEX 审查与修复报告 — T06

## 结论

外部交付的主体方向正确：草稿/已发布分离、校验、存储、版本和历史回滚都已具备。但原样**不能直接放行**，因为 published snapshot 的不可变性可被绕过，且历史写入错误会造成发布报告与磁盘实际状态不一致。

修复并验证后：**T06 通过，可进入 T07；M2 / Gate 2 不放行，仍需 T07 与 T08。**

## 修复项

| 问题 | 修复位置 | 结果 |
| --- | --- | --- |
| `RuleSet` record 的公开构造器可持有外部可变列表/Map，或接受不一致索引 | `core/.../RuleSet.java` | 所有构造路径排序、复制、冻结并核验索引；已发布快照不能被外部集合篡改。 |
| 历史快照写入失败时新版 published 文件可能已经落盘 | `common/.../JsonRuleStore.java` | 先准备历史，再原子替换 published；替换失败清理本次新历史，失败不会让线上文件悄然换版。 |
| 版本加一会在极端上限溢出 | `common/.../RulePublishService.java` | 发布和回滚在 `Long.MAX_VALUE` 安全拒绝。 |
| 历史文件被非正常方式写入非法内容时仍可回滚到线上 | `RulePublishService.java` | 回滚前重走规则校验，失败零切换。 |
| copy API 可覆盖同 ID 的其他创作者草稿 | `core/.../RuleDraft.java` | 已拒绝目标 ID 已存在的复制。 |
| 没有实际并发发布回归 | `RulePublishServiceTest.java` | 4 个并发发布断言 v1-v4 唯一连续，并验证历史列表。 |

## 证据

```text
gradlew.bat clean build --no-daemon --console=plain
BUILD SUCCESSFUL
24 actionable tasks: 22 executed, 2 up-to-date
JUnit: 128 tests, 0 failures, 0 errors
```

发布 JAR 保有 `common`、`core` JarJar 嵌套包与 metadata。`core/common` 无平台导入。NeoForge 开发服务器启动到 `Done`，真实世界路径下 `RulePublishService` 初始化为 v0、空草稿；测试世界未进入交付包。

## 剩余风险与后续

T06 完成的是生命周期和存储，不是玩家效果。T07 必须把游戏对象安全转换为 `TargetDescriptor`；T08 必须把草稿/发布/回滚和 trace 做成创作者可理解的确认流程。到那时再做多人、重启、发布回滚与玩家实际体验的端到端验收。
