# 功能模块拆分交付

日期：2026-10-29。工程：`D:/Codex/恐怖mod/reality-framework-next` 与相邻 `creator-ui-prototype`。

## 已完成

- 646 个 Java 文件迁入功能包，85 个活跃网页模块迁入 `features/`；所有构建入口、测试引用、资源和现役工具同步更新。
- 业务分区：对象内容、建筑、玩家、视听、效果、触发、数值、规则、脚本、外观素材、编辑器、图与格式。core/common/版本接入/compat/脚本工作进程的上层边界保留，仍发布一个 JAR。
- 共享创作 JSON、素材容量校验、祖先路径保护、草稿字段读取与玩家生命周期分别有独立入口；玩家内部实现和生产存储的测试钩子不因拆包而全部开放。
- AE2 部件适配迁入 `compat/neoforge-1.21.1/.../compat/ae2`，可选类加载、原生数据保护与放置行为不变。
- 新功能边界检查纳入 build/check；前端测试输入包含 features；发行检查增加旧包残留、内嵌 core/common 与当前产物哈希、内嵌网页一致性检查。

维护入口：`reality-framework-next/docs/feature-modules-20261029.md`。业务包不是可单独装卸的 Mod；authoring 仍负责跨功能编排，既有渲染/网络平台目录保持职责。

## 验证结果

| 项目 | 结果 |
| --- | --- |
| 完整 Gradle build | `build-1.log`：成功，4m 5s；AE2 目录补齐及包检查后 `build-final.log`：成功，33s |
| core | 296 测试，0 失败，0 跳过 |
| common | 1546 测试，0 失败，10 跳过 |
| script-worker | 5 测试，0 失败，0 跳过（无源改动，Gradle 复用通过结果） |
| NeoForge 与兼容单测 | 535 测试，0 失败，0 跳过 |
| 合计 | 2382 测试记录，2372 通过、10 跳过，0 失败/错误 |
| UI 源码回归 | 90 脚本通过 |
| 隔离浏览器回归 | 外观/视听、建筑、删除、数值库、备份、语音变调共 6 组通过 |
| 功能边界 | 1578 个 Java 源文件与 85 个 UI 模块，0 违规；检查器正例/负例通过 |
| 发布包 | 旧 creator 根类及开发 GameTests/Smoke 无残留；嵌套模块、网页哈希一致 |

10 个跳过项：3 项需要显式启用的压力测试，7 项需要创建符号链接权限的目录保护测试。本轮没有游戏启动、多人、AE2/Axiom 实际放置或渲染 FPS 验收，不把纯重构宣称为性能提升。

原始 XML 按模块保存在 `test-results/`；完整跳过清单、JAR/网页哈希与浏览器日志位置见 `final-verification.json`。本轮已有失败编译日志保留，最终结果以 build-final 和 final-verification 为准。

## 源码审查

对照改动前 1570 个 Java 文件，1563 个在去除包名、导入、public 边界及明确共享入口改名后令牌等价。剩余 7 个文件逐项核对：

1. BlockAuthoringSourceStore：字段读取改用 DraftFields；缺失、null 与非法类型处理不变。
2. BlockInstanceOverrideStore：原祖先路径校验原样提取；调用位置不变。
3. ExternalCanvasCompiler：text 委托给相同实现的 DraftFields。
4. ItemBlueprintStore：原 Gson 配置和素材预算校验提取到共享模块；格式、容量、异常与调用次序不变。
5. GltfModelCompilerTest：使用公开的共享字段读取，不公开私有编译器。
6. BuildingMultipartCompat：移至兼容源码根；公开对外调用入口，place 降为内部 private；方法体不变。
7. ExternalRuleService：玩家启动/停止/刷新/tick 委托给 PlayerRuleRuntime，展开后顺序与原调用一致。

新增 JSON 回归使用 before 内原文件提取的固定构建器（源码 SHA 写在 fixture），比较结果、序列化文本及具体异常和原因链；路径测试不写入目标文件。

## 恢复与来源

- `before/` 包含迁移前实体文件与上一版已验证 JAR，`baseline.json` 记录原哈希；不是只留 Git 未跟踪文件清单。
- `final-java-moves.json`、`final-type-map.json`、`ui-moves.json` 记录迁移关系；`after/` 和 `final-source-sha256.json` 对应当前源码。
- 需要撤回时，先保留恢复时的新增编辑，再依据映射移除本轮新增目标并恢复 before 对应源文件与入口；不能整库 reset，也不能直接覆盖后续用户改动。
- `migrate.py`、提取/修复脚本属于本轮留档，不是日常构建入口，不能在已迁移源码上重跑。日常执行 `gradlew build --offline --console=plain`。

## 成品

构建 JAR：`e237123550853fe0da0de816f1a39350569a0dbb5ea3aceb46505f2d7e53562d`。

固定交付位置：`D:/Codex/恐怖mod/deliverables/reality framework.jar`。
目标客户端：`G:/Games/MC/.minecraft/versions/深空孤舰-建筑精修-v4/mods/reality framework.jar`。

安装结果与安装前进程检查另见 `install-result.json`；没有该成功记录不能据本文认定已经安装。未修改真实存档或 Gemini 工程。
