# R4 安装与验收

适用 Minecraft 1.21.1、NeoForge 21.1.250、Java21。两端必须同一R4构建（协议3）；不要与R3混装。

1. 正常退出要更新的游戏实例，先备份测试存档。
2. 解压 -mods.zip；把 mods/ 下 Reality 与 JEI 两个JAR放进实例的mods文件夹。移走旧Reality和重复JEI，不能装多份。
3. 启动Mods列表应出现 Reality Framework 与 Just Enough Items。JEI为可选客户端辅助，专用服务端不必装。
4. 按 HUMAN_ACCEPTANCE_R4.md 进行实际体验；先单人，再双人，最后重启复查。不需要编译或改JSON。

源码ZIP的artifacts/也有相同两个JAR，不要把源码ZIP放入mods。包内不含options.txt和存档，保留你已调整的UI大小。

已验证460项JUnit、4项真服GameTest、JarJar结构。R4没有实际图形客户端人工签收；以前两次glfw.dll闪退仍未定位。若闪退保留logs/latest.log、crash-reports、hs_err_pid*.log，告诉我当时做了什么。

本轮没有自动替换你的游戏实例JAR，也没有启动/操作图形客户端。
