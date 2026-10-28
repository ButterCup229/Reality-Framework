# 窥视渲染：成熟实现对照与修订

2026-09-22。用户反馈安装 Sodium 后窥视仍使帧率腰斩，远处树与草泛蓝，要求参考成熟实例。本轮不操作用户游戏，不重启客户端。

## 先确认瓶颈

对正在运行的客户端做 30 秒 JFR profile。440 个 Render thread 样本中，155 个叶节点为 `GL30C.glBindVertexArray`；154 个样本堆栈含 `PeekMesh.draw`。此为统计采样，原生调用可能包含驱动等待，不能解释为精准 CPU 占比，也不能由此排除 GPU 瓶颈。地形编译也出现，但不足以把问题仅归因于重建。

证据：`evidence/peek-sodium-profile-summary.json`、`evidence/peek-sodium-profile.json`、`versions/neoforge-1.21.1/run/peek-sodium-profile.jfr`。采样发生在区域合批改动前，Iris 已加载、光影未开启。没有可比较的新版 FPS 数据。

## 实际阅读的源码

### Sodium：区域缓冲、分段命令与材质分类

对照正在使用的 **mc1.21.1-0.6.13**，提交 `8672650501117e72f5a809867092378fb5bc908a`：

- [DefaultChunkRenderer](https://github.com/CaffeineMC/sodium/blob/8672650501117e72f5a809867092378fb5bc908a/common/src/main/java/net/caffeinemc/mods/sodium/client/render/chunk/DefaultChunkRenderer.java)：每个区域与材质批量提交；`fillCommandBuffer` 从可见分段生成命令，不把整个缓存区域无条件绘制；区域相对坐标避免大世界坐标精度损失。
- [RenderRegion](https://github.com/CaffeineMC/sodium/blob/8672650501117e72f5a809867092378fb5bc908a/common/src/main/java/net/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion.java)：8×4×8 分段区域、几何 / 索引 arena、按分段移除与资源清理；减少对象和缓冲绑定。
- [DefaultTerrainRenderPasses](https://github.com/CaffeineMC/sodium/blob/8672650501117e72f5a809867092378fb5bc908a/common/src/main/java/net/caffeinemc/mods/sodium/client/render/chunk/terrain/DefaultTerrainRenderPasses.java)：SOLID、CUTOUT、TRANSLUCENT 分离。也读取已安装 JAR 中 `chunk_material.glsl`，确认其 alpha cutoff 为 0 / 0.1，而非任意提高到 0.5。

本项目采用较小的 4×4×4 分段区域和标准 Minecraft BLOCK 顶点格式，自行生成索引范围；通过 `glMultiDrawElements` 提交所选分段。保留独立的预览规则快照、几何和深度；未依赖 Sodium 内部类，未直接复用真实世界的外观结果。

### Immersive Portals：窗口筛选与独立视图

NeoForge 1.21 分支提交 `aede93a4865fe4aab5dd2781fb38ab3e5cecd63b`：

- [PortalRenderer](https://github.com/iPortalTeam/ImmersivePortalsModForNeo/blob/aede93a4865fe4aab5dd2781fb38ab3e5cecd63b/src/main/java/qouteall/imm_ptl/core/render/renderer/PortalRenderer.java)：渲染前检查窗口有效性、视锥、距离与层数，按距离选择；通过 WorldRenderInfo 配置另一视图。
- [RendererUsingFrameBuffer](https://github.com/iPortalTeam/ImmersivePortalsModForNeo/blob/aede93a4865fe4aab5dd2781fb38ab3e5cecd63b/src/main/java/qouteall/imm_ptl/core/render/renderer/RendererUsingFrameBuffer.java)：窗口遮挡查询后才渲染独立缓冲，再合成回主视图。
- [IrisCompatibilityPortalRenderer](https://github.com/iPortalTeam/ImmersivePortalsModForNeo/blob/aede93a4865fe4aab5dd2781fb38ab3e5cecd63b/src/main/java/qouteall/imm_ptl/core/compat/iris_compatibility/IrisCompatibilityPortalRenderer.java)：专门处理颜色、深度复制与手部前的合成阶段，单层模式与普通渲染不同。

本项目保留窗口视锥和像素裁剪，不采用参考项目中卡顿时缩短至 16 格的策略。完整遮挡后的跳过仍待实现；优先异步可见性查询，避免读回 GPU 查询结果又制造同步等待。不能使用普通世界遮挡图替代另一条件下的遮挡图，否则隐藏建筑 / 开口可能误剔除。

### Iris：明确区分安装与光影兼容

读取 [WorldRenderingPipeline](https://github.com/IrisShaders/Iris/blob/eb7afb99f747cc8ed5ee4072119539035d33cefd/common/src/main/java/net/irisshaders/iris/pipeline/WorldRenderingPipeline.java)，来自 1.21.1 分支快照，**并非声称与已安装 1.8.12 二进制完全对应**。该接口区分世界、阴影、半透明、手部、最终合成等阶段，并控制裁剪 / 阴影行为。

安装 Iris 能进入世界仅证明关闭光影时的启动兼容。自定义 ShaderPack 的深度、阴影、后处理 / 实体着色必须专项接入；本次不声称已完成。以上参考源码仅存于 `evidence/peek-reference` 供核查，没有复制到发行源码中，没有引入 Immersive Portals 依赖。

## 本轮落地

- `PeekMesh` 保留按材质划分的 CPU 顶点；`PeekRegion` 聚合为区域 GPU 缓冲，并记录各分段索引范围。
- `PeekTerrain` 为选中分段生成批量命令，转视角不重新拼接几何；只有几何变化才重新上传所属区域；每帧最多一段编译与一个区域上传。
- Shader / 纹理每轮地形绘制绑定一次，只更新区域变换、裁剪面与相机相对位置，减少每分段反复设置 / 清理。
- 草叶经过 alpha discard 后按不透明方式绘制，不再与蓝色离屏天空混合；真正半透明材质仍启用混合且关闭深度写入。距离最远 10% 的收尾雾仍存在，不能把所有远景色差都预先认定已经修复。
- 缓存估计包括 CPU 顶点和 GPU 顶点 / 索引；关闭与失效清理两者。区域缓冲重传仍可能造成首次准备或大量修改时的峰值；尚未实现 Sodium 那样的 arena 局部更新或安全快照上的后台网格编译。

## 验证与验收边界

- Gradle build / JarJar 通过。624 项单元测试：core 141、common 278、NeoForge 205，0 失败 / 错误 / 跳过。
- 新增区域负坐标、远坐标、顶点合并后 UV / 光照 / 颜色字节保持不变的测试。
- 实际 RTX 4080 Laptop OpenGL 测试通过：16 / 32 位批量索引偏移，只画选中分段；草叶半透明边缘不混入蓝色、透明孔隙保持；原有远景 / 裁剪 / 遮挡 / 分辨率测试继续通过。该测试验证 GL 操作与生产着色器，不等同 Minecraft 内完整管线验收。
- 最新改动未进入用户正在运行的进程。需要用户结束本轮操作后重启，固定位置、视角、渲染距离和光影状态，分别比较关闭 / 开启窥视的帧时间，区分首次准备与稳定状态。再观察草叶、远景与生物，并测试放置 / 破坏更新。
- 没有承诺开启窥视与关闭窥视的帧率完全一致。若稳定状态仍有显著损耗，继续采样，优先检查 GPU 绘制 / 被遮挡窗口以及区域上传；不要用降低距离或降低窗口分辨率掩盖。

## 白天草叶蓝边补充验证

用户进一步明确是树叶 / 草周围蓝边，不是窗口外框。日志显示游戏在 17:18:18 启动，18:14:34 将时间改为 1000；期间没有重启记录，仍未加载区域合批及材质分层修订。

为避免仅凭推测归因，GPU 测试新增旧行为复现：同一生产着色器、无距离雾影响、绿色纹理 alpha=128，在蓝色背景上开启旧版 alpha 混合，实测像素为约 (0,128,127)，出现蓝色污染。改用镂空材质的不混合绘制后，蓝色白天背景与深色夜晚背景均输出 (0,255,0)。透明孔隙测试继续通过。测试运行于 RTX 4080 Laptop，`verifyPeekShaders` 通过。

这证明旧路径本身足以产生与昼夜无关的草叶蓝色污染，不是游戏中所有边缘情况都已验证。纹理缩小采样下的覆盖、实际资源包和光影开启场景仍需新进程实测。按用户要求本轮只查后台，没有控制或重启游戏。


## 收尾版本 peek-batch-v2

追加非阻塞双查询窗口遮挡：只有查询结果可用时才读取；相机 / 投影 / 尺寸变化与世界 tick 变化使旧遮挡结论失效，缺少结果时保守绘制，不等待 GPU。GPU 测试直接执行生产 PeekOcclusion 类，验证完全挡住后跳过、失效立即保守恢复，以及可见窗口恢复。生产无 glFinish；测试的 glFinish 只用于确定查询完成。

批量命令列表改为选择变化时才重新生成，避免每帧排序 / 分配。可见脏分段优先于缺失远景，减少修改方块后等待。每 5 秒输出 `[Peek metrics]`，含 `peek-batch-v2` 标记、地形绘制批次、累计编译、CPU 提交耗时与遮挡跳过帧数。测量不含完整 GPU 时间。

2026-09-22 18:23 正常退出旧游戏，日志确认三维度全部保存；18:24 重启加载新版，保留 Iris / Sodium、关闭光影包。完整 build、624 单测、真实 OpenGL 测试通过。实际草叶外观、转向流畅性与方块修改由用户在新进程人工验收，不能先行宣称所有体验问题已经解决。


### 新进程运行证据（18:26）

新进程已进入原 New World，执行 demo 成功，没有窥视异常。日志确认 `[peek-batch-v2]`：18:26:28 / 18:26:33 均为 299/299 分段、累计编译 299、估计缓存 38 MiB、30 地形批 / 帧、像素区域 20.3%，CPU 提交指数均值 0.38 / 0.37 ms。首帧编译 20.43 ms，首次准备仍有峰值，不能宣称全程无卡顿。连续稳定日志说明静止状态未周期性全量重编译，不是 GPU 帧时间对比。已将游戏操作交还用户。


## peek-batch-v3：部分地形闪烁 / 空洞修复

用户人工确认是窗口内部分地形缺块，不是窗口整体隐藏。v2 日志 18:29—18:31 遮挡跳过为零；转动时缓存接近 127 MiB，累计编译从 299 升至 4106。审查发现两条问题路径：一次性删除全部脏区域、每帧只补一个导致排队空洞；预算满后淘汰可见分段导致重建循环。

- `PeekRegionUpdates` 将脏标记与显示资源分开；队列按标记顺序推进，新区域构建成功后原子替换并释放旧区域，其余脏区域继续显示。卸载和规则快照失效仍清理，避免跨条件串用。
- `PeekCacheAdmission` 先规划后提交，只淘汰当前不可见的分段；容量不足时不破坏已显示内容，记录需要的大小并推迟新分段，不反复编译同一个放不下的分段。已显示分段变大而放不下时保留旧几何待容量可用，日志显示预算等待；这属于明确的压力边界，不能声称任意场景都能在固定内存内完整显示。
- `PeekVertexData` 无损压缩 CPU 重建副本，GPU 仍为原始精度；仅上传所属区域时解压。预算估计包含压缩 CPU / 原始 GPU / 最坏索引。原子替换期间会暂时同时持有新旧一个区域；淘汰所影响的可见区域也保留旧 GPU 直至替换，不把 128 MiB 标为精确显存峰值。
- 绘制命令筛选同时要求分段仍在驻留缓存中，防止区域旧缓冲画出已经卸载 / 淘汰的内容；隐藏区域释放后，重新选中会安排补建。
- 新增 8 项测试：多个脏区域逐个换图无空洞、上传失败保留旧图、隐藏队列不阻塞可见队列、预算拒绝不淘汰可见内容 / 视角变更后可接纳、计数与替换预算、压缩精确往返与不扩张。
- 完整 build / JarJar、632 项单元测试和显卡测试通过。用户同意重启后，18:36 正常保存退出旧进程。新版本标记 `peek-batch-v3`。尚需人工重新走动 / 转身验证闪烁，固定视角无异常不能替代动态验收。

## peek-warm-v4：将窗口可见性与地形准备分开

用户随后反馈闪烁似乎修好，继续询问第一次看窗口时的加载。检查发现 `PeekRenderer.render` 在窗口离开视锥时直接返回，因此即使玩家早已站在附近，也没有利用看向别处的时间准备地形。

- 新增 `PeekWarmup`：按眼睛到窗口中心计算预测视图，独立于当前朝向；限 32 格以内、未暂停的固定窗口。每次准备后至少间隔 50 ms，按耗时 ×19 退让，最多 500 ms。目标是轻量分时准备，并非严格 5% CPU 上限；单个不可分割操作或很慢的一次编译仍可能超过目标。
- `PeekRenderer.prepareHidden` 在离开视锥、投影没有交集、屏幕矩形为空或遮挡查询确认挡住时调用；只准备缓存，保存恢复 VAO / ARRAY_BUFFER，不新建窗口 FBO，不绘制世界或生物。退出 / 禁用 / 重载沿用清理机制。
- `PeekTerrain` 接受预测视图与真实视图；两者切换时立即重新选择分段，使用同一快照、网格和区域缓存，不单独重复一套几何。隐藏时选择间隔至少 500 ms（周期刷新 1 秒），候选截取近处 512 段；接纳上限 64 MiB，不为预热淘汰已有网格。可见时恢复原有预算与筛选，不缩短远景、不降低分辨率。
- v3 原子替换与保护可见分段机制保持；缓存仍受规则变化 / 区块变化影响，不把旧条件结果无限保留。
- 新增 6 项测试；build / JarJar、638 单测和真实显卡回归通过。测试证明调度和几何边界，不能据此宣称游戏首次看窗口已零加载。实际进程验证另记，旧进程不会热更新 Java 类。

当前限制：只有一个临时固定窗口，手持入口不预测；不做磁盘网格缓存、不额外请求服务器区块；渲染线程上的单段编译及区域重传尚未迁到安全快照工作线程。用户刚创建便立即观看时没有预热时间，仍可能渐进补齐。

## peek-cache-v5：扩大移动工作集，按实际观看保留

用户明确担心围绕窗口走动时缓存容量不足。v3 实际日志已有约 127 MiB / 2257 段的驻留记录，接近原 128 MiB 上限；这是容量压力的证据，不能单独推导整机卡顿占比。

- `PeekWarmup` 统一声明正常缓存 256 MiB / 8192 段、预热共享缓存接纳上限 192 MiB / 6144 段。容量按需增长，预热间隔和每次编译 / 上传数量保持不变，不将容量增加转换为单帧批量工作。留出 64 MiB 给实际新视角；预热仍不会淘汰任何现有网格。旧上限 64 MiB / 512 段会使正常观看后预热较早停止，现已放宽；超过新预热上限仍暂停接纳。
- 发现 `costs` 使用插入顺序，`cache` 虽为访问顺序 Map，但淘汰规划并不使用它；刚复用的旧地形仍可能较早被淘汰。新增 `PeekCacheRecency`，只有实际选中已驻留地形或编译实际可见地形才更新优先级。预热不提升观看优先级。
- `PeekCacheAdmission` 在容量压力下排序候选：未看过的预热地形最先，然后最久未看的地形；排除当前选中内容及被替换自身，仍先规划后提交。失败不产生部分淘汰。删除与快照失效同步清除历史，不累积失效索引。未超限时不额外排序。
- `PeekTerrain.status` 输出实际预算和预算淘汰数，版本为 `peek-cache-v5`。重复走回原位置时应联合观察累计编译与淘汰数，区分首次新视角、方块更新与容量重编译。
- 新增 5 项测试，包括 3 个观察位置、每处 600 个 100 KiB 分段的往返轨迹。约 176 MiB 工作集在新预算下只需最初 1800 次接纳；同样轨迹在原 128 MiB 下产生额外重建。此为确定性的缓存调度模拟，不是 MC 场景 FPS 测量。另验证复用优先、未观看预热优先淘汰、当前视野保护、失败事务和历史清理。
- 完整 build / JarJar、643 单测（141 / 278 / 224）及实际 OpenGL 回归通过。没有重启用户正在运行的游戏；新版 Java 类需下次客户端启动生效。未声称任何地图零卡顿，也未实现工作线程编译或移动方向预测。
