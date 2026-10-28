# MODULE REGRESSION — 实体系统三态崩溃修复 + JEI R3

2026-09-20，自动化通过；用户体验验收待反馈。

## 最终实际命令

PowerShell，项目根目录：

```powershell
$env:JAVA_HOME='G:\Games\MC\JAVA\JAVA21'
.\gradlew.bat clean build :versions:neoforge-1.21.1:runEntityTest --offline --no-daemon --console=plain
```

2026-09-20约11:12：exit0，BUILD SUCCESSFUL in 35s；29 actionable tasks: 26 executed, 3 up-to-date。Java21.0.9 / Gradle8.10.2 / NeoForge21.1.250 / moddev2.0.147。中文路径测试成功。离线参数依赖已有缓存；首次新机器需联网获取依赖。下载资源任务可能仍访问资产索引，不能把 --offline 理解为全进程绝不联网。

## JUnit 实际 XML 汇总

| 模块 | 套件 | tests | failures | errors | skipped |
| --- | ---: | ---: | ---: | ---: | ---: |
| core | 25 | 91 | 0 | 0 | 0 |
| common | 48 | 202 | 0 | 0 | 0 |
| NeoForge | 37 | 129 | 0 | 0 | 0 |
| 合计 | 110 | 422 | 0 | 0 | 0 |

证据：evidence/r3/junit/。相对R2新增4项EntityEditorTriStateTest及1项领域测试（两属性共9种状态组合）。保留R2的4项布局测试。422是全项目总数，不是新增422项。evidence/r3/red/是修复前4测2失败的刻意复现，不属于最终绿测结果。

## 真服与结构

2/2 required GameTests，ENTITY_INTEGRATION_PASS，见 evidence/r3/logs/entity-gametest-final.log。覆盖两名FakePlayer共享生命比例/死亡、目标/右键许可、伤害倍率、缺省变量、Brain安全、刷怪蛋转换及生成扣物品事务。不是两个实际客户端，也不是长时寻路体验。

build 中 verifyJarJarLayout 通过；发行JAR有 core/common/metadata，排除 EntitySystemGameTests。core/common 主源码导入扫描无 net.minecraft、net.neoforged、com.mojang。

R3修复了实际代码，成品不同于R2；当前JAR哈希见SOURCE_MANIFEST.md。不沿用R2内容相同结论。

## 实机和未闭环

发行实例与JEI同屏是R2历史观察；R3未重启客户端。10:44:32三态Java崩溃已通过直接调用真实helper的红/绿测试闭环；实际按钮循环、保存重开仍由用户操作。普通物品拒绝已有真服转换测试，禁用字段筛选只有代码检查。

未完成：双实际客户端共享显示/交互/追击/死亡、跨维度体验、冲突体验、高密度、第三方实体/血条兼容。此前两次 glfw.dll 原生崩溃原因未知，不能称全部稳定。

本轮后续人工由用户操作；不再自动接管或关闭游戏。
