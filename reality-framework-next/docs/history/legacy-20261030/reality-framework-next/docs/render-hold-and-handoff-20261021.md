# 渲染优化候选：本地保留，待 Google AI 当前工作结束再交接

日期：2026-10-21。当前工作区：`D:\Codex\恐怖mod\reality-framework-next`。

## 当前状态

- 本批本地验证已收尾：混合视野两轮共 80 次切换完成，最终可见优先 16/16 的真实缓存／画面检查通过；
  最终源码强制重跑相关测试 172 项全部通过并构建本地包。
  完整证据及包指纹见 [最终报告](render-mixed-verification-20261021.md)，尚未向 Gemini 同步或安装。
- 最新后续：[混合视野验证](render-mixed-verification-20261021.md)。已实测修复固定前缀盲区，
  默认可见优先、总上限 16、离屏上限 16；旧显式设置不强制改写。
  下文“默认离屏 4”“仅全可见”“窗口深处等待”的内容是较早分批记录，不覆盖最新验证结论。
- 后续本地工作及最终回归见 [阶段验证记录](render-stage-verification-20261021.md)：
  已实际拆出兼容目录、补内部阶段观测，并修复组合缓存命中后未落盘的缺口。
  下文分批验证记录保留当时边界，不代表后续工作尚未发生。
- 用户已明确：Codex 负责规划、限制、眼前渲染和复杂后端工作；Google AI 负责繁琐实施与重复测试。
- 用户最新确认：Google AI 刚完成清理，`CODEX_HANDOFF_20261020_LOCAL.md` 的工作一点未动。
  附件中的回复也在处理测试残留治理；不能把旧工作单当作已经做完后端或渲染。
- 本批只修改 Codex 工程。**未修改 Google AI 工作目录、未移交、未部署、未启动真实客户端、未改真实存档。**
  已运行本工程独立 `run-building-scene-smoke/saves/BuildingQA` 的功能验证。
- 按最新要求，Gemini 待办先放着，先完成 Codex 本地候选和必要验证；不自动开始其工作单，不整库覆盖。

## 已实现的候选

1. `VISIBLE_FIRST`：主画面视锥与完整切片 AABB 相交，窗口内先可见后距离，保留 FIFO 公平槽。
2. 总预算仍默认 16 项／客户端 tick；离屏收尾默认 4 项，包含公平槽和首次网格等待检查，计入总上限而非叠加。
3. 每次最多评估 128 个候选，每个候选最多一次视锥判断。不做全场景排序、逐块射线、GPU 同步遮挡查询。
4. 只在有待处理刷新 tick 时请求主画面快照；最多每次请求复制一次视锥，空闲不持续拷贝。
   私有副本不交给 Worker；世界身份不符、超过 250ms、时间异常或相机移动超过 16 格时退回近距排序。
5. 转身只重新排序剩余任务；不重建已派发任务、不取消已有模型任务。
   重复通知仍合并为同一切片；首次网格只启动一次，完成后保留最终刷新。
6. 视锥不可用时沿用近距排序，不误把所有任务限成离屏速度。现有 `NEAR_FIRST`／`FIFO` 显式配置保持原值。
7. 压力测试入口新增显式 `-RefreshOrder` 和 `-BackgroundSections`，实际策略写入日志与 `game.json`。
   隔离探针临时设置并在正常退出／捕获失败时恢复测试配置；不调整实际客户端。
8. 切片应用通知合并：仅在本 Mod 既有缓存应用作用域内，把刷新通知暂存至当前切片完成；
   默认最迟 2 客户端 tick 释放，连续修改不续期。完成即释放，取消／替换释放已写入部分，换世界丢弃旧通知。
   上限 128 个任务、每任务 128 个切片；达到上限正常入队，不丢通知。外部光照刷新仍独立处理。
   不改变实际世界应用、碰撞、方块实体、协议或任务取消语义。设为 0 可关闭候选。
9. 着色器采样器位置复用：复用当前 `ShaderInstance` 已经解析的位置，按索引常数时间检查，
   重链接／资源重载／关闭失效。子类走原查询；有 Iris/Oculus 不注入。**默认关闭，仅启动参数显式开启。**
   验证模式逐次与真实 GL 查询比对；性能测量必须关闭该验证，避免重复查询污染。
10. 原生模型／上传观测：默认不注入，仅诊断启动参数开启。记录真实 `SectionCompiler` 调用，
    以及 `VertexBuffer` 的 3 条 `glBufferData` 路径（顶点、显式索引、透明重排索引）。
    不改变返回值、异步完成时间、队列顺序、缓冲所有权，不使用 `glFinish` 或 GPU 同步查询。
    有 Sodium/Embeddium/Rubidium/Iris/Oculus 时禁用这套原生探针，不能把零计数当零消耗。

示例候选配置（仅展示，未写入用户客户端）：

```toml
buildingRefreshOrder = "VISIBLE_FIRST"
buildingRefreshSectionsPerTick = 16
buildingRefreshBackgroundSectionsPerTick = 4
buildingRefreshDispatchMillis = 1.0
buildingRefreshIntervalTicks = 4
buildingRefreshApplyWaitTicks = 2
```

## 没有做／不能声称的内容

- 这是“视锥内可能可见”，不是穿墙遮挡判断，也不是全队列的全局可见排序。深于 128 项窗口的可见任务仍可能等待。
- 初次没有快照时按近距派发；后台低速允许总收尾更慢。真实收益需后续对照。
- 已新增实际上传字节／驱动调用耗时观测，**没有新增每帧上传预算或积压反馈控制**。
- 没有实现主世界历史 GPU 网格缓存、原生模型取样热路径改写或服务端新优化。
- 已做原生隔离功能验证；不是 Sodium/Iris 验收，更不等于已经提升了多少 FPS。
- 合并的“通知数量”不等于减少了同样数量的网格重建；旧队列本就去重，必须对照真实构建次数。
- 模型计时是可能并行的调用墙钟时间之和，不是 CPU 时间；上传计时是驱动提交调用，不是 GPU 执行时间。
- 当前压力夹具强制 512 个切片全部可见，只能做全可见开销对照；不能用它证明离屏优先的收益。

## 后续分工与执行边界

| Codex 保留的工作 | Google AI 收到固定候选后可自主完成 |
| --- | --- |
| 本批视锥调度、真实模型／上传观测接入；后续渲染器兼容 | 原生与 Sodium 分开的重复运行、日志汇总、回归矩阵 |
| 已实现的既有应用任务身份与渲染通知衔接；不延迟真实世界应用 | 在已明确接口上补真实调用测试与夹具 |
| 过期结果拒收、取消与回退、共享任务生命周期、缓存身份／失效和所有权 | 使用故障／乱序测试证明现有契约；发现问题记录最小复现，不自行改语义 |
| 有收益证据后的着色器／模型热路径候选 | 同条件 A/B、预热、多轮、分配和负向指标 |

后端高风险项除上述小范围通知衔接外均为 **Codex 后续待做范围**，不是本批已实现的成果。
不让 Gemini 在旧工程上重写本批代码，也不要求它机械等待每个用例批准。

### 等待结束后的交付步骤

1. 对方先停在一个完整运行／封包边界，提供本轮改动清单和证据，确认没有同目录测试／写入。
2. Codex 比对候选文件和依赖，覆盖仅限这一批明确路径；不整库覆盖、回滚、搬走其他成果。
   若目标仍是旧基线，建立新的独立测试候选目录，保留其后端工程，不硬塞缺依赖的增量。
3. 同步新的工作单到对方，废止旧 R1 实现任务及已经取消的瞬时渲染计划；交付固定源码指纹。
4. Google AI 自主执行下方工作包，失败修复仅限测试／工具；触及 Codex 范围则保留最小复现，继续其他独立场景。
5. 不安装 JAR、不发布、不启动 G 盘客户端、不使用真实存档；同一台电脑只跑一个重型测试。

### Google AI 后续工作包（现在未下发）

- G1：重复源码指纹一致的相关 JUnit 回归；核对实际 0 失败／错误，跳过单列，保留每轮 XML 与命令／退出码。
- G2：沿用现有隔离压力入口跑全可见对照，不改生产调度、不另造测试框架。
  下面两条都是 35 次切换、每挡 6 次正式测量；运行先后交错，JFR 状态保持一致。

```powershell
.\tools\run-render-telemetry.ps1 -Profile Dense -RefreshOrder NEAR_FIRST
.\tools\run-render-telemetry.ps1 -Profile Dense -RefreshOrder VISIBLE_FIRST -BackgroundSections 4
```

- G3：扩展隔离夹具而非生产代码，补“前后混合、走廊、转身 180 度、持续目标变化、首次网格、卸载重进、资源重载”。
  混合视野应拆成单独且明确的 workload，不破坏当前“512 全可见”的断言或伪报通过。
- G4：记录眼前首个／最后一个模型真正可绘制时间、全场景完成时间、P95/P99/最长帧、后台最久等待、
  渲染/Worker 线程、GPU/内存/显存/功耗及温度频率。旧的“派发完成”不能当模型完成。
  缺少观测接口时标注缺项交 Codex，不猜测数据。
- 后续原生探针可用 `-NativeRenderMetrics`；着色器候选可用 `-ReuseSamplerLocations`。
  对照两边必须使用相同探针／JFR设置。`-VerifySamplerLocations` 只做正确性验证，不能作为性能优化组。
  原有压力夹具直接写内存，不经过 `ClientBuildingCache`，因此不能用该夹具证明“切片应用合并”收益；
  此项需要真实缓存应用工作负载，且比较 `buildingRefreshApplyWaitTicks=0/2`。

允许总收尾稍慢，但必须量化；GPU 利用率降低本身不是目标。提升、退化和波动同时报告；
没有稳定收益就如实标为候选／未证明，不接入真实客户端。

## 验证：第一批眼前优先

最终运行：`evidence/visible-first-20261021-020932-final/`。

- 编译及相关回归：26 个测试类、131 项，失败／错误／跳过均为 0，Gradle 退出码 0。
- 覆盖 refresh、peek、render.block 和 `BuildingRenderBoundaryTest`；不是全工程回归。
- 最后补了真实透视矩阵转身 180 度测试，不只测试手写可见性谓词。
- `tools/render-telemetry.py selftest`：6 项通过；PowerShell 入口语法解析无错误。
- 生产／测试／探针／工具文件的运行前后 SHA-256 一致。
- `command.json`、`exit.json`、`gradle.log`、`xml/`、`junit-summary.json`、
  `source-before.csv`、`source-after.csv`、`tool-checks.json`、`telemetry-selftest.log` 同目录留存。
- 未运行新版压力参数的真实游戏场景，未核实本批 Native/Sodium 运行画面或 FPS 收益。
  新测试策略选择与配置恢复目前只有编译／脚本静态检查，不写成游戏验证通过。

## 验证：渲染衔接与着色器候选

- `evidence/render-core-20261021-client-01.log`：退出 0，`BUILDING_CACHE_CLIENT_PASS`、
  `SHADER_SAMPLER_VERIFY_PASS`，91,358 次真实查询对照通过；含资源重载。
- 该轮覆盖两切片、磁盘重读不重传、快速替换、区块重进、发光变普通方块、玻璃／石头／空气实际网格和清理。
- 本机原生 NeoForge 21.1.250，没有 Sodium/Iris。启动日志包含夹具旧物品／建筑作者源无法读取；
  本轮测试在 setup 中建立独立测试 store，PASS 不代表旧作者源问题被修复。
- `evidence/render-core-20261021-client-02.log`：退出 0，三项标记齐全：
  `BUILDING_CACHE_CLIENT_PASS`、`SHADER_SAMPLER_VERIFY_PASS`、`NATIVE_RENDER_METRICS_PASS`。
  此轮 91,454 次着色器查询对照，原生模型调用 208 次完成、0 失败，上传调用 39,392 次、0 失败。
  这些是包含加载／重载的功能探针计数，不是切换性能收益。
- 最终相关回归：`evidence/render-core-20261021-023306-final/`，
  30 个测试类、156 项，0 失败／错误／跳过，Gradle 退出 0。范围仍为 refresh、peek、
  render.block 与 `BuildingRenderBoundaryTest`，不是 common 或全项目通过。
- 新增真实目标字节码契约测试：3 条上传注入路径、NeoForge 五参数编译实现、
  同一 program ID 重链接前失效顺序。不是只对手写替身测试。
- 工具自检 7 项通过，PowerShell 入口语法无错误；运行前后所列源码 SHA-256 无变化。
  命令、退出码、日志、XML、计数、源码指纹和工具检查同目录归档。
- 新观测的完整压力 CSV 输出链与多轮性能矩阵尚未实际运行；仅注入与计数路径经过真实游戏验证。
  后续需固定候选后再运行，不把本轮功能测试包装成性能对照。

## 本批路径范围（供以后差异交接，不是整库覆盖清单）

- `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/refresh/`：
  `SectionRefreshOrder.java`、`ClientRenderConfig.java`、`BlockVisualRefreshService.java`、
  新增 `RefreshViewSnapshot.java`、`ClientRefreshView.java`、`SectionApplicationRefresh.java`、
  `SamplerLocationTable.java`、`SamplerLocationDiagnostics.java`、`NativeRenderMetrics.java`。
- 对应测试包：`SectionRefreshOrderTest.java`、`ClientRenderConfigTest.java`、
  `BlockVisualRefreshServiceTest.java`、新增 `RefreshViewSnapshotTest.java`、`SectionApplicationRefreshTest.java`、
  `SamplerLocationTableTest.java`、`NativeRenderMetricsTest.java`、`RenderMixinContractTest.java`。
- `versions/neoforge-1.21.1/src/main/resources/assets/reality/lang/zh_cn.json` 和 `en_us.json`。
- `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/creator/`：
  `BuildingRefreshPressureSmoke.java`、`RenderPressureTelemetry.java`、`BuildingCacheClientSmoke.java`。
- `client/buildingcache/ClientBuildingCache.java`：仅既有 Use 循环前后的通知作用域。
- `mixin/client/ShaderSamplerLocationMixin.java`、`SectionCompileMetricsMixin.java`、`VertexUploadMetricsMixin.java`；
  `src/main/resources/reality.client.mixins.json`。兼容插件已经迁至根目录
  `compat/neoforge-1.21.1/src/main/java/com/reality/neoforge/compat/RenderTuningMixinPlugin.java`；
  正式移交必须连同 `compat.gradle` 和版本构建接线，不能只覆盖 Java 文件。
- `build-logic/neoforge-runs.gradle`、`tools/run-render-telemetry.ps1`、`tools/render-telemetry.py`。
- 文档：本文件、`render-visible-first-plan-20261021.md`、`render-telemetry-runner.md`。

目标工程较旧，完整依赖清单必须在正式交接时再核对；本批路径列表不是声称这些文件可以不带依赖直接覆盖运行。
