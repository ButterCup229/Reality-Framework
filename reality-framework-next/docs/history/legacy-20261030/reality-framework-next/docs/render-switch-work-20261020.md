# 建筑渲染切换：本批状态与继续实施边界

> 2026-10-21 更新：用户取消瞬时切换，当前实现只保留渐进刷新，默认 16 切片／tick。
> 瞬时选项、等待上限、网格暂存与交换钩子已移除；批次通知合并仍保留。
> 下文是 2026-10-20 的历史实现与测试记录，不再代表当前功能或复跑命令。
> 当前说明见 [progressive-only-20261021.md](progressive-only-20261021.md)。

本批为**原版地形显示路径已实现、兼容范围仍有限、未发布**。用户授权 Codex 负责渲染，必要时可改结构应用接口；Gemini 是协助方。没有修改 Gemini 工程，也没有自动合并其候选补丁。

## 用户确认的含义

- **瞬时切换**：建筑的新画面准备好后一起呈现，等待期间保留旧地形模型。不等于零准备时间。
- **渐进切换**：建筑的新画面按预算分批出现。
- 二者是显示方式，不是要求在两种模式之间自动来回切换。设置在下一次建筑刷新批次开始时读取，不在每帧中途强行切换设置。
- 连续条件变化只追最新目标，不排队重播所有中间形态；不需要逐次实时响应。

## 已接入

- `BlockVisualRefreshService` 每次有任务的客户端 Tick 最多查看队首 128 个候选，按当前摄像机的实际方块坐标排序，不逐帧全量排序队列。
- 每个多槽批次保留一个最旧任务；单槽预算每四批保留一次，避免不断新增近处编辑让远处刷新饿死。
- 初次网格仍在生成的区段通过公平槽轮询，保留原有“一次启动＋完成后最终失效”处理，不不断取消渲染工作线程。
- 修复原排序直接将 SectionPos 的区段索引和玩家的方块坐标比较的问题。
- 数量预算和软时间预算同时生效；未派发项不出队，不丢失年龄或区块归属索引。
- 保留 AO 邻接范围、负坐标处理、区块卸载、断线清理和既有光照传播行为。
- Mod 列表的配置入口及客户端 TOML：`config/reality-render-client.toml`。中文说明已加入。

当前配置：

```toml
buildingRefreshOrder = "NEAR_FIRST" # 或 FIFO；二者都是渐进刷新
buildingRefreshSectionsPerTick = 4 # 1～64；扩档实测见 refresh-pressure-20261020.md
buildingRefreshDispatchMillis = 1.0 # 0.1～4.0，刷新通知派发软预算
buildingSwitchMode = "PROGRESSIVE" # 渐进切换；INSTANT = 瞬时切换
buildingRefreshIntervalTicks = 4 # 同一区段重复派发间隔，1～20 Tick
buildingInstantMaxWaitMillis = 2000 # 250～5000 毫秒；连续新目标不延长这次等待
```

这不是 GPU 编译线程数、完整切换耗时或整帧硬上限；单次回调不能被中途打断。没有声称降低所有第三方模型的绘制成本。

## 瞬时显示已接入的实现

1. 可选 `building_render_boundary` 通道发送每位玩家自己的 BEGIN/END 和版本号，只表示显示批次，不携带建筑状态或权限。原有缓存格式及 v93 必需协议不变。旧对端没有该可选通道时保持原路径；没有做旧二进制客户端实端验收。
2. 客户端保留旧可见 VertexBuffer 和 CompiledSection，用 MC 既有工作线程构建新模型，MC 上传队列把它们写入独立缓冲区。不新增渲染线程池、不把世界/GPU操作搬到后台线程。
3. 等待最新 END、缓存应用、光照、刷新队列及全部暂存网格完成，然后在帧边界交换网格及遮挡元数据。交换后本帧再更新可见性，避免变透明后仍沿用旧遮挡。
4. 每帧最多派发两个网格构建，并受 1 ms 派发软预算约束。不是同步编译所有方块。MeshData 上传/丢弃后及时释放，不能为了等待场景完成占满原生构建缓冲池。
5. 版本与区段 revision 双重校验；过期构建和旧透明排序不覆盖新缓冲。新目标替换等待目标，但不延长首次等待截止时间。
6. 暂存上限为 256 个渲染区段、64 MiB 顶点/索引数据估算，不含游戏本来的前台显存。超时或超限放弃本次暂存，以渐进路径追上最新结果，并冷却 500 ms；不修改用户所选模式。截止时间在渲染帧检查，不能中断已经阻塞的 MC 主线程。
7. 卸载、位置复用、资源重载、断线和权威缓存回退均清理暂存。**替换方块实体时回退**：目前没有方块实体生命周期的双快照，不能声称箱子/机器实体也原子呈现。
8. **Sodium 暂不支持瞬时网格交换**，选择瞬时后会明确提示采用渐进路径。不是已经完成 Sodium 瞬时后端。

## 连续变化和本轮发现的缺陷

- 同一区段只有一条待刷新记录，重复变化不保存旧形态；派发间隔默认 4 Tick。连续新目标不会不断把瞬时等待时间往后延。
- 修复队列派发自身在“仍接收建筑包”时再次被捕获的问题，否则持续输入会使队列自己重新排队。
- 完整原生区块包替换调色板不会调用逐方块变更回调。现在在区块加载/替换事件中清除该列已应用哈希，并对冲突的在途缓存应用使用既有权威回退，避免区块重进时把空气当作已应用的玻璃。
- 原生方块包已通过 ClientLevel 更新透明度、发光和天空高度；不再在随后的每个光照归属记录里重复排一次全体方块检查。后到的服务器光照数组仍通过原有 relight 路径修复，未停用光照传播。

## 仍需完成/验证

- Sodium 独立的瞬时呈现后端、第三方功能方块实体快照，不可通过暂扣整个上传队列假装完成。
- 初次加载/大量无关区段正在构建时，当前全局就绪屏障仍可能超时；隔离测试中也确实发生过，不是所有切换都瞬时成功。
- 飞船规模、九种不同视图、多种 Mod 模型、着色器与独立远端服务器的同步验收；本轮没有新的性能提升百分比。
- 此处仅为地形画面呈现屏障，不是服务端碰撞、物理、所有实体和背包物品的事务切换。没有把旧模型截图覆盖在玩家屏幕上。

## 第一轮渐进调度证据（历史，不冒充本轮结果）

- `evidence/render-switch-20261020/focused-run-01.log`：33 项，0 失败／错误／跳过。
- `render-regression-02.log`：新增配置测试错误使用 try-with-resources，编译失败；已经修正，保留失败日志。
- `render-regression-03.log` 及同名目录 XML：刷新、窥视渲染和方块渲染相关 93 项，0 失败／错误／跳过。不是全工程回归。
- `native-client-run-01.log`：隔离原版后端 8 阶段真实客户端通过。
- `sodium-client-run-01.log`：Sodium 0.6.13 隔离客户端 8 阶段通过，包含实际网格层、空气清除、发光转不发光、区块重进、磁盘重读、快速改目标。
- `final-native-and-regression-04.log`：最终配置入口和调度诊断下的原版 8 阶段复跑通过，进程退出码 0；JUnit 任务复用 03 的相同测试字节码，不能称为另一次独立 JUnit 执行。
- `final-production-sha256.txt` 绑定最终生产源码和资源。Sodium 与最终原版实端使用此版生产代码；本批所有 Gradle 成功运行均退出码 0，02 编译失败退出码 1。
- 隔离夹具启动时已有旧 `item-author-sources` 和 `building-scenes` 格式错误；原文件保留。测试随后使用自己新建的独立记录目录。这些通过结果**不证明旧存档迁移通过**。
- 这一轮没有做飞船规模／九玩家性能对比，没有 FPS 提升百分比，也没有验证瞬时显示模式。
- 没有修改 Gemini 工程、实际 G 盘客户端或真实存档，没有安装／发布新 JAR。

`before/` 保存了本批开始时主入口、刷新服务和实端测试的源文件；不要据此整库回滚。其他已有改动仍属于用户。

## 第二轮瞬时显示证据

目录：`evidence/instant-switch-20261020/`。所有实端均为项目的 `run-building-scene-smoke` 隔离夹具，未安装到 G 盘客户端。

- `instant-client-01.log`：任务 ticket 为空导致运行失败；已经改为 createCompileTask 返回时绑定，并处理第三方直接构造任务。
- `instant-client-02.log`：测试把已明确回退的快速改目标段也当成原子成功来断言；保留失败记录，后续将稳定原子段与回退段分开，未放松最终方块/网格/光照正确性断言。
- `instant-client-03.log`、`04.log`：区块重进空气/玻璃不一致；04 证明玩家飞行位置正确。通过完整区块哈希失效修复，05 起通过该阶段。
- `instant-client-05.log`：两区段、8192 格、8 阶段通过；实际网格交换 2 次、7 次回退。596 个稳定段帧检查、148 个保留旧模型帧。最大等待测试配置为 5000 ms。
- `instant-client-06.log`：恢复默认 2000 ms，增加派发重捕获修复和光照去重；8 阶段通过，5 次有内容的交换、5 次回退。106 个相关 JUnit 全通过，XML 在 `unit-06/`。
- `instant-client-07.log`：设置按下一批读取及等待诊断的最终原版瞬时路径复跑通过。596 个稳定段帧检查、172 个保留旧模型帧，5 次有内容的交换、5 次回退；初始/冷切换部分仍触发上限，不能称全部原子完成。快速连改最终状态、区块重进、发光→石头、空气清除、磁盘重读、缓存清理均有断言。进程退出码 0。
- `progressive-client-08.log`：最终源码 106 项 JUnit、0 失败/错误/跳过，XML 在 `unit-08/`；原版渐进路径 8 阶段实端通过，4 次实际 manifest 使用，进程退出码 0。
- `sodium-fallback-09.log`：Sodium 0.6.13，配置选择 INSTANT，实端确认明确提示降级；8 阶段和实际 Sodium 网格分配检查通过，进程退出码 0。原子帧检查为 0、实际瞬时提交为 0，**此结果仅验证降级**。
- `final-source-sha256.txt` 绑定本轮最后三次实端及 unit-08 所用的生产/测试源码、资源与构建配置；后续源文件改变应重新验证。
- 隔离客户端测试配置已恢复默认 PROGRESSIVE、2000 ms；未改实际客户端配置。
- `build-10.log`：本地 JAR 构建通过，退出码 0。`jar-check-10.txt` 确认新类、全部已声明客户端 mixin 及中文名称都在 JAR 内；SHA256 在 `jar-sha256-10.txt`。没有复制到客户端、没有另行命名为已验收的发布版本。

隔离夹具有此前留下的作者源/建筑记录格式错误，本轮不覆盖或删除它们；测试创建自己的新记录。以上不是旧存档迁移、全工程回归或发布许可。

复跑命令（工程根目录，依次运行，不同时启动多个使用同一夹具的游戏）：

```powershell
$gradleExe = 'C:\Users\13651\.gradle\wrapper\dists\gradle-8.10.2-bin\a04bxjujx95o3nb99gddekhwo\gradle-8.10.2\bin\gradle.bat'
# 07：隔离 config/reality-render-client.toml 选择 INSTANT，等待上限 2000。
& $gradleExe :versions:neoforge-1.21.1:runBuildingCacheSmoke -PbuildingCacheSmoke -PbuildingInstantSmoke --offline --console=plain
# 08：隔离配置改回 PROGRESSIVE。
& $gradleExe :versions:neoforge-1.21.1:test --tests 'com.reality.neoforge.client.refresh.*' --tests 'com.reality.neoforge.client.peek.*' --tests 'com.reality.neoforge.client.render.block.*' --tests 'com.reality.neoforge.network.BuildingRenderBoundaryTest' :versions:neoforge-1.21.1:runBuildingCacheSmoke -PbuildingCacheSmoke -PbuildingManifestSmoke --offline --console=plain
# 09：隔离配置选择 INSTANT，验证 Sodium 明确降级。
& $gradleExe :versions:neoforge-1.21.1:runBuildingCacheSmoke -PbuildingCacheSmoke -PbuildingManifestSmoke '-PcompatTestDir=D:/Codex/恐怖mod/reality-framework-next/evidence/render-switch-20261020/sodium-only' --offline --console=plain
# 10：仅构建本地制品，不安装。
& $gradleExe :versions:neoforge-1.21.1:jar --offline --console=plain
```

实端夹具会捕获断言后退出，**仅有进程退出码 0 不够**，必须同时核对日志有 `BUILDING_CACHE_CLIENT_PASS` 且没有 `BUILDING_CACHE_CLIENT_FAIL`。JUnit 要检查实际执行/UP-TO-DATE 状态与当次 XML，不能把历史通过算作新一次独立执行。
