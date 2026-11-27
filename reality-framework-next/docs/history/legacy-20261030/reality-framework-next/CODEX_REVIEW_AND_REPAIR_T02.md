# Reality Framework T02 — Codex 审查与修复记录

审查对象：Gate 1 / T02「玩家变量与持久化」。

审查基线：T01 已修复的变量域基线；本次修改严格限制在 T02 的 `common/playerstate`、`common/storage`、其测试，以及必要的 NeoForge 存储生命周期桥中。没有新增网络包、客户端缓存、创作者 UI、规则引擎或渲染逻辑。

## Gate 决议

**接受但已修复；允许进入 T03「变量局域网同步」。**

T02 现在提供以 UUID 为键的独立玩家变量状态、服务端世界级 JSON 持久化、版本控制、可恢复的损坏文件诊断、未知变量保留，以及 NeoForge 生命周期桥接。它不是完整的玩家可见变量功能：客户端同步属于 T03，HUD/编辑入口属于 T04，因此本次没有把纯服务端状态测试错误描述为已完成 LAN 玩家体验验收。

## 原交付实际审查结果

- 原交付 `gradlew.bat clean build --no-daemon --console=plain` 成功。
- 原交付测试报告实际为 **45** 个测试、零失败；交接文件声称“41 个测试 / core 18”，与其已携带的 T01 修复测试不一致，不能作为事实依据。
- `core` 与 `common` 无 `net.minecraft` / `net.neoforged` 导入；SAN 没有引擎特殊分支，只由通用注册表中的默认 Seed 提供。
- 原交付仍有下列数据安全缺陷，故未直接放行。

## 已修复项

### 1. 旧版存档会在没有迁移器时被伪装成当前版本

- 位置：`common/src/main/java/com/reality/common/storage/migration/PlayerStateMigrationRegistry.java`
- 原因：原实现找不到迁移器时直接跳出循环，然后无条件写入当前 `dataVersion`。一个无法理解的旧文件会被静默标成新版本，后续保存可能破坏其原始含义。
- 修复：迁移链必须完整且逐步前进；缺失迁移器、倒退迁移器或越过目标版本均明确失败。
- 对外诊断：`PlayerStateStorageException.DataMigrationException`，说明原文件未被改写。
- 回归：`JsonPlayerStateStorageTest.testMissingMigrationPathIsRejectedWithoutChangingSave`。

### 2. 合法 JSON 中的结构/变量损坏会被静默跳过

- 位置：`common/src/main/java/com/reality/common/storage/JsonPlayerStateStorage.java`
- 原因：原实现逐项解析变量时捕获所有异常后忽略。比如 `variables` 被错误地写成数组，或某变量值不是有限数字，加载会看似成功，而下次保存可能覆盖掉原数据。
- 修复：`dataVersion`、`playerId`、`variables` 及每个变量值均做结构和有限数校验；任何语义损坏都会复制 `.corrupted-<timestamp>` 备份并抛出 `CorruptedPlayerStateException`，不再默默丢弃字段。
- 回归：`JsonPlayerStateStorageTest.testMalformedVariablesCreateBackupAndThrowDiagnosticException`。

### 3. 已知变量与未识别变量可同 ID 共存，且未识别值可写入 NaN/无穷

- 位置：`common/src/main/java/com/reality/common/playerstate/PlayerVariableState.java`
- 原因：公开 API `setUnrecognized` 原先不会移除同 ID 的已知值，导出合并时可能由未识别值覆盖已知值；同时它允许不可持久化的 NaN/无穷进入状态。
- 修复：一个 ID 只能位于已知或未识别集合之一；未识别值和快照值必须为有限数字。状态被重新识别时仍通过对应 `VariableDefinition` clamp 后提升。
- 回归：
  - `PlayerVariableStateTest.testKnownAndUnrecognizedStateNeverOverlap`
  - `PlayerVariableStateTest.testUnrecognizedVariableRejectsNonFiniteValues`

### 4. 服务端启动时未实际创建玩家存档目录

- 位置：`versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/storage/NeoForgePlayerStateManager.java`
- 原因：原目录仅会在第一次脏状态保存时隐式创建，初始化日志却已经宣称状态服务可用；这不利于服主检查数据边界，也让首次写盘才暴露权限/路径问题。
- 修复：服务器启动时验证 `data/players` 位于世界数据根内，并立即创建该目录后才初始化 `PlayerStateService`。
- 运行时证据：NeoForge 开发服务端完整启动，日志记录 `Initialized PlayerStateService at: .../world/reality/data/players`；已实际确认该目录存在。

## 给 T03 的接口和边界

- `PlayerStateService` 与 `PlayerVariableState` 是**服务器权威**状态源。客户端只能接收 T03 的快照/增量，不得直接写 JSON 或创建第二套状态容器。
- 来自网络的任何“修改请求”必须回到服务器线程后，再以 `definition.set(...)` 或 `definition.add(...)` 改动状态；T02 的状态变更与玩家登录、退出、世界保存、关服生命周期均以服务器线程为语义边界。
- 未注册变量必须继续保留并回写；T03 不得因为客户端尚不认识某变量而删除其服务器端数据。
- 不要为 SAN 增加特殊 Packet 或持久化分支。SAN、Fear、Corruption 与扩展变量都按 `VariableId + VariableDefinition` 走同一管线。

## 验证证据

修复后执行：

```text
gradlew.bat clean build --no-daemon --console=plain
BUILD SUCCESSFUL
```

- 49 tests，0 failures，0 errors，0 skipped。
- `verifyJarJarLayout` 成功；发行 JAR 包含：

```text
META-INF/jarjar/com.reality.common-0.1.0.jar
META-INF/jarjar/com.reality.core-0.1.0.jar
```

- NeoForge 开发服务端已启动到 `Done`，并实际创建：

```text
world/reality/data/players
world/reality/assets
world/reality/backups
```

未进行“两个玩家实际 LAN 联机后由客户端观察数值”的人工游戏验收：T02 按任务边界尚无网络同步、HUD 或修改命令；该体验验收应在 T03/T04 的可见入口完成，不能用本阶段替代。
