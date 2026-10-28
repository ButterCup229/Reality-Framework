# 玩家数值显示开关（p70）

日期：2026-10-12。基于 p69 游戏内 UI 修复，新增数值的玩家显示开关；不改变数值计算和玩法。

## 怎么用

1. 关闭游戏，使用本次 p70 JAR 替换旧 Reality JAR，不要在 `mods` 同时保留两个版本。
2. Minecraft 1.21.1、NeoForge 21.1.250、Java 21、GeckoLib 4.9.3 不变。联机时服务端和所有客户端都需要更新到本次 p70。
3. 以创作者权限从游戏打开外部编辑器，进入“数值数据库”，选中一个玩家数值。
4. 在右侧取消“允许玩家查看并固定到左上角”。默认允许显示。
5. 在页面上方展开“游戏数值”，点击“发布数值库”。单纯保存草稿不会应用到游戏；发布包含该数值定义的内容或规则也会应用这个设置。

新版外部编辑器已内嵌在 JAR 中，无需另外安装网页。独立预览源码也已同步更新；不连接游戏的预览页不会修改游戏数据。

## 实际行为

- 关闭后，数值不出现在游戏内“我的状态”列表中，也不能通过搜索找到；已固定到左上角的这一项同样隐藏。
- 不会移除玩家的数值，不会清零，也不会重置默认值或上下限。同步、持久化、加减、条件判断、效果和外观变化照常工作。
- 原固定偏好仍保留；恢复允许查看后，仍持有这个数值的玩家可恢复原有固定显示。
- 创作者在外部编辑器中仍可查看和修改。作者主动配置的“显示目标玩家数值”等效果卡不受这个面板开关影响。
- 这只是玩家面板/HUD 的显示设置，不是数据保密、防抓包或反作弊开关。数值仍会同步到客户端用于运行。
- 此开关针对数值库中的玩家数值；“计时储量”的作者展示权限继续使用它自身的独立设置。

## 修复位置和实现边界

- `core/.../variable/VariableDefinition.java`：增加 `playerVisible`，默认 `true`；复制开关不改变数值定义的数学规则。
- `common/.../editor/variable/JsonVariableDefinitionStorage.java`：定义目录格式升级到 3，持久化开关；旧格式 1/2 缺省保持可见。
- `common/.../creator/ExternalVariableDefinitions.java`：数值库发布与画板编译共用解析，拒绝字符串等伪布尔值；实体/方块分区转换保留开关。
- `versions/neoforge-1.21.1/.../network/*VariableDefinition*Payload.java`：双向定义报文加入开关；协议升级为 70，原始数值的快照和增量同步不按开关过滤。
- `versions/neoforge-1.21.1/.../storage/NeoForgePlayerStateManager.java`：显式发布可更新已有定义的显示开关，先保存成功再更新内存；实例数值增补导入不能覆盖已有全局显示设置。
- `versions/neoforge-1.21.1/.../creator/ExternalVariableService.java`、`ExternalRuleService.java`、`CreatorWorkbenchService.java`：显式发布后广播定义，保持在线客户端更新。
- `versions/neoforge-1.21.1/.../client/ui/player/PlayerPanelModel.java` 与 `client/ui/hud/RealityHudOverlay.java`：共用显示判断；HUD 不再用默认 SAN/Fear 定义绕过缺失的同步定义。
- `creator-ui-prototype/studio-database.js`、`studio-v3.js`、`studio-persistence.js`：接通编辑开关、默认值、持久化和撤销。

保留上一版 `RealityPlayerScreen` 的背景修复：原版背景先绘制一次，再绘制面板与控件。本轮没有改动游戏世界、个人浏览器草稿或安装目录中的 Mod。

## 本次验证

`gradlew.bat build --offline --console=plain` 成功，30 个任务（21 执行、9 已是最新）。架构边界、JarJar、内嵌编辑器和独立脚本运行时打包检查通过。

本轮重新执行的 Java 测试：

| 模块 | 测试总数 | 通过 | 跳过 | 失败/错误 |
| --- | ---: | ---: | ---: | ---: |
| core | 253 | 253 | 0 | 0 |
| common | 1162 | 1157 | 5 | 0 |
| NeoForge | 321 | 321 | 0 | 0 |
| 合计 | 1736 | 1731 | 5 | 0 |

5 项跳过均为当前环境不能创建符号链接的文件安全测试，不算通过。`script-worker` 的 5 项测试本轮任务为 `UP-TO-DATE`，复用已有成功结果，不计入上述重新执行数量。

相关测试覆盖：显示开关默认值/往返、存储与报文编解码、发布失败不改变内存、实例导入不覆盖、隐藏不清除客户端值、隐藏 SAN 仍选择不同外观分支，以及固定偏好保留。

60 个编辑器源码回归脚本通过。新增无头浏览器检查分别通过独立页和内嵌页：开关、模拟值保留、保存/刷新、撤销、发布数值库带上 `false`，无页面脚本异常。内嵌页使用本机模拟授权 HTTP 服务，不是真实游戏连接。

验证边界：本轮未重启 Minecraft，未进行实际联机发布后的视觉验收，也未重复光影、箱子等无关测试。上一次背景修复的真实客户端截图不作为本次显示开关的游戏内验证证据。

## 文件校验

JAR：`reality-framework-neoforge-1.21.1-0.1.0-variable-visibility-p70.jar`

SHA-256：`BABBD78C73FD0C57C60BE0C4C93459F76886B8EF3D766A38AF15751048C0663B`

本次新建独立交付目录，未覆盖旧 p69 交付，也未制作阶段 ZIP。构建日志、网页检查日志、相关测试 XML 和两张网页截图随附于 `验证`。
