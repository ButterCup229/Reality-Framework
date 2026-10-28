# 三栏工作台改造记录 · 2026-09-20

## 本轮结果与边界

按用户最新反馈改为 **左：全局目录；中：当前项目；右：选中内容属性**。参考常见创作工具的目录 / 工作区 / 检查器分工以及节点编辑器交互；没有把外部软件截图或网页原型冒充 Minecraft 实机结果。

本轮完成代码、自动测试与构建，**新版客户端视觉和操作体验尚待用户人工验收**。没有接管鼠标键盘，没有关闭用户客户端，没有改存档、JEI、options.txt。当前 QA 的 `guiScale:4` 保留。后续按用户“开启，我看看”的要求，确认该 QA 客户端未运行后部署并启动新版，详见文末部署记录。

本轮不改变领域执行、服务端权限、存档格式和协议（仍为 4）。尚未完成的对象模板、素材库、完整物品能力等不在本轮冒充交付。按用户要求不制作阶段 ZIP，也不新写跨 AI 交接包。

## 交互变化

- 左侧数值 / 项目 / 记录目录，搜索、分区筛选、独立滚动。未保存的新数值 / 项目有草稿入口；现有目标有改动时显示星号。
- 中间始终保留当前项目的画布，右侧切换数值、条件、效果时不覆盖画布。
- 两条分隔线可拖动；顶栏可收起 / 展开左右栏。低 GUI 分辨率下可收起目录给画布更多空间，不要求调整用户 GUI scale。
- 左键选择 / 拖卡片；拖空白或中键拖动画布；滚轮以鼠标所在位置为中心缩放。顶部“全图”“定位”，F 定位选中卡片 / 无选择时适配全图。
- 空白处右键记录添加位置，右侧选择类型后在该位置加卡片；黄色十字表示插入点。
- 点击上游右端口再点击下游左端口，或拖端口连接；Esc / 右键取消未完成连线。非法环、自连线、触发卡输入均在改动草稿前拒绝。
- 点击曲线可只删除该线；删除卡片只清除关联连线；触发卡不能删 / 复制。
- Ctrl+D 或右侧按钮复制卡片参数及未提交的数字输入，不复制连线。Delete 删除选中卡 / 连线，编辑输入框时不触发这些画布快捷键。
- Ctrl+S 只保存当前正在编辑的数值或项目。等待服务端回执期间禁止编辑 / 重复提交。
- 侧栏显示滚动位置提示，长按钮文字有悬停提示。

## 修复与代码位置

路径均相对工程 `reality-framework-next/`。

| 文件 | 改动 / 原因 |
| --- | --- |
| `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/ui/workbench/CreatorWorkbenchScreen.java` | 重建三栏导航、检查器、画布交互；数值和项目分开保存草稿 / 脏状态，避免切换工作对象时互相覆盖。新增草稿入口及明确的重新读取操作。快捷键异常通过统一错误反馈处理，达到容量上限不会因按 Ctrl+D 崩溃。 |
| 同目录 `WorkbenchSplitLayout.java` | 纯几何三栏布局、最小宽度、分隔线命中区域；侧栏收起后归还画布空间。 |
| 同目录 `GraphViewport.java` | 屏幕 / 图坐标变换，平移、鼠标中心缩放、适配 / 定位；渲染前裁剪远处连线，避免超长屏外逐像素循环。 |
| 同目录 `GraphEditorOperations.java` | 原子化复制 / 删卡 / 删线 / 连接操作；无效连接不改草稿；保留节点顺序，拖动布局不改变效果执行顺序。 |
| 同目录 `GraphDraftBaseline.java` | 刷新到其他项目或自动给予变化时，仅当当前项目服务端副本仍与编辑起点完全相同才更新保存版本号；真实远端改动仍冲突，不静默覆盖。 |
| 对应 `src/test/java/.../workbench/` 四个测试类 | 32 项新增回归：布局 8、坐标与裁剪 10、编辑操作 8、保存基线 6。 |
| `docs/CREATOR_REBUILD_VNEXT.md` | 用本轮用户确认的三栏布局替换原来未确定的布局描述；卡片显示摘要，右侧编辑参数。 |

特别保留：保存数值不会把项目标记成“已保存”；重读数值不丢项目草稿，重读项目不丢数值草稿。草稿仍只在当前打开的工作台内，离开工作台会确认是否丢弃，并非磁盘自动保存。

## 验证证据

Java 21：`G:/Games/MC/JAVA/JAVA21`。Gradle 保留中文 Windows 路径所需的原编码设置。

1. `gradlew.bat clean build --offline --no-daemon --console=plain`：**BUILD SUCCESSFUL**，24 个任务执行。
2. `core`、`common`、NeoForge adapter 的 JUnit XML 合计 **512 项，0 失败、0 错误、0 跳过**。报告位于各模块 `build/test-results/test/` 与 `build/reports/tests/test/`。
3. `gradlew.bat :versions:neoforge-1.21.1:runEntityTest --offline --no-daemon --console=plain`：**BUILD SUCCESSFUL**，真实 NeoForge 无界面测试服务端 **5 / 5 required tests passed**；仅使用专用 `run-entity-test` 测试世界，没有连接或修改用户正在玩的世界。
4. 服务端记录包含 `CREATOR_V0_INTEGRATION_PASS`、`ENTITY_INTEGRATION_PASS`、`R4_INTEGRATION_PASS`。这证明原执行链条回归通过，**不证明三栏界面已实机验收**。
5. `verifyJarJarLayout` 通过；发行 JAR 含 `common`、`core` 两个嵌套包、JarJar metadata、三栏界面及四个辅助类；开发 GameTest 类未进入发行 JAR。

发行 JAR：`versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar`。

SHA-256：`2C3991835C6EDA4D4AE585829DD4E89DBCEB2750EA838AC9957F285FC0BA0BCB`。

构建完成时，新包另暂存于工作区 `qa-next-20260920/pending-three-pane/reality-three-pane-20260920.jar`。当时 QA 仍为旧 V0；随后按用户要求完成下述部署。

人工步骤见根目录 `HUMAN_ACCEPTANCE_THREE_PANE.md`。不要把两个 Reality JAR 同时放入 mods，不改存档或 UI 大小，也不关闭无关的 Wiki 客户端。

### 用户授权后的部署记录

2026-09-20 用户要求“开启，我看看”。先检查没有使用 `qa-next-20260920` 的 Java 客户端，再校验新旧包哈希。

- 新包：`qa-next-20260920/Player1/mods/reality-next-three-pane.jar`，SHA-256 与上述构建包一致。
- 旧包已移至：`qa-next-20260920/mod-backups/reality-next-v0-before-three-pane-6FE91BA3.jar`，原 SHA-256 `6FE91BA357A4BF839E8FC881D8E291D5E84925208C8E784FAB61814046A722DF` 保持不变，可恢复。
- 使用原 `qa-next-20260920/start-player1.ps1` 启动客户端；没有更换身份、启动参数、存档、JEI 或 UI 缩放。启动不等于三栏人工验收完成。

## 仍需体验确认 / 未实现

- 实际中文字大小、截断、控件命中、窗口缩放、曲线可读性与低 GUI 分辨率下的操作手感，需要用户体验。
- 缩放限制为 35%—200%；“全图”受最小缩放约束，极端分散的图不保证同屏容纳全部卡片，可用项目属性里的卡片列表定位。
- 没有撤销 / 重做、框选多选、可停靠自由面板、自动保存或完整自定义素材入口。不要在验收说明里暗示已经实现。
