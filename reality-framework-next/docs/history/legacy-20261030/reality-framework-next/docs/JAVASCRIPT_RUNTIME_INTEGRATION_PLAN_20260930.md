# JavaScript 高级卡：真实运行时接入执行说明

日期：2026-09-30。性质：内部实施计划，不是接通声明。

用户明确要求高级卡使用 JavaScript。当前网页已有真正 JavaScript 预览，但游戏 Canvas 发布器尚未接通代码卡。不得用旧 Reality Script DSL 冒充 JavaScript，也不得仅因网页模拟成功就宣称游戏脚本可用。

本说明由源码和本机 Gradle 依赖缓存的只读调查整理；没有下载候选引擎、启动候选运行时、验证引擎沙箱或修改现有脚本语义。下文推荐方案、预算和候选配置均须后续验证，尤其不能把 GraalJS 的取消、内存或宿主隔离能力说成已经测过。

## 1. 已核实的当前事实

### 网页高级卡是真 JavaScript，但只是预览

外部 UI 位于同级目录 `../creator-ui-prototype`。

- `script-engine.cjs`：在带 `sandbox="allow-scripts"` 的不透明 iframe 内创建一次性 Blob Worker，以 `new Function` 执行用户代码；接收数值快照，返回操作列表。
- 源码长度限制为 16,384 字符，输出最多 500 项操作；运行阶段设 250 ms 超时，隔离环境启动等待另计。iframe 中也有 Worker 终止措施。
- CSP 禁止网络连接，主页面引用没有传进 Worker。返回操作再次经过分区、有限数字和操作类型检查。
- `canvas-advanced.js`：保存草稿和已启用版本、生成事件数值快照、只执行可达且启用的脚本卡、将结果转换为普通效果提案，再交由画板处理。
- 已有 API：`get`、`has`、`add`、`set`、`grant`、`status`、`buff`；角色包括 `actor`、`target`、`observer`、`world`、`self`。
- `script-engine-test.cjs` 和 `advanced-canvas-smoke.cjs` 已有真实 JS 函数、数组、循环、超时、错误草稿保留旧启用版本的测试代码。本次调查只阅读这些测试，没有重跑浏览器。

不能扩大解释：当前 Worker 没有单脚本堆内存硬预算；用户仍能访问 Worker 全局环境，不能把“传入 API 对象被冻结”理解为所有平台能力均被移除。CSP 和浏览器终止不能直接作为 Java 服务器隔离证明。网页的语法通过也不是服务器发布通过。

### 旧服务器脚本是 DSL，不是 JavaScript 引擎

- `common/src/main/java/com/reality/common/script/SandboxedScriptEngine.java`：逐行正则解析赋值、有限动作和简单 `if`；包含禁止词检查，生成自建 AST。
- `core/src/main/java/com/reality/core/script/RealityScriptAst.java`：执行有步骤预算的旧 AST，生成旧式 `TargetedAction`。
- `common/src/main/java/com/reality/common/event/EventDispatcher.java`：旧事件链编译 DSL、运行 AST，然后逐项调用动作；这不是新 Canvas 的统一计划／回滚路径。
- `common/src/main/java/com/reality/common/event/publish/EventRulePublishService.java`、`versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/server/editor/eventrule/ServerEventRuleEditorHandler.java`、旧 `client/ui/script/RealityScriptEditorScreen.java` 仍使用该 DSL。

保留旧存档兼容，不直接替换此解释器并让历史脚本被重新解释成 JS。新语言必须有明确的 `javascript` 格式及运行时版本；旧 DSL 保留独立格式标识和入口。

### 当前 Canvas 缺少脚本节点与执行协议

- `common/src/main/java/com/reality/common/creator/ExternalCanvasCompiler.java` 的卡片类型白名单拒绝 `script`；全局等编译器复用此路径。
- `core/src/main/java/com/reality/core/creator/CanvasEventProgram.java` 的 `Node` 目前表达检查／范围／触发／静态效果，不包含脚本源、脚本指纹、依赖声明或异步恢复点。
- 同目录 `CanvasEventProgram.Effect`、`Status`、`NativeStatus` 已是可复用的输出表示。
- 只读对象外观、玩家显示、窥视和客户端渲染评估不能顺带执行脚本，避免读取画面产生真实写入。

## 2. 已核实的离线依赖状况

检查范围仅为当前用户的 `C:/Users/13651/.gradle/caches/modules-2/files-2.1`；不代表整台电脑或其他缓存绝对不存在候选引擎。

找到：

- `org.openjdk.nashorn:nashorn-core:15.4` 的 JAR 和 POM。
- JAR 路径：`C:/Users/13651/.gradle/caches/modules-2/files-2.1/org.openjdk.nashorn/nashorn-core/15.4/f67f5ffaa5f5130cf6fb9b133da00c7df3b532a5/nashorn-core-15.4.jar`。
- POM 路径：`C:/Users/13651/.gradle/caches/modules-2/files-2.1/org.openjdk.nashorn/nashorn-core/15.4/263f46518057490dc10efd066c7ddf97a23058ca/nashorn-core-15.4.pom`。
- POM 自述 ECMAScript 5.1 和部分 ES6；声明 ASM 7.3.1 的 `asm`、`asm-commons`、`asm-tree`、`asm-util` 依赖。本次缓存检查未见 7.3.1。
- ASM 9.8 的 `asm`、`asm-commons`、`asm-tree`、`asm-util`、`asm-analysis` JAR／POM 齐全。强制版本可能构成离线候选，但尚未解析依赖、编译或运行，不能宣称离线直接可用。

本次检查未见 GraalJS、Truffle、Rhino、QuickJS 或 Chicory 缓存。

不推荐为了省下载而直接把 Nashorn 作为最终方案：它与网页现代 JavaScript 的语法／标准库不完全对应；同 JVM 的 `Future.cancel`／线程中断不能证明死循环已经停止，也没有单脚本独立堆上限。JAR 在缓存中不是安全性或功能兼容性证据。

## 3. 推荐方案：可回收隔离工作进程 + 白名单事务接口

优先候选为独立 helper JVM 内运行真正 JavaScript 引擎（GraalJS 为候选，尚未获取与验证），而不是在 Minecraft 主 JVM 上给任意脚本启动普通线程。

1. 服务端所属线程捕获有限、不可变的纯数据快照及实际对象身份。
2. 有界任务队列将限长 JSON 发送给工作进程；不传 `Player`、`Level`、`ItemStack`、`VariableHolder`、Class 或其他 Java 宿主对象。
3. 每次执行建立独立 JS context，注入纯 JS 白名单 facade；所有修改只追加到操作列表，不直接操作世界。
4. 工作进程返回限长 JSON；服务端重新验证全部操作及执行上下文，转换成 `CanvasEventProgram.Effect`。
5. 同次事件的普通效果和全部脚本结果合并后，统一经过 `CanvasEffectEngine` 计划／提交。任何脚本失败，都不能留下已经执行一半的普通输出。

保留 `core / common / versions:neoforge-1.21.1` 分层：`core` 只包含脚本描述、快照与结果契约；`common` 负责发布校验、沙箱服务接口及结果归一化；平台层负责实际对象捕获和所属服务器线程上的提交。引擎和进程启动细节不进入 `core`，不将整个 Minecraft 类路径提供给 helper。若需要独立 helper 构建产物，单独隔离依赖，不能通过普通 `implementation` 意外把引擎装进游戏执行路径。

### 必须验证的隔离边界

- 禁止宿主对象访问、Java 类查找、反射桥、文件／网络 IO、环境变量、原生库、创建线程、进程、跨语言访问；不启用 Node、CommonJS、`load`、`require` 等宿主加载功能。
- 候选 Graal API 的实际名称、版本支持、默认值和许可需要查官方文档后确认；本说明不保证任何配置已经生效。
- 不依赖禁止词或删除几个全局变量作为安全边界；`Function`、动态属性名和别名能绕过文本黑名单。
- JS facade 只包含纯数据和 JS 函数，读取固定快照；引擎内部错误不能把宿主异常／对象返回给用户代码。
- 不自动开放异步定时器、网络或后台 Promise 工作；是否接受 Promise 返回值必须有明确协议。首次接入只使用同步事件脚本，网页／服务器显示相同能力边界。
- 每次任务结束销毁 context；后一次脚本不能读前一次全局变量。任何超时或异常状态的 context 都不复用。

### 时间、内存、输入和输出预算

这些是待实现约束，不是已测结果：

- 沿用源码 16,384 字符及最多 500 操作的现有合同；另外设置 UTF-8 请求／响应字节、单字符串、集合深度和快照变量数量上限。
- 候选运行预算可从网页的 250 ms 对齐开始，但不能在 MC 主线程等待 250 ms。编译／启动与运行分别计时，全部受外部 deadline 限制。
- 外部 watchdog 先请求引擎取消；无法按截止时间回收时终止整个 helper，并拒绝该次全部输出。单纯线程 interrupt 或超时返回不算成功终止。
- 任务队列、并发数、每 tick 接受数和重试次数必须有上限；慢脚本不能创建无限积压。相同故障按脚本 hash 限频记录，避免日志洪水。
- helper 的 `-Xmx` 仅是 Java heap 上限，不是进程总内存上限。严格总内存隔离还需验证 Windows Job、Linux cgroup 或等效机制；未做到时如实标明，不能宣称硬内存限制。
- 超额分配、巨大字符串／数组／输出、深层递归、正则长时间运行和死循环，都必须列入引擎验证，而不只测 `while(true)`。
- helper 不继承服务器凭据类环境变量；日志不输出会话 token 或整份敏感快照。缓存和释放路径按现有目录安全规则验证。

如果不能接受工作进程方案，可研究 QuickJS-in-WASM、无 WASI 导入、受限线性内存与 fuel 的路线。该候选本机未缓存，也没有运行验证，移植工作量更大；不是当前可直接替换的现成实现。

## 4. 复用哪些接口，避免另造一套效果系统

| 现有源码 | 可复用职责 |
| --- | --- |
| `core/.../creator/StudioDataInput.java` | `Subject / Role / Context`，保持发起者、目标、观察者和自身分离 |
| `core/.../creator/CanvasEventProgram.java` | 类型化 `Effect / Status / NativeStatus`，普通效果与脚本输出共享表示 |
| `common/.../creator/CanvasEffectEngine.java` | `planEffectsForSubjects` 全量校验、优先级和绑定检查；`apply / restore` 统一提交与回滚 |
| `core/.../holder/VariableChangeJournal.java` | `batch` 只发布成功提交后的变化，不把临时写入和回滚传播成新事件 |
| `versions/.../entity/BlueprintEntityEventContext.java` | 冻结的实体、真实发起者和选中玩家数值上下文 |
| `versions/.../item/blueprint/BlueprintContext.java` | 物品／玩家／世界快照及实际位置上下文 |
| `versions/.../item/blueprint/BlueprintBlockContext.java` | 已放置对象的上下文边界 |

表内 `core/...` 和 `common/...` 分别展开为模块下 `src/main/java/com/reality/core`、`src/main/java/com/reality/common`；`versions/...` 展开为 `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge`。

首批白名单保持网页已有七项 API，不顺便加入命令、任意实体查询、直接伤害、任意 NBT 或 Mod 服务访问。

- `get(id)`：仅允许声明可读、已绑定且上下文存在的数值；缺失报错，不偷偷返回 0。
- `has(id)`：只判断允许读取的该数值是否绑定，不枚举无权限数据。
- `add / set`：只操作已绑定值；`grant` 才是显式首次给予。
- `status`：转换成原生生物状态类型，沿用等级／持续时间格式与目标检查；世界、物品不能获得原版力量等生物属性。
- `buff`：转换成自定义临时数值修正，遵守已绑定、基础值／生效值和到期语义。
- 所有 API 读取同一开始快照；本脚本 `add` 后再次 `get` 不提前读到未提交结果，与现有网页合同一致。
- 输出身份使用脚本卡 ID 与操作序号，继承进入脚本卡的优先级；同一张卡共享路径仍只执行一次。

不能直接把旧 DSL 的 `EventDispatcher.executeScript` 换成 JS 然后逐条写 holder；那会绕过新 Canvas 的整批校验和错误回滚。

## 5. 需要补齐的数据和生命周期合同

### 发布格式及依赖

脚本节点至少记录 `language`、运行时／API 合同版本、已启用源码、源码 hash、明确的可读／可写变量集合。源代码是服务器执行配置，不随普通玩家外观同步广播。

JavaScript 可以动态拼接 `get(id)` 的参数，不能靠正则搜索源码可靠推断全部依赖。推荐在脚本卡上显式从数据库选择可读／可写变量；运行时只允许该集合。静态扫描可作为编辑辅助，不能作为权限或订阅边界。依赖集合参与数值改变订阅、发布校验和内容指纹。

扩展编译器、序列化／迁移、存储版本、语义签名和协议时统一处理：相同外观但不同脚本行为不能被合并为相同分支。草稿可保留未接通代码，但发布必须明确拒绝，不能只发布它旁边的普通效果。

### 异步执行与提交

异步化不应改变用户已经确定的角色规则：

- 范围处理每个实际选中玩家；发起者是实际触发者，不借用历史使用者。
- 锁定原物理 item／block／entity 身份，不借用同定义替代品。
- 地面自动规则没有玩家上下文，不借用上一持有人。
- 跨等待保留原因果链与同一输出去重记录，不能因脚本换进程或换 tick 而重新获得无限连锁预算。
- 进程只接触快照；所有世界状态读取／修改仍在所属服务器线程进行。

快照到结果返回期间世界可能已经改变，必须给作业保留定义指纹、实际身份、相关状态版本／有效性信息。提交前再检查。首次实现采取保守拒绝不一致作业并给诊断，不在未知状态下盲目写入；重试必须有明确界限和去重，不能无条件重放。

已有延迟的“物品销毁后仍执行玩家／世界效果、自身跳过”规则与新的 JS 操作如何组合，要由同一延迟／效果归属机制处理，不让 helper 自己选择玩家或寻找物品。图中的普通输出不能抢先提交，脚本出错也不能消耗已经累计但尚未成功结算的组合步骤。

正常服务器停机时取消／回收未提交脚本作业；需要持久等待的业务继续走现有持久延迟记录。执行中崩溃不是天然的 exactly-once 事务，不自动重放不确定记录。

## 6. 后续直接实施顺序

1. **建立纯数据合同与对齐测试。** 定义脚本描述、白名单、快照和 typed result；把网页现有 API 用例转成浏览器／服务器共用语义测试。先不修改旧 DSL。
2. **验证候选运行时，不先接世界。** 核对官方文档、许可和发布依赖；在隔离测试 helper 中验证现代 JS、宿主访问拒绝、死循环取消、内存与输出预算、异常清理。失败就更换候选，不降低边界来勉强通过。
3. **实现工作进程服务。** 有界队列、限长 IPC、外部 watchdog、进程回收、错误分类、服务关闭。测试无需 Minecraft 客户端；记录哪些限制是真正验证过的。
4. **扩展 Canvas 节点及编译／持久化。** 保存 API 版本、源码 hash、依赖集合与 source ID；保持旧定义无脚本时完全兼容。统一相关序列化版本与 JarJar／helper 打包布局检查。
5. **接事务执行。** 先用一个即时事件链验证：普通效果与脚本一起收集，全部结果成功后统一 `planEffectsForSubjects → apply`，失败零提交，保留去重和因果链。然后按已有对象上下文适配物品、方块、生物和全局规则。
6. **接完整生命周期。** 真实目标隔离、持久延迟、组合失败保留步骤、物品转交／销毁、离线／卸载、定义更新及停用。未覆盖路径继续明确拒绝发布，不能自动降级成另一种执行模式。
7. **更新网页检查／发布协议。** 浏览器即时检查保留；“启用此版本”不再暗示服务器已经验证。接入服务器诊断并展示实际 JS／API 版本、依赖、错误定位和预算超限；旧已发布版本在新版本失败时保持可用。
8. **定向验证后做一次批量构建。** 安全运行时、事务和持久化测试优先；不因服务器脚本修改重复开启双客户端测试未变的箱子／外观。最后给用户正常创作体验的人工项目，而不是要求用户阅读代码。

## 7. 最低验收证据清单

- 真 JS：数组、对象、函数、闭包、条件、循环及网页现有示例；明确列出不支持的标准功能，不把 DSL 当替代。
- 安全：无文件／网络／Java 类／反射／进程／环境变量访问；巨量分配、死循环、递归、巨大输出被终止且服务器仍响应。
- 隔离：A/B 数值、发起者／目标／观察者、同款不同物理对象、前后两次脚本全局数据互不混淆。
- 事务：部分合法输出后遇到非法输出、超时或异常时，整批不写入；普通卡与脚本的冲突规则一致；失败不消耗组合进度。
- 生命周期：更新脚本指纹、停用规则、离线／卸载／消失、转交、重启及不确定执行记录均有明确行为。
- 发布：错误草稿保留旧启用版本；服务端权威复核，不信任浏览器提交的执行结果；发行包无需用户另行安装 Node.js。
- 性能：有界排队和取消，不阻塞主服 tick；脚本缓存只缓存编译结果／不可变数据，不共享可变执行 context。

本说明完成并不代表以上任何未实施条目通过。后续证据应分别记录静态审查、单元／安全测试、真实服务端行为、打包和人工创作体验，不合并成一句“全部测试通过”。
