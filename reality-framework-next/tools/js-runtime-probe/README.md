# 真实 JavaScript 隔离运行时探针

这是可独立复用的 Java 21 实验原型，**没有接入 Mod、Canvas 发布或世界修改**，也未修改主工程 Gradle。所有测试脚本均写在本目录 Java 测试源码中，不读取用户脚本、存档或凭据。

## 运行

在本目录 PowerShell 中执行：

```powershell
./fetch-dependencies.ps1
./run-probe.ps1
./run-probe.ps1 -Suite ProbeLimitsTest
./run-probe.ps1 -Suite PersistentProbeTest
./run-probe.ps1 -Suite WindowsJobProbeTest
```

需要本机 Java／javac 21；本次实际使用 Oracle Java 21.0.9。首次获取使用公开 Maven Central 和固定 tag 的官方源码；以后完整缓存存在时不重复下载。测试启动器先验证 `dependencies.lock.json` 中每项 SHA256，再独立 javac／java，不调用 Gradle、不启动游戏、浏览器或 Node。

常驻服务现在**要求 Windows x64 Job Object**，不支持的平台或附加失败会拒绝执行，不会静默降级为无 OS 内存限制。`import-job-dependency.ps1` 仅导入已存在的本机 JNA 5.15.0 缓存（JAR/POM 两项固定 SHA256，见 `job-dependency.lock.json`）；没有联网下载 JNA，也没有使用 jna-platform。JNA 仅在父控制器及可信 native 压力测试进程的 `host-deps` 类路径，**不进入真正 JS helper 类路径**。本机缓存缺失或哈希不符会报错，不自行换版本或下载替代品。

`deps/*.jar`、`classes`、`scratch` 为本目录生成文件；源码和下载脚本可复用。下载未完成的文件保留 `.download`，不会被当成完整依赖使用。日志及 JSON 结果使用唯一名称保留在 `evidence`，不覆盖之前失败记录。

## 依赖与已读取的安全 API

固定版本：GraalJS **Community 24.1.2**，Gson **2.10.1**。

`dependencies.lock.json` 记录 29 项依赖／参考源码的公开来源、固定版本、完整 SHA256，以及各 Maven POM 的许可证名称和 URL；完整 POM 存于 `deps`，不要把所有传递依赖统称为同一种许可证。Graal 核心组件多数 UPL，JS 同时列 MIT，shadowed ICU 列 Unicode/ICU，Gson 为 Apache-2.0；发布产品前仍需整理分发声明、原 JAR 内 notices 并核查所选版本的安全更新。

实际获取的官方参考源码来自 `oracle/graal` 的 `vm-24.1.2` tag：

- `reference/Context.java`：确认 `allowHostAccess`、`allowHostClassLookup`、`allowHostClassLoading`、`allowIO`、`allowEnvironmentAccess`、`allowCreateThread`、`allowCreateProcess`、`allowNativeAccess`、`allowPolyglotAccess`、`allowValueSharing`、`sandbox` 的签名和安全策略校验。
- `reference/HostAccess.java`：确认 `NONE` 和 `allowMutableTargetMappings`。
- `reference/IOAccess.java`：确认 `NONE` 不开放主机文件／socket。

本次先读取上述接口，再编译和执行探针。没有尝试商业引擎、Graal `ISOLATED/UNTRUSTED` 或其资源限制选项；不能将本实验推论成这些模式已验证。

## 原型结构与真实约束

### `src/ProbeWorker.java`

`ProbeWorker.main` 保留每进程一个请求的基线实验；相同的受限 context 和纯 JS facade 工厂同时供常驻 worker 使用。每次执行是全新 context。只允许 JS，显式 `SandboxPolicy.CONSTRAINED`。宿主访问以 `HostAccess.NONE` 为底，再关闭其 mutable target mappings；同时关闭 Java 类查找／加载、IO、环境、创建线程／进程、native、polyglot 和跨 context value sharing。JS 的输入／输出／错误流不使用进程协议流。

只有一个 JSON 字符串原语进入 JS，不注入 Java Map、holder、回调、Class 或 Minecraft 对象。纯 JS facade 为 `actor / target / observer / world / self` 提供：

- `get / has`：读取已声明白名单中的事件快照；缺绑定的 `get` 报错。
- `add / set / grant`：只生成提案；`add/set` 要求已绑定。
- `status`：此探针只允许三种玩家角色；不支持 world/self 的原生状态。
- `buff`：生成临时数值提案，要求绑定存在。

所有写操作只是收集 JSON actions；没有真实事务提交，也没有任何游戏状态写入。同次脚本 `add` 后 `get` 仍读初始快照。有限数字、变量白名单、状态格式与每次最多 500 项操作在子进程校验，父进程再次校验。即便脚本修改 `Set.prototype.has`，越过子进程白名单的操作仍会被父进程拒绝。

已保存 JSON 序列化和数组追加的 intrinsic，避免脚本覆盖 `JSON.stringify`／`Array.prototype.push` 偷换正常结果。全局宿主入口另行设为不可写的 `undefined`；**这只是缩小攻击面，真正边界不是字符串黑名单，而是引擎权限、纯数据接口及父进程复核。**

### `src/ProbeController.java`

- 接受纯 JSON 请求，输入上限 128 KiB、源码 16,384 字符；角色／快照／白名单校验发生在启动子进程前。每角色最多 512 个条目、所有角色快照总计最多 1,024 个数值。
- 只保留启动 JVM 所需的 `SystemRoot` 环境项，不将其他父环境传给 helper；不读取凭据或用户配置。
- 同时最多一个任务，忙时立即 `QUEUE_FULL`，不建立无限等待队列。
- 15 秒启动／初始化上限；READY 后开始独立执行 deadline。死循环测试使用 250 ms，普通功能测试使用 750 ms，因此不能声称所有 JS 均已经通过 250 ms 性能标准。
- 写入请求和读取响应均包含在执行 deadline 内；stdout 响应最多 128 KiB、stderr 最多 8 KiB。超时或输出超限后强制结束工作进程，最多再等 3 秒回收；验证 `childAlive=false`。
- 每次子进程固定 `-Xmx96m`，另有限制 metaspace、direct memory、code cache、线程栈的 JVM 参数。握手确认实际 `Runtime.maxMemory()` 为 100,663,296 字节。
- 父控制器的调用目前是阻塞方法，只供独立实验线程／测试主线程。整合游戏时必须移到有界后台服务，再在所属游戏线程复核和提交；不得直接从游戏 tick 调用。

### 没有实现、不能宣称已经解决

1. **不是所有平台、所有记账口径的硬总内存／RSS 隔离。** 初始 one-shot 只有 JVM 参数；常驻 Windows 服务已增加并验证 Job Object 的 process/job committed-memory 限制，详见后文。这与 `-Xmx` 不同，覆盖 OS 记账的 native/private commit，但不等于所有映射、共享页、系统缓存或 RSS 占用。没有受限 token／AppContainer、Linux cgroup/seccomp 等文件／网络安全隔离；引擎若有逃逸漏洞，helper 仍属于当前 OS 用户，不能宣称防御任意恶意代码。
2. 当前使用 `CONSTRAINED` 加显式权限；不是 Graal `UNTRUSTED/ISOLATED` 安全证明，也不是全面渗透测试。文件／网络测试确认已测试的入口不可调用，没有证明全部潜在引擎缺陷不存在。
3. 现已做 heap、ArrayBuffer 和可信 native VirtualAlloc 压力／回收实验；仍没有总 RSS 精确上限证明，也不能用小型合成用例替代长期、多版本、真实服务器负载验证。
4. 不采用引擎内部软中断作为最终终止保证：本次真正验证的是父进程 deadline 到期后强杀、等待回收。没有声称 `Context.close(true)` 的所有路径已经验证。
5. 仅支持同步脚本，**没有异步脚本 API**。返回 thenable／Promise 会拒绝；同步函数返回时关闭 facade，迟到微任务调用 facade（包括读取、写入以及自行吞掉异常）会使整次输出失效。`js.unhandled-rejections=throw` 将未处理拒绝变成整次脚本失败；微任务死循环由父 watchdog 杀代际。已经实测这一版本的微任务在宿主调用返回前被排空，只有之后才序列化结果。未返回且不调用 facade 的纯 JS 微任务可能被排空执行，不意味着支持跨请求异步任务；context 随请求关闭。动态 import 不属于支持 API。
6. `allowed` 目前是角色共同的读／写变量白名单；正式接入需按既定执行说明拆分读取和输出授权、定义版本、真实绑定、权限及实际 holder 校验。
7. 无持久等待、跨 tick 因果链、断电恢复、事务提交、实际物理对象追踪、游戏权限或脚本发布流程。输出只是待验证数据，不代表普通玩家可以上传任意脚本。
8. 常驻服务现已实现进程／Engine 复用、每次 fresh context，见下一节；但冷启动仍约 1 秒，不得按每 tick 重建 helper。本次是小型合成脚本的延迟测量，不是游戏服务器吞吐或复杂脚本性能承诺；正式接入仍须事件预算、去重、背压和事务过期复核。

## 常驻有界服务（2026-09-30 第二轮）

`src/PersistentScriptService.java` 是不依赖游戏／Gradle 的父进程服务，`src/PersistentProbeWorker.java` 是独立 JVM 入口；`src/ProtocolFaultWorker.java` 只用于合成坏协议测试，不是生产入口。

```java
var service = new PersistentScriptService(probeRoot, 4); // 最多一个运行 + 四个等待
CompletableFuture<PersistentScriptService.Result> future =
    service.submit(jsonSnapshot, Duration.ofMillis(250));
// 不在游戏 tick 内 get/join。结果通过所属游戏线程的调度器重新复核和提交。
// 失败代际需要显式 service.restart()，不会重放旧作业。
// 生命周期结束必须 service.close()；它会终止 helper 并回收后台线程。
```

接口与生命周期：

- `submit(JsonObject, Duration)`：复制输入、做字段／白名单／大小检查后异步入队。`maxQueued` 为 0–32；满载即时异常 `QUEUE_FULL`，非法输入或已关闭／损坏服务也即时异常，不启动进程。已接收作业通过 `Result` 返回 `OK`、`SCRIPT_ERROR`、`TIMEOUT`、`WORKER_LOST` 等结果；失败不带部分 actions。
- 一个 dispatcher、一个 watchdog、每代一个 stdout 和 stderr reader；没有每请求启动新 reader 的串包风险。定时器取消后立即移出队列。只保留活跃／尚未完成回收的 State，PID 诊断环最多 64 项，避免重建历史无限增长。
- 一个 helper 保持一个 Graal Engine 和固定 bootstrap Source；只预热一次并发送一个 READY。每请求建立新的 Context，在其关闭之后才返回 JSON；全局变量、角色快照和结果不会流入下一请求。
- 换行分帧，输入／输出各 128 KiB；每帧必须有正确类型、**精确整数** generation 和 request ID，拒绝重复／过期／额外响应。父进程精确校验输出字段和类型，再复核白名单、绑定、操作数及有限数字。
- 启动上限 15 秒，与作业运行 deadline 分开。运行 deadline 为大于 0、最多 5 秒，从实际发帧前开始，包含写入、执行、响应、父端校验。等待队列时间不计入这个运行 deadline，但计入 `Result.totalMillis`；不能把它误称为事件总时限。
- 超时、错序、帧超限或输出复核失败，强杀并回收整代 helper；当前请求失败，等待请求统一 `WORKER_LOST`。新请求被拒绝，必须显式 `restart()` 后才允许下一次惰性冷启动；不自动重试旧事件。未回收子进程／reader 时不能开新代。
- 普通 `SCRIPT_ERROR` 只丢弃该请求，Context 已关闭，下个请求可以复用健康 Engine。同步成功与 watchdog 失效旧请求的判断在同一锁内，避免过期定时器误杀下一个请求。
- `close()` 会失败化待办／在途请求、强杀 helper、关闭管道、join reader／dispatcher、关闭 watchdog。即使其中一个清理步骤出错也继续其他清理；异常会明确报告，不伪称回收成功。完成回调内调用 close 已覆盖。
- `snapshot()` 为运行快照；`childPids()` 返回最近最多 64 个 PID，仅供诊断；`backgroundThreadsAlive()` 用于停止检查。Future 的普通回调可能在 dispatcher 内执行，应用工作应使用自有调度器／`then*Async`，不要让慢回调占住 dispatcher。`CompletableFuture.cancel()` 不是强制终止脚本的 API；停止服务使用 close，单作业终止由 deadline 保证。
- `memorySnapshot()` 为 OS Job 限额、确认附加状态及其原始峰值；`lastExit()` 保留最近的代际/PID/退出码/失败原因及最多 512 字符的坏协议帧诊断。它们仅供后台诊断，不应把原始失败内容直接广播给普通玩家。

同步微任务闸门的要点：脚本体 `finally` 先关闭 facade → Graal 本次宿主调用排空微任务 → 检查是否有迟到使用 → 才序列化同步结果。微任务如果尝试补写，即使异常被脚本吞掉，整个同步结果也不返回。循环卡住排空步骤时，父 watchdog 强杀，因此不存在“先提交同步 actions，再被异步追加”的路径。

### 常驻服务基线证据（Windows Job 加入前）

- `evidence/probe-console-20260930T061519536.log`
- `evidence/persistent-probe-1790748933130.json`
- **72 项检查通过**，其中同一 PID／generation 连续 25 个独立 Context，请求 ID 单调、全局和各角色快照不泄漏。
- 合成请求冷首轮 1,456 ms；25 次 warm execution 最小 4 ms、中位 6 ms、p95 10 ms、最大 15 ms。这不含游戏内执行／效果提交。
- 250 ms deadline：同步死循环 254 ms 回收、微任务死循环 265 ms 回收；结果不包含先前累积的 actions。计时包括杀进程回收开销，不是严格到毫秒的 OS 实时保证。
- 返回 Promise／thenable、迟到微任务读写、吞掉迟到异常、嵌套微任务、未处理 rejection 全部整次失败；普通异常后健康复用通过。
- 过载拒绝、输入防御复制、排队顺序、超时代际失败、显式重建、父端原型篡改复核、错 ID、过期响应不能满足后续请求、分帧大小、小数 ID 拒绝、精确输出 schema，以及服务关闭和回调内关闭均通过。
- 测试中的所有 helper 均确认退出，各服务后台线程均确认终止。这里证明的是这些进程实验的回收，不是 OS 级总内存隔离。

共享 bootstrap／父复核修改后的基线回归也通过：22 项单进程检查与源码预检见 `evidence/probe-results-1790748838608.json`，边界套件见 `evidence/probe-limits-1790748845268.json`。后续更改仅涉及常驻协议整数检查／watchdog 队列策略，由最后的 72 项覆盖。

## Windows Job Object 内存与生存期 proof

`src/WindowsJob.java` 用固定缓存的 JNA 直接映射 kernel32，不依赖平台大包。按官方 x64 ABI 校验 Basic=64、IO=48、Extended=144 字节；创建无名字、不可继承的 Job handle，设置并重新查询确认：

- `JOB_OBJECT_LIMIT_PROCESS_MEMORY`：默认每进程 384 MiB committed memory。
- `JOB_OBJECT_LIMIT_JOB_MEMORY`：默认 Job 合计 384 MiB committed memory。
- `JOB_OBJECT_LIMIT_ACTIVE_PROCESS`：最多一个活跃进程；不设置任何 breakaway 允许项。
- `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`：父进程持有唯一 handle；最后一个 handle 关闭时杀 Job 成员。
- `JOB_OBJECT_LIMIT_DIE_ON_UNHANDLED_EXCEPTION`：避免 helper 异常弹出交互错误框。

顺序是创建可信 helper 进程 → 附加 Job → `IsProcessInJob` 与限额读回确认 → 等 READY → 才发送首个 guest 请求。限额或附加失败时杀子进程、失败化请求；不发送源码、不降级执行。父持有 Job handle 至进程回收完毕，期间保留 OS 限制；正常 close、超时、坏协议、内存资源耗尽均走代际回收。Graal 报 resource exhaustion／Java `OutOfMemoryError` 时 helper 不复用受损代际，直接退出；JVM 自身 heap OOM 仍启用 `-XX:+ExitOnOutOfMemoryError`。

`NativeMemoryWorker` 是可信 Java 测试 peer，通过 `VirtualAlloc(MEM_RESERVE|MEM_COMMIT)` 真正申请并逐页触碰 private native memory，验证不能只依赖 JS heap 限制；它不执行用户脚本，也不作为真实 JS worker 的可选公共入口。分别把 process 和 job 限额调低至 320 MiB，记录分配失败及原始计数，区分两项限额的行为。

### 严格边界与已观察的差异

- **不是 RSS 上限。** 官方定义是可提交虚拟内存／commit；任务管理器工作集、映射文件、共享代码页等不能与这一个值混用。
- 当前通过 Java `ProcessBuilder` 启动后再附加。首个用户源码发送前已确认附加，但可信 JVM 启动与附加之间仍有窗口。官方明确说附加前已发生的内存操作不由 `AssignProcessToJobObject` 追溯检查。正式生产若要求从进程第一条指令受限，应实现 `CreateProcess(CREATE_SUSPENDED) → assign Job → resume` 的本机启动器，不能把本原型声称为已经完成这一点。
- Windows 读回的 `PeakJobMemoryUsed` 在压力中有时略大于配置 Job 限额（包括 job=320 MiB、process=384 MiB 的独立实验）；原始超额字节保存在证据 `jobPeakMinusConfiguredLimit`，**没有删除、四舍五入或伪称峰值严格等于配置上限**。`VirtualAlloc` 分配拒绝及 process 限额读回通过；本轮受测 `PeakProcessMemoryUsed` 没有越过各自 process 限额。这里不对 Job 高水位差异的内部原因下未经验证的结论。
- 默认 256 MiB 试验过紧，普通初始化已约 211 MiB commit，后续压力先撞 OS commit 限额；已改为 384 MiB 并保留失败证据。384 是本机实测原型预算，不是已经适合所有 JDK／CPU／复杂脚本的生产参数。
- “进程结束”与“退出码证明是哪种内存错误”分开记录。JVM 的 OOM 提示可能进入原本 JSON stdout，父按坏协议立即回收，因此退出码可能被父强杀覆盖；证据同时保留 `OutOfMemoryError` 诊断行，不能仅据 `PROTOCOL_INVALID` 把任何异常都叫内存耗尽。
- 没有新增 OS 文件／网络隔离，也没有对恶意 native 逃逸进行全面安全审计。`KILL_ON_JOB_CLOSE` 解决生命周期，不是访问权限沙箱。

已读取的官方依据：

- [JOBOBJECT_EXTENDED_LIMIT_INFORMATION](https://learn.microsoft.com/en-us/windows/win32/api/winnt/ns-winnt-jobobject_extended_limit_information)：process/job commit 定义与峰值字段。
- [JOBOBJECT_BASIC_LIMIT_INFORMATION](https://learn.microsoft.com/en-us/windows/win32/api/winnt/ns-winnt-jobobject_basic_limit_information)：内存限额、active-process、kill-on-close 语义。
- [AssignProcessToJobObject](https://learn.microsoft.com/en-us/windows/win32/api/jobapi2/nf-jobapi2-assignprocesstojobobject)：句柄权限、嵌套 Job 与附加前分配的边界。
- [CreateJobObjectW](https://learn.microsoft.com/en-us/windows/win32/api/jobapi2/nf-jobapi2-createjobobjectw)：NULL security attributes 不继承 handle，以及最后 handle 关闭的行为。

### 本机最终验证证据（Job 已启用）

Windows 10.0.26200 x64、Oracle Java 21.0.9：

- `evidence/windows-job-1790751803204.json` 与 `evidence/probe-console-20260930T070309567.log`：**29 条结果／生命周期检查记录通过**。
- 正常脚本和限额读回；heap OOM 375 ms 回收、ArrayBuffer OOM 803 ms 回收，均无部分 actions，父进程可继续计算并重建 helper。这里 ArrayBuffer 实际落到 heap OOM，**没有把它冒称为 native 耗尽**。
- 真正 native 由独立 VirtualAlloc 测试验证：成功额外提交并触碰 168 MiB 后，继续申请被 Windows 拒绝，`GetLastError=1455`；process 峰值 402,321,408 字节，小于配置 402,653,184 字节。对应 Job 峰值是 403,529,728 字节，原样保存，不声称它严格低于配置值。
- 重复 native 超配请求在 1,000 ms deadline 后以 1,015 ms 执行计时回收；process=320/job=384 与 process=384/job=320 两种独立预算试验均记录到分配拒绝及真实峰值。
- 不调用 `Process.destroyForcibly`，单独关闭 Job handle 后，已 READY 的子进程退出；另一个可信 owner 直接 `Runtime.halt(0)`，OS 关闭其 handle 后，其子进程也退出。
- 无效 Job policy 在源码发送前失败（execution=0），拒绝执行且启动的子进程已回收。所有服务线程停止，测试记录的 Job handle 数为 0，父进程健康。
- `evidence/persistent-probe-1790751819813.json` 与 `evidence/probe-console-20260930T070325179.log`：Job 启用后 **72 项常驻回归通过**；同 PID 的 25 次 warm 中位 7 ms、p95 10 ms、最大 18 ms；冷首轮 1,340 ms。旧 JSON 的 `hardProcessMemoryIsolation=false` 仍是“没有跨平台／全口径硬总内存证明”的保守标记；Windows commit 限额的明确证据以上述专门报告为准。

失败实验日志同样保留：过紧的 256 MiB、误把 Job 高水位当精确配置上限的断言，以及测试 owner 的显式临时目录／UTF-8 和 CRLF PID 解析问题。修正测试与实现后再复验，没有删除不利数据。

### 生产接入前仍须完成

1. 将 Job／进程与受限引擎打包成独立版本化 helper；Windows native DLL、固定依赖、许可证/notices、发布校验和防篡改生命周期不能依赖开发机 Gradle 缓存。
2. 确定 Windows suspended launcher、嵌套 Job／受限宿主下的失败策略，以及其他 OS 后端。安全后端不可用必须保持 fail-closed，不允许静默撤掉限制。
3. 决定真正的 OS 文件／网络权限隔离方案；评审引擎更新及支持版本。不要开放给无权限用户任意上传代码。
4. 完成 Canvas 语言版本、权限、快照读取/输出分开授权、执行期间对象与规则变更的复核、一次事件整体事务/回滚、游戏线程提交、过载和限额提示。
5. 加长期负载、大量短脚本、频繁重建、服务器关闭和分发环境验证；本机 probe 不替代游戏接线、Tick 性能或玩家验收。

## 2026-09-30 实测结果

最终 `CONSTRAINED` 配置的完整套件：

- `evidence/probe-console-20260930T052900158.log`
- `evidence/probe-results-1790746163110.json`
- 22 项隔离进程测试通过，另有源码长度启动前拒绝检查通过。
- 覆盖现代 JS 的函数／数组／循环／可选链；7 类 facade 操作／快照；Java 类、构造函数间接访问、文件／网络／进程／环境／Polyglot 入口拒绝；未绑定、白名单及非有限数值拒绝；500 操作通过、501 整体拒绝；错误不返回部分 actions；新进程不共享全局变量；两类死循环强杀和输出字节限制。

`ProbeLimitsTest` 在最终配置上也通过：原型链白名单篡改被父进程拒绝、JSON／数组 intrinsic 篡改不改变正常结果、world 原生状态拒绝、忙时拒绝新增作业、250 ms 死循环回收、非法快照启动前拒绝。其证据为 `evidence/probe-limits-*.json` 及对应 console 日志；最后一轮实测 executionMillis 为 251 ms，heapMaxBytes 为 100,663,296，各 childAlive 均为 false。

失败证据保留：最初 PowerShell 未给 JVM `-Dfile.encoding` 参数加引号；随后 Windows `Path.resolve("deps/*")` 拒绝星号；增加 `CONSTRAINED` 后发现此版本 `HostAccess.NONE` 仍需明确关闭 mutable target mappings。分别修复了启动器引号、classpath 拼接、宿主映射配置，没有通过降低安全策略规避错误。旧失败日志仍在 `evidence`。

## 整合入口

后续遵循 `../../docs/JAVASCRIPT_RUNTIME_INTEGRATION_PLAN_20260930.md`；它的初始调查段是引擎尚未下载时的历史基线，本 README 与 evidence 补充已完成的实验事实。现在服务／协议／同步微任务门禁和 Windows Job commit 限制 proof 已实现并通过独立测试，仍须落实本节列出的生产平台／权限隔离边界及真实产品接线，再新增 Canvas 脚本描述／依赖／指纹。将成功结果转换成 `CanvasEventProgram.Effect`，与普通输出一起经 `CanvasEffectEngine.planEffectsForSubjects → apply/restore`，沿用 `VariableChangeJournal` 和原物理对象／参与者归属。

本目录可作为继续实施的原型和证据；不能作为“JavaScript 已接入游戏”或“沙箱已完成安全审计”的交付声明。
