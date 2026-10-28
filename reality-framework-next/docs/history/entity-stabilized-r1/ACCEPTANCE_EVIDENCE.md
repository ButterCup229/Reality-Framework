# ACCEPTANCE EVIDENCE — 实体系统稳定化

本报告仅记录2026-09-19至20本次执行。不继承旧M4文档的真人联机通过结论。

## 证据分层

| 层级 | 实际结果 | 文件 |
| --- | --- | --- |
| 干净构建/测试 | exit0；29任务；413JUnit全通过 | MODULE_REGRESSION.md、evidence/VERIFICATION_SUMMARY.md、evidence/junit/ |
| 真服自动化 | 2/2 GameTests通过；两名FakePlayer | evidence/logs/entity-gametest-latest.log |
| 真实客户端操作 | 开发客户端，单人测试世界；已正常退出保存 | evidence/logs/client-latest.log及下列截图 |
| 两名真人/双实际客户端 | 本轮未执行 | 由ENTITY_CREATOR_PLAYER_GUIDE.md指导下一步 |
| 独立发行JAR安装实例 | 本轮未执行；已校验打包结构 | SOURCE_MANIFEST.md与artifacts/ |

## 实机记录

最终客户端约于2026-09-19 23:52:48启动，2026-09-20 00:00:52退出。操作者为Codex电脑操作，不能标成用户最终人工签收。

独立测试世界：New World。真实成年牛UUID：c55b2c2b-4748-4db5-8551-dc2c2be61a9a。使用NoAI/NoGravity/PersistenceRequired固定样本，仅用于UI和显示；不拿它证明自动追击。

以权杖为“这一只”保存observer@reality:san <=100阶段，伪装minecraft:zombie，最大显示生命100，发光开。重新启动整个客户端后确认配置仍在。

| 项目 | 实机结果 |
| --- | --- |
| 权杖入口/模型 | 给物品成功，右键实体可打开编辑器 |
| 保存后重启 | 同一UUID保持配置；僵尸外观、白色轮廓、100.0/100.0 |
| 范围切换 | “所有同类”读到空配置，切回“这一只”原阶段保留 |
| 编辑器可读性 | 修复重复背景模糊后，标题、标签与绿色服务端成功回执清晰 |
| 明确关闭发光 | true改false，保存有回执；回世界轮廓消失，伪装与生命显示保留 |
| 真实攻击同步 | 左键实际攻击一次后100.0/100.0变为99.0/100.0 |
| 正常关服 | Alt+F4后服务端保存玩家、世界、各维度chunks，客户端任务exit0 |

## 原生F2截图

1. evidence/screenshots/01-restart-model-glow-health.png  
   原名2026-09-19_23.57.25.png：重启后的僵尸模型/发光/100满血。
2. evidence/screenshots/02-editor-save-success.png  
   原名2026-09-19_23.59.23.png：清晰UI、发光关、绿色保存成功回执。
3. evidence/screenshots/03-real-hit-health-99.png  
   原名2026-09-20_00.00.36.png：发光已关、真实攻击后99生命。

截图是原始文件复制，无图像编辑；单幅截图不能独立证明整个重启或保存过程，结合当次操作记录与日志使用。

## 实机发现并闭环的问题

- 绵羊Brain未注册ATTACK_TARGET，原先无条件读记忆导致tick崩溃：先检查REGISTERED，新增真服回归，最终重入正常。
- 新玩家默认SAN没有显式存储，snapshot读取导致规则不触发：改Holder.has/get延迟读取，真服B保持未写变量仍命中默认值，实机重新保存有效。
- Screen.render再次画背景导致标签/回执模糊：背景只绘制一次，再画控件，截图02可见结果。
- JEI查询未初始化screen的0×0区域：初始化前返回空几何，修复相关日志问题。

## 未通过不等于未执行

以下是**尚未执行**，不是暗示已发现失败：双实际客户端LAN、跨维度/换存档UI、动态高密度、特殊Brain/Boss、第三方实体和血条、真实长时障碍追击、独立发行实例。

交付结论：可进入玩家双人体验验收。任何正式里程碑放行以对应完整范围和用户体验反馈为准，不借用旧报告替本轮签收。
