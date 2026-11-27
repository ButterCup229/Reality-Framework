# 开发与维护

当前代码在本目录，网页源码在相邻 `../creator-ui-prototype/`。输出仍为一个 `reality framework.jar`。从本页进入，按需查源码和相应功能说明。

## 快速定位

| 要做的事 | 先看哪里 |
| --- | --- |
| 找功能目录与公共接口 | [功能模块](docs/FEATURE_MODULES.md) |
| 卡片、草稿、生成、应用、实例编辑与效果事务 | [统一创作流程](docs/AUTHORING_PIPELINE.md) |
| 建筑持久化、查看／编辑及恢复 | [建筑存储与游玩恢复](docs/BUILDING_STORAGE_AND_PLAY.md) |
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

性能方案先查已有实现：对照当前耗时，检索同版本原生能力、已有依赖和成熟游戏／开源项目的公开实现；记录来源、版本、许可证、采用部分与不适用部分，再决定复用或适配。优先减少运行时重复工作，不把更换文件后缀、增加线程或引入 API 本身当作优化成果。以本工程的阶段耗时、长帧和资源峰值验证收益。

性能测试统一复用现有采集脚本（建筑整卡使用 `tools/run-outer-god-benchmark.ps1 -Hardware -FlowTrace`，按任务选择真实场景与方向）。每轮报告必须给出原方案／候选对比：结构与当前视野完成时间、平均FPS、p95/p99与最长帧、CPU/最忙逻辑核/各关键线程、GPU利用率/频率/功耗、内存、TPS/MSPT及Mod阶段耗时。按同一时间窗口比较，缺失指标明示；固定镜头、移动、缓存状态、电源模式和后台负载分别注明，不能只报排序或解压微基准。已有原始采集可重新汇总，不为补报告重跑游戏。入口及口径见 [测试说明](docs/render-telemetry-runner.md)。

优化过程中，每项改动与当前开发工程改动前的版本对照。收尾时，以玩家当时实际安装在 G 盘“深空孤舰”的 JAR 为基准，核对 SHA-256，再与最终候选比较。优先复用能对应这个安装包且场景、设置和计时窗口一致的已有记录；需要补测时使用隔离副本。

通过 Gradle 运行开发版时，记录游戏实际加载的 Mod 类目录，并与本次构建的 JAR（含嵌套模块）逐类核对。每组档位一起归档配置文件、运行时读到的值和校验结果。回滚副本单独保存。

建筑切换的主对比窗口为发起切换至当前视野画面完成，包含排队、替换及光照/模型尾部。排除切换前加载和完成后的静止阶段；所有FPS、长帧、硬件和线程指标均使用这段窗口，不以整个运行或仅有方块写入的帧替代。

改动跨多个功能时，先从[跨功能维护入口](docs/FEATURE_MODULES.md#跨功能维护入口)查找实现。存储、网络和画板重构要把旧文件、消息注册顺序和跨板引用列入回归。

## 验证命令

要求 Java 21、Node.js，使用工程自带 Gradle Wrapper。本机最近验证的 Java 路径如下；其他机器使用实际安装路径，不依赖这个用户名。

```powershell
# 在 reality-framework-next 中
$env:JAVA_HOME = 'C:/Users/13651/.jdks/temurin-21.0.11'
./script-worker/prepare-dependencies.ps1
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

时序和实体 GameTest 会在各自的临时数据目录解压脚本引擎。退出这两个测试服后，用 `./tools/clean-script-test-runtimes.ps1` 预览重复副本，加 `-Apply` 才清理。工具独占两个测试世界的锁，并核对相对路径、目录结构和每个文件的 SHA-256，每种内容保留一份。返回对象含可复查的删除路径、保留路径和字节数。

- 有实质代码变更时，在 `../deliverables/<任务名-日期>/` 保存本批改动前文件（含未跟踪文件）、最终源码映射/哈希，以及必要的命令、退出码、日志、XML/网页结果和限制说明。小型文档变更可只保存原文件及链接检查结果。
- 相同最终源码的已有有效测试可以复用，但标明是否重跑；不要混用旧运行的性能数字或把 common 回归写成全项目通过。
- 更新 CHANGELOG，用日期和功能描述关联证据；是否已经安装以实际安装记录为准。
- 交付按 DELIVERY_POLICY 执行。多人、图形客户端或性能测试需要相应环境证据，不能由单测代签。

## 文档与许可证

新增功能时更新对应说明；模块、接口和命令变化才修改结构指引。当前文档由 [文档索引](docs/README.md) 管理；旧交接、阶段计划与验收说明集中在 [历史索引](docs/history/legacy-20261030/README.md)，不作为新任务指令。

项目元数据当前声明 MIT，第三方声明在 THIRD_PARTY_NOTICES.md 与 licenses/；项目根尚缺独立 LICENSE 正文，正式对外发布前需明确版权署名并补齐。不要把第三方许可复制成项目自身许可，也不要在普通功能维护中擅自改授权。

## 注释维护

类／方法注释写清职责、输入所有权和调用方义务；复杂分支解释身份、线程、取消、回滚或路径保护的原因。不要机械翻译每一行代码，不把旧测试数字写成保证。纯注释修改检查可执行内容未变，并运行相关语法／编译与模块检查；不要为文档调整重复压力测试。
