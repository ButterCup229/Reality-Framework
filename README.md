# Reality Framework

Minecraft NeoForge 1.21.1 的卡片式规则、内容与建筑编辑系统。此仓库保存 2026-10-29 完成职责拆分后的源码快照和已验证的 Mod 成品。

## 目录

- `reality-framework-next/`：核心、公共实现、NeoForge 平台、第三方兼容与隔离脚本进程。
- `creator-ui-prototype/`：网页编辑器源码、构建工具和测试。保持与 Mod 工程相邻，构建会自动生成并内嵌页面。
- `deliverables/reality framework.jar`：最新已交付成品，SHA256 为 `30ad0e2eff99f261d94ea8620ab6ec9a03b987ac4222fe366ba64db7460f29c2`。
- `deliverables/*/`：本次重构及相邻阶段的精简验证记录。完整历史日志、修改前后实体备份和游戏测试存档仍保留在原工作区，没有放进此仓库。

## 开发入口

先阅读根目录 [AGENTS.md](AGENTS.md) 和 [开发指引](reality-framework-next/CONTRIBUTING.md)，按 [功能模块说明](reality-framework-next/docs/feature-modules-20261029.md) 定位实现。

使用 Java 21、Node.js 和 Gradle Wrapper。Windows PowerShell 中执行：

```powershell
cd reality-framework-next
# JAVA_HOME 指向本机实际安装的 Java 21。
.\gradlew.bat build --console=plain
```

首次构建需要联网下载 Gradle/Maven 依赖。脚本进程的锁定依赖已随快照保存；需要恢复时可运行 `script-worker/prepare-dependencies.ps1`，按锁定哈希重新下载。依赖已缓存的环境可使用 `--offline`。

## 验证与交付

[本次验证记录](deliverables/service-boundaries-20261029/STATUS.md)：完整构建通过；本轮重跑 2089 条测试记录，其中 2079 通过、10 条按条件跳过；其他 301 条未变化测试复用已有结果。该轮没有执行真实游戏、多人或 FPS 测试。

程序版本为 0.1.0，协议版本为 101。第三方声明见 [THIRD_PARTY_NOTICES](reality-framework-next/THIRD_PARTY_NOTICES.md) 和工程的 `licenses/`。现有 Mod 元数据声明 MIT；项目独立 LICENSE 正文与版权署名仍待明确，本次上传不改变授权声明。

源码以各功能目录为准，生成 HTML 不手工编辑。更新时保留权限、玩家视图隔离、异步会话检查、存储兼容和功能方块数据保护，并执行相关验证。
