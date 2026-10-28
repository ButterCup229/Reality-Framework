# MODULE REGRESSION — 实体系统稳定化

日期：2026-09-20。当前技术验证通过，双人真人体验待验收。

## 环境与最终命令

Windows 中文目录；Java 21；Minecraft 1.21.1；NeoForge 21.1.250；Gradle Wrapper 8.10.2；moddev 2.0.147。

```powershell
$env:JAVA_HOME='G:\Games\MC\JAVA\JAVA21'
$env:GRADLE_USER_HOME='C:\Users\13651\.gradle'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat clean build :versions:neoforge-1.21.1:runEntityTest --offline --no-daemon --console=plain
```

上述命令在本次最终源码上执行，2026-09-20 00:01—00:02 完成：
exit 0；BUILD SUCCESSFUL in 1m 3s；29 actionable tasks: 26 executed, 3 up-to-date。

路径是本机示例，其他机器请替换 Java/Gradle 缓存位置；--offline 依赖本机已缓存依赖，新环境首次可联网去掉此参数。不要把首次缺缓存当作测试失败。

## JUnit：全项目现有测试

| 模块 | XML 套件数 | tests | failures | errors | skipped |
| --- | ---: | ---: | ---: | ---: | ---: |
| core | 25 | 91 | 0 | 0 | 0 |
| common | 48 | 201 | 0 | 0 | 0 |
| NeoForge adapter | 35 | 121 | 0 | 0 | 0 |
| 合计 | 108 | 413 | 0 | 0 | 0 |

可核验原始 XML：evidence/junit/{core,common,neoforge}/。413 是当前项目总量，不是本轮新增413个测试。

## 本轮重点回归

| 领域 | 证据和覆盖 | 边界 |
| --- | --- | --- |
| 生命/属性解析 | SharedEntityHealth、实体 resolver/index、编辑服务等 JUnit | 纯领域测试不等于真实伤害管线 |
| 保存/隔离/安全 | scope草稿、owned规则局部发布、非法值、冲突/高级规则保护、有界网络与元数据等测试 | 未进行真实多人同时点保存体验 |
| 实体上下文 | player定义默认值、entity/world缺失、不补零 | 真服B不写SAN仍能解析200满血，锁定首次默认值问题 |
| NeoForge真服生命管线 | shared_entity_pipeline：cow.hurt，两名FakePlayer；A50后比例0.5、B50后0.25；只触发一次死亡 | 假玩家不是两个真人客户端；未验证两个屏幕同步显示 |
| 区别对待 | 真服事件总线验证伤害倍率、A右键拒绝/B允许；Goal选择A、拒B、变量变化释放；speed属性未改 | 不是长时寻路/障碍追击体验验收 |
| 普通生物tick | ordinary_mob_tick_without_attack_memory：绵羊无ATTACK_TARGET记忆时tick及后续20tick不崩溃 | 回归本轮实机发现的Brain异常 |
| JEI/召唤 | 真服刷怪蛋转实体、普通物品拒绝；取消addFreshEntity零扣、成功扣1 | JEI实际拖拽和各种第三方取消组合仍待体验 |
| 架构 | core/common主源码扫描无net.minecraft/net.neoforged/com.mojang导入 | 平台行为只在适配层 |
| 打包 | build中的verifyJarJarLayout通过；发行JAR人工条目核对 | JarJar两个嵌套包/metadata、mixin、权杖模型齐全；排除开发GameTest类 |
| 客户端 | 独立开发世界实机操作及F2截图 | 见ACCEPTANCE_EVIDENCE.md，不扩展为所有UI或所有旧模块通过 |

GameTest 结果：2/2 required passed，ENTITY_INTEGRATION_PASS；日志位于 evidence/logs/entity-gametest-latest.log。测试源码保留在版本模块src/main/java，但发行jar任务明确排除EntitySystemGameTests及内部类；结构模板在src/gametest/structures。

## 尚需人工验收

双人真实客户端同时观测/交互/追击、跨维度与换服、多玩家冲突体验、高密度刷新延迟、第三方模型和血条兼容、打包JAR在独立安装实例启动。本轮不宣称这些已经通过。

开发客户端曾出现认证公钥网络超时，未影响离线单人测试；不能把网络警告和已修复的实体崩溃混为同一个问题。最终游戏正常保存退出。

## 不得回归

服务端权威；SAN普通变量；三层解耦；原生生命唯一比例；单一位置/速度/死亡；显式false可覆盖；发布不污染他人草稿；生成失败不扣物品；缓存按UUID/维度/生命周期清理。后续修改应同时更新当轮交接与证据，不复用历史通过状态。
