# 游戏界面与外部编辑器迁移

> 2026-09-22 新增有限范围的“生成到手上”与基础生物刷怪蛋，协议 10；完整外部图发布仍未完成。当前范围、放置语义与缺口以 [外部内容生成与缺口](EXTERNAL_CONTENT_DELIVERY_AND_GAPS_20260922.md) 为准。下文“尚未发布”描述早期草稿接入节点，不代表本次没有任何发布路径。

2026-09-21。实施工程：`reality-framework-next`；界面源：同级 `creator-ui-prototype`。

## 当前行为

- O 键、`/reality player`、原 editor / studio / object / item editor / item create 入口，以及创作工具入口，都进入统一玩家面板。
- 玩家面板只显示自己已同步、明确拥有的 PLAYER / 兼容 LEGACY 数值，0 仍然显示。不给未拥有的数值注入默认值，不提供修改数值的表单。
- 可固定 / 取消固定到左上角。此项仍使用本地 HUD 设置，不改变服务器数据；打开页面时隐藏 HUD，避免叠在 UI 上。
- 拥有管理员权限的玩家显示“打开外部编辑器”和“结束编辑连接”。普通玩家没有创作入口。
- 外部页面随 JAR 内嵌。Minecraft 客户端启动随机端口的本机 HTTP 服务，无需额外 Node.js / PowerShell，也不开放服务器 HTTP 端口。
- 首次打开先通过 Minecraft 连接向服务器读取草稿，服务端确认权限后才打开浏览器。每次读取和每个上传分片重新检查权限。服务器每秒同步权限变化，退出游戏或撤权后关闭本机编辑服务。
- 编辑期间临时关闭 Minecraft 的失焦暂停，否则单机切到浏览器会暂停服务端、无法保存；结束连接后恢复原设置，不写入 options.txt。

## 草稿与执行边界

世界草稿位于 `world/reality/data/external-editor-draft.json`，格式 1、独立修订号。采用临时文件替换，版本冲突拒绝覆盖，损坏文件保留。不会混入客户端 cache，不改旧的 `creator-workspace.json`。

当前接通的是外部编辑器完整文档的读取和保存，**尚未实现外部画板 → 游戏 CardGraph / 对象定义的转换与发布**。首次无草稿时页面显示可编辑的示例，示例不会自动变成游戏规则。保存世界草稿不等于游戏执行成功；页面顶部始终提醒“尚未发布为游戏效果”。

已切断旧游戏编辑页面的常规入口，但旧页面源码及其历史数据适配尚保留，供后续迁移；并非已经删除全部历史编辑类。游戏运行引擎、旧存档数据不因换入口被删除。

高级 JavaScript 卡、范围卡和新的画板功能仍由浏览器模拟。游戏真实坐标、完整高级脚本执行、外部对象能力发布还需要后续对接，不在本次验证范围。

## 规则启用 / 停用

画板顶部“已启用 / 已停用”开关保存为该画板的 `enabled`，停用时浏览器模拟不执行。它属于草稿状态。

连接游戏的外部页面顶部另有“游戏中已生效的卡片规则”面板，列出当前 `CreatorWorkspaceStore` 内规则，提供刷新、启用和停用。切换需要服务器权限与规则修订号，状态保存到原游戏规则目录。现在覆盖的是新版卡片规则目录，**不是所有历史规则引擎的统一开关**。

对应游戏指令（权限等级 2）：

```text
/reality rules list
/reality rules disable 规则名称或UUID
/reality rules enable 规则名称或UUID
```

名称支持空格，重名时要求使用 UUID。指令有补全、明确反馈，重复设成相同状态不会反复改版本。停止后仅阻止后续事件，不撤回过去的伤害、数值修改、掉落等结果。原客户端的 `/reality rules` 页面命令已移除，避免拦截服务器指令。

## 触发卡挂载范围与定时（2026-09-21 更新）

新流程：在画板空白处右键添加触发卡，点选主卡，在右侧分别添加范围、定时。两个挂载可以同时存在，显示在主卡内部，共用主卡出口。点子卡直接编辑右侧参数；挂载区可折叠。复制主卡包含挂载，粘贴后的配置互相独立。

范围支持“范围内才允许触发”“进入范围”“离开范围”。进入 / 离开需要前一次有效位置采样；第一次采样或重新加载未知位置不制造出入事件。

定时支持 tick / 游戏秒 / 游戏日的周期与延迟：

- 范围内 + 周期：主卡选择间隔 tick，按经过 tick 整倍数执行，只有范围内有效。同一对象同 tick 不重复，不补发跳过的时刻。
- 事件 + 延迟：吃完等事件发生后开始等待，到时可用 tick 模拟继续；每个触发、每个模拟发起者最多一个等待，等待中不排队。
- 进入 / 离开 + 延迟：可以选择失去相应范围状态后取消等待，或继续等待。进入后离开属于失去状态；离开触发后回到范围属于失去状态。
- 进入 / 离开属于单次事件，配合定时时使用延迟；要在区域内周期执行，选择“范围内”与“重复间隔”。界面会相应调整可选项。
- 修改挂载会清除本画板旧的触发等待历史；模拟时间倒退或“重新开始计时”重置定时。渲染预览不推进运行历史，只有执行模拟才提交采样和等待。

独立范围卡已从新建菜单移除。兼容迁移将“触发 → 单个范围检查，仅有满足分支”的区域配置放入触发卡，原优先级作为空条件检查保留，避免改变下游优先级。存在不满足分支、多个入口等复杂旧范围卡继续读取和运行，保留原始连线，未静默删除。

`canvas-trigger-mounts.js` 管理界面与迁移；`trigger-mount-engine.cjs` 为可测的纯转换逻辑。挂载保存在触发节点 `mounts.range / mounts.timer`，模拟历史在画板 `triggerRuntime`。独立 UI 与内嵌 Mod 页面已更新；原先发出的试用 ZIP 是旧版本，没有覆盖。

附加验证：`trigger-mount-engine-test.cjs` 覆盖组合间隔、重复执行、进入基线、延迟取消 / 继续、食用延迟、未知位置、时间倒退、复制隔离、迁移保留负分支与优先级；浏览器验证双挂载配置、实际模拟输出与去重、保存刷新和子卡选择。此处依然是浏览器模拟，尚未将外部触发图发布到游戏引擎。

### 范围子卡可用配置

在触发卡中添加范围挂载。支持：

- 检查位置来源：事件发起者、目标玩家、观看者、本对象。
- XYZ 长方体：两个角可反向输入，包含边界，坐标可为有限负数或小数。
- 球形距离：固定坐标或上述对象为中心，半径以格计。
- 只检查维度，支持主世界、下界、末地与自定义维度 ID。
- `*` 表示任意维度；固定坐标球形范围必须指定维度，避免跨维度计算距离。
- 新范围挂载与定时共同限制主卡的触发，共用主卡出口；没有有效位置或未加载时不执行。旧范围检查兼容其满足 / 不满足出口和优先级。
- 预览区新增各位置来源的模拟坐标、维度和加载状态。

静态冲突分析对涉及范围的复杂分支保守标为待核对；运行模拟仍用实际范围结果和优先级处理效果冲突。没有宣称已经证明空间范围之间互不重叠。

## 修改位置

### 外观倍数与共享碰撞草稿（2026-09-22）

`canvas-entity-size.js` 新增对象 `props.visualScale`（默认 1）及对象组共享的 `sharedBody:{mode,width,height}`。主卡管理视觉大小，physics 子卡管理共享碰撞尺寸；写入时同步同一画板中 groupId 相同的 entity 对象，读取优先入口对象。只复制状态时也带上所属对象的 sharedBody，粘贴重建 groupId，避免新副本改变原目标。沿用真实实体时不伪造尺寸。右侧线框由指定宽高生成，主卡缩略图不绘制；显示倍数不会重写 sharedBody 或任何 speed 属性。自定义模型使用 1 模型单位 = 1 格的预览约定，不代表发布器已实现单位转换。

图验证检查正有限倍数 / 尺寸，浏览器验证 0.5 倍显示、独立 1.25 × 2.5 碰撞范围、橙色线框隔离、保存刷新及未写入速度。`entity-size-test.cjs` 验证非法数字、状态复制共享配置与副本隔离；`tools/entity-size-browser-smoke.cjs` 与 `evidence/entity-size-collision.png` 为 UI 证据。外部图尚未发布到游戏，本次未修改游戏移动、碰撞或寻路代码，不宣称多人实际碰撞/速度测试完成。真实服务器碰撞尺寸仍应统一，不随观察者视觉状态变化。

### 幼年、职业与装备外观（2026-09-22）

`canvas-entity-appearance.js` 为生物对象 props 提供 `entityAge`、`entityBiome`、`entityProfession`、`entityProfessionLevel` 与 `entityGear_{head,chest,legs,feet,mainhand,offhand}`。图校验约束枚举、护甲材质、手持 ID；保存、复制和对象外观冲突比较沿用 props。字段用于外观草稿，不发布真实属性。

离线导出工具现输出 110 个模型层：原版 AgeableListModel 的幼年渲染输出，以及 Humanoid / Piglin / ZombieVillager 分槽护甲与幼年护甲。部分 Hierarchical 类型幼年用统一缩放示意。客户端预览保持成年参考包围范围，避免自动取景让幼年与成年一样大。村民地域、职业、等级纹理合成，幼年不显示职业 / 等级。帽层遮挡规则未完全复刻。普通手持物品仅静态示意，特殊渲染物品明确拒绝；不支持护甲纹饰、附魔闪光、染色设置或 GLB 自动装备绑定。

`ClientEntityVisualManager` 审查确认：构造独立 dummy 渲染，不更改真实实体尺寸或碰撞箱；外部自定义模型的游戏发布仍未接通，不能据此前端测试声称游戏碰撞已验证。未来物理尺寸由服务端权威配置，同一实体的共享物理世界不能随观察者外观任意变化。模型外观与碰撞不一致需要显式预览和配置，本次没有擅自实现碰撞箱推断。

浏览器测试新增幼年 / 成年差异、职业服装 / 地域 / 等级、分槽混合护甲、主手物品及幼年装备，检查保留在草稿。证据截图 `evidence/entity-baby.png`、`entity-profession.png`、`entity-equipment.png`；全部基础生物与支持的幼年选项进行加载检查。

### 生物静态预览补充（2026-09-22）

新增离线导出工具 `tools/entity-preview.gradle`、`tools/entity-preview/ExportEntityModels.java`：调用 Minecraft 原版模型工厂、bakeRoot、ModelPart.visit 与 Cube.compile 导出真实几何 / UV，不开启客户端窗口，不依赖手绘近似模型。工具通过独立 JavaCompile / JavaExec 任务构建，不进入 Mod sourceSet 或发行包。UI `tools/extract-entities.py` 显式匹配原版纹理，输出 69 个实体的资源映射；羊毛、史莱姆透明外层与溺尸外层单独合成。`tools/asset-viewer/vanilla.js` 将四边形转为 Three.js 网格，沿用固定主卡图片 / 右侧交互预览及有限缓存。

尚不支持动画、幼年、完整变种与职业 / 装备 / 发光层等附加渲染，雪傀儡暂不含南瓜头；末影龙等未接入种类显示明确提示。没有宣称完整复制游戏渲染。`tools/entity-browser-smoke.cjs` 逐一检查 69 种生物加载，验证猪 / 羊 / 苦力怕缩略图不同、右侧旋转不改变主卡、缺失提示、保存刷新与资源不写入草稿。截图 `evidence/entity-sheep.png`、`entity-creeper.png`、`entity-zombie.png`。

### 原版模型预览补充（2026-09-22）

新增 `creator-ui-prototype/tools/extract-vanilla.py` 从本机 1.21.1 客户端和语言缓存提取原版目录（3891 模型、1617 贴图、1062 blockstates），`tools/asset-viewer/vanilla.js` 解析模型继承、元素面 UV / 旋转、贴图引用、普通物品图层及方块变体，`canvas-vanilla.js` 提供主卡预览、资源选择及状态预览。`props.previewPlace` 选择物品 / 手持字段，`props.previewVariant` 只决定预览变体，不作为真实方块状态发布。无资源或特殊渲染器明确提示，不伪造完整支持。游戏资源包覆盖、特殊实体渲染、动作覆盖、multipart 邻接、UV lock、精确动态着色与 generated 边缘厚度未实现。

原版资源内嵌页面，不写入世界草稿，继续保留 2 MB 草稿上限。构建改用仓库内 `editor-host-template.html`，保留既有隔离 iframe、权限桥接与本地存储键，不再依赖通用可视化工具的 1 MB 片段上限。发布页面约 4.3 MB，服务器静态页面与草稿容量分离；JAR 同时携带原版资源归属说明。

`tools/vanilla-browser-smoke.cjs` 验证原版苹果红色像素、物品与手持字段独立、楼梯及变体、缩放、特殊 / 缺失资源提示、保存重载、草稿不携带原版目录。证据 `evidence/vanilla-browser.log`、`vanilla-apple.png`、`vanilla-stairs.png`。自定义素材、玩家皮肤 UI、范围与定时挂载的三项浏览器回归通过。测试后端仍为模拟 HTTP 草稿服务，本次没有启动 Minecraft。

### 自定义素材与主卡预览（2026-09-22）

- 新增左侧素材库，以及对象主卡右侧的模型 / 贴图选择。支持 PNG、JPG、WebP、GLB / glTF 2.0（配套 bin 与贴图一起导入）。主卡本体展示图片或真实三维网格，支持拖动旋转视角、滚轮缩放；对象 XYZ 旋转配置保存到草稿。
- 顶层 `studio.assets` 内嵌素材数据；对象 `props.modelAsset / textureAsset` 引用素材 ID，`rotationX/Y/Z` 为角度。现有世界草稿存储无需协议修改。画板 JSON 导出也包含素材。使用位置跨画板统计，引用中的素材禁止删除；相同内容去重。
- Three.js 0.180.0 + GLTFLoader 打包在页面中，预览无需 CDN。单个共享 WebGLRenderer 避免每张主卡占用独立 WebGL 上下文。模型 / 贴图使用有限缓存。模型拒绝远程依赖、上级路径、循环节点和超限结构；导入整批校验成功后提交。
- 受现有 2 MB 世界草稿限制，素材序列化总容量 1,450,000 字符，项目 UTF-8 导入预检 1,850,000 字节。最多 48 项；贴图单文件 1 MB / 4096 × 4096，模型单文件 1.2 MB；Base64 会增加体积，单文件符合上限仍可能超过总容量。大素材后续需要单独上传存储与分发，不能仅放大前端限制。
- 静态模型预览；动画保留但不播放。不包含 Draco / Meshopt / KTX2 解码器。贴图替换依赖模型 UV，不负责自动展开 UV。自定义素材当前随世界草稿保存，**外部创作图发布与 Minecraft 模型渲染尚未接通**。
- 实现：独立 UI 的 `canvas-assets.js`、`assets.css`、`tools/asset-viewer/viewer.js`；`build-ui.cjs` 内嵌离线预览包，`bundle-external-editor.cjs` 同步到 Mod 并复制 Three.js MIT 许可证。
- 新增 `tools/assets-browser-smoke.cjs`，验证离线 PNG / 带子目录引用的 glTF+bin / GLB 导入、模型可见彩色贴图像素、缩放、旋转保存、刷新恢复、引用删除保护、无效网址与超大文件拒绝、导出携带素材。采用模拟 HTTP 世界草稿后端，不等于游戏渲染联调。证据 `evidence/assets-browser.log`、`evidence/assets-main-card.png`。
- 原编辑器浏览器回归、触发挂载引擎、范围与画板引擎测试通过；证据 `evidence/assets-editor-regression.log`。本次未开启游戏或修改用户存档。

| 层 | 主要文件 | 原因 |
| --- | --- | --- |
| common | ExternalEditorDraftStore、EditorTransfer | 世界草稿独立存储、修订号冲突、容量和分片顺序控制 |
| common | EditorLoopbackServer | 只监听 127.0.0.1，随机会话密钥、Host / Origin 校验、正文大小限制、关闭生命周期 |
| adapter | ExternalEditorService、ExternalEditor*Payload | 使用现有游戏身份，服务端逐请求授权，不信任网页隐藏按钮 |
| adapter client | ExternalEditorClient | 浏览器会话、请求回执、断开 / 撤权关闭、恢复失焦设置 |
| adapter client | RealityPlayerScreen、PlayerPanelModel、RealityHudOverlay | 玩家只读数值与本地显示设置，统一入口并消除 HUD 重叠 |
| adapter | CreatorRuleCommands、CreatorWorkbenchService | 权限、指令、当前规则开关、磁盘保存、定时索引刷新 |
| 外部 UI | canvas-range.js、canvas-engine.cjs、canvas-app.js、canvas-navigation.js、canvas-mounts.js | 范围卡、条件执行、模拟参数、流程开关 |
| 工具 | tools/bundle-external-editor.cjs | 将独立样稿生成带服务器保存桥接的 JAR 页面，校验替换位置与宿主脚本语法 |

## 验证

- `gradlew.bat build :versions:neoforge-1.21.1:runEntityTest --offline --no-daemon --console=plain` 通过。
- JUnit：core 136、common 277、adapter 195，合计 **608**，0 失败 / 错误 / 跳过。
- 真实 NeoForge 服务端 **11 / 11** GameTests 通过，其中新增：世界草稿权限、中文分片、冲突、上传途中撤权、重载；规则指令权限、停用后事件不执行、重启保留、再启用恢复。
- Edge 无头浏览器：范围卡创建和属性修改、画板启停、服务器保存回执、刷新恢复会话、游戏规则面板切换、保存冲突保留服务器状态。此项使用模拟 HTTP 后端，结合上面的 Java HTTP 和真实游戏服务端测试验证各层，**不是人工端到端游戏联调**。
- 浏览器核心引擎测试、范围测试、时间单位测试通过。离线测试故意阻断可选 CDN，并制造一次 409 冲突；相应网络错误日志属于测试输入，页面无 JavaScript 未捕获错误。
- `verifyJarJarLayout` 纳入构建。内嵌页面与新 common 功能一起分发；GameTest 类排除发行包。
- 协议版本从 7 升至 **8**，客户端与服务端需要同版。

证据：`evidence/external-editor-build.log`、`evidence/external-editor-browser.log`、各模块 JUnit XML。

## 待人工体验

### 玩家皮肤配置补充（2026-09-22）

`canvas-player-skin.js` 为玩家主卡和作用于 actor / target / observer 的 appearance 效果提供在线随机来源配置。字段为 `skinSource`（original / online_random）、`skinExcludeSelf`（默认 true）、`skinAvoidRepeat`（默认 true）、`skinFallback`（keep / original，默认 keep）。主卡保存到 props，效果卡保存到节点。效果冲突比较包含随机策略，忽略随机模式中未使用的旧固定外观 ID，省略默认值与显式默认值等价。非玩家目标禁止在线随机模式。对象状态进入时抽一次、效果每次执行抽一次的语义已在 UI 说明，但真实服务器候选列表、抽签结果生命周期、皮肤缓存与客户端渲染尚未实现，不可视为已完成游戏换肤。服务器后续应读取原始玩家皮肤而非规则替换结果，并复用现有观察者权限 / 显示范围。

`player-skin-test.cjs` 验证目标约束、随机策略冲突、默认值等价与复制隔离；`tools/player-skin-browser-smoke.cjs` 验证两处入口与草稿保存刷新。截图 `evidence/player-skin-options.png`。测试使用模拟 HTTP 草稿后端。

1. 普通玩家按 O：只有自己的数值，能固定与取消固定，不能修改值、打开他人管理页面或看到创作按钮。
2. 管理员按 O → 打开外部编辑器：浏览器可打开；游戏切到后台后保存仍完成。
3. 外部创建内容并保存，关闭编辑连接再打开，确认仍在；进另一个世界确认草稿不串档。
4. 同世界两名管理员编辑：第二个过期页面保存时提示冲突，不覆盖第一人的保存。
5. 在服务器已有卡片规则时分别用网页和指令停用 / 启用，观察实际规则后续事件是否停止 / 恢复。
6. 撤销管理员权限或退出服务器，旧浏览器页面再保存应失败；普通玩家的规则指令应被拒绝。
7. 不同 GUI 缩放下查看玩家面板的可读性与按钮布局。

这次没有主动打开游戏客户端，也未改动用户真实存档或正在运行的客户端。


### 2026-09-22：独立窥视子卡与游戏渲染原型

物品 / 方块可以挂载“窥视”子卡，从数值库选取多项观看条件。配置只改变预期观看上下文，不修改真实数值，不执行效果，生物也仅用于视觉。支持保存、复制、删除引用并显示在数值库使用位置。页面配置仍为草稿，尚未发布绑定实际物品。

Reality 内实现了无额外 Mod 依赖的单人创造渲染原型，指令 /realitypeek demo、demo_hand、window、hand、set、off。完整实现边界、测试证据与人工体验步骤见 reality-framework-next/docs/PEEK_RENDERING_PROTOTYPE.md；目前不是完整场景渲染，也尚未完成 Minecraft 内画面验收。
