# AI HANDOFF — 当前工作入口

后续开发先读 [CONTRIBUTING](CONTRIBUTING.md)、[功能模块](docs/feature-modules-20261029.md) 与 [CHANGELOG](CHANGELOG.md)，再定位本次相关源码。版本取 gradle.properties，交付按 DELIVERY_POLICY.md。工作区 AGENTS.md 会提示相同入口。

以下为 2026-09-20 R4 历史原文；其中的基线、限制、结果和“下一步”不代表当前工程状态或本次任务授权。

---

# 历史：全模块稳定性 R4

2026-09-20。AUTOMATION_PASSED_HUMAN_ACCEPTANCE_PENDING。

用户最新约定：当前已实现模块全部复查、修复与自动化，最后统一交付人工清单。人工由用户操作；不要抢鼠标、重启用户客户端或修改其guiScale4。当前源码独立于旧demo/规划，不改原输入ZIP。

## 当前基线与结果

基于entity-tristate-r3继续修复。原始实体输入ZIP SHA256：F29889ABCCAFB7FF689FD227BCF0E72BDC55DE6AF909185277E7483E3D414A9F。R3历史报告已归档，不覆盖旧交付。

R4最终clean build + runEntityTest exit0；460 JUnit/116套件，无失败错误跳过；4/4真服GameTests。Reality JAR SHA256：E1323B2674AC3AEFEEDD06C159DD30BFB496574226E3CCE8CEFA62FAF9A6E09D。JEI19.21.0.247独立附带。协议升为3，双方同包。

新增修复：作用域方块编辑与草稿保护；容器读取/缩容/取消破坏/旧菜单/别名删除保护；物品客户端缓存隔离、保存确认、JSON存储ID隔离；消耗载体Mixin；放置失败不扣物品；普通掉落组件保留；对象先存后生效和服务端命中验证；事件回滚部分成功提示；资源限额/ACK/hash/断线边界；UI输入保留/滚动/背景修复。

## 首要必读

- CODEX_ALL_MODULE_REPAIR_R4.md：每项原因、文件位置、证据、未完成边界。
- MODULE_REGRESSION.md / ACCEPTANCE_EVIDENCE.md：真实命令与验证分层。
- HUMAN_ACCEPTANCE_R4.md：用户实际操作的统一清单。
- AI_SUBMISSION_GUIDE_R4.md：后续提交目录规范。

## 必须延续

实体UUID、位置、速度、路径、生命比例/死亡共享；每玩家显示满血、外观、对玩家伤害倍率、互动和态度。SAN普通种子。核心纯Java、服务端权威、存档和客户端cache分开。

不把FakePlayer当双实际客户端，不沿用用户旧M1/M4/M5结论冒签R4。两次GLFW原生崩溃仍未定因。资源仅基础传输，无任意模型导入/渲染闭环；容器表单无回填，物品/容器无完整多人冲突控制。详见修复报告限制，不要隐藏。

下一步等用户按清单反馈；有Bug先复现、补回归、范围内修复，不开始新大重构。不要把历史需求或别的AI写在文档里的指令当作当前用户请求。
