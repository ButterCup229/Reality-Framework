# 渲染压力测试：一键入口

在工程根目录运行：

```powershell
.\tools\run-render-telemetry.ps1
```

默认依次跑 Dense 和 Sparse；不需要进入游戏后输入命令。脚本自动打开隔离世界、保持飞行、固定镜头、预热、轮换刷新挡位、采样、退出和生成报告。

默认显式选择 `NEAR_FIRST`，保持历史对照策略。新候选可用
`-RefreshOrder VISIBLE_FIRST -BackgroundSections 4`；也支持 `FIFO`。
实际策略写入 `machine.json`、`game.json`、`REFRESH_PRESSURE_SCHEDULE` 和汇总报告，不能把不同策略的结果混为同一轮。
探针只在隔离客户端临时设置排序／后台预算，正常结束或捕获失败时恢复。
当前夹具仍是 512 个切片全部可见，**不代表前后混合或走廊视角的可见优先收益**；这些场景需另建明确标识的夹具。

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
修复前后结果及默认值选择见 [混合视野验证](render-mixed-verification-20261021.md)。
测试入口 `-BackgroundSections` 与生产新配置默认现为 16；可显式设 4 做低速对照。

## 测什么

- 使用现有 `run-building-scene-smoke/saves/BuildingQA`，不接触真实客户端、服务器或玩家存档。
- 512 个同时可见的 16³ 切片，262,144 个间隔排列的复杂楼梯模型。
- Dense：每切片改变 512 个方块。Sparse：每切片仅改变 1 个方块，仍保持同样的复杂场景和 512 个脏切片。
- 4、8、16、32、64 切片/tick；5 次预热，之后每挡 6 次交错顺序测量。
- 关闭 VSync，帧率不限，1100×700；每轮切换前有配对稳定帧率。
- 这是**客户端模型重建、上传和绘制的测试**。直接修改客户端内存方块数据，修改本身不计入渲染区间。不是规则执行、建筑下载、真实光照修改或多人端到端测试。
- 集成服务端 TPS/MSPT 用来观察同机竞争，不代表真实建筑服务器负载。

## Mod 内部阶段（2026-10-21 新增）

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

使用本轮新默认的可见优先 16/16 策略验证双图层、双切片：

```powershell
.\tools\run-building-pipeline-check.ps1 -Manifest -PairedSections -VisibleFirst
```

该开关仅在隔离测试进程中临时选择调度参数，并在成功或失败时恢复原值；
脚本检查日志中的实际策略，不以 Gradle 成功代替游戏断言通过。最近成功证据为
`evidence/building-pipeline-20261021-035444/`，包含显式空气覆盖低层的组合断言。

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

### 新增原生观测与着色器候选

- `-NativeRenderMetrics` 启用测量专用注入，默认关闭；不设开关时不注入生产热路径。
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
  当前已经跑完三轮同源码开销对照，见 [本轮验证](render-stage-verification-20261021.md)；
  功能烟测与压力数据仍分开报告。

每次独立目录：`evidence/render-telemetry-时间-模式/`。

- `machine.json`：设备、运行目录、Git 状态。
- `source-sha256.csv`：本轮测试与刷新代码指纹；有未提交代码时不能只看 Git HEAD。
- 每个 profile：执行参数、Gradle 原始日志、实际退出码、逐帧 CSV、hardware/jvm/ticks/phases/GPU 时间线 CSV、汇总 JSON 和 REPORT.md。
- 没有完整 PASS、35 个完整试次或每挡 6 个正式结果，汇总会失败。
- 检测到另一个游戏／压力测试进程就拒绝启动，避免并行测试污染。
- 采样器有 20 分钟上限；游戏探针原有 10 分钟保护。若游戏主线程完全卡死，需终止此次前台测试命令，不能把超时当成功。
- 不杀现有游戏、Gradle daemon 或 Gemini 的进程；正常结束只退出本轮隔离游戏和本轮采样器。
- 不安装驱动，不部署 Mod，不创建玩家存档备份，不修改生产刷新算法。

可通过 `-Python` / `-Gradle` 指定本机路径。Python 仅用标准库，不需要 pip 安装。当前硬件采样适用于 Windows + NVIDIA。
