# 源码职责与文件结构

本轮仅整理 Codex 本地工程；不覆盖 Gemini 工程、不部署客户端。不是拆成多个必须分别安装的 Mod。

```text
core/                         纯领域模型、身份、规则契约；不依赖 MC
common/                       跨平台运行、编译、存储、纯数据计算和可选诊断
script-worker/                隔离的 JavaScript 工作进程
versions/neoforge-1.21.1/      MC 1.21.1 / NeoForge 世界、网络、渲染适配
compat/neoforge-1.21.1/        该平台上的可选 Mod 桥接、Mixin、对应测试
build-logic/                  构建边界、开发运行配置、发行校验
tools/                        测试、采集、打包工具
docs/                         文档
evidence/                     每次验证的原始记录，不打进 JAR
```

`core` 是最内层，`common` 依赖它。版本适配依赖二者。兼容实现依赖对应版本适配：
目前通过 `compat.gradle` 注册额外源码／资源／测试根，一起编译进版本适配 JAR。
这是**真实的源码职责拆分，不是独立的 Gradle 兼容模块**；强拆模块会产生适配层与兼容桥接之间的循环依赖。

本轮移动 Axiom、Ad Astra、Jade、语音、YSM、渲染器兼容选择及 Sodium 桥接，共 27 个生产 Java 文件、
2 个测试文件和 1 个资源文件。Java 包名、Mixin 全限定名、资源名、依赖版本均不变。
GeckoLib 是当前必要的渲染依赖，仍留在版本适配；可选依赖与隔离兼容测试入口移入 `compat.gradle`。
不搬动存档、run-*、缓存、历史包与证据，不用目录整理顺便删除用户数据。

构建自动执行：

- `verifyArchitectureBoundaries`：核心／公共层不能反向依赖 MC／NeoForge。
- `verifyCompatSourceLayout`：源码根存在、没有重复 Java／资源、兼容包不回流旧目录。
- `verifyJarJarLayout`：核心和公共 JarJar、编辑器、JS 隔离运行时、兼容 Mixin 和关键入口实际进入发行包。

未来服务器插件（Paper 等）属于**平台适配**，不是 `compat` 中的可选 Mod 桥接。
实施时另建 `platforms/<服务端平台>-<版本>/`，复用核心与公共层；目前没有实现插件端，
也不为尚不存在的功能创建空模块或伪装为已兼容。

证据入口：`evidence/layout-and-stage-metrics-20261021/`。
移动前后源码哈希、编译类哈希和构建／回归结果分开保存；格式变化与逻辑变化分开核对。
