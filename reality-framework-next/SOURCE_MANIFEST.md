# 源码与发行物来源 — 索引

当前工程是本目录 reality-framework-next 和相邻 creator-ui-prototype。最新变更/交付记录从 [CHANGELOG](CHANGELOG.md) 进入；每批 final-verification、源码哈希和 install-result 分别记录构建与安装，不能仅靠 Mod 列表版本号判断。

以下 R4 原始来源记录保留作历史，不代表当前源码目录、协议或已安装包。

---

# 历史：源码与发行物来源 — R4

日期2026-09-20。发布标签 all-modules-r4-20260920。

- 原始输入：D:/Geminiantigravity/mod/reality-framework-entity-system.zip。
- 输入SHA256：F29889ABCCAFB7FF689FD227BCF0E72BDC55DE6AF909185277E7483E3D414A9F。
- 继续开发基线：entity-tristate-r3-20260920；R3 Reality SHA256：23F77AB819583B11C6EE544EFA0DE44B409DE1A38721F64C270BCD5D49F49A08。
- 当前源码：独立reality-framework-entity；未改原始ZIP或其他项目，未声称有新的Git提交号。
- 环境：MC1.21.1 / NeoForge21.1.250 / Java21.0.9 / Gradle8.10.2 / moddev2.0.147。

## 本轮安装JAR

- reality-framework-neoforge-1.21.1-all-modules-r4-20260920.jar
- SHA256 E1323B2674AC3AEFEEDD06C159DD30BFB496574226E3CCE8CEFA62FAF9A6E09D
- 来自本轮最终clean build，含core/common JarJar和common/client Mixin，测试类排除。
- JEI：jei-1.21.1-neoforge-19.21.0.247.jar
- JEI SHA256 413680B163B2F4477409512E393B7F33133C4C395D55BBDF877791008B3EF702
- 第三方来源/许可见THIRD_PARTY_NOTICES.md与licenses/JEI-MIT.txt；未修改JEI。

program_version0.1.0、data_version1、protocol_version3、resource_format_version1、adapter1.21.1-neoforge-21.1.250，统一来自gradle.properties。R4文件名与SHA区分构建；不要只看Mod列表0.1.0判断是否更新成功。

## 包装边界

源码ZIP包含完整core/common/adapter、构建入口、报告、精选证据及当前artifacts。安装ZIP只含两个Mod、安装/人工说明与许可。排除run*、build、.gradle、.git、游戏世界、options.txt、账号数据和旧artifacts。docs/history与evidence旧轮次明确是历史。

PACKAGE_CONTENTS_SHA256.txt逐文件核对源码ZIP；外部SHA256SUMS.txt记录源码ZIP、安装ZIP与两个JAR。生成脚本拒绝覆盖旧输出，并比较ZIP条目hash。evidence/CHANGED_FILES_FROM_INPUT.md是累计对原输入快照差异，不是仅R4。

未替换用户正在使用的游戏JAR；请正常退出并按INSTALL_JEI.md更新。旧R3 ZIP可恢复。
