# 高级代码卡：JavaScript 调用说明

代码卡面板只提供代码编辑、检查语法、检查并使用及结果反馈。触发、检查、数值定义在各自卡片中配置。本文说明当前可调用的接口，不表示所有 Minecraft Java 方法都能直接调用。

## 转动触发玩家的视角

高级卡接在玩家的触发卡后，选用以下代码即可让触发者留在原地，朝北平视。

```javascript
actor.setRotation(180, 0);
```

第一项是水平角，0 朝南、90 朝西、180 朝北、−90 朝东。第二项是俯仰角，−90 朝上、0 平视、90 朝下。次数由前面的触发卡控制。这一行直接使用事件中的玩家，无需数值声明或玩家 ID。

KubeJS 和 Rhino 是高级代码卡的可选前置。只使用建筑、物品、条件、触发和普通效果时，可以只装 Reality Framework 及其原有基础依赖。要执行高级代码卡，在运行世界的一端安装对应 NeoForge 1.21.1 的 KubeJS 和 Rhino。单人游戏装在该游戏实例，专服在服务端执行代码。

画板照常保存代码草稿。应用含启用代码的规则时，服务端用 Rhino 检查源码；缺少前置会提示所需 Mod，并保留此前应用的规则。网页预览可以独立使用。原来使用 GraalJS 的脚本以 Rhino 实际支持的语法为准。

## 何时执行

例如：`对象卡 → 检查卡 → 触发卡 → 高级代码卡`。检查卡决定条件，触发卡提供事件、间隔、延迟或次数限制；代码卡在流程走到它时执行一次，不自带每 tick 循环。

“检查语法”不运行代码，也不替换使用中的版本。“检查并使用此代码”选用当前草稿；应用画板后，服务器再次验证。卡片仍受整个画板启停控制。修改草稿、语法失败不会覆盖之前选用的版本。

## 不用勾选框的访问声明

调用本 Mod 数值或原生状态时，将需要的访问范围写在代码**第一行**的注释中。点击“检查并使用”后，声明和代码一起选用；只检查语法不会修改原授权。声明完全替换本卡访问范围，`{}` 清空它。

```javascript
// @reality-access {"actor":{"read":["player.sanity"],"write":["player.sanity"]}}
if (actor.has("player.sanity")) {
    const before = actor.get("player.sanity");
    actor.set("player.sanity", Math.max(0, before - 1));
}
```

`player.sanity` 仅是示例，请替换为数值定义的实际 ID，不是显示名称。数值必须已定义，并符合对象分区。不存在此声明的旧代码继续使用它已保存的访问范围，不会打开卡片就清空或扩大权限。新卡没有声明时没有数值／状态访问权，普通 JavaScript 计算不需要声明。

声明支持的字段为 `read`、`write`、`nativeStatuses`、`buffs`，值均为无重复的字符串数组。角色和字段必须有效；后端还会验证 ID、实际角色、发布权限和输出，声明不是绕过服务器校验的通道。

## 对象与数值

| 名称 | 含义 |
| --- | --- |
| `actor` | 本次事件的操作玩家 |
| `target` | 本次事件实际提供的目标 |
| `world` | 当前世界数据 |
| `self` | 物品／方块／生物规则对应的自身对象 |
| `observer` | 支持观看者语义的上下文；普通实际事件不能凭空提供观看者 |

可用角色取决于流程，不会把缺失的目标替换成自己。只应声明该流程实际支持的角色；全局在线玩家规则使用 `actor/world`，世界独立规则使用 `world`。

| 调用 | 作用 |
| --- | --- |
| `role.has(id)` | 是否拥有该数值绑定；需要 `read` |
| `role.get(id)` | 读取事件快照中的数值；需要 `read` 和已有绑定 |
| `role.add(id, amount)` | 对已有绑定增减；需要 `write` |
| `role.set(id, value)` | 设置已有绑定；需要 `write` |
| `role.grant(id, value)` | 提交新增绑定；需要 `write`，不是自动创建数值定义 |
| `role.buff(buffId, id, amount, ticks)` | 对已有数值施加临时修改；需要该数值 `write` 和 `buffId` 的 `buffs` 声明 |

读和写分别声明。同一次代码中的 `get` 始终读取进入时的快照，前面调用 `add/set` 不会立刻改变它。需要连续计算时使用 JavaScript 局部变量，最后再提交结果。执行出错时不会提交部分操作。

## 不使用 RF 自定义数值，调用原版效果

当前可以通过适配接口给予 Minecraft／已注册 Mod 的状态效果：

```javascript
// @reality-access {"actor":{"nativeStatuses":["minecraft:slowness"]}}
actor.status("minecraft:slowness", 1, 200);
```

这会提议给事件玩家缓慢 I、持续 200 tick（正常 20 TPS 下约 10 秒）。等级使用 1–256，不是从 0 开始。状态必须真实存在，且角色可用。`status` 仅支持玩家角色 `actor/target/observer`，不能用于 `world/self`。

**目前没有** `Minecraft.getInstance()`、`Java.type()`、任意 Java 类、`world.setBlock()` 或执行任意 MC 指令的接口。运行的是 JavaScript，能够调用什么 Minecraft 功能取决于 Mod 提供的桥接；它不是能任意访问游戏对象的 JS 控制台。纯 JavaScript 数组、条件、循环和数学计算可以使用。

## 执行边界

代码在独立工作进程计算，输出回到游戏线程复核后提交。没有文件、网络、DOM、Node.js 或直接世界访问，不要使用 `setTimeout`、Promise 或持久全局变量。事件结束、对象变化、依赖数值变化或规则停用可能使尚未提交的输出失效。

源码最多 16,384 个 UTF-16 字符，每次最多 500 个输出；数字必须有限，持续 tick 必须是正整数。不要用无限循环等待下一次事件，应由前面的触发卡安排下一次执行。

开发端协议和生命周期见 [script-worker README](../../script-worker/README.md)。
