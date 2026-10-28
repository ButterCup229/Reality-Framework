# Reality Framework：实体系统稳定化交付

日期：2026-09-20。适用 Minecraft 1.21.1 / NeoForge 21.1.250 / Java 21。

**结论：本轮技术验证通过，可进入双人玩家体验验收；不代表全部蓝图或所有 Gate 已完成。**

## 给使用者

- 安装包：artifacts/reality-framework-neoforge-1.21.1-entity-stabilized.jar。客户端和服务器使用同一包，先移走旧 Reality JAR，勿重复加载。
- 开始体验：ENTITY_CREATOR_PLAYER_GUIDE.md。不需要读代码，含双人配置和验收步骤。
- 本轮实际证据：ACCEPTANCE_EVIDENCE.md；截图、日志和 108 份 JUnit XML 在 evidence/。
- 测试世界留在原实施目录本地，不包含在此 ZIP 内。建议用全新测试世界，不迁移旧实体测试配置。

## 给后续 AI

1. 先读 AI_HANDOFF.md，再读 CODEX_ENTITY_REPAIR_AND_HANDOFF.md。
2. 按 MODULE_REGRESSION.md 的命令复核修改；SOURCE_MANIFEST.md 说明来源、文件边界与哈希。
3. 实体生命共享剩余比例、速度/路径/死亡统一；不要另建每玩家实体副本或 HP 数据库。
4. 保持服务端权威及 core/common 纯 Java；SAN 仅是普通变量种子。
5. docs/UI_SYSTEM_AND_ENTITY_BLUEPRINT.md 仅是输入方案，不是本轮完成清单。
6. 根目录 CODEX_REVIEW_AND_REPAIR*.md、M2*.md、docs/history/ 是历史资料。本轮结论以本 README 指向的实体报告为准。
7. SUBMISSION_TO_CODEX/ 是历史提交模板，不是本轮测试证明。以后提交须包括完整源码、当次变更/原因、真实验证证据和待验收项，排除世界/缓存/下载依赖。

## 包内导航

- core/、common/、versions/neoforge-1.21.1/：源码、测试、资源与适配层。
- gradle/、gradlew、gradlew.bat：可重建的 Gradle wrapper。
- artifacts/：与单独交付一致的发行 JAR。
- evidence/：当次自动化和实机证据。
- scripts/package-entity-release.ps1：干净归档及清单生成脚本；拒绝覆盖已有输出。
- PACKAGE_CONTENTS_SHA256.txt：包内其他文件的 SHA-256 清单（自身不参与，避免循环）。
