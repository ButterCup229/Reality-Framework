# 素材与服务职责拆分 · 2026-10-29

已完成本轮重构、审查、完整构建与固定成品更新，并覆盖指定 G 盘客户端。安装前确认没有游戏进程，安装后 SHA256 与构建包、固定交付包一致。未启动游戏，未改真实存档、其他 Mod 或 Gemini 工程。

## 变更

- `AssetPayloads` 接管容量受限的图像/模型字节处理；`AssetBundle`、`AssetSlots` 接管素材引用与槽位契约。画板素材编译器只保留引用选择和准备编排。素材存储、客户端传输与解码直接依赖素材模块。
- `ContentDefinitionValidation` 接管物品、放置方块定义及生物数值引用的校验。工作台保留权限、世界、定义合并、提交和同步。
- `ExternalRuleCatalog` 接管只读目录与身份查询；`RulePublicationValidation`、`RuleAssetPublication` 接管发布前检查和素材提交。规则服务仍持有会话、异步任务、启停及事务，不扩大协作者访问权限。
- 展开相关密集语句；模块检查禁止 assets/schema/graph 及子包反向依赖作者编排、内容存储和编辑器。现行功能说明、开发指引和 CHANGELOG 已同步。
- 程序版本 0.1.0、协议 101、存储格式保持；不是新增玩法或渲染性能优化。

## 验证

最终命令、时间与退出码见 `build-run.json`，原始输出为 `build-final.log`。完整 `gradlew build --offline --console=plain` 成功，用时 2 分 46 秒。

| 层 | 测试记录 | 通过 | 跳过 | 本轮执行情况 |
| --- | ---: | ---: | ---: | --- |
| common | 1554 | 1544 | 10 | 重跑 |
| NeoForge | 535 | 535 | 0 | 重跑 |
| core | 296 | 296 | 0 | 输入未变，Gradle UP-TO-DATE |
| script-worker | 5 | 5 | 0 | 输入未变，Gradle UP-TO-DATE |
| 合计 | 2390 | 2380 | 10 | 本轮重跑 2089 条，其余 301 条复用 |

跳过项的完整类名在 `final-verification.json`：3 项可选建筑压力测试、7 项依赖符号链接环境的路径测试。本轮没有运行额外压力循环。失败、错误均为 0。

新增 8 项测试已单独通过，之后包含在完整 common 回归中，不重复计数：固定旧编解码器对照成功字节与具体异常原因链、模型用途检查先于预算、规则目录去重/重名/多类型同 ID/已删身份路由。旧编解码器夹具源自 before 中的实际源码，夹具记录其 SHA256。

第一次完整构建发现 2 个旧反射测试仍查原类，修正为新的真实实现入口后通过；容量、错误与输出断言未删减。该次失败日志、退出码和 common XML 保存在 `build-1*`，没有混入最终结果。

网页源文件与上轮核对一致，90 脚本结果由 Gradle 复用；6 组浏览器交互证据沿用 `../feature-modules-20261029/`，本轮未重跑。`final-verification.json` 明确标记复用，未将其计为本轮新运行。

模块检查覆盖 1588 个 Java 文件、85 个 UI 模块，11 个边界回归检查通过。包检查确认新协作者存在、旧素材编译器内部类无残留、开发 GameTests/Smoke 类未进入发布包、内嵌 core/common 和网页与当前产物一致。

## 源码审查

`source-review.json` 有 20 组提取对照，涉及编解码、不可变素材、类别和槽位、模型镜片检查、内容校验与规则服务。两个主服务除明确的委托替换外，剩余生命周期 token 一致，包括权限、异步会话复核、提交与启停/恢复。45 个既有 Java 文件修改中，39 个仅为 API 所属类/导入/格式迁移；其余差异保存在 `body-review.diff`。

新增块括号的校验方法对照会忽略括号，并已人工核对嵌套与执行顺序；该静态检查本身不替代行为回归。模型处理仍为编码 → 用途检查 → 输出容量 → 像素预算 → 不可变字节，去重保留更强几何校验标记。目录查询保持原顺序、inventory 独立行以及唯一逻辑 ID 规则。

仍有既有 Gradle 弃用提示和 NeoForge EventBusSubscriber 弃用警告。本轮没有升级依赖或改事件总线注册；这些警告不影响本次构建。没有进行实际游戏、多人、视觉或 FPS 验证，不宣称性能提升或所有第三方 Mod 兼容性已验收。

## 成品与恢复

- 固定成品：`../reality framework.jar`
- 安装：`G:/Games/MC/.minecraft/versions/深空孤舰-建筑精修-v4/mods/reality framework.jar`
- 新 SHA256：`30ad0e2eff99f261d94ea8620ab6ec9a03b987ac4222fe366ba64db7460f29c2`
- 旧 SHA256：`e237123550853fe0da0de816f1a39350569a0dbb5ea3aceb46505f2d7e53562d`
- 旧包实体：`before/deliverables/reality framework.jar`；覆盖和哈希记录见 `package-result.json`、`install-result.json`。

`before/` 保存修改前实体，`baseline.json` 为原哈希；`after/`、`final-source-sha256.json` 与 `changed-files.json` 保存最终内容和变化清单。若日后恢复，只对清单中的 modified 文件恢复 before，对 added 文件核对后单独撤回；不得整库回滚，也不能自动覆盖后续用户修改。

当前没有阻止交付的未完成项。后续按具体功能继续维护现行入口，无需为了拆分而继续迁移整个工程。`prepare.py`、`split-assets.py`、`split-services.py`、`tidy.py` 为本轮一次性变换记录，不能在现有成果上再次执行。
