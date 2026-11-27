# Reality Framework

Minecraft 1.21.1 / NeoForge 的卡片式创作 Mod。可以在网页画板上编辑玩家、物品、建筑、条件、触发和效果，然后在游戏中应用。

[下载已验证的 reality framework.jar](deliverables/reality%20framework.jar) · [使用说明](reality-framework-next/docs/USAGE.md) · [变更记录](reality-framework-next/CHANGELOG.md)

当前交付包的 SHA256 为 `46481374239e72dd61509b62e0c312bcc4e9aaf65c011e9196ae56ac83bcff3a`。死亡拦截的接线与验证见[画板示例](reality-framework-next/docs/AUTHORING_PIPELINE.md#玩家死亡拦截)和[隔离游戏服记录](deliverables/player-death-policy-20261127/STATUS.md)。

## 开发

- [Mod 工程](reality-framework-next/)含核心、公共逻辑、NeoForge 平台和可选 Mod 适配；[网页工程](creator-ui-prototype/)负责编辑器，构建时将页面嵌入 Mod。
- [工作入口](AGENTS.md)、[开发指引](reality-framework-next/CONTRIBUTING.md)和[功能模块](reality-framework-next/docs/FEATURE_MODULES.md)说明源码位置与验证方法。依赖与开发工具版本见[工程配置](reality-framework-next/gradle.properties)。
- 安装 Java 21 和 Node.js 后，先在 `creator-ui-prototype/tools/asset-viewer` 目录运行 `npm ci` 安装预览器测试依赖，再在 `reality-framework-next` 目录运行 `.\gradlew.bat build verifyJarJarLayout`。首次构建需要下载 Gradle 和 Maven 依赖。
- 完整测试需要两份 YSM 官方兼容样本。将 `yesstevemodel-neoforge-1.21-2.4.1-release.jar` 和 `ysm-2.6.5-neoforge+mc1.21.1-release.jar` 放入 `reality-framework-next/.compat-reference/`。仅编译成品可运行 `.\gradlew.bat :versions:neoforge-1.21.1:assemble verifyJarJarLayout`。
- 第三方组件及许可证见[第三方声明](reality-framework-next/THIRD_PARTY_NOTICES.md)。
