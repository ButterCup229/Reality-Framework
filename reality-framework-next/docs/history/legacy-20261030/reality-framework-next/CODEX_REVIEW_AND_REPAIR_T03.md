# Reality Framework T03 — Codex 审查与修复记录

审查对象：Gate 1 / T03「变量局域网同步（服务器权威）」。

审查基线：已修复的 T01 通用变量域与 T02 玩家状态/持久化。修改严格限制在 T03 的网络模型、NeoForge Clientbound payload、客户端观察者缓存、必要的服务器同步桥以及对应测试中；没有增加 Serverbound 修改包、编辑 UI、HUD、Reality Object、方块渲染或 T18 Holder 同步。

## Gate 决议

**接受但已修复；允许进入 T04「变量编辑 UI 与权限」。**

T03 现在只同步“服务端权威的、本玩家自身的变量快照与增量”，完全符合 A+ 路线。客户端没有任何向服务端任意赋值的包，也没有提前同步 Item、Entity 或 World Holder。

## 原交付审查结果

- 原交付完整构建成功，56 个测试零失败；这只是构建基线，不足以证明网络隔离正确。
- `core` 与 `common` 没有 Minecraft/NeoForge 导入；SAN 没有专用 Packet 或专用分支。
- 审查发现客户端身份校验与输入边界仍有安全/隔离缺口，故未直接放行。

## 已修复项

### 1. 第一份外来包可以冒充本机玩家身份

- 位置：`versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/state/ClientObserverStateCache.java`
- 原因：原缓存尚未初始化时，直接把 payload 中的目标 UUID 写成 `observedPlayerId`。它并没有读取接收连接的本机玩家 UUID；若其他玩家的数据先到达，会污染或锁死缓存，之后真正属于本机的快照反而被拒绝。
- 修复：缓存应用 API 现在必须同时接收 NeoForge 接收上下文提供的 `localPlayerId` 和包内 `targetPlayerId`。只有二者相等才可写入；外来包在缓存为空时也不能“认领”缓存。
- 平台接入：两个 Clientbound handler 均在 `enqueueWork` 后用 `IPayloadContext#player().getUUID()` 传入真实接收方身份。
- 回归：`ClientObserverStateCacheTest.testForeignPacketCannotClaimUninitializedCache`，以及既有 A/B 隔离测试。

### 2. 快照解码没有资源与结构边界

- 位置：
  - `common/src/main/java/com/reality/common/network/model/PlayerVariableSnapshotModel.java`
  - `common/src/main/java/com/reality/common/network/model/PlayerVariableUpdateModel.java`
  - `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/network/ClientboundPlayerVariableSnapshotPayload.java`
  - `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/network/ClientboundPlayerVariableUpdatePayload.java`
- 原因：原 decoder 直接以网络给出的数量创建 `HashMap`，变量 ID 用默认最大长度读取，重复 ID 静默覆盖。异常/恶意服务器包可以造成过量分配或隐藏重复字段。
- 修复：最多 1024 个快照变量、变量 ID 最长 128 字符；拒绝负数/过大数量、重复 ID、过长 ID、NaN 与无穷值。发送端的数据模型也执行相同限制。
- 回归：`NetworkPayloadCodecTest.testSnapshotCodecRejectsMalformedStructure`，并补充超长 ID 拒绝断言。

### 3. 客户端缓存与服务端同步辅助方法会静默接受/丢弃错误状态

- 位置：
  - `ClientObserverStateCache.java`
  - `NeoForgePlayerStateManager.java`
- 原因：缓存的公开应用方法未重新校验值的有限性；而服务端 `setAndSyncVariable` / `addAndSyncVariable` 在状态服务未初始化或玩家状态不存在时静默返回 default，调用者会误以为修改成功。
- 修复：缓存先完成 ID、非空、有限数的防御性校验才替换状态；服务端同步辅助方法在服务尚未初始化或目标不活跃时明确抛出 `IllegalStateException`，不会伪造成功。
- 回归：`ClientObserverStateCacheTest.testCacheRejectsMalformedValues`。

## T04 接口与边界提醒

- 客户端只读来源是 `ClientObserverStateCache#get(VariableDefinition)` 与 `getRaw(VariableId)`；T04 的 UI 不得直接写该缓存或世界 JSON。
- 编辑请求必须是 T04 新增、经服务器权限验证的 Serverbound 流程；验证成功后调用服务端状态修改，再由本 T03 的 Clientbound 增量包回传。普通玩家绝不能得到任意 set 包。
- 本阶段只存在当前已知定义的玩家变量同步。若 T04 允许运行时新增/编辑自定义 `VariableDefinition`，必须在其服务器权限流程中明确设计“定义快照/版本同步”或明确 UI 只展示服务器已确认的定义；不能假设客户端凭空知道新定义。
- T18 的 Item/Entity/World Holder 仍不进入此同步通道。

## 验证证据

修复后执行：

```text
gradlew.bat clean build --no-daemon --console=plain
BUILD SUCCESSFUL
```

- 59 tests，0 failures，0 errors，0 skipped。
- `verifyJarJarLayout` 成功；发行 JAR 保留：

```text
META-INF/jarjar/com.reality.common-0.1.0.jar
META-INF/jarjar/com.reality.core-0.1.0.jar
```

- NeoForge Dedicated Server 开发环境实际启动至 `Done`，日志记录：

```text
[RealityFramework] Registered network payload channels for protocol v1
[RealityFramework] Initialized PlayerStateService at: .../world/reality/data/players
```

## 尚未声称完成的人工验收

T03 没有 HUD、创作者设值入口或其他合法的游戏内变量变更交互。因此尚未进行“两个真实客户端加入 LAN、修改 A 的变量、在 A/B 界面观察不同数值”的人工体验验收。该验收必须在 T04 提供 UI/权限入口后执行，不能用本阶段的 codec/cache 测试替代。
