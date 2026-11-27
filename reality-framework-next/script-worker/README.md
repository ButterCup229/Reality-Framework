# 独立 JavaScript Worker 与 common 宿主服务

这是实际 JavaScript 引擎的独立执行模块，不是旧 Reality DSL 的别名。模块只提供运行服务和输出提案；画板及游戏线程接入位于 NeoForge 的 `ExternalJavaScriptRuntime`。不得把此目录的服务验证说成创作者／玩家游戏验收通过。

## 构建及发布边界

- Java 21；Windows x64 宿主。暂未提供 Linux/macOS 的同等 OS 内存边界，其他系统会明确拒绝启动，不回退到无限额执行。
- `script-worker/prepare-dependencies.ps1` 获取固定版本及 SHA-256 校验的依赖；有缓存时可使用 `-Offline`。不依赖 Node.js，也不下载任意编辑器提供的地址。
- `:script-worker:runtimeZip` 产出 `script-worker/build/distributions/` 下的运行包；`runtimeDistribution` 的目录产物位于 `script-worker/build/runtime/`。
- helper 的 `lib/` 只有 worker JAR 和 Gson 2.10.1。不能将这批 guest JAR 加到 Minecraft 的 classpath／JarJar。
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
var distribution = WorkerDistribution.load(trustedRuntimePath, trustedManifestHash).withExternalEngine(installedRhinoJar);
var service = new ProcessJavaScriptService(distribution,
    ProcessJavaScriptService.Options.defaults(privateScratchDirectory));
var future = service.submit(invocation, Duration.ofMillis(250));
// thenAccept 的默认执行线程可能是 worker dispatcher。
// 这里只投递回游戏主线程；不要直接改世界，也不要阻塞等待 Future。
future.whenComplete((result, error) -> gameScheduler.execute(() -> validateAndCommit(result, error)));
// 服务器正常停机时显式 service.close()。
```

`service.check(program, deadline)` 是真正的语法检查模式：在新 Context 中使用 `Rhino 函数构造器` 检查同一函数正文，不运行代码、循环或任何 API。不能以“运行后丢掉动作”代替发布检查。主机仍须校验权限和真实注册表。

五个角色：`actor`（原事件发起者）、`target`、`observer`、`world`、`self`。没有对应对象时，不借用其他角色顶替。host 接线负责这些角色的真实身份；helper 不接受任何 Java 对象、holder、玩家、世界或回调。

代码卡 API（同步调用）：

| 方法 | 含义和授权 |
| --- | --- |
| `actor.setRotation(yaw,pitch)` | 转动触发玩家，俯仰范围 −90 至 90 |
| `role.get(id)` / `role.has(id)` | 必须有 read 权限；get 要求已绑定 |
| `role.add(id, delta)` / `role.set(id, value)` | 必须有 write 权限，且已有绑定；不能偷偷新增变量 |
| `role.grant(id, value)` | 明确给出新增绑定的提案；必须有 write 权限 |
| `role.status('minecraft:strength', level, ticks)` | 原生状态 ID 独立授权；仅 actor/target/observer；等级为界面常用的 1–256 |
| `role.buff('demo:boost', variable, delta, ticks)` | 自定义临时修正；变量 write、已有绑定、buff ID 独立授权；world/self 也可使用 |

授权读写互不推导。`JavaScriptSnapshot.values` 只发送可读值；`bindings` 可包含只写变量名，允许 add/set 而不泄露它的值。当前 get 读取不可变事件快照，add/set/grant 仅收集提案：**同一脚本先 add 再 get，不会读到尚未提交的值**。

源码上限 16,384 个 UTF-16 字符；输入／输出帧 128 KiB；每次最多 500 个提案。所有数字必须有限，状态 tick 必须为正整数。源码附版本及 UTF-8 SHA-256，错误来源定位可关联该 hash，无需日志打印整个源码或快照。

返回 Promise／thenable、异步微任务迟到调用 API，或运行抛错，整次都不返回部分动作。只运行同步 JS，未提供文件、网络、Node.js、Java 类型和游戏内部对象接口。

## 生命周期与限额

- 一个受限子进程使用 NeoForge 选定的外部 Rhino，每请求创建独立 Context 与作用域；不复用脚本全局变量。
- 一条 dispatcher、每代 stdout/stderr reader、一条 watchdog；均有界、停机显式回收。默认允许 1 个执行中和 4 个等待请求。
- 执行超时 1ns–5s，由调用方选择；引擎冷启动另限 15 秒，排队耗时单独记录。正常请求不会由游戏 tick 阻塞等待。
- Windows `CreateProcessW(CREATE_SUSPENDED)` 创建，Job 配置／归属／读回验证后才 `ResumeThread`。直接使用创建返回的 process HANDLE，避免 PID 复用窗口。
- 默认 process 和 Job 都为 384 MiB **committed memory（不是 RSS）**，且 Job 最多 1 个进程。heap 96 MiB、metaspace 96 MiB、direct 8 MiB、code cache 32 MiB。
- 只继承 stdin/stdout/stderr 3 个允许句柄；环境只保留 SystemRoot。Job 配置 `KILL_ON_JOB_CLOSE`，所有失败路径清理进程和管道。
- 超时、协议故障、进程崩溃、异常输出使整个代际失败，队列请求也失败。必须显式 `restart()`；没有自动重试、自动重放和降级到宿主执行。
- `close()` 关闭队列、杀掉运行中进程并加入线程。输出只是提案，关闭/失败后宿主不得提交迟到结果。
- `snapshot()` 提供队列／代际状态；`diagnostics()` 提供最近 64 个 PID、线程回收和 Job 内存读回。

### 安全边界不能夸大

Rhino 在独立 JVM 中通过安全标准作用域执行，禁止解析宿主类。服务器只传可序列化快照，并重新核对所有输出。Windows Job 负责进程和内存上限。


## 游戏接入与提交

宿主代码位于 `common/src/main/java/com/reality/common/script/javascript/`，平台协调入口为 `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/creator/script/ExternalJavaScriptRuntime.java`（均相对工程根）。物品、世界和玩家等具体事件由各领域运行器接入，受支持事件及限制查当前编译器、运行器与测试，不能沿用早期“仅全局即时事件”的描述。

1. 在真实游戏线程冻结 actor、target、observer、world、self 的身份、配置版本、依赖值及授权，只把不可变数据交给 worker。
2. 同次事件的静态效果、脚本提案和组合／延迟状态按对应运行器的事务边界一起处理；不能脚本未成功就先写入静态效果。
3. 回游戏线程重新解析对象并复核启用状态、代际、身份、绑定和依赖。失效则取消，不用新值重算旧事件，也不自动重放。
4. 父端 wire 校验不能代替游戏端的 domain、原生状态、对象存活和目标冲突检查。最终经 `CanvasEffectEngine` 规划与提交。
5. 各事件 Pending 的清理、取消与恢复由实际运行器负责；Future 完成或取消不等于资源已回收。不可逆的原生副作用仍受目标实现边界约束。

`JavaScriptCausality` 与来源账本用于限制派生事件重复进入代码规则。损坏／缺失来源、配额不足或写入失败不得以删除历史、伪造新来源、静默重试来绕过。普通原生效果与带来源脚本的限制要分别判断。

## 验证入口

在工程根运行 `./gradlew.bat :common:test :script-worker:test --offline --console=plain`，按任务选择契约测试。`script-worker/run-service-smoke.ps1` 是独立真实服务 smoke，运行前阅读参数；它不等于游戏内各事件已验证。

历史具体限额测试、来源接线与客户端结果保存在旧说明及其引用的日志，见 [历史索引](../docs/history/legacy-20261030/README.md)。最新证据以 [CHANGELOG](../CHANGELOG.md) 链接的批次为准；不在此累计固定“通过数量”。生产默认限额由宿主 Options、协议与 worker 启动代码定义，修改限额时同步本文。
