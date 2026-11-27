# 架构、版本与运行边界

## 代码层级

```text
core/                         纯 Java 领域模型、图求值与不可变契约
common/                       无加载器依赖的编译、存储、素材和脚本宿主
versions/neoforge-1.21.1/      游戏注册、事件、网络、实体、物品与客户端渲染
compat/neoforge-1.21.1/        第三方 Mod 适配（编入平台源码集）
script-worker/                独立 JavaScript 进程
build-logic/                  构建边界、开发运行与 JAR 校验
archive/                      退役源码，不编译／打包
docs/                         当前说明；history/ 保存历史资料
../creator-ui-prototype/      网页编辑器源代码
```

依赖方向为平台依赖 common、common 依赖 core；core 不依赖 common/Gson/游戏平台。`compat` 不是需要玩家另装的本项目子 Mod，也不是独立 Gradle 子项目。第三方依赖由各自 Mod 提供，不随意嵌入 JarJar。

功能包及公共接口见 [功能模块](FEATURE_MODULES.md)。网页以 `ui-modules.json` 排定加载顺序；`build-ui.cjs` 生成独立页面，`bundleExternalEditor` 生成并内嵌授权页面。不要手改生成 HTML。

## 线程与所有权

| 工作 | 归属与边界 |
| --- | --- |
| 草稿转换、哈希、编解码、稳定快照的组合 | 可执行纯数据计算；不可持有或访问活动世界对象 |
| 建筑缓存 IO／解码／编译 | 使用现有有界执行器；结果携带会话、世界、代际身份 |
| 实际世界、实体、背包与效果提交 | 对应游戏线程；异步返回后先复核，再有界应用 |
| 模型与显卡资源、媒体纹理 | 遵守客户端／渲染线程契约；停止时取消任务并释放资源 |
| 网页编辑与请求等待 | 浏览器；收到旧回执不自动重发或覆盖较新状态 |

建筑缓存包含下载字节、解码／组合数据与渲染资源等不同层次。数据命中不等于模型或显卡缓冲必然复用；光照、邻居和资源版本改变仍可能需要刷新。逐个玩家视图隔离不能为了复用缓存而取消。

## 版本来源

| 属性 | 含义 |
| --- | --- |
| `program_version` | 程序版本 |
| `data_version` | 总体数据元信息 |
| `protocol_version` | 联机兼容协议 |
| `resource_format_version` | 资源格式元信息 |
| `mc_adapter_version` | MC 平台适配目标 |

这些值来自 [gradle.properties](../gradle.properties)，构建生成运行元信息和 Mod 清单。各领域存储还有自己的 schema/version，应查相应 reader／codec；不能用总 data_version 推断所有旧文件都可升级。文档不重复固定当前协议号。

草稿目前使用 `reality:studio-v4` 与世界 `reality/data/external-editor-v4-draft.json`；`EditorDocumentFormat` 校验上传格式。旧浏览器键和旧草稿文件不自动变成新草稿，不擅删旧数据。

## 数据与恢复

世界规则、草稿、数值和建筑数据使用世界作用域存储；客户端下载缓存使用服务器／世界身份隔离。确切路径由各 store 与路径工具定义，不能把示例目录名当作允许批量删除的清单。缓存清理沿用服务器批准、正在使用内容保护及安全路径检查。

`SafeFileWriter` 在创建目录和替换前检查路径，用同目录临时文件完成写入；优先原子移动，不支持时退普通替换。要求严格原子账本的模块保留自己的更严格实现。

条件背包的非活动方案保存在原生玩家 NBT `ForgeData.reality:inventory_banks`，与实际 Inventory 同一次玩家存档。活动方案只存在于实际 41 格背包，不另存可重复提取的副本。备份必须包含玩家存档，不能只复制 `reality/data`。末影箱、鼠标／合成槽和第三方饰品不属于这 41 格方案。

死亡掉落归属不明时，`uncertainDrops` 与 `reality:inventory_death_hold` 保留恢复证据并阻止自动重放；不能靠清标记解决未知掉落，否则可能重复物品。

## 第三方与验证

Sodium、YSM、语音、AE2 等适配在 compat；支持范围必须结合当前适配器和对应批次证据判断，不能由“共存”推断所有功能都兼容。观察者外观覆盖不能改写其他玩家的原生身份和同步数据。玩家数值的 `playerVisible` 只控制面板显示，不是保密或权限机制。

构建检查依赖方向、模块清单和 JAR 布局。静态检查、单测、隔离网页、真实客户端、多人和性能证据分开记录，见 [开发指引](../CONTRIBUTING.md)。安装只遵循 [交付规则](../DELIVERY_POLICY.md)，自动测试使用隔离环境。
