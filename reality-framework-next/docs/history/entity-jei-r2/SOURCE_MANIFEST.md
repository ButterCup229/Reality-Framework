# SOURCE MANIFEST — 实体系统 + JEI R2

2026-09-20。独立工作目录 reality-framework-entity；原ZIP与旧交付不覆盖，不虚构Git合并节点。

## 输入

reality-framework-entity-system.zip
SHA256：F29889ABCCAFB7FF689FD227BCF0E72BDC55DE6AF909185277E7483E3D414A9F。

原始审查副本保留于本地 .review-entity-20260919/reality-framework，不收入交付。

## 本轮发行物

- Reality：artifacts/reality-framework-neoforge-1.21.1-entity-jei-r2-20260920.jar。
- 1,028,574 bytes；SHA256：E95F5942559D03ACC324697E2782CF26F076BCCB186C55EC661F0888A77DA355。
- JEI：artifacts/jei-1.21.1-neoforge-19.21.0.247.jar；1,442,319 bytes。
- JEI SHA256：413680B163B2F4477409512E393B7F33133C4C395D55BBDF877791008B3EF702。
- 内部版本program0.1.0 / data1 / protocol2 / resource1 / adapter1.21.1-neoforge-21.1.250。本轮后缀标识交付revision，不冒充新增里程碑。
- JarJar仍只有Reality core/common及其metadata，不嵌入JEI，不含开发GameTest类。
- 当前运行诊断JAR整体hash B83809FACC44221CB95C693D7DE50ADC84EE0548777F20B0E8048A0F1CEF844A；与最终clean JAR递归有效内容相同，封装元数据不同。未替换用户正在运行的JAR。

## 归档规则

源码ZIP包含三模块、资源、测试、Gradle wrapper、当次/历史文档、指定evidence以及两个本轮artifacts。安装ZIP只包含mods/两个JAR、安装/验收说明与JEI许可。

排除.git、.gradle、build、run及run-*、游戏世界、options、IDE缓存、整个Java/Minecraft/NeoForge运行环境、未挑选日志、崩溃完整环境、旧发行JAR。旧JAR继续保留本地，但显式白名单使其不混入新ZIP。

根报告R1备份位于docs/history/entity-stabilized-r1/；旧evidence为历史，当前109份XML和日志在evidence/r2/。

PACKAGE_CONTENTS_SHA256.txt列包内文件（清单自身除外）；外部SHA256SUMS.txt含源码ZIP、安装ZIP、Reality、JEI。evidence/CHANGED_FILES_FROM_INPUT.md为相对原快照的哈希差异，不代替原因说明。

## 打包复现

scripts/package-entity-release.ps1 必须传 BaselineRoot、OutputDirectory、ExpectedJarHash 和 JeiJar；ReleaseLabel默认entity-jei-r2-20260920。ExpectedJarHash必须来自本次已验证构建，不能为跳过检查随意改值。输出目录不得位于源码内，已有输出拒绝覆盖。各机器可重新构建；ZIP时间戳可能改变哈希，应重新验证，而非宣称跨机可复现同一二进制。
