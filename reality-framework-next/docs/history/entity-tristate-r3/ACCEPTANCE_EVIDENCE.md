# ACCEPTANCE EVIDENCE — R3

日期：2026-09-20。本文区分亲自观察、日志与用户签收。R3发现新的10:44:32客户端三态Java崩溃并修复；报告与红/绿证据见evidence/r3/CRASH_AND_REGRESSION.md。以下发行启动/JEI观察均来自R2，R3未重启客户端。

| 证据层级 | 本轮结果 |
| --- | --- |
| 干净构建/JUnit | R3 exit0；422项通过，110套件 |
| 三态切换修复 | 旧代码4测2失败，显式if修复后全部通过；真实按钮回测待用户 |
| 真服自动化 | 2/2；两名FakePlayer，不是双客户端 |
| 独立发行实例 | forgeclient加载Reality、JEI、core/common成功，进入隔离存档 |
| 界面实际观察 | 用户保留guiScale4；实体编辑器、JEI侧栏和搜索可同时使用 |
| JEI拖放 | 自动拖动未完成接收；手动尝试后日志记录两次接收羊实体ID |
| 双实际客户端完整体验 | 未完成，由用户负责人工反馈 |
| 崩溃稳定性 | 两次glfw.dll原生崩溃未定位，不能签收稳定性 |

## R2历史场景和时间

测试副本：qa-entity-20260920/Player1/saves/New World，从原开发存档复制，不把原存档交给本轮破坏性测试。固定牛UUID c55b2c2b-4748-4db5-8551-dc2c2be61a9a，NoAI/NoGravity，仅验UI不能验追击。独立实例中保留僵尸外观、99/100生命和发光关配置。

10:36:36起用本轮诊断构建启动正式客户端，约10:37进入世界；10:38:28自动拖动解析为minecraft:sheep、targets=1、start=true，但无accept。用户随后同意手动尝试；10:39:33.055和10:39:47.355记录 accepted minecraft:sheep。该日志证明回调收到实体ID，不单独证明保存后外观、服务器发布、普通材料拒绝或全部人工验收通过。自动拖动失败的精确原因未证实，不据此修改正确业务逻辑。

用户随后决定“人工我来，其他的你来”。自此停止鼠标键盘操作。后续本轮读到10:44:32“允许右键”从关切回继承的Java空指针崩溃，游戏已自行退出并保存世界；本轮不自动重启。

日志快照：evidence/r2/logs/production-client-snapshot.log，复制时客户端仍运行；不是完整关服日志。本轮未新增F2截图，evidence/screenshots/中的3图来自R1，不当作R2新证据。

## 崩溃保留项

本机QA两次原生异常（pid13884、pid2492），EXCEPTION_ACCESS_VIOLATION，glfw.dll+0x101ab；Java栈涉及RenderSystem.limitDisplayFPS/Minecraft.runTick。一个发生在主菜单，另一个在多人提示界面，尚未完成双端连接。

原始hs_err保留本机QA目录；包内 evidence/r2/NATIVE_CRASH_NOTE.md 为选取摘要，避免夹带全部机器环境。没有足够证据判定是运行环境、驱动或Mod某一方；未修改无关服务或系统安全设置。

## 后续签收

用户按 ENTITY_CREATOR_PLAYER_GUIDE.md 实际体验外观差异、共享比例/死亡、速度一致、追A忽略B、右键权限、保存/重进、JEI拖放。技术通过不自动解除未完成的体验验收。
