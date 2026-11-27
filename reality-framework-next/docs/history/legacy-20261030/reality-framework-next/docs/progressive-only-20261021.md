# 建筑显示仅保留渐进刷新（2026-10-21）

## 当前范围

- 移除瞬时切换选项、最长等待设置、旧画面暂存、整批就绪屏障、统一交换网格及其专用 Mixin。
- 保留逐切片渐进刷新，默认 16 切片／客户端 tick、1 ms 派发软预算、4 tick 同切片重复派发间隔。
- 保留近处优先／FIFO、公平调度、重复通知合并、首次网格就绪后的最终刷新、邻接与光照更新。
- 旧配置中的 `buildingSwitchMode` 和 `buildingInstantMaxWaitMillis` 由配置规范纠正时移除；其他合法设置不重置。
- 保留可选 `building_render_boundary` 网络格式和版本检查，改由轻量 `BuildingRefreshBatch` 记录通知批次。它只参与刷新通知合并，不阻止队列在 END 前派发，不等待整景准备完成。
- 保留磁盘建筑数据缓存、64 MiB 解码内存缓存、哈希差异跳过，以及独立窥视窗口几何／显存缓存。
- 本次没有新增主世界 A→B→A 历史成品网格缓存，也没有改变服务端权威、建筑结构应用或缓存协议。

## 配置

```toml
buildingRefreshOrder = "NEAR_FIRST" # 或 FIFO
buildingRefreshSectionsPerTick = 16 # 1～64，旧的合法显式值保持不变
buildingRefreshDispatchMillis = 1.0 # 仅派发软预算，不是整帧耗时
buildingRefreshIntervalTicks = 4 # 1～20
```

## 验证与测试入口

新增回归覆盖配置迁移、通知批次版本／世界隔离与清理、批次尚未结束时继续渐进派发、Mixin 注册及语言设置清理。
原两切片实端夹具保留，参数改为 `-PbuildingPairedSectionSmoke`，不再断言所有切片在同一帧完成。
实际网格层、空气清除、区块重进、光照、磁盘重用、连续目标变化等断言保留。

已执行 NeoForge 模块编译及以下相关 JUnit 回归：

```powershell
gradle :versions:neoforge-1.21.1:test --tests 'com.reality.neoforge.client.refresh.*' --tests 'com.reality.neoforge.client.peek.*' --tests 'com.reality.neoforge.client.render.block.*' --tests 'com.reality.neoforge.network.BuildingRenderBoundaryTest' --offline --console=plain
```

- 25 个测试类、114 项测试，失败／错误／跳过均为 0；Gradle 退出码 0，测试任务本次实际执行。
- 原始日志：`evidence/progressive-only-20261021/regression-01.log`。
- 同次 XML：`evidence/progressive-only-20261021/unit-01/`。
- 已检查活动源码／构建入口，不再引用 `InstantBuildingRenderer`、旧 `Instant*` 渲染 Mixin、`SwitchWindow` 或旧实端测试参数。
- 本次未启动游戏、未运行性能压力测试、未改真实存档、未构建或安装新 JAR；不把相关单元回归称为全工程或游戏验收。

## 给后续协作者

本次修改位于 Codex 工程，未改 Gemini 后端工程。合并时不要恢复旧的 `Instant*` Mixin、`SwitchWindow` 或瞬时配置。
`BlockVisualRefreshService` 的接收批次判断现为 `BuildingRefreshBatch.receivingOnClientThread()`；优先排序优化应保留此渐进通知合并入口。
测量用的通用渲染器访问器已从 `InstantLevelAccess` 改名为 `TerrainRenderAccess`，不再带整帧重算可见性的调用。
