# Reality Framework：实体系统三态崩溃修复 + JEI（R3）

日期：2026-09-20。Minecraft 1.21.1 / NeoForge 21.1.250 / Java 21。

已修复“发光/允许右键”从关闭切回继承时的空指针崩溃，自动化验证通过，实际点击回测由用户负责；双实际客户端未签收。此前两次 glfw.dll 原生崩溃仍未定位，不能与本次Java崩溃混为一谈。

## 给使用者

- INSTALL_JEI.md：两个 JAR 的安装说明和简短体验清单。
- ENTITY_CREATOR_PLAYER_GUIDE.md：完整创作者/玩家验收场景。
- artifacts/：本轮 Reality JAR 与独立 JEI 19.21.0.247。
- 不夹带游戏世界、启动环境或 options.txt，保留用户的 UI 大小。
- 本轮不自动操作或启动游戏；新发现10:44:32客户端已崩溃退出，修复后需由用户重新体验。

## 给后续 AI

先读 AI_HANDOFF.md、CODEX_ENTITY_REPAIR_AND_HANDOFF.md；最新验证看 MODULE_REGRESSION.md、ACCEPTANCE_EVIDENCE.md。文件边界/哈希见 SOURCE_MANIFEST.md、PACKAGE_CONTENTS_SHA256.txt。

422 JUnit / 110 套件、2/2 真服 GameTests。旧代码红测2失败、修复后绿测通过的证据在evidence/r3/；R3没有实际客户端点击签收。发行实例与JEI同屏/羊蛋接收是R2历史观察，不代表R3完整人工验收。

生命仅共享原生剩余比例；同一 UUID、位置、速度、死亡。不另造每玩家实体或 HP 数据库。SAN 只是普通变量。三层边界和服务端权威不变。

## 目录

- core/、common/、versions/neoforge-1.21.1/：源码/测试/资源。
- gradle/、gradlew、gradlew.bat：构建入口。
- evidence/r3/：本轮绿测XML、红测复现和指定日志；r2/和其他原有证据是历史。
- docs/history/entity-stabilized-r1/、entity-jei-r2/：旧版根报告快照；旧交付 ZIP 不覆盖。
- licenses/、THIRD_PARTY_NOTICES.md：JEI 版权许可。
- scripts/package-entity-release.ps1：核对已验证 JAR 哈希、显式挑选本轮发行物、拒绝覆盖旧输出。

输入蓝图、旧 Gate 文档和 SUBMISSION_TO_CODEX/ 是参考或历史模板，不代表本轮全部实现/验收。
