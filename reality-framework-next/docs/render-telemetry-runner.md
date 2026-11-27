# 渲染压力测试：一键入口

在工程根目录运行：

```powershell
.\tools\run-render-telemetry.ps1
```

默认依次跑 Dense 和 Sparse；不需要进入游戏后输入命令。脚本自动打开隔离世界、保持飞行、固定镜头、预热、轮换刷新挡位、采样、退出和生成报告。

默认显式选择 `NEAR_FIRST`，保持历史对照策略。新候选可用
`-RefreshOrder VISIBLE_FIRST`；也支持 `FIFO`。前台与后台使用同一片数值，不再提供独立 `-BackgroundSections`。
实际策略写入 `machine.json`、`game.json`、`REFRESH_PRESSURE_SCHEDULE` 和汇总报告，不能把不同策略的结果混为同一轮。
探针只在隔离客户端临时设置排序／共享片数，正常结束或捕获失败时恢复。
Dense／Sparse 夹具是 512 个切片全部可见，**不代表前后混合或走廊视角的可见优先收益**；前后混合应使用下述 Mixed 夹具，走廊需另建明确标识的夹具。

其他入口：

```powershell
.\tools\run-render-telemetry.ps1 -Profile Dense
.\tools\run-render-telemetry.ps1 -Profile Sparse
.\tools\run-render-telemetry.ps1 -Profile SensorsOnly -SensorSeconds 10
.\tools\run-render-telemetry.ps1 -Profile Dense -Detailed
.\tools\run-render-telemetry.ps1 -Profile Dense -NativeRenderMetrics
.\tools\run-render-telemetry.ps1 -Profile Dense -NativeRenderMetrics -ReuseSamplerLocations
.\tools\run-render-telemetry.ps1 -Profile Mixed
```

`Mixed` 是独立的 256 前方＋256 后方负载，在一个 JVM 内交错比较四种调度，
默认 4 次预热＋36 次正式，覆盖前后交错队列、背后积压、切换中途转身。
实际视锥、模型上传身份和最终方块状态都校验；报告不是原先的全可见五挡位格式。
输出额外含 `mixed-summary.json`、`mixed-trials.jsonl`、`mixed-frames.csv`。
此负载不支持 `-NoTelemetry`，且按试次显式设置策略，命令行 `-RefreshOrder` 不是它的唯一策略。
修复前后结果及默认值选择见 [混合视野验证](history/legacy-20261030/reality-framework-next/docs/render-mixed-verification-20261021.md)。
旧记录中的后台独立额度为历史行为。当前 Mixed 使用 NEAR16、VISIBLE16、VISIBLE_UNLIMITED、LOW4；前台和后台片数相同，0 表示无数量上限。

外神测试默认用 `-RefreshPerTick -1` 读取隔离客户端的 `buildingRefreshSectionsPerTick`。非负 int 可覆盖本次设置，`-ApplyPerTick -1` 使结构应用跟随同一片数。结构替换仅按每客户端 tick 片数调度，包括实际清除的空气目标，0 表示全部就绪工作。`flow-ticks.csv` 中同一 `clientTick` 的 `completed` 总和可核对该 tick 的实际片数，`airClears` 是其中实际清除的子集。旧录像的这两列留空。`legacy-refresh-quota` 保留作独立渲染通知实验。[16、32 档的原始记录与光照计划](../../deliverables/building-air-cadence-20261118/STATUS.md)

## 测什么

### 实际大型建筑切换

建筑编译、传输和放置的性能对照使用游戏实际的光照路径。将 `RF_OUTER_GOD_LIGHT_PROBE` 和 `RF_OUTER_GOD_RUNTIME_LIGHT` 均设为 `0`，保持相同视角、移动、缓存条件和帧时间采样。先只改变建筑编码工作线程数，再单列使用客户端缓存的切换。结构就绪和可见画面就绪分别计时。[建筑分段与复跑入口](../../deliverables/building-client-slices-20261118/STATUS.md)

研究运行时光照并行时，只打开 `RF_OUTER_GOD_RUNTIME_LIGHT`，从当时已加载的客户端世界取数。同一份输入用于比较线程数，再固定线程数比较采集和回收预算。报告标明结果是否写回显示。研究保存时预制光照时，关闭上述运行时试验，在相同线程配置下单独对照读取或跳过保存的亮度。结构 PAK 可以在上述各组照常使用。

外神隔离副本可复用同一采集器，无须在游戏内输入指令：

2026-11-18 已测最新 PAK/MCA 场景：对已核对并复制完整活跃 PAK／增量文件的带标记副本，使用 `-ReusePreparedScene -MultiCards -Order NEAR_FIRST -ShipPriority 20 -RefreshPerTick 0 -Hardware -FlowTrace -Width 2560 -Height 1494`，另设唯一 `ReportGroup` / `RunName`。`ReusePreparedScene` 不自动更新源数据，必须保留该次源manifest/活跃文件哈希及副本旧manifest；原自动复制支路仍针对旧UUID切片，不能直接用它搬迁PAK。当前数据量以 `saved-card-contract.json` / `verifiedModelCells` 为准，不沿用下文历史303万坐标数。测试驱动返回主卡时移除显式变量以适配 `has` 条件，并保留交互／库存模式。完整结果见[外神近到远实测](../../deliverables/outer-god-near-20261118/STATUS.md)。

比较玩家等待时间用 `dataMillis` 与 `presentedMillis`；帧时间用 `hardware-summary.json` 的 `presentation_windows.switch_through_visible`。`frameMeanMillis` 覆盖额外磁盘等待，不能代替这段窗口的平均帧率。固定舱内镜头不能代表外部全景或移动体验；隐藏待办不包含在当前视野完成中。候选无收益时保留证据、撤回实现，不以较好的单项长帧替代整体速度结论。

完整切换窗口从发起切换开始，包含中间等待、结构应用、光照及模型刷新，到当前视野画面完成为止。排除开始前的加载、完成后的静态画面和存盘等待；不按是否正在写方块裁掉光照尾部。`presentation_windows` 同时汇总该窗口的硬件、JVM内存、TPS/MSPT和线程CPU；线程250ms采样区间在边界按重叠比例折算，CPU总量和线程单核百分比不混用。第一帧时钟跨切换起点保留，跨界帧按与测量窗口重叠的时长计算，避免把开始前夹具校验计入最长帧。四种方向对照使用同一源快照、镜头、预算、电源模式与前台状态，各自独立的运行目录。

```powershell
.\tools\run-outer-god-benchmark.ps1 -ReportGroup building-uncapped-20261112 -RunName baseline32-data -DataOnly -SwitchCycle -Hardware -SendPerTick 32 -ApplyPerTick 64
.\tools\run-outer-god-benchmark.ps1 -ReportGroup building-uncapped-20261112 -RunName uncapped-data -DataOnly -SwitchCycle -Hardware -SendPerTick 0 -ApplyPerTick 0
```

运行名必须使用尚不存在的目录。0 表示不设数量上限，时间与容量保护保留。两次依次运行；若已有游戏进程则拒绝启动，不关闭用户游戏。使用已标记的 `run-outer-god-benchmark` 副本。**`-SwitchCycle` 现在只读复制真实飞船场景的 manifest 和引用切片到隔离副本，保存旧 manifest 与源哈希；拒绝链接路径和内容冲突，不修改真实世界。** 输出 `results.json`、`hardware.csv`、`jvm.csv`、`threads.csv`、`ticks.csv`、`frames.csv`、`hardware-summary.json` 与 `HARDWARE.md`。`SWITCH` 是队列空闲且见证点就绪的数据窗口，`BACKGROUND` 是等待模型/光照/存盘窗口，随后 `VERIFY` 全量核对，任何失败均不产生通过结果。完整校验自身的耗时在 `verificationMillis` 单列，放在画面完成之后，不污染玩家峰值窗口。报告保留焦点比例，后台帧率不充当前台体验。GPU 为整卡观测，CPU 功耗不可用则明示，不推算。

以下 Dense/Sparse 是另一种纯渲染夹具，不能与上述端到端切换混用。

上述 `-DataOnly` 仍需通过完整数据核对，但不等待最终画面；游戏仍实际渲染并采集帧时间。当前完整画面探针按 Sodium 实际可见性检查网格并另记隐藏待办。`-SwitchCycle` 按实际 `飞船/base → 亚空间 → 飞船/base` 两次切换，不粘贴；核对 3,031,887 个已保存坐标，包括船体。范围之外从切换前服务端原生状态取得基准，已安装共享功能宿主按原有显示恢复契约核对，不能拿旧录制 original 或当前服务端实物直接代替显示状态。`-SwitchOnly` 保留旧单次船外蓝图夹具，仅用于复现历史结果；不带这两项时才测试 Axiom 粘贴。旧夹具曾清空亚空间后仅粘贴船外蓝图，漏掉船体，旧数字不能代表实际两卡切换。

### 逐切片等待与主线程阻塞

测移动和切换尾部时，可使用外神工具的 `-Motion -Width 2560 -Height 1494 -SwitchCycle -Hardware`；自动飞行并连续转向，默认 `-MotionMode collision` 遵守实际客户端方块碰撞。`-MotionMode direct` 仅用于复现早期直接设置坐标的路线，该路线可能穿墙，不能作正常移动画面验收。实际卡片身份、核对数量、窗口尺寸、移动模式写入结果，`camera.csv` 记录相机所处方块。对比新光照分帧用 `-Tuning default`，对照原调度用 `-Tuning legacy-light-work`，各自独立目录且同移动模式。32 视距、关闭 VSync、260（原版无限帧率选项）在夹具中固定；不要混比旧 1280×720 固定视角。

飞行时可通过[分区光照对照脚本](../../deliverables/building-overlap-light-20261119/run.ps1)运行同一构建的两条路径。`-Motion` 测分区版，增加 `-Native` 测原生对照。使用 `-Motion -RapidReverse -Oracle` 时，夹具在实际已改动方块且光照任务仍在途时反向切卡。采集报告保存中断证据，只有完成的返回行进入切换耗时表。每次使用新的 `-RunName`。

### 同画板多卡与刷新顺序

沿用 `-MultiCards -Motion -MotionMode collision` 的连续飞行和转向路线时，可设置 `RF_VISIBLE_FRAME_AUDIT=1` 记录当前视野地形与光照第一次完整显示的帧。测试在切换结束后核对每一帧的相机视锥、Sodium 遮挡遍历和实际地形顶点缓冲变化。首次出现、光照重建和清空旧模型都参与判定。进入、返回的逐帧记录分别保存到 `visible-frames-0.csv` 和 `visible-frames-1.csv`，包含位置、是否在飞船选区、视点是否落在不透明方块内和采集开销。切换帧率从请求算到完整首帧。整座建筑放置完成另计秒数与片/秒。

`-MultiCards` 自动包含 `-SwitchCycle`，使用隔离玩家数值切换 `base → 两张亚空间 → base`，退出单独查看/编辑锁定，并断言两个结果、服务端排序偏好及宽层级通道。普通 `-SwitchCycle` 仍是单卡 preview，不能作为多卡优先级证据。仅在隔离副本内调整卡片优先级，不改源存档。

```powershell
.\tools\run-outer-god-benchmark.ps1 -MultiCards -Order TOP_DOWN -ShipPriority 20 -RunName top-high -ReportGroup my-multi-card-audit -Hardware -FlowTrace -Motion -MotionMode collision -VisualAudit -Width 2560 -Height 1494
```

`-Order` 支持 `TOP_DOWN/BOTTOM_UP/NEAR_FIRST/FAR_FIRST`。大范围卡固定优先级10，`-ShipPriority 20`验证飞船优先，`0`作反转对照。每档独立运行一次，不并发客户端。隔离配置保存到 `tested-scene-config.json`；独立保存内容参考、变化数量及约200ms代表点采样分别写入 `ship-overlay-reference.json`、`changed-coverage.json`、`order-probes-trial-*.json`。同内容重叠不能证明覆盖冲突规则，另用不同内容的原生回归。网格计数可能因邻居工作先变化，不能将其当成目标切片的准确显示完成时间；完整当前画面沿既有光照/队列/Sodium可见性探针验收。逐切片JFR按时间排序分析派发和应用，不能用异步完成交错推断排序失效。

可额外启用 `-VisualAudit`：计时结束后，实际两卡模式使用船外固定镜头，旧夹具使用遵守碰撞的近处移动；保存原生渲染重载前/后截图和相机状态。检查在性能窗口外；工具完成仅代表截图就绪，必须另行检查画面，不能用文件存在代替视觉验收。

`hardware-summary.json` / `HARDWARE.md` 另有 `presentation_windows`：切换至实际可见完成的完整窗口、以及数据完成后尾部，包含 P99、最长帧、超过 50 ms 次数/累计墙钟时间和前台占比。帧按与窗口重叠的时长计算，不含随后存盘等待；当前可见网格通过不等于所有隐藏网格都已重建。未做专门纯转向基线时，不把合并运动结果当作独立转向收益。

当调整片数没有改变吞吐时，先区分执行耗时与阶段之间的等待。只在已有标记的单观察者副本开启：

```powershell
.\tools\run-outer-god-benchmark.ps1 -ReportGroup my-flow-audit -RunName tick64 -SwitchOnly -SendPerTick 64 -ApplyPerTick 64 -Hardware -FlowTrace
# 等游戏和采集器正常结束后，再离线分析；JAVA_HOME 指向 Java 21。
& "$env:JAVA_HOME/bin/java.exe" tools/BuildingFlowSummary.java ../deliverables/my-flow-audit/tick64
& 'C:/Users/13651/.cache/codex-runtimes/codex-primary-runtime/dependencies/python/python.exe' tools/summarize-building-flow.py ../deliverables/my-flow-audit/tick64
& "$env:JAVA_HOME/bin/java.exe" tools/BuildingFlowWaitStacks.java ../deliverables/my-flow-audit/tick64
```

`-FlowTrace` 自动启用 JFR。`BuildingFlowTrace` 还要求外神隔离启动标记，普通运行关闭。记录准备排队/计算/回主线程、发包/解码、差异/应用、完成水位和每次调度退出条件；不改网络协议，不记录玩家身份。

`flow-summary.json` 包含每阶段等待分布、最后完成任务和普通接收窗口占用。默认/short-diff 的普通窗口为128；其他实验若改变窗口，不能直接使用这个占用阈值。CLIENT 调度次数在续接实验中还包含帧，不一概称为tick。短任务拒绝后重试可能扩大“入队→开始”区间，共享内容可能由另一sequence解码。合并/并行等待不能相加为总耗时。

`flow-main-wait-stacks.csv/txt` 仅统计“后台已完成、客户端主线程尚未接收”的区间内主线程执行采样。它用来核对是谁挡住结果接收；采样比例不是精确CPU时长，也不是直接的锁竞争证明。完整原始JFR和CSV保留，数据丢失或生命周期不匹配时先排查证据完整性。

对应实测与撤回候选见 [2026-11-12 阻塞归因](../../deliverables/building-critical-path-20261112/STATUS.md)。

- 使用现有 `run-building-scene-smoke/saves/BuildingQA`，不接触真实客户端、服务器或玩家存档。
- 512 个同时可见的 16³ 切片，262,144 个间隔排列的复杂楼梯模型。
- Dense：每切片改变 512 个方块。Sparse：每切片仅改变 1 个方块，仍保持同样的复杂场景和 512 个脏切片。
- 4、8、16、32、64 切片/tick；5 次预热，之后每挡 6 次交错顺序测量。
- 关闭 VSync，帧率不限，1100×700；每轮切换前有配对稳定帧率。
- 这是**客户端模型重建、上传和绘制的测试**。直接修改客户端内存方块数据，修改本身不计入渲染区间。不是规则执行、建筑下载、真实光照修改或多人端到端测试。
- 集成服务端 TPS/MSPT 用来观察同机竞争，不代表真实建筑服务器负载。

## Mod 内部阶段

用户要求的是各项工作的成本，不是只看硬件利用率。普通运行默认关闭诊断；
测试脚本现在默认开启 `NativeRenderMetrics` 与 `PipelineMetrics`，JFR 仍需 `-Detailed`。
可以用 `-NativeRenderMetrics:$false` / `-PipelineMetrics:$false` 分别关闭。

已接入实际实现，而非从总 CPU 占用猜测：

- 缓存文件读取／写入（包含原有校验）、Blob 压缩／解压、内容 SHA-256。
- 服务端图层编译、客户端图层组合、字符串方块状态解析。
- 客户端缓存工作线程排队等待、执行时间。
- 主线程差异判断及结构应用（同一个原有循环，不人为拆成每方块计时）。
- 本 Mod 光照扫描／更新提交、切片刷新派发。
- 原生切片模型编译、实际 VertexBuffer 显卡缓冲提交。

除上传驱动调用外，阶段记录墙钟耗时、最大单次、执行线程 CPU 时间、该线程分配字节、
调用次数及完成工作量；分配量是 Java 堆分配累计，不是阶段峰值内存，也不含 GPU／本地堆。
无法读取 CPU／分配量时记录样本缺失。角色区分客户端主线程、服务端主线程、
缓存线程、服务端编译线程和渲染 Worker。无逐方块打点、堆快照、堆栈常驻采集、同步 GPU 等待。
嵌套阶段是包含关系，**不能相加成总成本**；异常退出也计入调用，完成工作量单独记录。

`STAGES.md` 为进程生命周期累计（含加载）；`mod-stage-checkpoints.jsonl` 和
`telemetry-summary.json` 的 `phase_deltas` 分离正式切换的阶段增量。
`REPORT.md` 另列模型生成／上传的每挡汇总。没走过的路径明确标为“未覆盖”，不是零消耗。

真实缓存流程另有一键入口：

```powershell
.\tools\run-building-pipeline-check.ps1
.\tools\run-building-pipeline-check.ps1 -Manifest
```

默认双切片单层；`-Manifest` 是单切片双图层。`-Manifest -PairedSections` 是另一个组合用例，
不能拿单独通过代替它通过。该工具检查真实回读、快速替换、重进、模型／光照，
自动导出 `mod-stages.json/csv` 和 `STAGES.md`。这是功能负载，不是性能收益对照。

建筑显示工作流在已审查 Sodium 版本的正常默认路径启用。默认测试包含四个方向的高低层调度和原生光照逐字节核对，覆盖中途修改、卸载及持续普通光照输入；各方向的 `CLIENT_LIGHT_ORDER_EXACT_PASS` 必须齐全。`-Workflow` 仍可强制开启隔离候选入口，但不能代替不带此开关的默认路径回归。

`lightWorkflow` 的 waves/checks/publications 是累计观测；checks 包含重复 `checkBlock` 输入，不能当成去重后的传播步数。实际传播工作看 `LIGHT_PROPAGATION.units`。`presentationWorkflow` 记录局部光照等待、最终发布通知及隐藏切片登记；隐藏登记并不表示网格已经生成或上传。最终方案的 `LIGHT_WAVE_BEGIN.related=-1` 表示原生混合波次，不表示按建筑优先级拆光照队列。

大场景继续复用 `run-outer-god-benchmark.ps1 -MultiCards -Order TOP_DOWN -ShipPriority 20 -Hardware -FlowTrace -Motion -MotionMode collision -VisualAudit -Width 2560 -Height 1494`，并指定独立 `-ReportGroup` / `-RunName`。切换数据完成、当前视锥画面完成、后续全量校验及磁盘等待分别记录。四种方向的功能回归不能替代四种方向的同条件性能测量，旧的后台窗口不能用于严格排名。当前证据见[工作流记录](../../deliverables/building-workflow-20261113/STATUS.md)。

使用可见优先 16/16 策略验证双图层、双切片：

```powershell
.\tools\run-building-pipeline-check.ps1 -Manifest -PairedSections -VisibleFirst
```

该开关仅在隔离测试进程中临时选择调度参数，并在成功或失败时恢复原值；
脚本检查日志中的实际策略，不以 Gradle 成功代替游戏断言通过。历史运行
`evidence/building-pipeline-20261021-035444/` 包含显式空气覆盖低层的组合断言，仅代表该次源码与环境。

### 测量工具自身成本

```powershell
.\tools\run-render-telemetry.ps1 -Profile Dense -NoTelemetry
.\tools\run-render-telemetry.ps1 -Profile Dense
.\tools\compare-render-measurements.ps1 -Control <关闭采集的dense目录> -Measured <开启采集的dense目录> -OutputDirectory <新对照目录>
```

`-NoTelemetry` 保留相同场景和基本逐帧／完成时刻探针，但关闭额外硬件采集、JVM/GPU 采样、
模型／上传与阶段探针。因此比较的是新增诊断开销，不是连基本验收探针都消失的游戏。
比较器拒绝不同源码、运行内源码变化、失败或不完整结果。至少反向复测一次，检查热机漂移；
不能将单轮正负波动直接称为探针收益／损耗。源码指纹现在覆盖全部生产 Java，
新运行保留 `source-after.csv`。测试脚本不改变生产客户端配置。

## 指标与范围

| 指标 | 来源及解释 |
|---|---|
| FPS、逐帧耗时、P95/P99、最慢帧 | 现有游戏帧探针，保留原始 CSV |
| GPU 占用、频率、显存、温度、功耗 | NVML，整张显卡的值；不是 Minecraft 独占值，也不是整机功耗 |
| GPU 时间戳间隔 | 非阻塞 OpenGL 时间戳，每秒最多 20 帧；是命令时间线跨度，可能包含 CPU 提交间隙，不能直接叫 GPU 忙碌时长 |
| CPU 总占用、最忙逻辑核 | Windows 系统计时 / PDH |
| CPU 频率 | Windows 基准频率和性能百分比推算的有效频率，明确为 OS 估计，非每核硬件传感器直读 |
| 游戏进程 CPU、内存 | 读取游戏 JVM 写出的 PID，不会误采 Gradle；CPU 分别给出单逻辑核百分比和整机百分比 |
| 渲染／服务器／Worker 线程 CPU | JVM ThreadMXBean，各组占一个逻辑核的百分比；Worker 汇总可超过 100% |
| RAM、工作集、私有提交、JVM 堆、GC | 分开记录，不能把已提交内存全当物理内存 |
| TPS、tick body / interval | 实际完成 tick 数 / 测量窗口；tick body 是事件包围的工作区间，不含 tick 间等待 |
| CPU 封装功耗 | 当前没有安全可用的硬件传感器接口，记为 unavailable，不由占用率或电压猜算 |

外部硬件采样默认 200ms，JVM 每 250ms。驱动自身还有利用率统计窗口，0.4 秒左右的短切换容易受到边界混合影响；判断瓶颈时优先同时看较长挡位、多轮结果、线程计时和帧时间。

Java 线程按采样时的名字归组；原版会临时把 Worker 改名为 `rend_chk_rebuild` 等，这部分会进入 `other_cpu`，不能把 `workers_cpu=0` 当成没有模型构建。进程总 CPU 没有因此漏掉。GC 时间是 MXBean 的收集耗时估计，不是精确的停顿计时。GPU 时间戳为周期抽样，不代替全部逐帧数据。

上述改名限制适用于第一版报告 `20261021-012223-both`。后续脚本已改为按线程 ID 保留 Worker 身份，并识别原版 `rend_chk_rebuild` / `rend_chk_sort` / `Section Renderer` 别名。新增 `threads.csv`（逐线程逐样本）、`thread-names.json`（线程别名）、`thread-summary.csv`（每挡位、每阶段、每个线程汇总）。占用率以一个逻辑核为 100%，异步线程组汇总可以超过 100%；不能拿它直接与“占整机 CPU 百分比”比较。

`-Detailed` 额外启用 JFR 执行／本地方法采样与等待事件，自动输出 `render-profile.jfr`、`jfr-stacks.csv` 和 `jfr-events.txt`。用于识别渲染线程停留在模型代码、驱动调用还是锁等待；**栈样本数不等于方法耗时**，进入 OpenGL 本地调用也不自动证明 GPU 正在忙或阻塞。分析在测试进程退出后进行，不与正式切换争用 CPU。此模式是定位工具，不与无 JFR 的历史 FPS 直接当优化 A/B。

## 输出和防护

### 原生观测与着色器候选

- `-NativeRenderMetrics` 控制测量专用注入；生产诊断默认关闭，本测试脚本默认开启，可显式传 `$false` 关闭。
  只适用于原生后端，有 Sodium/Embeddium/Rubidium/Iris/Oculus 时不加载，汇总拒绝将零观测写成通过。
- `render-pipeline.csv` 在阶段边界记录模型生成和上传累计计数；`vertex-uploads.csv` 记录发生上传的帧。
  后者最多积压 4096 条，溢出有计数且汇总失败；不阻塞渲染线程等磁盘。
- `SectionCompiler` 统计实际开始／返回／抛异常和未完成数量。墙钟时间可能跨 Worker 重叠，
  不叫 CPU 时间；完成于下一阶段的调用在下一阶段计入，起止未完成数保留。
- 上传仅统计 `VertexBuffer` 内 3 条真实 `glBufferData` 路径，包含透明索引重排和非地形 VertexBuffer。
  不包含共享顺序索引扩容、立即模式上传、Sodium 等自定义上传；字节是提交量，不是显存占用。
  驱动调用耗时可能包含 CPU／驱动等待，但不等于 GPU 执行时长。
- `native-render-metrics.json` 包含进程生命周期总计（含加载阶段），报告另给阶段差值；
  上传帧分位数仅针对有上传的帧，不混同所有帧的 P95。
- `-ReuseSamplerLocations` 启用默认关闭的着色器位置复用候选。
  `-VerifySamplerLocations` 额外执行原查询核对正确性，需要同时指定复用开关，**不得用于性能组**。
  资源重载、重链接及关闭会失效；Iris/Oculus 不注入，子类原样查询。
- 优化方案 A/B 两边使用相同测量开关和 JFR 设置。工具自身的开销测试才有意开／关采集。
  历史三轮同源码开销对照见 [2026-10-21 验证](history/legacy-20261030/reality-framework-next/docs/render-stage-verification-20261021.md)，不代表当前构建已重测；
  功能烟测与压力数据仍分开报告。

每次独立目录：`evidence/render-telemetry-时间-模式/`。

- `machine.json`：设备、运行目录、Git 状态。
- `source-sha256.csv`：本轮测试与刷新代码指纹；有未提交代码时不能只看 Git HEAD。
- 每个 profile：执行参数、Gradle 原始日志、实际退出码、逐帧 CSV、hardware/jvm/ticks/phases/GPU 时间线 CSV、汇总 JSON 和 REPORT.md。
- Dense／Sparse 没有完整 PASS、35 个完整试次或每挡 6 个正式结果时汇总失败；Mixed 使用自己的试次结构和校验。
- 检测到另一个游戏／压力测试进程就拒绝启动，避免并行测试污染。
- 采样器有 20 分钟上限；游戏探针原有 10 分钟保护。若游戏主线程完全卡死，需终止此次前台测试命令，不能把超时当成功。
- 不杀现有游戏、Gradle daemon 或 Gemini 的进程；正常结束只退出本轮隔离游戏和本轮采样器。
- 不安装驱动，不部署 Mod，不创建玩家存档备份，不修改生产刷新算法。

可通过 `-Python` / `-Gradle` 指定本机路径。Python 仅用标准库，不需要 pip 安装。当前硬件采样适用于 Windows + NVIDIA。
## 外神切换的独立光照试验

32 片/tick 的光照时限、单线程和按切片多线程对照使用同一外神存档与飞行路线。统计窗口为发起切换到当前视野就绪，切入和返回分别报告。逐格亮度验证另开游戏。该轮可从实际 JVM 载入的类核对到 JAR，运行参数、源代码和结果均已归档。[11 月 19 日对照](../../deliverables/building-section-light-20261119/STATUS.md)

切换窗口取从发起操作到当前视野显示完成的逐帧记录。Windows 采样器把已读取的逐逻辑处理器占用写入 `hardware.csv` 的 `logical_0` 等列，并在外神报告的 `presentation_windows` 中按窗口汇总。旧记录仍可读取。

记录 `-FlowTrace` 后，用 JDK 21 执行 `java tools/BuildingFlowSummary.java <运行目录>`。再运行 `python tools/summarize-building-flow.py <运行目录> --trial 0` 或 `--trial 1`，分别得到切入和返回的发送、接收、计算和放置等候分布。单切换记录仍可省略 `--trial`。

以下环境变量仅供隔离的 `-MultiCards -Motion` 测试使用。测试类以 `Smoke` 结尾，由现有打包规则排除。

- `RF_OUTER_GOD_RUNTIME_LIGHT=1` 遍历实际发生变化的切片。结构完成后在客户端分批捕获输入，独立工作线程计算方块光及天空光，再在主线程预算内领取。原生引擎继续计算，测试在画面和原生光照就绪后逐格核对。可用 `RF_OUTER_GOD_LIGHT_WORKERS=1` 做单线程对照，`RF_OUTER_GOD_LIGHT_RETURN=16` 可复跑旧的每 tick 16 项回收上限。运行时路径无需 PAK。
- `RF_OUTER_GOD_LIGHT_PROBE=halo-bake` 单独保存稳定后的原版亮度；`halo-compare` 在另一次游戏中同时采集结构完成和画面完成两个时点。用 `RF_OUTER_GOD_LIGHT_SAMPLE` 设置抽样数量。切换中采集会占用主线程，应使用关闭探针的独立运行评估游戏 FPS。
- 两个实验分开启动。运行时比较使用 `runtime-*.csv`、`runtime-*.tiles` 与 `settled-runtime-*.tiles`。预制实验使用 `light-*.csv` 与 `light-*.pak`。分层归档、按运行参数重放及误差计数见[本轮实测](../../deliverables/building-spatial-work-20261118/STATUS.md)。
- 在运行时试验中，`RF_OUTER_GOD_LIGHT_CAPTURE=window` 取消每 tick 3 ms 的输入采集时限，保留在途窗口和回收规则。候选亮度只用于和稳定后的原生结果比较。隔离测试可用 `RF_OUTER_GOD_PLACEMENT_REFERENCE=1` 对照旧空气差异路径，用 `RF_OUTER_GOD_EARLY_ENCODERS=1` 对照提前扩张的服务端编码池。`RF_OUTER_GOD_SPARSE_AIR_FILL=1` 可复现有边界余光的低阈值放置试验。[同场景往返与采样记录](../../deliverables/building-placement-20261118/STATUS.md)

