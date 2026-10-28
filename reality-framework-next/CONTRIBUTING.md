# 开发与维护

当前代码在本目录，网页源码在相邻 `../creator-ui-prototype/`。输出仍为一个 `reality framework.jar`。从本页进入，按需查源码和相应功能说明。

## 快速定位

| 要做的事 | 先看哪里 |
| --- | --- |
| 找功能目录与公共接口 | [功能模块](docs/feature-modules-20261029.md) |
| 卡片、草稿、生成、应用、实例编辑与效果事务 | [统一创作流程](docs/unified-authoring-pipeline-20261029.md) |
| core/common/版本/兼容边界 | [架构说明](docs/ARCHITECTURE_AND_VERSIONS.md) |
| 网页源文件与加载顺序 | [网页说明](../creator-ui-prototype/README.md)、[模块清单](../creator-ui-prototype/ui-modules.json) |
| 最近改动、已验证范围 | [CHANGELOG](CHANGELOG.md) 中对应证据目录 |
| 成品命名、备份与安装 | [交付规则](DELIVERY_POLICY.md) |
| 程序、协议、存档和资源版本 | [gradle.properties](gradle.properties)，不从旧报告抄版本 |

功能包按建筑、内容、玩家、视听、触发、效果、数值等划分；源路径全表集中维护在功能模块文档，不在各交接文件重复列一遍。

## 开发顺序

1. 确认当前问题和实际保存状态，查相关调用方、入口及测试。不要用旧示例替代用户当前画板。检查未跟踪文件和其他尚未完成的工作。
2. 明确哪些层受影响：网页编辑 → 草稿/编译 → 游戏接入 → 执行/存储/客户端显示。只有相关环节需要修改。
3. 新代码加入所属功能。复用 CreatorJson、VisualAssetBudget、AssetPayloads/AssetBundle、SafePathAncestors、PlayerRuleRuntime 等入口；内容校验和规则目录查询使用对应功能入口，不再借用大服务类内部方法。新公共入口说明参数含义、生命周期及线程要求。
4. 修复真实行为的回归，保持身份、作用域、权限、不同玩家视图、取消与恢复、原生功能方块数据保护。不要为通过测试放宽契约或把内部方法全部公开。
5. 自查调用链与差异，完成适用验证，再更新文档和交付。对未验证的游戏/多人行为直接注明。

网页新增模块同时登记 `ui-modules.json`；以 `features/` 下源文件为准，生成的 index.html/studio-generated.html 不手改。默认值、前后端校验与存储格式必须一致。修改网络/存储格式时明确兼容策略及版本影响，不因重构就随意升降版本。

## 验证命令

要求 Java 21、Node.js，使用工程自带 Gradle Wrapper。本机最近验证的 Java 路径如下；其他机器使用实际安装路径，不依赖这个用户名。

```powershell
# 在 reality-framework-next 中
$env:JAVA_HOME = 'C:/Users/13651/.jdks/temurin-21.0.11'
.\gradlew.bat verifyFeatureModules --offline --console=plain
.\gradlew.bat :core:test :common:test --offline --console=plain
# 交付前包含平台、网页、模块边界与 JAR 检查
.\gradlew.bat build --offline --console=plain
```

需要先定点验证时，可以使用 Gradle `--tests` 选择实际类名；按本次改动选相关用例，不固定重复全部性能循环。`--offline` 要求依赖已缓存。

```powershell
# 在 creator-ui-prototype 中；单独修改网页时
node .\build-ui.cjs
node ..\reality-framework-next\tools\test-editor.cjs --report ..\deliverables\本次任务\ui-tests.json
```

涉及交互时选相关 `*-browser-test.cjs`。运行前看其 REPORT_DIR 环境变量，把输出放入本次证据目录，避免覆盖旧证据；这些脚本使用隔离页面，不应转接到真实游戏编辑器。完整 Mod 构建自动重建并内嵌网页。

`verifyFeatureModules` 检查包路径、依赖边界与网页清单，`verifyJarJarLayout` 检查旧类残留、开发类泄漏及嵌套模块/网页哈希。它们不是游戏体验或性能测量。

## 证据与交付

- 有实质代码变更时，在 `../deliverables/<任务名-日期>/` 保存本批改动前文件（含未跟踪文件）、最终源码映射/哈希，以及必要的命令、退出码、日志、XML/网页结果和限制说明。小型文档变更可只保存原文件及链接检查结果。
- 相同最终源码的已有有效测试可以复用，但标明是否重跑；不要混用旧运行的性能数字或把 common 回归写成全项目通过。
- 更新 CHANGELOG，用日期和功能描述关联证据；是否已经安装以实际安装记录为准。
- 交付按 DELIVERY_POLICY 执行。多人、图形客户端或性能测试需要相应环境证据，不能由单测代签。

## 文档与许可证

新增功能时更新对应说明；模块、接口和命令变化才修改结构指引。AI_HANDOFF、SOURCE_MANIFEST、MODULE_REGRESSION 的旧 R4 正文是历史材料。

项目元数据当前声明 MIT，第三方声明在 THIRD_PARTY_NOTICES.md 与 licenses/；项目根尚缺独立 LICENSE 正文，正式对外发布前需明确版权署名并补齐。不要把第三方许可复制成项目自身许可，也不要在普通功能维护中擅自改授权。
