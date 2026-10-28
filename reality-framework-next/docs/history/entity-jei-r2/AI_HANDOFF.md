# AI HANDOFF — 实体系统 + JEI R2

日期：2026-09-20。状态：AUTOMATION_PASSED_USER_ACCEPTANCE_PENDING；另有未定位原生崩溃。

## 分工与范围

用户最新决定：人工游戏体验由用户做，代码、自动化回归和交付由 Codex 做。不要继续抢鼠标或未经协调重启用户正在测试的客户端。保留 guiScale:4。未改系统安全/隐私设置。

沿用独立 reality-framework-entity 源码，原 ZIP 和其他工程不改。原始输入 SHA256：F29889ABCCAFB7FF689FD227BCF0E72BDC55DE6AF909185277E7483E3D414A9F。

## 产品规则

同一实体 UUID、位置、速度、路径、死亡共享。每玩家外观、名称、发光、满血计量、对玩家伤害倍率、右键许可和态度可不同。A100/B200，A有效伤害50后50/100，B再有效伤害50后25/50。SAN 普通变量；三层解耦，服务端权威。原配置是测试配置。

## 本轮增量

1. EntityEditorLayout + RealityEntityEditorScreen.init：有 JEI 时按可用宽度保留112 GUI像素侧栏；无JEI/太窄时不强行挤压；四项布局单测。
2. RealityEntityGhostIngredientHandler：只接受 visible && active 的字段；可选 -Dreality.debug.jeiDrag=true 诊断，默认关闭；记录阶段和接收结果，不改业务规则。
3. JEI作为独立JAR附带，原runtimeOnly只保证开发启动，不代表用户拿到Reality单JAR就有JEI。未嵌入JarJar。
4. 分版本打包，哈希显式参数，排除本地遗留旧发行物；两个安装JAR附来源与MIT许可。

## 最新证据

- clean build + runEntityTest：exit0，39秒，29任务（28执行/1最新）。
- JUnit 417，109套件，0失败/错误/跳过；2/2 GameTests。
- 正式 forgeclient 实例成功加载 Reality、JEI、两个JarJar，进入测试世界，配置保留。
- 当前UI大小下JEI与实体编辑器同屏。自动拖动未接收；用户接管手动尝试期间，10:39:33与10:39:47两次 accepted minecraft:sheep。没有据此冒认所有拖放/保存体验通过。
- 最终clean JAR与当前运行的诊断JAR递归比较所有有效内容一致（含嵌套core/common）；ZIP封装时间等使整体哈希不同。不要声称是同一个二进制。
- 双实际客户端未完成。此前两个客户端分别在主菜单/多人提示阶段出现 glfw.dll 原生崩溃，尚未定位。

## 运行和边界

当前游戏是隔离QA副本，不是原开发存档；用户操作中，不做快照式存档打包。启动脚本仅内部QA工具，直接执行曾失败，不作为一键启动器交付。多人权限仅限本机测试世界。

无玩家归因的伤害、治疗、动作仍按原生单位。外观不改变碰撞箱；HOSTILE只为基础近战，NoAI/创造/旁观不追；IGNORE不是环境或溅射免疫。高级规则不可无损编辑时拒绝覆盖。协议2，双方同构建。

后续先按用户反馈定位问题；不得复用历史截图或FakePlayer证明实际双端通过。详细位置/原因见 CODEX_ENTITY_REPAIR_AND_HANDOFF.md；R1文档在 docs/history/entity-stabilized-r1/。
