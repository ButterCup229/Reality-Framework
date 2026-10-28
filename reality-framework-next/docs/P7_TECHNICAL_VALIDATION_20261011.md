# p68 技术验证与修复记录

结论：固定规划 P1–P6 按约定范围技术关闭，P7 的构建、页面与发行检查通过；本目录交付可供地图制作试用，最终人工体验尚未验收。没有把自动通过、程序启动或单张截图当作所有功能的人工认可。

## 产物身份

- Minecraft 1.21.1、NeoForge 21.1.250、Java 21；网络协议 68，内部版本仍为 0.1.0。
- Reality JAR SHA-256：`4ef0d1270668079e61f4c932de5c2ac55a6cceb0b554a7a11464c6ad532411f5`。
- 内嵌授权编辑器 SHA-256：`0d29a3dc21bbf8193817d9ae86e9ede42a05d4ae0f22d99e50c6039722d9f3e4`。离线编辑器使用同一界面源，但授权保存桥不同，不要求整个 HTML 与离线版字节相等。
- GeckoLib 4.9.3 SHA-256：`20a1995e4074f387ff549e2c57ea79dd7d41ee83c6afb9dd6a6e840e592d1c47`。
- 各交付文件独立哈希在 `SHA256SUMS.txt`。多人须使用同一 Reality JAR，不凭显示的 0.1.0 版本号判断兼容；不可与旧 p65 混用。

## 本轮修复位置与原因

路径相对工程根；`adapter/` 为 `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/`，`ui/` 为同级工作区中的 `creator-ui-prototype/`。

| 位置 | 原因与处理 |
| --- | --- |
| `adapter/client/peek/PeekIrisPipeline.java` 及 Peek 渲染适配 | 轻量独立绘制不能完整复现 Complementary。改为独立 Iris 材质、阴影与后期管线，保存并恢复主场景状态；异常释放副场景资源，不继续污染主场景。检测到 Iris 光影时默认启用，Iris 仍是可选依赖。 |
| `adapter/client/peek/PeekOutlines.java` | 进入原版轮廓后处理时继承了错误混合与 scissor 状态，导致颜色偏暗或残留。完整清理独立遮罩、对齐 GL 状态，使用原版 `entity_outline.json`；不逐颜色补亮、不给皮肤染色。 |
| `ui/canvas-app.js`、`canvas-project.js`、`canvas-engine.cjs` | 发光新建默认白色，颜色、距离、视野和遮挡可编辑，检查卡负责生效条件。保留旧草稿颜色，说明轮廓不是环境光源。 |
| `adapter/client/peek/PeekOverlayState.java` | 平面覆盖层只保存需要改变的状态，避免不必要的完整状态查询；独立 Iris 第二场景仍完整保存恢复，不删除隔离保护。 |
| `adapter/client/peek/PeekSectionPresence.java`、`PeekTerrain.java` | 移动选区时每个空分段重复扫描全部拟态位置。快照改变时建立分段索引，负坐标、垂直分段和空气替换语义保持；新 `PeekSectionPresenceTest` 与旧逐点判断对照。 |
| `adapter/client/resource/PublishedMeshBakedModel.java` 及素材 atlas 注册 | 网格贴图目录未自动进入原版 atlas，加上 UV 和顶点颜色路径问题造成黑色／条纹。精确注册 sprite、采用像素中心 UV 并保留颜色；通过物品／方块／生物 GPU 检查。 |
| `EntityVisualBounds`、`EntityVisualCullingMixin`、方块模型渲染 | 大模型真实身体出屏时不应提前裁掉仍可见的模型。按全动画可见边界剔除，不改变真实碰撞、速度或玩法身份。 |
| `common/.../EntityInstanceOverrideStore.java` | 旧恢复继承墓碑允许空定义，新增版本检查曾解引用空值。保留墓碑合同并修正检查，旧覆盖可正常恢复。 |
| `CanvasDeferredStore` 及编辑器诊断 | 等待输出的不确定执行不能自动重发。整组 CAS 确认、安全记录处置，执行中的代码组不允许取消；保留容量与权限边界。 |
| `ui/studio-v3.js` | `variable` 被声明为 const，计时扩展需要装饰它，真实合并页面因此初始化中断。改为函数声明，使扩展可包装，保存流程恢复。 |
| `ui/canvas-time-budget.js` | 方块／生物带储量的代码末端已被服务器支持，页面仍用旧规则拒绝。只移除过期拒绝，保留角色、动作、周期与实际绑定校验。 |
| `adapter/creator/ExternalScaleSmoke.java` | 自动移动期间的 ready 采样门漏记部分帧。先修正测量，再确认真实热点并优化，未拿漏采样数据宣称性能提升。此类不进入发行 JAR。 |
| `adapter/creator/ExternalCanvasSmoke.java` | 冷启动测试关闭规则误用画板 ID，实际 API 接受运行 ID／名称。改用测试规则名称；重新 arm 并跨真实进程重启验证，不改生产持久化来迁就 fixture。 |
| `tools/delivery-browser-smoke.cjs` | 旧测试在物品图中接玩家发光，违反唯一玩家主卡合同。换成合法的已绑定数值奖励，并保留仅执行一次断言；补齐效果卡字段并确认节点确实载入。没有放宽生产校验。 |

## 验证分层

### 1. 构建与单元测试

`evidence/p7-final-build-20261011-b.log`：完整增量 `build` 成功，11 秒，24 个任务（5 执行、19 最新），未 clean。当前 XML 总计如下：

| 模块 | 项数 | 通过 | 跳过 | 失败／错误 |
| --- | ---: | ---: | ---: | ---: |
| core | 251 | 251 | 0 | 0 |
| common | 1153 | 1148 | 5 | 0 |
| NeoForge | 389 | 389 | 0 | 0 |
| 总计 | 1793 | 1788 | 5 | 0 |

script-worker 没有独立 JUnit 测试源；其依赖校验与发行任务成功。core/common 未变结果由 Gradle 复用，并非本次强制重跑 1793 项。5 项跳过分别在方块／生物实例库、物品快照、素材库与 worker 安装器的符号链接场景，由本机创建符号链接权限不足触发；不能算作已通过的安全证据。

`tools/verify-closeout-release.ps1` 检查 core/common JarJar、内嵌页面字节、私有 JavaScript manifest 信任哈希及 13 个运行库 JAR 哈希；未发现 Smoke／GameTests 泄漏。Graal／Truffle／worker 类不直接进入 Minecraft classpath。

### 2. 真实游戏与 GPU

- `p6-iris-peek-20261011-c.log`：同帧原生／拟态对照通过，包含玻璃、树叶、水、生物、特殊方块；副场景前后主 framebuffer 像素完全不变。
- `p6-iris-lifecycle-20261011-a.log`：尺寸变化、F3T、光影 OFF／ON、怀表、阴影和主动故障恢复通过。
- `p6-native-expanded-20261011.log`、`p4-model-native-20261011-d.log`：不装 Iris／Sodium 的原版路径和模型 GPU／动画／资源重载通过。
- `p6-outline-coldstart-final-20261011-b.log`：1972 有效轮廓像素，与同帧原版遮罩平均差 0、差异比例 0；同时覆盖玩家自定义皮肤与手持／放置模型镜片。
- `p6-dual-scale-20261011-d.log`、`p6-dual-route-indexed-20261011.log`：两个真实 Java 客户端，包含不同玩家视图、第二客户端空缓存实际下载动画模型／独立图层／皮肤、普通玩家发布拒绝；只监听本机。
- `p5-bulk-closeout-20261011.log`：100 个真实方块，99 继承＋1 独立例外，模板更新、重载、恢复继承通过。不重复普通箱子开合。
- `p6-dual-route-final-20261011.log`：纯世界开服事件在真实进程重启后执行一次，不依赖在线玩家。

渲染、缓存与帧耗详情在 `渲染与性能记录.md`。最新移动路线 P95 约 17 ms，未窥视同轮 P95 约 9 ms；仍有第二场景成本，不承诺无损帧率。

### 3. 浏览器与启动器

- `p7-editor-browser-20261011-g.log`：完整独立页面真实浏览器；素材导入／PNG 预览／持久化、独立每日时段与延迟、发光默认白色与改色／遮挡保存重开、条件效果分离，未发生页面异常。
- `p7-authorized-browser-20261011-f.log`：当前内嵌授权页面配合**模拟 HTTP 接口**；保存 revision 后生成、实际数值面板操作、拒绝回执、能力说明、无连接不放置与成功输出一次。它不证明真实服务器／网络在此测试中运行。
- `p7-ui-source-20261011.log`：9 条相关源／启动器测试；重复启动复用、Q 退出、无残留监听、不关闭其他占端口程序。

这些证据与上一节真实游戏测试互补，不互相替代。早先失败日志保留用于追溯，不能将所有日志统一描述为无告警。

## 已知日志与边界

- 指定光影在普通主管线创建时已经报告 `BIOME_PALE_GARDEN`、`BIOME_SULFUR_CAVES`、`endFlashIntensity` uniform 不可识别；测试继续正常出图，对照通过。没有修改第三方光影代码来隐藏警告，也不宣称其较新版本特性在 1.21.1 全部可用。
- Iris 日志自报 `1.8.12-snapshot+mc1.21.1-local`，以本轮实测 JAR 的哈希为准，不把同名或未来版本视为已经验证。精确依赖标识在 `渲染与性能记录.md`。
- 仍保留模型格式／预算、第三方私有渲染与私有容器、特殊物理、断电跨文件事务等边界；没有后台强载全图、错误借同款物品或不确定输出自动补发。
- 未替用户安装到正式实例、修改正式世界／真实草稿、覆盖 p65 或清理历史证据；不交阶段 ZIP。人工体验由 `人工体验清单.md` 的七组任务完成后再确认。
