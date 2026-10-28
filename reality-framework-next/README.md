# Reality Framework Next — 当前入口

开发从 [CONTRIBUTING.md](CONTRIBUTING.md) 开始，最近变更查 [CHANGELOG.md](CHANGELOG.md)。工作区 [AGENTS.md](../AGENTS.md) 记录后续增改功能时的定位、审查和维护规则。

成品统一交付为 `../deliverables/reality framework.jar`，更新时同步覆盖 G 盘“深空孤舰-建筑精修-v4”的模组，旧版另存备份并先确认游戏已退出。见 [本地交付规则](DELIVERY_POLICY.md)（2026-10-27 用户澄清）。

当前使用 NeoForge 1.21.1；程序、协议、存档和资源版本统一读取 `gradle.properties`，不在说明里另维护一组版本数字。

2026-10-29：统一草稿转换与内容准备、网页到游戏的请求与回执、效果规划与事务执行。发布／生成／物品、方块、生物实例编辑共用准备入口；对象子卡挂载即生效，模型与材质职责分离。修复发送失败残留、错误回执截断及不同上传操作混片等故障。实现边界与维护规则见 [统一创作与执行流程](docs/unified-authoring-pipeline-20261029.md)。验证记录放在 `../deliverables/unified-refactor-20261029/`。

功能分区现已落实到 Java 包和网页源码，目录、公共入口与构建约束见 [功能模块](docs/feature-modules-20261029.md) 和 [架构边界](docs/ARCHITECTURE_AND_VERSIONS.md)。2026-10-21 的 [模块结构](docs/module-layout-20261021.md) 保留作历史。渲染历史候选与验证边界见 [本地保留与交接](docs/render-hold-and-handoff-20261021.md)。构建成功、网页验证与游戏内验收分别记录；是否安装以本次交付记录为准。

2026-10-12 历史重构：当时协议 69、创作草稿 v4。重构覆盖外部编辑器、core、common、NeoForge、JavaScript 工作进程与构建发布链；不兼容旧草稿，不改已确认玩法。历史计划与结果见 [FULL_REFACTOR_20261012.md](docs/FULL_REFACTOR_20261012.md)，当时的安装与验证边界见 [FULL_REFACTOR_DELIVERY_20261012.md](docs/FULL_REFACTOR_DELIVERY_20261012.md)。

基础安装与玩法边界见 [P7_DELIVERY_20261011.md](docs/P7_DELIVERY_20261011.md)，人工体验清单见 [P7_PLAYER_CREATOR_ACCEPTANCE_20261011.md](docs/P7_PLAYER_CREATOR_ACCEPTANCE_20261011.md)。下方 V0／R4 内容仅供历史查询，不是当前协议、入口或完成状态。

---

# 历史记录：创作体系重建 V0

2026-09-20：本目录是独立的新工程，以下 R4 正文仅保留为历史，**不代表当前交付状态**。

当前请先读 `CODEX_V0_IMPLEMENTATION.md`（实现、修复原因、测试、未完成项）、`HUMAN_ACCEPTANCE_V0.md`（待人工体验）、`docs/CREATOR_REBUILD_VNEXT.md`（完整重建计划）。

新版 O、`/reality editor`、`/reality studio` 打开全屏数值库 / 卡片工作台。Java 21 / NeoForge 21.1.250，协议 4，不能和 R4 混连。480 项 JUnit、5 项真实服务端 GameTests 通过；新版 UI 尚未经人工点按验收。这只是重建第一批。

旧工程、旧 ZIP、正在运行的客户端、存档和用户 UI 大小未替换。项目中其它 R4 交接文件均为历史资料；下文不再作为本批安装说明。

---

# 历史原文：Reality Framework 全模块稳定性复查 R4

2026-09-20。Minecraft 1.21.1 / NeoForge 21.1.250 / Java21。自动化通过，用户人工验收待进行。

## 给使用者

先看 INSTALL_JEI.md，再按 HUMAN_ACCEPTANCE_R4.md 体验。安装包内有 Reality 与 JEI 两个JAR，不含存档、options.txt或启动环境。保留你调好的UI大小。两端必须安装同一R4构建，协议3与R3不兼容。

本轮覆盖现有变量、规则、实体、方块、容器、物品、资源与编辑器的稳定性检查；不是宣布历史蓝图全部实现。460项单元测试和4项真服测试通过，不替代人工双人体验。此前两次glfw.dll原生崩溃尚未定位。

## 给后续AI

先读 AI_HANDOFF.md、CODEX_ALL_MODULE_REPAIR_R4.md，再读 MODULE_REGRESSION.md、ACCEPTANCE_EVIDENCE.md。提交规范在 AI_SUBMISSION_GUIDE_R4.md；源码和安装JAR均须对应本轮hash。

- core/、common/、versions/neoforge-1.21.1/：三层源码、测试及资源。
- artifacts/：本次发行Reality和独立JEI。
- evidence/r4/：本轮证据；r3/r2及更早文件是历史。
- docs/history/entity-tristate-r3/：上轮根报告快照。
- scripts/package-entity-release.ps1：拒绝覆盖旧输出，核验JAR/ZIP。
- SOURCE_MANIFEST.md、PACKAGE_CONTENTS_SHA256.txt：来源及文件校验。
- licenses/、THIRD_PARTY_NOTICES.md：第三方许可。

生命比例、位置、速度、死亡共享，外观和互动按玩家变化。SAN是普通默认变量。旧Gate报告、蓝图、SUBMISSION_TO_CODEX均为参考，不是当前新授权或完成证明。
