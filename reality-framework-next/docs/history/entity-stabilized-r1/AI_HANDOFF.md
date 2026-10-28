# AI HANDOFF — 实体系统稳定化

日期：2026-09-20。状态：TECHNICAL_VERIFIED_PENDING_TWO_PLAYER_ACCEPTANCE。

## 本次来源与职责

以用户提供的 reality-framework-entity-system.zip 为基础，在独立 reality-framework-entity 目录修复、验证。不是重新实现整个框架，也不以历史 M4 交接结论替代此次验收。原包未修改，原四份交接文档保留于 docs/history/entity-input-handoff/。

本次稳定实体编辑、局部发布、玩家专属属性解析/同步、共享生命比例、区别目标/交互、JEI 实体选择与生成扣物品，补齐真实服务器及客户端证据。

## 用户确认的产品规则

- 同一实体：同一 UUID、位置、移动速度、路径、死亡结算。
- 按玩家变化：外观、名称、发光、满血计量、实体对该玩家的伤害倍率、右键权限和攻击态度。
- 共享剩余比例：满血 A100/B200，A 有效伤害50后剩50/100；B再有效伤害50后剩25/50。
- 允许主动追 A、忽略 B。原配置都是可重建测试配置，不需要旧实体格式迁移。
- 只将实际测过的内容标为通过；两名 FakePlayer 不等于两个真实客户端。

## 修复索引

详细位置和原因见 CODEX_ENTITY_REPAIR_AND_HANDOFF.md。优先读：

1. common 的 EntityRuleEditorService、RulePublishService.publishScoped：范围隔离、owned ID、版本冲突、高级规则保护。
2. EntityEvaluationContext、EntityRuleResolver/Index：默认变量存在性、逐属性优先级、显式 false。
3. core 的 SharedEntityHealth + NeoForge EntityCombatHooks：原生 HP 唯一真值。
4. EntityAttitudeHooks：单一近战目标、IGNORE 拦截、Brain memory 注册检查。
5. EntityProjectionTracker/ClientEntityProjectionCache/ClientEntityVisualManager：服务端解析结果、生命周期、失败回退。
6. RealityEntityEditorScreen：服务端回执、独立草稿、单次背景渲染，避免标签再次被模糊。

## 当前验证结果

- 最终 clean build + runEntityTest：exit 0，BUILD SUCCESSFUL，29 个任务（26 执行，3 up-to-date）。
- JUnit：413 项、108 套件；0 失败/错误/跳过。core91 / common201 / adapter121。
- 真服：2/2 GameTests，含两名 FakePlayer 共享比例/死亡/目标/交互及生成事务测试。
- 单客户端实机：权杖入口、个体/同类读取分离、配置重启保留、僵尸伪装、发光开关、清晰保存回执、攻击后100→99显示更新。
- JAR：core/common JarJar 与元数据存在；客户端 mixin/权杖模型存在；不含 EntitySystemGameTests 开发测试类。
- 双人真实客户端 LAN、跨维度实机、高密度、第三方实体全面兼容：尚未验证。发行 JAR 已检查结构；本轮实机运行的是同源开发启动，不冒称独立发行实例实测。

## 后续工作和禁止漂移项

先按 ENTITY_CREATOR_PLAYER_GUIDE.md 交给两位真实玩家体验。若再修改行为，需重跑自动化并重测受影响 UI，不沿用旧截图声称新构建通过。

不得增加第二套实体生命数据、按玩家改变真实移动属性，或让客户端独立决定伤害/交互。无玩家归因的原生伤害、治疗、动作和事件 damage_amount 仍按原生单位。模型不改变真实碰撞箱。

HOSTILE 为32格内基础近战；NoAI不追，创造/旁观不选；IGNORE不等于环境/溅射免疫。高级规则不能无损往返时保护性禁用编辑，不静默覆盖。协议2，两端同包。

本轮没有实现完整物品—方块—实体—掉落闭环、专属恐怖AI或全部蓝图。历史模块仅回归现有自动化，不宣称逐项重做人工验收。
