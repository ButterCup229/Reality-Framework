# Reality Framework

Minecraft 的卡片式创作 Mod：在网页中编辑对象、条件、触发和效果，由游戏端校验并执行；建筑和玩家外观可以按观看者的规则呈现不同状态。

当前开发工程是本目录，网页源代码在相邻的 [creator-ui-prototype](../creator-ui-prototype/README.md)。目标平台为 NeoForge / Minecraft 1.21.1，开发使用 Java 21。程序、协议与资源版本统一以 [gradle.properties](gradle.properties) 为准；依赖版本由构建脚本维护。

## 从这里开始

| 目的 | 文档 |
| --- | --- |
| 使用卡片、理解保存／应用／启停 | [使用约定](docs/USAGE.md) |
| 修改代码、选验证命令 | [开发与维护](CONTRIBUTING.md) |
| 找功能包及公共接口 | [功能模块](docs/FEATURE_MODULES.md) |
| 理解草稿到游戏的执行过程 | [创作与执行链](docs/AUTHORING_PIPELINE.md) |
| 层级、版本、线程与数据边界 | [架构说明](docs/ARCHITECTURE_AND_VERSIONS.md) |
| 查最近改动和验证范围 | [变更记录](CHANGELOG.md) |
| 打包名称、备份和安装目标 | [交付规则](DELIVERY_POLICY.md) |
| 其他说明与旧记录 | [文档索引](docs/README.md) |

## 工程组织

`core` 保存不依赖游戏的领域模型和求值；`common` 提供编译、存储和共享服务；`versions/neoforge-1.21.1` 接入游戏；`compat/neoforge-1.21.1` 放第三方 Mod 适配；`script-worker` 运行独立脚本进程。对用户仍交付一个 `reality framework.jar`。

网页负责编辑和预览交互，服务端负责权限和实际执行，客户端负责玩家看到的画面。网页预览、静态检查和构建成功都不等于真实游戏或多人验证完成。

## 构建

安装 Java 21 和 Node.js，在本目录运行 `./gradlew.bat build --console=plain`。已有完整依赖缓存时可加 `--offline`。构建会生成并内嵌网页，检查模块边界和 JAR 布局；分项验证见开发指引。

交付文件位置和安装步骤只在交付规则中维护，避免不同文档给出不同目标。不要用历史阶段的打包脚本发布当前源码。

## 许可

项目元数据声明 MIT；第三方组件见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 和 `licenses/`。根目录目前尚缺项目自身的独立 LICENSE 正文，正式对外发布前需确认版权署名并补齐。
