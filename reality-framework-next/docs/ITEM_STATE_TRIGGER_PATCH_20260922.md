# 物品触发规则的状态归属补丁

本次仅处理用户在侧边讨论中授权的状态触发补丁，不代表外部画板到游戏的全部发布转换已完成。

## 问题与实际修复

原 `CardGraph.matches` 只检查事件类型及物品定义，没有状态范围。新增物品规则的可选状态归属：所有形态共用、默认形态、指定状态 UUID。沿用 `match` 字段编码 `reality:crafted/<blueprint UUID>#state/<state UUID 或 default>`，无后缀的旧规则继续共用所有状态，不猜测旧规则应属于哪张主卡。`withItemStateScope` 为后续外部画板发布转换提供接口，绑定形态的功能应自动调用它，用户无需填写 UUID。

修改位置：

- `core/.../creator/CardGraph.java`：解析及校验状态范围；事件、物品定义、状态三项共同匹配。状态上下文缺失时，限定状态的规则不执行。改事件、移动卡片等操作保留原 match，因此不丢状态范围。
- `versions/neoforge-1.21.1/.../creator/CreatorWorkbenchService.java`：保存时检查指定状态属于所绑定的物品；一次分发开始时解析并固定来源状态，规则执行中改变数值不使本事件转而匹配另一形态。周期规则预筛选改为物品归属匹配，支持带状态后缀。
- `.../item/blueprint/BlueprintContext.java`：从传入的实际物品栈解析形态，不搜索玩家背包中的同类物品。
- `.../item/blueprint/BlueprintItem.java`、`.../event/NeoForgeEventBridge.java`：食用开始时记录接受的形态，真实完成时携带这一状态；ON_USE_COMPLETE 与 ON_EAT_COMPLETE 共用该来源状态，不能因前一事件改变数值就串到 B。沿用既有“食用参数在开始时锁定”的语义，修改定义仍会中止原使用。
- `.../client/ui/workbench/CreatorWorkbenchScreen.java`：为仍保留的旧工作台增加状态范围选择，显示中文形态名。外部编辑器的独立样稿和主线程的入口迁移未在本补丁中重做。
- `versions/neoforge-1.21.1/build.gradle`：新增 GameTest 类排除在发行 JAR 外，保留其他排除项。

## 验证

`evidence/item-state-trigger-patch-final.log` 对应命令：

```text
gradlew.bat :core:test :versions:neoforge-1.21.1:test :versions:neoforge-1.21.1:runEntityTest :versions:neoforge-1.21.1:check --offline --no-daemon --console=plain
```

- BUILD SUCCESSFUL；core 139 项、adapter 195 项，0 失败 / 错误（包括可能为 up-to-date 的已有测试）；本补丁新增 `ItemStateTriggerTest` 3 项。
- NeoForge 专用 GameTest 服务端 12 / 12 通过。
- 新增 `ItemStateTriggerGameTests`：同定义两件物品；第一件 A 触发扣值进入 B，同次事件 B 规则不执行；下一事件 B 规则执行；另一件 A 保持原数值；状态归属磁盘重载保留。使用真实物品/Holder/服务端引擎，事件通过构造 EventContext 注入，并非人工鼠标操作。
- 加强既有 `BlueprintItemGameTests`：真实食用开始在 A，中途数值切至默认 B，完成事件仍只执行 A 的食用完成规则。
- JarJar 布局检查通过。没有打开人工测试客户端，也没有改用户正在玩的存档。

## 边界

本补丁不改变堆叠或单件身份策略。未实现通用延迟动作调度与形态退出取消规则，也没有把外部样稿的所有卡片发布成游戏运行格式。以后新增事件适配器必须携带实际触发物品的上下文；同一动作派生多个事件时，应共用发生时的状态快照。普通无状态限定的旧规则仍会在所有状态执行，这是兼容语义而非越权匹配。
