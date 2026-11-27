# 怀表 V3.1：镜片拼合与窥视范围修复

2026-09-22。用户反馈全屏窥视卡顿、镜内无变化、主副手大小差异和镜片过窄。

- 三片镜片在展开姿态处于同一平面，中部边缘靠拢，保留约 0.06 模型单位的窄缝、清晰金属包边、独立骨骼及开合动作，避免看成整块玻璃。外侧轮廓加宽，同步修改边框与透明贴图。现为 715 cubes / 15 bones。
- 第一人称双手使用相同 0.78 缩放和 [0,180,0] 方向，取消原先不一致的左右手旋转配置；真实客户端同机位截图可比较。
- 右键一次开、一次关，长按锁定到松手；独立 core_motion 控制器保持机芯转动。表针旋转轴与表盘轴钉对齐。
- 怀表镜面调用现有 PeekSceneSnapshot / PeekTerrain / PeekEntities。普通模式沿用规则及预览数值；没有不同规则条件时镜内外可以相同。演示模式必须显式使用 `/realitypeek demo_timepiece`，不会改真实世界。
- 修复额外渲染占整屏：世界阶段仅保存当前相机数据，在手持模型阶段获取本帧动画镜片顶点，投影后决定像素裁剪和地形剔除范围。绘制保持原渲染距离与原生像素分辨率。
- `/realitypeek off` 关闭后不再因重新开合自动重启；显式启动指令恢复。

## 验证

- 完整 build 通过；新增镜片范围/距离/左右手/屏外回归测试通过。
- RTX 4080 Laptop 隐藏 OpenGL 测试直接编译运行生产镜面着色器，验证第二场景采样、屏幕投影坐标、透明轮廓和镜外像素隔离。
- 独立 `run-timepiece-world-smoke` 使用 GameTest 世界副本，安装与用户客户端相同的 Iris / Sodium；测试专用造景、物品操作不作用于用户存档。
- 客户端本地服务器原生 use 打开副手，实际截图确认镜内金块、镜外泥土/草地；验证关闭、再次打开、off 后不自动开启，以及换至主手。
- 证据：`evidence/timepiece-v3.1/pane-fix-validation.log`、`world-smoke-joined.log`；截图位于 `versions/neoforge-1.21.1/run-timepiece-world-smoke/screenshots`。
- 不将简单测试场景的 CPU 提交耗时当作用户原存档的 FPS 改善证明。首次编译仍可能有峰值；未验证开光影或多人发布。现有窥视仍限单人创造。

## 使用

`/give @s reality:timepiece`，F 换副手，主手留空后右键开合。

`/realitypeek demo_timepiece`：金块/钻石块/羊的显式演示。

`/realitypeek timepiece`：恢复已发布规则与 set 预览数值；`/realitypeek status` 查看模式和耗时，`/realitypeek off` 关闭。
