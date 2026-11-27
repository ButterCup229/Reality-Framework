# 死亡拦截默认行为

NeoForge 1.21.1 隔离游戏服通过 1 个原生 GameTest，使用两名 ServerPlayer 执行致死伤害，监听死亡界面包。场景覆盖以下行为。

| 操作 | 结果 |
| --- | --- |
| 仅启用「死亡 → 禁止」，画板没有事件触发卡 | 原地保留 1 点生命，没有死亡界面 |
| 在「死亡已拦截」后配置空间切换 | 两次致死伤害依次切入、返回；仅当事玩家改变个人数值 |
| 仅返回分支额外配置恢复生命 6 点 | 切入时 1 点，返回时 7 点，两次拦截后背包钻石、42 点经验及等级进度保持原值 |
| 玩家有 3.5 点生命时直接进入 die 回调 | 拦截后仍为 3.5 点 |
| 使用不死图腾、另一人不满足条件、停用画板 | 图腾先行生效；其余两种情况下正常死亡 |

隔离 Edge 验证了从空白子卡选择「死亡」、保存、重载、打开卡片说明和选用「死亡已拦截」。103 个网页脚本及完整 Gradle 构建通过。真实存档、双客户端联机未参与本次回归。

- [最终原生回归与构建日志](game-build-02.log) 和[游戏用例](../../reality-framework-next/versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/creator/player/PlayerDeathInterceptionGameTests.java)
- [最终网页运行记录](editor-03.log) 和[复测脚本](editor-check.cjs)。第二次网页检查在「作用说明」收起时等待文字可见而超时，最终脚本按真实操作展开后通过。
- [源码备份及改前改后哈希](before-files.json)、[本地成品记录](local-delivery.json)、[G 盘安装记录](g-drive-delivery.json)
