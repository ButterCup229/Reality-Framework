# 游戏内玩家面板：背景重复覆盖修复

日期：2026-10-12。基于 full-refactor p69。仅修复游戏内玩家面板，不修改外部网页编辑器、玩法、存档或网络格式。

## 使用

1. 关闭 Minecraft。
2. 将本目录的 `reality-framework-neoforge-1.21.1-0.1.0-ui-fix-p69.jar` 放入客户端 `mods`，替换之前的 Reality JAR；不要同时保留两个 Reality 版本。
3. 保留 GeckoLib 4.9.3，Minecraft 1.21.1 / NeoForge 21.1.250 不变。
4. 重启游戏并打开“Reality · 我的状态”。面板底色、文字和按钮应清晰；背景模糊设置仍只用于面板后面的画面。

这是 p69 客户端显示修复，未改变协议。已使用 p69 的服务端不需要为此 UI 修复单独升级。旧版完整交付目录没有被覆盖。

## 原因与修复位置

`versions/neoforge-1.21.1/src/main/java/com/reality/neoforge/client/ui/player/RealityPlayerScreen.java`

旧调用顺序为：手动调用 `renderBackground` → 绘制自定义面板和文字 → 调用 `super.render`。Minecraft 1.21.1 的 `Screen.render` 本身会再调用一次 `renderBackground`，因此背景模糊和菜单遮罩在自定义内容之后再次执行。已进入渲染目标的内容被模糊或压暗，后画的按钮或缓冲文字仍清晰，造成分层、颜色不一致。

改为继承 `Screen.render`，仅覆写 `renderBackground`：先调用一次原版背景绘制，再画自定义面板和文字，最后由 `Screen.render` 正常绘制控件。没有通过改调色板、禁用全局模糊或修改光影来掩盖问题。

新增防回归：

- `PlayerScreenRenderOrderTest.java`：检查实际编译字节码，确保原版背景只调用一次且先于控件；玩家面板绘制晚于原版背景，不能在内容之后重入 `Screen.render`。
- `PlayerUiClientSmoke.java` 与 `build-logic/neoforge-runs.gradle`：独立目录 GPU 界面检查。开发检查类不进入发行 JAR。

## 本次验证

构建与打包检查成功：

```powershell
.\gradlew.bat :versions:neoforge-1.21.1:test --tests 'com.reality.neoforge.client.ui.player.*' :versions:neoforge-1.21.1:verifyJarJarLayout --offline --console=plain
```

- 玩家面板相关 JUnit：6 项，0 失败，0 跳过（含新增绘制顺序测试 3 项）。
- JarJar、内嵌编辑器、独立脚本运行时和开发测试排除检查通过。

真实 Minecraft 客户端渲染检查成功：

```powershell
.\gradlew.bat :versions:neoforge-1.21.1:runPlayerUiSmoke -PplayerUiSmoke --offline --console=plain
```

| 显示组合 | 背景绘制次数/帧 | 列表底色实际像素 |
| --- | --- | --- |
| 玩家，模糊 10，GUI 比例 2 | 1 | `#1D2734` |
| 创作者，模糊 10，GUI 比例 2 | 1 | `#1D2734` |
| 创作者，模糊 0，GUI 比例 2 | 1 | `#1D2734` |
| 玩家，模糊 10，GUI 比例 3 | 1 | `#1D2734` |

检查了生成截图，面板、数值、按钮清晰。测试使用独立启动目录和示例客户端数值，不加载世界、不连接服务器，结束后客户端自动退出。未改动实际存档或用户游戏设置。

验证边界：这次是原版渲染路径的玩家面板专项检查，未重复执行世界内操作、多人、Iris/Complementary 或全项目测试，不将它们列为本次通过项目。外部编辑器未修改。

## 文件校验

Reality JAR SHA-256：

`2be4020309af956dc66dc9d6e90e2482647a41e018a7d8b2a3254755d111ec87`

构建日志、界面日志、测试 XML 和四张截图放在交付目录 `验证` 中。
