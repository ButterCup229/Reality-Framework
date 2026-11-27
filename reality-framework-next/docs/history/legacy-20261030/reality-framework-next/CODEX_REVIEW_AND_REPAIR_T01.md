# Reality Framework T01 — Codex 审查与修复记录

审查对象：Gate 1 / T01「通用 Variable Domain」交付包。

审查基线：前序 Gate 0 修复合并节点 `b6e5b69`；本次只在 T01 负责的 `core` 变量域与对应单元测试中修改，未改变持久化、网络、客户端、游戏规则或 NeoForge 适配层。

## 审查结论

T01 已通过。`core` 仍为纯 Java 域层：未发现 `net.minecraft` 或 `net.neoforged` 导入。SAN 位于 `DefaultVariables.SAN`，与 Fear、Corruption 和任意自定义变量共同使用 `VariableDefinition` 的 `clamp`、`add`、`set`，不存在引擎级 SAN 特殊分支。

原交付的 `clean build` 与 27 个单元测试均通过；审查中发现以下未被原测试覆盖的边界问题，已修复并新增回归覆盖。修复后，完整 `clean build` 成功，30 个单元测试零失败、零错误、零跳过；最终 NeoForge JAR 仍通过 `verifyJarJarLayout`，含独立 JarJar 嵌套包 `com.reality.core-0.1.0.jar` 与 `com.reality.common-0.1.0.jar`。

## 已修复项

### 1. INT 范围在归一化后可能失效

- 位置：`core/src/main/java/com/reality/core/variable/VariableDefinition.java`
- 原因：原实现先用原始小数范围检查 `min < max`，再将 INT 的三个数值 `Math.round`。例如 `min=0.1`、`max=0.4` 原本看似有效，但归一化后都为 `0`，会留下一个零宽、不可用的定义。
- 修复：先拒绝所有非有限数（NaN、正负无穷），再归一化；随后以归一化后的数值重新验证范围和默认值。
- 回归覆盖：`VariableDefinitionTest.testIntBoundsMustRemainValidAfterNormalization`，以及 NaN、正负无穷构造参数测试。

### 2. 编辑器预校验与构造器的 INT 规则不一致

- 位置：`core/src/main/java/com/reality/core/variable/VariableValidator.java`
- 原因：原预校验只比较原始数值，可能显示“有效”，但后续构造出的 INT 定义在归一化后应当无效。这会使未来创作者 UI 的提示与实际创建结果矛盾。
- 修复：在类型已知且数值有限时，使用与 `VariableDefinition` 相同的归一化结果校验范围和默认值；诊断消息明确标注 `after INT normalization`。
- 回归覆盖：`VariableValidatorTest.testIntegerBoundsAreValidatedAfterNormalization`。

### 3. VariableId 会受操作系统语言环境影响

- 位置：`core/src/main/java/com/reality/core/id/VariableId.java`
- 原因：`String.toLowerCase()` 未指定固定语言环境。在土耳其语等环境中，`ITEM` 可被转换为带点规则不同的字符，从而违反固定的小写 ASCII ID 契约，并可能影响存档/配置键的一致性。
- 修复：所有 ID 规范化均改为 `toLowerCase(Locale.ROOT)`。
- 回归覆盖：`VariableIdTest.testNormalizationDoesNotDependOnSystemLocale`，在土耳其语默认语言环境下验证 `REALITY:ITEM` 仍规范为 `reality:item`。

### 4. 运行时 NaN 与无穷值边界行为补测

- 位置：`core/src/test/java/com/reality/core/variable/VariableDefinitionTest.java`
- 原因：任务要求 `clamp`、`add`、`set` 的范围保护和 NaN 容错，原测试只直接覆盖了 `clamp(NaN)`。
- 修复：未改变既有运行时约定：NaN 回退到默认值，正负无穷经夹取落在最大/最小边界。新增 `set(NaN)`、`add(..., NaN)`、`set(±Infinity)` 断言，避免后续回归。

## 给 T02 的接口约定

- 使用 `VariableId`、`VariableDefinition`、`VariableType` 作为唯一变量定义模型；不要在 T02 复制范围校验或为 SAN 新增特殊存储逻辑。
- 持久化的实际运行时值写入前应调用 `definition.set(value)`；增量更新调用 `definition.add(current, delta)`。
- 定义的 `min`、`max`、`defaultValue` 已是归一化且有限的有效值；T02 可依赖此不变量。
- 本阶段只是纯 Java 域基础设施，尚没有玩家可体验的持久化或 HUD 流程；这些属于 T02 及后续阶段，不能把本次单元测试通过描述为已完成游戏体验验收。

## 本次验证证据

在 Windows 工作区中执行：

```text
gradlew.bat clean build --no-daemon --console=plain
BUILD SUCCESSFUL
```

测试汇总：30 tests，0 failures，0 errors，0 skipped。

静态导入审查：`core/**/*.java` 中无 `net.minecraft`、无 `net.neoforged`。

JAR 审查：`versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar` 包含：

```text
META-INF/jarjar/com.reality.core-0.1.0.jar
META-INF/jarjar/com.reality.common-0.1.0.jar
```

## Gate 决议

解除 Gate 1，允许进入 T02「玩家变量和持久化」。
