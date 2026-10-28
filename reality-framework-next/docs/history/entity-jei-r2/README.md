# Reality Framework：实体系统 + JEI（R2）

日期：2026-09-20。Minecraft 1.21.1 / NeoForge 21.1.250 / Java 21。

本轮自动化验证通过，人工体验由用户负责；双实际客户端未签收。此前两次 glfw.dll 原生崩溃尚未定位，不以构建通过掩盖该问题。

## 给使用者

- INSTALL_JEI.md：两个 JAR 的安装说明和简短体验清单。
- ENTITY_CREATOR_PLAYER_GUIDE.md：完整创作者/玩家验收场景。
- artifacts/：本轮 Reality JAR 与独立 JEI 19.21.0.247。
- 不夹带游戏世界、启动环境或 options.txt，保留用户的 UI 大小。
- 当前运行的测试游戏不重启、不覆盖，交给用户继续操作。

## 给后续 AI

先读 AI_HANDOFF.md、CODEX_ENTITY_REPAIR_AND_HANDOFF.md；最新验证看 MODULE_REGRESSION.md、ACCEPTANCE_EVIDENCE.md。文件边界/哈希见 SOURCE_MANIFEST.md、PACKAGE_CONTENTS_SHA256.txt。

417 JUnit / 109 套件、2/2 真服 GameTests；发行实例加载及 JEI 同屏已观察，手动拖羊刷怪蛋后日志收到两次接收成功。未把日志接收等同于保存后外观、重连或双人验收全部通过。

生命仅共享原生剩余比例；同一 UUID、位置、速度、死亡。不另造每玩家实体或 HP 数据库。SAN 只是普通变量。三层边界和服务端权威不变。

## 目录

- core/、common/、versions/neoforge-1.21.1/：源码/测试/资源。
- gradle/、gradlew、gradlew.bat：构建入口。
- evidence/r2/：本轮 JUnit 和指定日志；evidence/ 其他原有文件为 R1 历史证据。
- docs/history/entity-stabilized-r1/：上版根交接报告快照；旧交付 ZIP 不覆盖。
- licenses/、THIRD_PARTY_NOTICES.md：JEI 版权许可。
- scripts/package-entity-release.ps1：核对已验证 JAR 哈希、显式挑选本轮发行物、拒绝覆盖旧输出。

输入蓝图、旧 Gate 文档和 SUBMISSION_TO_CODEX/ 是参考或历史模板，不代表本轮全部实现/验收。
