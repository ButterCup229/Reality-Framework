# 玩家死亡拦截验证

验证基于 NeoForge 1.21.1 的隔离游戏服和内嵌网页。画板包含一个条件式死亡行为、一条获救后按个人数值双向切换的分支和一条普通死亡计数分支。实际存档的建筑与画板未参与测试。

| 检查 | 结果 |
| --- | --- |
| 保存、启用并重新载入画板 | 重载后同一规则继续生效 |
| 原版不死图腾 | 消耗副手图腾，保持所在空间，没有触发获救切换或普通死亡计数 |
| 两次致死伤害 | 同一玩家先进入亚空间再返回主世界，原地回满当前生命上限，未收到死亡界面包，背包保留三颗钻石 |
| 第二名玩家未满足条件 | 正常死亡，收到一次死亡界面包，普通死亡计数加一，个人空间标记没有串到另一名玩家 |
| 关闭画板 | 原本受保护的玩家再次受到致死伤害时正常死亡 |
| 网页 | 在隔离 Edge 使用打包的编辑器，从「添加行为」选死亡，选择「死亡已拦截」事件。草稿保存与重新打开成功，组合没有图冲突 |

游戏用例使用两个执行原生 `ServerPlayer.hurt` 和 `ServerPlayer.die` 的玩家对象，用本地网络监听器记录死亡包。测试源见 [PlayerDeathInterceptionGameTests.java](../../reality-framework-next/versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/creator/player/PlayerDeathInterceptionGameTests.java)。本次没有两台图形客户端联机目测。

- [最终游戏与构建日志](final-build.log) 对应 `gradlew :versions:neoforge-1.21.1:runTimingTest -PtimingNamespace=reality_death_intercept_qa build verifyJarJarLayout --offline --console=plain`。
- [网页验证脚本](editor-check.cjs) 与[最终输出](editor-03.log) 对应本次的内嵌页面。旧编号日志保留了测试准备和修正过程。
- [画板使用说明](../../reality-framework-next/docs/AUTHORING_PIPELINE.md#玩家死亡拦截)。修改前的项目文件位于 [before](before/)。
