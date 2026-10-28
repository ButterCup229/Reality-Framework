# P2 阶段收口与修复记录（2026-10-11）

## 结论与交付边界

P2「高级 JavaScript 接通」技术关闭。物品／地面、方块、生物及全局规则沿用统一的权限脚本运行器，与普通效果共同计划和校验；不再因“方块／生物代码尚未接通”拒绝合法发布。没有新建另一套语言或流程引擎。

本次按用户要求加速阶段收口：只做风险直接相关的编译、脚本检查和隔离服务端联调；没有重跑普通箱子、渲染或历史全量测试，没有启动桌面客户端／浏览器或子智能体。后续结构重构不在本阶段扩张。技术关闭不等于整个 Mod 完成，也不等于创作者／玩家已人工验收。

## 实现与修复位置

以下路径相对工程根目录；`adapter/` 表示 `versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/`，`common/creator/` 表示 `common/src/main/java/com/reality/common/creator/`。

| 位置 | 原因与本次处理 |
| --- | --- |
| `common/creator/ExternalObjectEventCompiler.java`、`ExternalPlacementCompiler.java`、`ExternalEntityCompiler.java` | 方块／生物曾拒绝代码，或无法沿普通计划执行。接入同一代码编译器，按实际对象将自身权限映射到 BLOCK／ENTITY；有代码的流程使用 `evaluatePlan`，不能先执行普通半边。 |
| `core/.../CanvasPhysicalScripts.java`、`CanvasBlockEvent.java`、`CanvasEntityEvent.java` | 自动事件没有历史发起者；仅有药水权限的代码也必须校验角色，不能靠“没有变量引用”绕过。保持观察者只读、无目标不伪造目标等边界。 |
| `adapter/creator/BlueprintObjectScripts.java` | 同一来源的多人异步输出原本可能互相冲突或重复扣费。记录本次真实接收者并串行结算；后一个接收者重新读取当前共享值。不排队补发忙碌期间的新点击／周期；同因果变化可有界续接。 |
| `adapter/item/blueprint/BlueprintBlockRuntime.java`、`adapter/entity/BlueprintEntityEvents.java`、对应 Combinations／Changes | 统一即时、组合、变化和逐步储量提交；本步骤普通效果、代码、扣款和进度共同成功或回滚。后续某接收者失败不会撤销此前已成功接收者，也不会找替身继续。 |
| `adapter/creator/BlueprintSustainedScripts.java`、两类 `*Sustained.java`、`ExternalJavaScriptRuntime.java` | 持续代码按依赖变化执行 worker，未变时本地续期。提交前复核来源、角色、实际维度时间窗及明确接收范围；离开条件后停止续期，已有状态自然结束。无代码的缓存提交也不能绕过复核。失败回调在服务器线程清理，异常不会把来源永远卡忙。 |
| 两类 `*DeferredPlan.java`、`BlueprintDeferredRuntime.java` | 延迟沿现有持久队列恢复原玩家、原目标与原件；执行中仍核对配置签名。来源确认销毁后跳过自身，保留已接受的玩家／世界效果。各物理来源共用异步执行占用保护，不另建等待系统。 |
| `adapter/creator/PhysicalInstanceChecks.java`、`ExternalBlockInstanceEditor.java`、`ExternalEntityInstanceEditor.java`、`ExternalEditorService.java` | 单实例编辑改为有界异步语法验证，验证后重新核对权限、编辑会话、草稿、版本和原对象。恢复继承／新选择撤销旧回执；同步接口不能绕过校验。修改不清空数值、生命或库存。 |
| `adapter/item/blueprint/BlueprintEventTransaction.java`、`BlueprintAttackMixin.java`、药剂 Flow／Changes | 同次原生动作多目标使用同一来源串行；药剂后续周期／范围／变化只续接已经命中的原目标，保留原因果，不给后来访客补造命中。 |
| `BlueprintObjectScripts.terminalInput`、两类物理执行入口 | 最后自审发现：移除后重新抓取 self 会丢掉“挖掘／死亡时自身数值满足条件”的原输入。保留该终结事件已记录的自身条件快照；玩家／世界仍重新读取，实际代码 SELF 仍不可写，不复活来源、不借同款替代。 |
| `BlueprintEntityEvents.executeChecked` | 补测发现：死亡动画移除实体后，原批次第二个玩家被当成新输入丢弃。只对已经接受的终结事件保留原批次，其余活体输入仍要求原实体存活且配置一致。两名接收者均能完成自己的玩家／世界输出。 |
| `creator-ui-prototype/canvas-engine.cjs`、`canvas-advanced.js`、`canvas-delivery.js` | 更新实际支持范围、权限、药剂自动组合及单实例说明；保留不适用角色／事件的提前拒绝。独立页面与 Mod 内嵌页面均已重新生成。 |

## 私有数据与升级

- 代码、权限、作者源和执行记录仍属服务端私有数据。`ItemDefinitionProjection` 去除物品与放置流程事件；生物网络包 `ClientboundEntityProjectionPayload` 只传所选显示结果，不传整份蓝图代码。新增编译／投影单测通过；未以静态检查冒充双客户端抓包验收。
- 网络协议 **66**，物品库 **41**，生物库 **18**，物品定义快照 **19**，物品作者源 **18**，方块作者源 **14**，生物作者源 **13**，方块／生物单实例覆盖均为 **13**。低版本格式不能夹带新物理代码；旧无代码与恢复继承空记录保留兼容。沿用首次写入升级备份，不批量改用户存档。
- 本次来源协调最多 64 个活动来源、每来源 128 个当次输入／因果后续；持续记录有界。没有实测 FPS 或大型地图消耗，不报告性能提升百分比。

## 验证证据

1. `p2-close-check2-20261011.log`：定向 JUnit 与适配层编译成功。common 84 项（82 通过、2 跳过），NeoForge 15 项全部通过；合计 **97 通过、0 失败、2 跳过**。跳过的是 Windows 当前进程不能创建符号链接的两条隔离路径测试，不能算通过。
2. `p2-close-final-20261011.log`：最新源码下 **10 个方块／生物原生场景全部通过**，21.28 秒。涵盖双接收者、异常无半次输出、输入漂移拒绝、单实例坏语法／过时草稿／应用／恢复继承、延迟重载与销毁、变化防循环、持续缓存及范围退出、群体共享储量只扣一次、真实挖掘／死亡且不写消失的自身。
3. `p2-object-final-native-20261011.log`：之前的两个续接场景 `JS_POTION_CONTINUATION_PASS`、`JS_MULTI_HIT_PASS` 已通过，覆盖真实药剂云多目标续接与同次动作多个实际命中。该日志还含 8 个与上条重叠的场景，**不重复累计**；本批物理对象／续接共 12 个不同场景有证据。
4. 5 条页面脚本通过：`physical-script-preview-test.cjs`、`script-role-validation-test.cjs`、`script-contract-test.cjs`、`script-engine-test.cjs`、`sequence-budget-preview-test.cjs`。`build-ui.cjs`、`tools/bundle-external-editor.cjs` 成功，生成时完成脚本语法检查。
5. `p2-close-final-20261011.log`：`jar`、`verifyJarJarLayout` 成功，38 秒、21 个任务；脚本运行依赖校验通过。**这是定向编译／打包，不是重跑 `clean build` 全量测试。**

早期失败保留，不计为通过：

- `p2-close-check-20261011.log` 中一条旧测试仍要求所有物理代码被拒绝。改为检查代码完整保留、草稿不变、旧同步求值器不能执行半边以及缺失发布源码必须拒绝，没有删除保护测试。
- `p2-object-native-20261011.log` 为测试夹具并发争用全局服务会话；每条场景改为独立 batch。
- `p2-object-native2-20261011.log` 两条状态过期断言使用了不运行原生状态计时的 FakePlayer；显式推进原生 `tickEffects()` 后通过，不称其为运行端续期 bug。
- `p2-close-native-20261011.log` 新死亡样本使用了错误事件名 `death`，正确协议键为 `die`。修正样本后，`p2-close-package-20261011.log` 暴露上述“尸体移除丢失第二个接收者”真实 bug；修复后最新日志全通过。
- 故意抛错／输入漂移的场景会输出拒绝 WARN，属于验证预期；不将这些 WARN 写成“日志无任何异常”。

## 本次构建产物

- `versions/neoforge-1.21.1/build/libs/neoforge-1.21.1-0.1.0.jar`
- 31,537,925 字节；SHA-256：`c590bb60f33462d276a33257fd5388793d3307927c3df2ddfa5f9aabf9acc24c`。
- Minecraft 1.21.1／NeoForge 21.1.250／Java 21；客户端与服务端必须用同一协议版本。
- 未替换 `deliverables/Reality-Framework-Map-Build-20261009-p65` 的地图制作交付，未自动安装，未交阶段 ZIP。`build/libs` 可在后续构建中被覆盖，以以上摘要识别本次产物。

## 保留边界与后续重构说明

- 代码是末端输出，不支持代码后新控制流；地面自动入口没有玩家，物理自动入口不借历史 actor，observer 不作副作用对象。非药剂的瞬时命中 target 不支持延迟／累计；这些是不适用角色的明确拒绝，不是静默忽略。
- 继续复用可信创作者权限与独立进程预算，不声称完整操作系统文件／网络沙箱。JavaScript 原生状态只支持已授权的实际生物角色；世界／物品不是原版药水宿主。
- 普通＋代码的原子性指同一次当前提交；多人逐人已成功的历史输出不因后面失败回滚。新图与旧 CardGraph 的跨系统整服事务不在本阶段保证内。
- 本轮没有穷举物理中间等待／范围／连续组合；这些沿 P1 的已有进度与本次统一计划执行，最终代表性交叉联调归 P7。双客户端、真实外部编辑器操作和创作者使用体验仍未代替人工验收。
- 后续重构优先保留本报告中的身份、权限、线程、提交与因果合同，再拆分较长的物理执行方法；非脚本生物 tick 的临时协调分配及规模性能留 P6，不为本阶段重写架构。
- 下一固定包为 P3（玩家显示与实际效果衔接）。P4 模型、P5 创作收口、P6 渲染性能、P7 集中验收均未关闭。
