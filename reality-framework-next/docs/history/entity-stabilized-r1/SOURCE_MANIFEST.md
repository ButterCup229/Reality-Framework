# SOURCE MANIFEST — 实体系统稳定化

日期：2026-09-20。

## 输入与隔离

- 输入：D:/Geminiantigravity/mod/reality-framework-entity-system.zip
- 输入SHA-256：F29889ABCCAFB7FF689FD227BCF0E72BDC55DE6AF909185277E7483E3D414A9F
- 工作目录：C:/Users/13651/Documents/ChatGPT/恐怖mod/reality-framework-entity
- 原始审查快照：.review-entity-20260919/reality-framework（仍保留本地，不包含在交付包）。
- 原ZIP、其他项目、已有历史报告不被覆盖；输入四份旧根交接文档复制至docs/history/entity-input-handoff/后，用当前报告更新入口。
- 不凭空创建合并提交号；本次交付以文件SHA-256清单识别。

## 发行物

- artifacts/reality-framework-neoforge-1.21.1-entity-stabilized.jar
- 大小：1,026,431 bytes。
- SHA-256：262CE22BBD7C0D1C669F326B793029561C4B70264046BA4775388516AA4E2C99
- 外部单独JAR与ZIP内该文件逐字节一致。
- 内部版本：program0.1.0 / data1 / protocol2 / resource1 / adapter1.21.1-neoforge-21.1.250。发行文件名后缀只标识此次交付，不冒充新的程序版本。
- JarJar：META-INF/jarjar/com.reality.common-0.1.0.jar（287086 bytes）、com.reality.core-0.1.0.jar（201193 bytes）、metadata.json（617 bytes）。
- 包含reality.client.mixins.json、EntityGlowMixin.class、creator_tool模型；不包含EntitySystemGameTests开发测试类。

## 源码和证据组成

包含core、common、版本适配模块及测试/资源、构建脚本、Gradle wrapper、当前与历史文档、artifacts发行包、evidence指定日志/截图/JUnit XML。

- 修复位置/原因：CODEX_ENTITY_REPAIR_AND_HANDOFF.md。
- 相对原审查快照的新增/修改/缺失文件：evidence/CHANGED_FILES_FROM_INPUT.md（生成时忽略build/run/cache/git等非源码目录）。
- 包内各文件SHA-256：PACKAGE_CONTENTS_SHA256.txt（清单自身除外）。
- 外部ZIP/JAR校验值：同目录SHA256SUMS.txt（ZIP哈希不写进ZIP自身，避免循环）。
- 打包工具：scripts/package-entity-release.ps1。

## 明确排除

.git、.gradle、所有build/输出、run及run-*、游戏世界、IDE文件、未挑选日志、下载依赖、crash-reports、临时文件。显式保留gradle/wrapper/gradle-wrapper.jar。

evidence/logs/是专门挑选的两份最终运行证据，不是误打包整个运行目录。artifacts/仅包含本次发行JAR，不含旧构建。

## 重建

见MODULE_REGRESSION.md。原测试世界留在实施目录，不向交付包夹带玩家存档。输入蓝图和历史Gate文档作为参考保留，不代表当前新增实现或当前验收证据。
