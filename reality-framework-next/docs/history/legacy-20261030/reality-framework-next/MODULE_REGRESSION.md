# MODULE REGRESSION — 验证入口

当前命令与验证层级见 [CONTRIBUTING](CONTRIBUTING.md#验证命令)，具体结果按 [CHANGELOG](CHANGELOG.md) 定位本次证据。每次区分源码单测、网页、游戏、多人和性能测试；后续改动不能沿用历史通过结论作为本轮验收。

以下是 2026-09-20 R4 回归原文，命令/路径/数量仅适用于当时版本。

---

# 历史：MODULE REGRESSION — R4

## 最终命令与结果

PowerShell项目根：JAVA_HOME=G:\Games\MC\JAVA\JAVA21。

```powershell
.\gradlew.bat clean build :versions:neoforge-1.21.1:runEntityTest --offline --no-daemon --console=plain
```

2026-09-20 13:23完成；exit0，BUILD SUCCESSFUL in 1m 3s；29 actionable tasks: 28 executed, 1 up-to-date。Java21.0.9、Gradle8.10.2、NeoForge21.1.250、moddev2.0.147。中文Windows路径通过。首次构建需要依赖缓存；--offline不保证所有资产下载工具不联网。

## JUnit实际XML汇总

| 模块 | 套件 | tests | failures | errors | skipped |
| --- | ---: | ---: | ---: | ---: | ---: |
| core | 25 | 92 | 0 | 0 | 0 |
| common | 53 | 236 | 0 | 0 | 0 |
| NeoForge adapter | 38 | 132 | 0 | 0 | 0 |
| 合计 | 116 | 460 | 0 | 0 | 0 |

R3总数422；本轮净增38。XML在evidence/r4/junit。evidence/r4/red的原容器4测4失败是修复前刻意复现，不属于最终结果。

## 真服GameTests

4/4 required通过，测试类EntitySystemGameTests（开发源码内存在，发行JAR排除）：

1. ordinary_mob_tick_without_attack_memory：无攻击记忆普通Mob安全。
2. shared_entity_pipeline：两FakePlayer共享健康比例/一次死亡、伤害倍率、态度/交互、缺省变量、JEI转换、召唤事务。
3. item_container_and_break_safety：真实completeUsingItem无原版载体效果且只消耗一次，取消使用/放置无消耗；普通掉落保留组件与实体；后置取消挖掘保留容器/放置身份；旧菜单不复活库存。
4. reality_object_server_pick_validation：可见对象请求接受、伪造命中面拒绝、真实方块阻挡时拒绝。

最终日志evidence/r4/logs/clean-build-gametest.txt、entity-gametest-final.log。属于无GUI真实NeoForge服务端自动化，不是实际双客户端体验。

## 静态与打包

核心与common主源码平台导入扫描无命中。build/check执行verifyJarJarLayout；core/common两个嵌套JAR及metadata存在。发行JAR包含common/client Mixin，测试class排除；发行物hash见SOURCE_MANIFEST.md。

## 待人工

R4未启动图形客户端、未接管鼠标、未修改游戏实例。用户执行HUMAN_ACCEPTANCE_R4.md；双人、JEI实际拖放、UI大小、重启、双箱、第三方兼容不可用单元测试代签。已知限制及原生崩溃状态见CODEX_ALL_MODULE_REPAIR_R4.md。
