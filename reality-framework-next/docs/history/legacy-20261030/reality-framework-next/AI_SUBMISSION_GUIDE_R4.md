# 后续 AI 每次完成后的提交指导

提交一个自洽的完整源码 ZIP，加一个仅供玩家安装的 mods ZIP。不要只发修改片段、旧JAR或把个人工作目录整体压缩。

## 源码 ZIP 根目录

```text
README.md                         当前版本、给用户先看什么
AI_HANDOFF.md                     输入基线、用户决策、范围、剩余风险
CODEX_ALL_MODULE_REPAIR_R4.md       本轮参考；新阶段另建自己的修复报告
MODULE_REGRESSION.md              实際命令、退出码、测试数量及失败
ACCEPTANCE_EVIDENCE.md            自动化/真服/实际人工分开
HUMAN_ACCEPTANCE_<版本>.md         不懂代码也能照做的场景
SOURCE_MANIFEST.md                基线、环境、发行物hash
PACKAGE_CONTENTS_SHA256.txt        文件清单hash
core/ common/ versions/           完整源码、测试、资源
gradle/ gradlew gradlew.bat        可构建入口
settings.gradle build.gradle gradle.properties
artifacts/                        只放当前JAR和必需/可选依赖
evidence/<版本>/                  原始测试XML、指定构建/真服日志
docs/history/                     有明确日期的旧报告
licenses/ THIRD_PARTY_NOTICES.md    第三方许可
```

安装 ZIP：mods/当前Reality.jar、mods/可选JEI.jar、安装说明、人工清单、许可。不要装多个Reality版本；不要附 options.txt、个人存档、账号文件、缓存、Java/Gradle运行环境、.git或完整run目录。

## 修复报告每个问题至少写

现象与影响 → 原因 → 精确文件/方法 → 改动原则 → 回归测试 → 实际验证结果 → 未覆盖边界。已经发布但草稿保存失败等部分成功，要明说，不能包装成全成功或全失败。

记录基线 ZIP/JAR 的 SHA256。给出新增与修改文件清单、协议/数据/资源格式是否变化、用户怎么安装、旧数据是否需要迁移。不要制造不真实的Git提交号。

## 完成前检查

1. 从同一源码产出JAR，构建失败不能用旧JAR顶替；归档最后一次exit0的命令日志。
2. tests是XML实际汇总，说明总数与新增数；红测和最终绿测目录分开。
3. NeoForge真服启动/GameTest、图形客户端实际操作、用户人工确认分别列；不能互相代替。
4. 确认JarJar、Mixin、版本元数据；开发测试class不能进入发行JAR。
5. 检查ZIP能打开、所需入口完整、内外JAR hash一致、没有运行缓存和存档。
6. 所有未实现功能/已知风险明确列出。历史需求或蓝图不是完成证明；用户说“全部复查”不是批准把未实现蓝图一次写完。
7. 当前约定：人工由用户操作，AI负责代码和自动化。不要接管用户鼠标或随意改UI大小。遇到大方向不符先说明并请求原作者重做；范围内Bug可自行修复。
