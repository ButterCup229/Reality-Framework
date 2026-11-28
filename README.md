# Reality Framework

- [Mod 工程](reality-framework-next/)含核心、公共逻辑、NeoForge 平台和可选 Mod 适配；[网页工程](creator-ui-prototype/)负责编辑器，构建时将页面嵌入 Mod。
- [工作入口](AGENTS.md)、[开发指引](reality-framework-next/CONTRIBUTING.md)和[功能模块](reality-framework-next/docs/FEATURE_MODULES.md)说明源码位置与验证方法。依赖与开发工具版本见[工程配置](reality-framework-next/gradle.properties)。
- 安装 Java 21 和 Node.js 后，先在 `creator-ui-prototype/tools/asset-viewer` 目录运行 `npm ci` 安装预览器测试依赖，再在 `reality-framework-next` 目录运行 `.\gradlew.bat build verifyJarJarLayout`。首次构建需要下载 Gradle 和 Maven 依赖。
- 完整测试需要两份 YSM 官方兼容样本。将 `yesstevemodel-neoforge-1.21-2.4.1-release.jar` 和 `ysm-2.6.5-neoforge+mc1.21.1-release.jar` 放入 `reality-framework-next/.compat-reference/`。仅编译成品可运行 `.\gradlew.bat :versions:neoforge-1.21.1:assemble verifyJarJarLayout`。
- 第三方组件及许可证见[第三方声明](reality-framework-next/THIRD_PARTY_NOTICES.md)。
