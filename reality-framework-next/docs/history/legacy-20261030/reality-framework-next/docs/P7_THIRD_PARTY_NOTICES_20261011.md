# 本次交付的第三方组件

本文件对应 `Reality-Framework-Map-Build-20261011-p68`，不是早期含 JEI 的阶段 ZIP 清单。

- **GeckoLib 4.9.3**：独立放在 `mods`，未经修改；原始许可保留在其 JAR 内的 `GECKOLIB_LICENSE`。它是当前 Reality 必需依赖。
- **JavaScript 独立执行环境**：Reality JAR 内的 `META-INF/reality/javascript/runtime.zip` 保留原始依赖 JAR、`THIRD_PARTY_NOTICES.md`、`dependencies.lock.json`、原始 POM 和 `licenses/`。包含 GraalJS／Polyglot／Truffle／SDK 24.1.2、shadowed ICU4J 及 Gson 2.10.1。分别遵循原始 UPL／MIT、Unicode／ICU、Apache 等适用条款，不将所有传递依赖描述为同一许可。该环境不直接放进游戏 classpath。
- **JNA 5.14.0**：宿主使用 Minecraft 已提供版本，不随本包重复分发；项目按 Apache-2.0 选项使用。
- **Three.js**：编辑器预览用，MIT 许可原文在 `独立编辑器/THREE-LICENSE.txt`，也随游戏内编辑器资源保留。
- **Minecraft 预览素材**：来自本机 Minecraft 1.21.1 的模型／纹理与派生预览几何，归 Mojang AB／Microsoft 所有，不属于 Three.js MIT 许可；详见 `独立编辑器/VANILLA-RESOURCES.txt`。本项目非官方产品。

Minecraft、NeoForge、Java、Node.js、Iris、Sodium、Complementary 及 JEI 均未作为独立安装文件附带本包。请使用合法游戏安装与各组件官方发布来源；Iris／Sodium／光影仅为客户端可选项，不能放进专用服务端。

文件哈希见 `SHA256SUMS.txt`。本清单不能替代原始许可，也不表示任意第三方版本已经完成兼容验证。
