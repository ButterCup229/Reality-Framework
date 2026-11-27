# Reality Framework 网页编辑器

这是当前活跃网页源代码目录，与相邻 [Mod 工程](../reality-framework-next/README.md) 配套。现行功能契约见 [使用约定](../reality-framework-next/docs/USAGE.md) 和 [创作执行链](../reality-framework-next/docs/AUTHORING_PIPELINE.md)。

## 运行与构建

Windows 可运行 `启动界面.cmd`；或使用 Node.js 执行 `node start-ui.cjs`。这是独立草稿编辑入口，不能伪装成已连接游戏。读取、应用、生成等游戏操作必须经过游戏打开的授权桥接。

```powershell
node .\build-ui.cjs
node ..\reality-framework-next\tools\test-editor.cjs --report ..\deliverables\本次任务\ui-tests.json
```

Mod 完整构建会重建并内嵌页面。`index.html` 和 `studio-generated.html` 是生成物，不直接编辑。修改后须检查真正的打包页面，而不是仅验证源文件能解析。

## 源码入口

| 路径 | 职责 |
| --- | --- |
| `ui-modules.json` | 活跃模块及装载顺序，新增模块必须登记 |
| `features/workspace/` | 项目、画板、持久化、请求、选择／菜单与组件身份 |
| `features/content/`、`features/building/` | 对象内容与建筑的各自库、编辑和操作 |
| `features/assets/` | 外观子卡、模型／贴图、旧数据迁移和素材 |
| `features/conditions/`、`triggers/`、`effects/` | 条件、事件组合、目标与效果 |
| `features/player/`、`variables/`、`world/` | 玩家、数值数据库和世界设置 |
| `features/media/`、`scripts/` | 视听、语音／屏幕效果、代码卡 |
| `studio-shell.html`、`editor-host-template.html` | 独立页面壳与游戏授权页面壳 |
| `build-ui.cjs` | 按清单拼装页面 |
| `start-ui.cjs`、`server-runtime.cjs`、`serve.cjs` | 本地启动与服务入口 |
| [素材查看器](tools/asset-viewer/README.md) | 独立素材查看器的构建说明 |
| `features/media/prfpset-import.cjs`、`canvas-prfpset-import.js` | PR 参数检查／转换与隔离交互；[兼容范围](../reality-framework-next/docs/AUDIO_PRESETS.md) |

目录路径未写 `features/` 的同级列名也以 `features/` 为根。根目录的旧版本脚本不自动成为活跃入口；是否加载以清单和构建器为准。

## 修改规则

- 公共纯逻辑与界面操作分开，UI 默认值、前端校验和游戏编译要同步。
- 外观只有一张子卡，内部划分模型与贴图；不要恢复两套重复设置。名称卡、对象子卡和效果动作的语义各自保留。
- 普通命令复用 `RFEditorRequests`。请求先登记再发，按来源／类型／ID 配对，超时不自动重试写操作。
- 自动保存使用 revision 和合并队列，不用“应用到游戏”代替草稿保存。组件选择不破坏整张画板；跨画板粘贴和独立规则保留稳定身份。
- 测试按 [开发指引](../reality-framework-next/CONTRIBUTING.md) 选择。浏览器测试使用隔离页面／模拟桥接，报告放本批目录，不接真实游戏草稿。

旧版说明与 REVIEW_NOTES 已进入 [历史归档](../reality-framework-next/docs/history/legacy-20261030/README.md)。测试截图、日志和许可文件保留原位置；历史验证不自动证明当前网页或多人游戏已验收。
