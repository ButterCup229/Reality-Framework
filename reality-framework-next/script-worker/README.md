# 独立 JavaScript Worker 与 common 宿主服务

这是实际 JavaScript 引擎的独立执行模块，不是旧 Reality DSL 的别名。模块只提供运行服务和输出提案；画板及游戏线程接入位于 NeoForge 的 `ExternalJavaScriptRuntime`。不得把此目录的服务验证说成创作者／玩家游戏验收通过。

## 构建及发布边界

- Java 21；Windows x64 宿主。暂未提供 Linux/macOS 的同等 OS 内存边界，其他系统会明确拒绝启动，不回退到无限额执行。
- `script-worker/prepare-dependencies.ps1` 获取固定版本及 SHA-256 校验的依赖；有缓存时可使用 `-Offline`。不依赖 Node.js，也不下载任意编辑器提供的地址。
- `:script-worker:runtimeZip` 产出 `script-worker/build/distributions/` 下的运行包；`runtimeDistribution` 的目录产物位于 `script-worker/build/runtime/`。
- helper 的 `lib/` 只有 worker JAR、GraalJS Community 24.1.2 的固定依赖和 Gson 2.10.1。不能将这批 guest JAR 加到 Minecraft 的 classpath／JarJar。
- 宿主 common 编译及测试使用 JNA **5.14.0**，与 Minecraft 1.21.1 自带版本一致；compileOnly，不往发行 Mod 重复塞入其他 JNA。独立使用 common 服务的应用须自行供应这一宿主依赖。探针目录历史 5.15.0 证据不是当前生产依赖。
- 每份运行包带 `runtime-manifest.json`、SHA 文件及依赖许可副本。`WorkerDistribution.load(path, trustedHash)` 的第二参数必须由可信应用发布配置／内置资源提供；不能仅读取同目录的 SHA 文件就认为运行包可信。构建 smoke 使用自己刚生成的 hash，仅为开发测试。
- Mod 内嵌可信 runtime ZIP 与 manifest SHA；有代码卡的首次发布/调用才会在服务器私有数据目录安装，不依赖开发源码目录或客户端 cache。`WorkerBundleInstaller` 在创建任何子目录前逐级验证现有祖先，拒绝符号链接／junction 重定向，再按内容 hash 安装、复核。损坏的既有安装保留并报错，不自动覆盖证据。
- 启动前复核 manifest 与所有 guest JAR；限制路径、重复项、大小、协议／引擎版本与固定入口类。安装时仍须使用可信只读目录，防止校验后的本地文件替换。

## 调用合同

`common` 包：`com.reality.common.script.javascript`。

```java
var program = JavaScriptProgram.of("if (actor.get('demo:san') < 20) actor.add('demo:san', 1);");
var access = new JavaScriptAccess(Set.of("demo:san"), Set.of("demo:san"), Set.of(), Set.of());
var invocation = new JavaScriptInvocation(program,
    Map.of(JavaScriptRole.ACTOR, new JavaScriptSnapshot(Map.of("demo:san", 10d), Set.of("demo:san"))),
    Map.of(JavaScriptRole.ACTOR, access));
var distribution = WorkerDistribution.load(trustedRuntimePath, trustedManifestHash);
var service = new ProcessJavaScriptService(distribution,
    ProcessJavaScriptService.Options.defaults(privateScratchDirectory));
var future = service.submit(invocation, Duration.ofMillis(250));
// thenAccept 的默认执行线程可能是 worker dispatcher。
// 这里只投递回游戏主线程；不要直接改世界，也不要阻塞等待 Future。
future.whenComplete((result, error) -> gameScheduler.execute(() -> validateAndCommit(result, error)));
// 服务器正常停机时显式 service.close()。
```

`service.check(program, deadline)` 是真正的语法检查模式：在新 Context 中使用 `Context.parse` 检查同一函数正文，不运行代码、循环或任何 API。不能以“运行后丢掉动作”代替发布检查。主机仍须校验权限和真实注册表。

五个角色：`actor`（原事件发起者）、`target`、`observer`、`world`、`self`。没有对应对象时，不借用其他角色顶替。host 接线负责这些角色的真实身份；helper 不接受任何 Java 对象、holder、玩家、世界或回调。

七个 JS API（同步调用）：

| 方法 | 含义和授权 |
| --- | --- |
| `role.get(id)` / `role.has(id)` | 必须有 read 权限；get 要求已绑定 |
| `role.add(id, delta)` / `role.set(id, value)` | 必须有 write 权限，且已有绑定；不能偷偷新增变量 |
| `role.grant(id, value)` | 明确给出新增绑定的提案；必须有 write 权限 |
| `role.status('minecraft:strength', level, ticks)` | 原生状态 ID 独立授权；仅 actor/target/observer；等级为界面常用的 1–256 |
| `role.buff('demo:boost', variable, delta, ticks)` | 自定义临时修正；变量 write、已有绑定、buff ID 独立授权；world/self 也可使用 |

授权读写互不推导。`JavaScriptSnapshot.values` 只发送可读值；`bindings` 可包含只写变量名，允许 add/set 而不泄露它的值。当前 get 读取不可变事件快照，add/set/grant 仅收集提案：**同一脚本先 add 再 get，不会读到尚未提交的值**。

源码上限 16,384 个 UTF-16 字符；输入／输出帧 128 KiB；每次最多 500 个提案。所有数字必须有限，状态 tick 必须为正整数。源码附版本及 UTF-8 SHA-256，错误来源定位可关联该 hash，无需日志打印整个源码或快照。

返回 Promise／thenable、异步微任务迟到调用 API，或运行抛错，整次都不返回部分动作。只运行同步 JS，未提供文件、网络、Node.js、Java 类型和游戏内部对象接口。

## 生命周期与限额

- 一个受限子进程复用 Engine，每请求创建并关闭全新 Context；不复用脚本全局变量。
- 一条 dispatcher、每代 stdout/stderr reader、一条 watchdog；均有界、停机显式回收。默认允许 1 个执行中和 4 个等待请求。
- 执行超时 1ns–5s，由调用方选择；引擎冷启动另限 15 秒，排队耗时单独记录。正常请求不会由游戏 tick 阻塞等待。
- Windows `CreateProcessW(CREATE_SUSPENDED)` 创建，Job 配置／归属／读回验证后才 `ResumeThread`。直接使用创建返回的 process HANDLE，避免 PID 复用窗口。
- 默认 process 和 Job 都为 384 MiB **committed memory（不是 RSS）**，且 Job 最多 1 个进程。heap 96 MiB、metaspace 96 MiB、direct 8 MiB、code cache 32 MiB。
- 只继承 stdin/stdout/stderr 3 个允许句柄；环境只保留 SystemRoot。Job 配置 `KILL_ON_JOB_CLOSE`，所有失败路径清理进程和管道。
- 超时、协议故障、进程崩溃、异常输出使整个代际失败，队列请求也失败。必须显式 `restart()`；没有自动重试、自动重放和降级到宿主执行。
- `close()` 关闭队列、杀掉运行中进程并加入线程。输出只是提案，关闭/失败后宿主不得提交迟到结果。
- `snapshot()` 提供队列／代际状态；`diagnostics()` 提供最近 64 个 PID、线程回收和 Job 内存读回。

### 安全边界不能夸大

使用 CONSTRAINED、HostAccess.NONE、无 host class lookup/IO/env/thread/process/native/polyglot access，以及 primitive-string IPC。它同时提供进程、时间、内存与输出边界。**没有 Windows OS 文件／网络沙箱，也没有针对 GraalVM/JVM/JNA 原生漏洞的完整安全审计**，不是“可无条件运行任意恶意代码”的承诺。管理员发布权限、可信运行包和最小快照／输出授权仍是必要边界。

## 游戏接线必须遵守

1. 真实事件线程冻结 actor/target/world/self 身份、对象阶段、配置 hash、引用值及角色授权。只给 worker 发不可变数据。
2. 该事件全部静态效果、全部脚本以及组合进度／延迟登记属于同一个待提交批次。脚本尚未成功时不能先扣数值、推进组合或持久化延迟任务。
3. 全部脚本成功后回到游戏线程，重新解析原对象，验证配置仍启用、hash 未换、holder 身份/相关版本/授权/绑定未变；然后通过已有 `CanvasEffectEngine` 验证、合并并原子提交。版本漂移应显式取消，不能偷偷取新值重算重放。
4. 不要将任意 JavaScript 输出直接转成 holder 写入。父端已验证 wire schema／有限值／权限，游戏端仍须验证变量 domain、对象存活、技能来源、原生状态接口和冲突。
5. 失效/超时/关闭/队列满均整次不提交；完成回调记录批次 token 防双提交。若后来实现可取消订阅，取消本身不能当作“此前动作已经成功”。
6. 延迟与持久组合接入前，Pending 必须有 before-image、revision 和 rollback，和数值写入形成完整事务；当前 `BlueprintCombinationRuntime.Pending` 只有 commit，不可直接声称支持异步原子组合。
7. 未安全覆盖的 tick、change、sustained、药剂命中、空间事件、渲染求值等入口须在**发布时**明确拒绝带 JS 的图，不能运行时悄悄忽略。建议最小版本先接明确的即时物品事件。

### 当前 NeoForge 接线边界

- 已接全局规则的明确即时事件，以及 actor/world 两个角色。发起者范围检查正在增加提交前复验，测试证据见工作日志；组合、周期、延迟、空间跨越等其余入口仍明确拒绝发布；这不是最终全范围完成。
- 静态效果与本事件可达代码卡组成同一批次；代码分支不可达但静态分支可达时，静态输出仍可执行，而且不启动 helper。空计划不提交任何内容。
- `JavaScriptCausality` 在异步提交和 change 队列之间传递同一条事件连锁；按真实 actor UUID 区分规则／代码卡访问，同一玩家的同一连锁不重复执行相同节点。单链总量上限为 64 条规则访问和 1024 个代码访问。独立真实事件重新开始，不以“同 tick”或“同一天”限次。失败前序使未提交后续失效，无自动重放。
- 原生状态已携带实际 `MobEffectInstance` 来源：复制构造、强弱状态合并、隐藏链晋升与 NBT 保存／恢复均保留来源；tick、开始／添加、受伤／移除回调，以及 NeoForge 的 Expired、Remove／Cure 事件恢复同一条连锁。来源只在服务端保存，不加入原生客户端状态网络包。已接通毒、凋零、瞬时伤害／治疗、再生、伤害吸收，及原版基础 `MobEffect` 实现（如力量、速度）。
- 袭击、生成生物、饥饿等另有后续归属的状态，以及第三方自行安排的异步路径仍未接通；代码规则在授权／发布／提交前拒绝这些类型。当前不是所有原生及第三方状态均已兼容；普通无代码规则不受代码入口的类型限制。
- 世界私有 `data/javascript-origins` 保留单调来源账本，旧 NBT 不能抹掉较新的已访问节点。损坏／缺失来源会阻止派生代码，将原生毒伤等照常交给 Minecraft 执行。持久化发生在访问被允许继续之前；写入失败不会自动重放。线程间写入及预算统计使用独立 IO 锁，不与来源／缓存锁反向嵌套。
- 来源预算：最多 4096 个同时活跃的弱引用；历史磁盘最多 65536 条、128 MiB，其中 16 MiB 预留给既有记录更新。初始化流式统计最多 66560 个目录项，不把全部历史 ID 放进内存；满额保留历史并明确报错，不通过删记录或新建假来源绕过限制。免疫／无变化状态尝试也可能留下历史记录；尚未完成可覆盖卸载实体引用的自动回收，不能声称历史会自动清零。
- 已追踪状态的正常 tick 复用同一来源对象，避免反复复制访问集合。普通无来源效果增加了直接调用原生方法的快路径，不先创建捕获 lambda；该等价优化在下面 d 批次之后写入，已由 `js-instance-client-20260930-a.log` 全构建与客户端启动验证，不计入此前 d 批次 GameTest 证据。
- helper 错误、预检失败、快照漂移和重复连锁均进入受权限保护的状态诊断及节流日志，不打印完整用户代码和快照。

## 验证

- `:common:test` 包含源/hash/Unicode、权限隔离、wire 验证、作用域、分发校验、Windows 参数引用的契约测试。
- `./script-worker/run-service-smoke.ps1`：独立 javac/worker JAR staging，不启动 Gradle／Minecraft、不改存档。运行真正的生产 common 服务和 suspended launcher；结果写到 `build/service-smoke/runtime/production-service-evidence.json`。
- 集成 smoke 覆盖真实 7 API、只写绑定、同 PID 多次 Context 隔离、权限和原型篡改拒绝、Promise／迟到微任务拒绝、整批错误、超时／队列失败／重启、停机线程和 PID 回收。
- 2026-09-30 独立生产服务 smoke：44 项通过，新增两项证明语法检查不执行无限循环／未授权调用，并拒绝实际语法错误；这是 helper 实测，不是游戏内接线验收。
- `js-origin-server-20260930-d.log`：122 项必需 GameTest 全通过、正常保存退出；其中 4 项直接验证来源接线：真实 worker 输出的瞬时伤害到下一 tick 仍拒绝相同 actor／规则重入；实际毒／凋零／瞬时伤害与按目标分区、到期回调；复制、强弱隐藏链、晋升、旧 NBT 与移除回调；来源账本缺失时派生代码拒绝而原生伤害继续。此批次不包含上述随后新增的无来源快路径，也不是多人／人工游戏验收。
- 主动取消返回的 Future 后，真实游戏线程回调释放 pending 项，静态及代码数值均不落地，后续新事件仍可成功；检查等待 pending 归零，而不把 Future 的 `isDone()` 当作资源已经回收。
- `tools/js-runtime-probe` 是保留的实验阶段证据，包括 native commit 限额、OOM、Job close/owner halt。不能将旧 launcher 的测试结果冒称为生产新 launcher 的同名实测。

- `js-instance-client-20260930-a.log` / `js-instance-browser-20260930-a.log`：真实页面编写、逐项授权、检查选用、发布；真实拾取事件使玩家 10→13、世界 20→23，含静态与代码输出、客户端同步及无重复执行检查。客户端正常保存退出。这只证明已支持的全局即时入口，不是完整高级卡验收。

未包含：用户人机操作验收、游戏延迟/组合原子性、多操作系统限额、OS 文件网络沙箱。
