# Reality Framework Next · V0 阶段包

这不是整个重建的最终版本。已完成数值库分区、主要全屏工作台入口、数值卡片连接与服务端执行，并加入“满足条件后首次给予玩家数值”。

请读 `CODEX_V0_IMPLEMENTATION.md` 了解修改位置、原因、480 项单测及 5 项服务端测试、尚未完成的边界。人工体验项目在 `HUMAN_ACCEPTANCE_V0.md`，目前待人工，不冒充已测。

包内目录：

- `mod/`：本批 Reality JAR，NeoForge 1.21.1 / Java 21。核心依赖已经 JarJar 内嵌，不需另装 core/common。
- `source/`：可构建源码、Gradle wrapper、三模块测试和新版计划。不要把这些源码放进 Minecraft 的 mods 文件夹。
- `evidence/`：最终 clean 构建与真实服务端回归日志、JUnit XML。
- 根目录两份报告：实现交接、非程序员体验清单。

协议已升到 4，不能混用 R4 两端。同一个 mods 文件夹也不能同时放旧 Reality 和本包 Reality。JEI 为可选独立依赖，旧的 1.21.1 NeoForge JEI 可继续使用；本包不重复分发 JEI。

这次没有替换你正在运行的客户端、存档或 UI 大小。新版本不应直接覆盖唯一的存档；正式替换保留备份。V0 不要求另外进入隔离制作世界，创作规则在所处世界保存并生效；开发备份是数据安全措施。

入口：O 或 `/reality editor`、`/reality studio`。需要管理员权限。模板 / 实例批量更新、完整对象能力与自定义素材等仍待后续批次。
