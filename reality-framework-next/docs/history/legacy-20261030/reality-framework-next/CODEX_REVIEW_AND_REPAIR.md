# T00 — Codex 审查与修复交接

日期：2026-09-16  
适用任务：`T00 — NeoForge 1.21.1 正式工程骨架与数据边界`  
状态：**已由 Codex 修复并复验，可解除 Gate 0，进入 Gate 1 的 T01。**

这份文件是对原 `AI_HANDOFF.md` 和 `MODULE_REGRESSION.md` 的补充，不替换它们。
原交付的「`clean build` 已通过」与「可独立启动」不能只凭 AI 声明采信；以下问题均通过独立构建或实际 NeoForge 启动复现后修复。

## 1. 审查结论

- 三层边界保持成立：`core` 仍为纯 Java 领域/API；`common` 依赖 `core`、不依赖 Minecraft/NeoForge；`versions/neoforge-1.21.1` 承担 NeoForge 生命周期与平台路径桥接。
- 不新增 SAN、规则、Reality Item、Reality Object 或 UI；仍严格属于 T00。
- 修复后，标准构建、12 个单元测试、JarJar 布局验证、NeoForge 开发服务端和客户端启动均通过。
- 已确认世界与客户端的运行时目录互相独立，且不位于源码或发行 JAR 内。

## 2. 修复项与原因

### R1 — 客户端目录此前只「能解析」，不会在实际客户端启动时创建

**原问题**：`NeoForgePathProvider` 有 `resolveClientPaths()` 和 `ensureClientDirectoriesExist(...)`，但没有生命周期调用它们。首次启动客户端不会自动建立 `reality/assets`、`reality/cache`、`reality/logs`，与 T00 的数据边界交付不符。

**修复位置**：

- `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/RealityMod.java`
  - `provisionClientDirectoriesIfNeeded()`：只在 `Dist.CLIENT` 运行，实际创建客户端目录并记录结果。
- `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/path/NeoForgePathProvider.java`
  - `provisionClientDirectories()` 与可测试的 `provisionClientDirectories(Path)`。
- `versions/neoforge-1.21.1/src/test/java/com/reality/neoforge/ModMetadataTest.java`
  - `testPlatformBridgeProvisionsClientBoundary`。

**下游契约**：后续客户端缓存、资源下载、日志只能使用 `ClientPaths`/`NeoForgePathProvider` 取得目录；不得把缓存写进 `build/`、项目根或 Mod JAR。

### R2 — 开发环境启动时找不到 `core/common` 类

**原问题**：原配置虽然把 `core`、`common` 放入发行 JAR 的 JarJar，但 NeoForge 开发启动只注册了版本适配层 SourceSet。实际 `runServer` 在构造 `RealityMod` 时抛出 `NoClassDefFoundError: com/reality/core/path/RealityPathService`。

**修复位置**：

- `versions/neoforge-1.21.1/build.gradle`
  - 在 `neoForge.mods.reality` 同时加入 `project(':common').sourceSets.main` 与 `project(':core').sourceSets.main`。

**原因**：这是开发 ClassLoader 的可见性配置，不是把三层代码合并；发行物仍由 `jarJar project(':common')` 和 `jarJar project(':core')` 独立嵌套。

**下游契约**：新增版本适配模块时，若它以 ModDev 开发启动且依赖共享模块，必须显式注册所需共享 SourceSet；仅有 Gradle `implementation` 不保证 NeoForge 开发 Mod ClassLoader 可见。

### R3 — 版本元数据有多个可漂移的硬编码来源

**原问题**：`gradle.properties`、`RealityVersions.java` 和 `neoforge.mods.toml` 分别持有版本值；现有测试只检查 Java 字面量，无法发现发布元数据与 Core 不一致。

**修复位置**：

- `gradle.properties`：`program_version`、`data_version`、`protocol_version`、`resource_format_version`、`mc_adapter_version` 是唯一构建输入。
- `core/build.gradle` 与 `core/src/main/resources/reality-framework-version.properties`：构建时生成 Core 的版本资源。
- `core/src/main/java/com/reality/core/metadata/RealityVersions.java`：从生成资源加载 `VersionMetadata`。
- `build.gradle`、`versions/neoforge-1.21.1/build.gradle`：发行版本和 `neoforge.mods.toml` 使用同一 `program_version`。
- `versions/neoforge-1.21.1/src/test/java/com/reality/neoforge/ModMetadataTest.java`：验证已处理的 Mod metadata 与 `RealityVersions` 一致。

**下游契约**：不要重新在 Java、TOML 或子模块中复制五个版本数字。改版本时只改 `gradle.properties`，然后运行完整构建。

### R4 — 路径服务没有在创建目录前验证记录内部的一致性

**原问题**：外部代码可自行构造一个 `WorldPaths`/`ClientPaths`，把 `dataDir` 或 `cacheDir` 指向 root 之外，再传入 `ensure...DirectoriesExist`。独立的 `validatePathSafety` 没有被该创建路径调用。

**修复位置**：

- `common/src/main/java/com/reality/common/path/DefaultRealityPathService.java`
  - 在创建前验证每个子路径必须是 root 下指定的直接子目录。
- `common/src/test/java/com/reality/common/path/DefaultRealityPathServiceTest.java`
  - `testEnsureWorldDirectoriesRejectsEscapingChildPath`。

**下游契约**：持久化服务只能接收通过 `RealityPathService` 解析的路径；不要手写或替换 `WorldPaths` 的子目录。

### R5 — 当前中文 Windows 工作区下的 Gradle Test Worker 编码失败

**原问题**：在本机实际中文路径 `.../恐怖mod/...` 中，原 `gradlew clean build` 的 `:common:test` 会报 `ClassNotFoundException: DefaultRealityPathServiceTest`；相同源码在纯 ASCII 路径通过。原因是 Gradle 8.10.2 的 Test Worker 参数文件编码与当前 Windows 本地代码页不一致。

**修复位置**：

- `gradle.properties`：为当前中文 Windows 环境设定 `-Dfile.encoding=GBK`。Java 编译仍由根 `build.gradle` 显式使用 UTF-8，因此不改变 `.java` 源码编码。

**下游注意**：不要删除该设置，否则本工作区的标准 `gradlew test/build` 会重新失败。若项目迁移到非 GBK 的 Windows 或全 UTF-8 环境，应先在目标环境复跑构建，再按该环境调整 Test Worker 编码，而不是同时在多个位置添加编码覆盖。

### R6 — 目录骨架缺少受版本控制的 `compat/` 与 `build-logic/`

**修复位置**：新增 `compat/.gitkeep`、`build-logic/.gitkeep`。

**下游契约**：兼容模块只进入 `compat/`；构建约定只进入 `build-logic/`；不要把其业务代码塞入 `core/common` 或 NeoForge 适配目录。

### R7 — JarJar 仅人工说明，构建本身不防回归

**修复位置**：`versions/neoforge-1.21.1/build.gradle` 新增 `verifyJarJarLayout`，并挂到 `check`。

**契约**：`check/build` 现在会验证正式 JAR 必含 NeoForge metadata、JarJar metadata、`common` 与 `core` 两个嵌套 JAR；以后改依赖或打包配置时不可删除。

## 3. 实际验证记录

在中文工作区的修复副本执行：

```text
.\\gradlew.bat clean build --no-daemon --console=plain
BUILD SUCCESSFUL in 17s
24 actionable tasks: 24 executed
```

测试汇总：

```text
DefaultRealityPathServiceTest  5 tests, 0 failures
RealityVersionsTest            3 tests, 0 failures
ModMetadataTest                4 tests, 0 failures
```

JarJar 复核：

```text
versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar
META-INF/jarjar/com.reality.common-0.1.0.jar
META-INF/jarjar/com.reality.core-0.1.0.jar
META-INF/jarjar/metadata.json
```

NeoForge 1.21.1 开发启动已实际验证：

- `runServer`：加载 Reality Framework、进入 `Done`，并创建 `run/world/reality/{data,assets,backups}`。
- `runClient`：加载 Reality Framework，并创建 `run/reality/{assets,cache,logs}`。

启动只用于工程骨架验证，已关闭；未进行 M1 以后的玩家功能人工验收。

## 4. Gate 与下一任务

**Gate 0：解除。**

可以派发且只可以派发 Gate 1 的 **T01 — 通用变量核心**。T01 可依赖：

- `RealityVersions.CURRENT`；
- `WorldPaths.dataDir()`；
- `RealityPathService` 和已有的路径边界。

不要在 T01 中修改 JarJar、版本生成、目录桥接或 Migration API，除非发现明确的接口阻断，并在新的 handoff 里说明原因。
