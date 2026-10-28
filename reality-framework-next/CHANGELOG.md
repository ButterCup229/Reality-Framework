# 变更记录

从已核对的近期改动开始记录；较早功能见历史文档，不补写未经核实的发布记录。版本号统一读取 gradle.properties；同版本不同构建按证据中的 SHA256 区分。

## 2026-10-29 素材与服务职责拆分

- 素材字节、引用和槽位契约归入 assets；画板编译保留素材选择与编排，不再由存储/传输反向借用作者编译器。
- 独立内容定义校验、规则目录查询、规则发布校验和素材提交；权限、异步会话复核、启停及事务顺序保持。
- 整理相关密集代码，增加素材模块依赖检查和旧编解码器行为对照；原回归保持断言，仅迁移内部方法查找入口。
- 完整构建通过。具体测试、复用证据、JAR 校验与安装状态见 [本批状态](../deliverables/service-boundaries-20261029/STATUS.md) 和 [验证](../deliverables/service-boundaries-20261029/final-verification.json)。不以内部重构宣称 FPS 改善。

## 2026-10-29 维护入口（无独立构建）

- 增加工作区 AGENTS、开发指引、变更记录与编辑格式设置。
- 旧 R4 交接/源码/回归说明增加现行入口和历史标识；修正网页说明的迁移后路径。
- 补充测试运行目录忽略规则，不清理任何现有文件。
- 仅维护文档/编辑设置，游戏逻辑和已交付 JAR 未变。链接检查见 [本批记录](../deliverables/maintenance-entrypoints-20261029/validation.json)。

## 2026-10-29 功能模块拆分

- Java 与网页按功能分区；抽出共享 JSON、素材预算、路径校验、草稿字段和玩家生命周期入口。
- AE2 部件适配归入 compat；构建校验功能边界、网页清单及包内模块一致性。
- 成品已覆盖指定 G 盘客户端。具体测试、跳过项与限制见 [状态](../deliverables/feature-modules-20261029/STATUS.md)、[验证](../deliverables/feature-modules-20261029/final-verification.json) 和 [安装](../deliverables/feature-modules-20261029/install-result.json)。

## 2026-10-29 统一创作与执行链

- 统一草稿转换、内容准备、网页请求回执和效果事务；明确模型/材质职责和对象子卡语义，整理视听设置。
- 实现说明见 [统一流程](docs/unified-authoring-pipeline-20261029.md)，证据在 [交付目录](../deliverables/unified-refactor-20261029/)。此构建已被上述功能模块构建替代。
