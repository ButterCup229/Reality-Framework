# 第三方组件说明

历史 2026-09-20 交付曾独立附带 Just Enough Items（JEI）19.21.0.247，作者 mezz，MIT License。未修改 JEI，未将其嵌入 Reality 的 JarJar；以下是该次附件记录，不代表每次当前 JAR 都附带 JEI。

- 文件：jei-1.21.1-neoforge-19.21.0.247.jar，1,442,319 bytes。
- SHA256：413680B163B2F4477409512E393B7F33133C4C395D55BBDF877791008B3EF702。
- 发布仓库：https://maven.blamejared.com/mezz/jei/jei-1.21.1-neoforge/19.21.0.247/jei-1.21.1-neoforge-19.21.0.247.jar
- 项目：https://github.com/mezz/JustEnoughItems
- 许可原文来源（2026-09-20读取）：https://raw.githubusercontent.com/mezz/JustEnoughItems/1.21.1/LICENSE.txt
- 包内许可：licenses/JEI-MIT.txt。JAR 自身 META-INF/neoforge.mods.toml 声明 MIT。

这是客户端创作辅助组件，不是 Reality 核心依赖。core/common 仍为纯 Java，版本适配层 compat/jei 负责可选集成。Minecraft、Java、NeoForge 安装环境及其缓存不打入本次 ZIP；请通过正规启动器安装对应环境。

## 2026-10-30 音效研究与可选适配

本轮检查了 Signalsmith Stretch（https://github.com/Signalsmith-Audio/signalsmith-stretch ，MIT）、TarsosDSP（https://github.com/JorenSix/TarsosDSP ，GPLv3）及 Rubber Band（https://github.com/breakfastquay/rubberband ，GPLv2-or-later／商业许可）。本轮未复制或引入这三者代码／库，不提供它们的预设或工程格式兼容。基础滤波、回声、调制与失真使用自行实现的公开数学算法；变调复用本项目已有算法，并按采样率调整窗口。

Sound Physics Remastered（https://github.com/henkelmax/sound-physics-remastered ，所检查发行 JAR 声明 GPL）与 Simple Voice Chat 是用户单独安装的可选 Mod。本项目只添加接口适配，未修改、复制或随包分发它们的实现。Sound Physics 适配仅读取其直达声计算参数，并独立合成本项目的过滤贡献；保留其空间声学与混响。许可调查不等同于给这些第三方项目重新授权。

## 2026-10-31 JSyn 混响算法适配（实际包含）

- 来源：[philburk/jsyn](https://github.com/philburk/jsyn)，固定源码树 `76ff1df6c93812da79fbaf65bf8c9239d5f9efa8`；`PlateReverb.java`、`AllPassDelay.java`、`SimpleDelay.java`、`PseudoRandom.java`。
- Apache License 2.0；原作者版权头保留。授权正文和 NOTICE 在 [licenses/JSyn-Apache-2.0.txt](licenses/JSyn-Apache-2.0.txt)、[licenses/JSyn-NOTICE.txt](licenses/JSyn-NOTICE.txt)，并随 common JAR 放入 `META-INF/licenses/`。
- 适配位于 `common/.../creator/media/dsp/`：包重定位，去掉合成器端口、调度、设备依赖，增加采样率缩放和每流固定种子，立体声混响槽折合为当前单声道契约。保留 Dattorro figure-eight、扩散系数和上游衰减映射；原 JSyn 引擎与音频线程未打入。
- 其余新增基础滤波、动态、调制属于本项目实现；CloudSeedCore（MIT）、Airwindows（MIT）、DSPFilters（MIT）、Signalsmith Basics／Stretch（MIT）、OpenAL Soft（LGPL）、sndfilter 只用于研究取舍，没有复制其源码或引入依赖。sndfilter 顶层 0BSD 声明不替代其派生源文件来源审核。
- 研究列表与接入边界见 [音效说明](docs/AUDIO_PRESETS.md)。未引入 GPL 音频库或 PR 的闭源插件实现；格式映射不等于重新授权第三方预设素材。


## 2026-10-31 高级音频适配（实际包含）

- [NARA-WPE](https://github.com/fgnt/nara_wpe/blob/master/nara_wpe/wpe.py) 的 `OnlineWPE`，MIT，Copyright (c) 2018 Communications Engineering Group, Paderborn University。Java 移植保留复数递推，限定单声道／有界维度，使用预分配数组，增加静音／数值状态保护。许可见 [Nara-WPE-MIT.txt](licenses/Nara-WPE-MIT.txt)，随 common JAR 放入 `META-INF/licenses/`。
- [Project Nayuki FFT](https://github.com/nayuki/Nayuki-web-published-code/blob/master/free-small-fft-in-multiple-languages/Fft.java)，MIT，Copyright (c) 2020 Project Nayuki。采用 radix-2 部分，固定尺寸和查表、去除其他变换入口、逆变换归一化。源码保留原版权头，许可见 [Nayuki-MIT.txt](licenses/Nayuki-MIT.txt)，随 common JAR 放入 `META-INF/licenses/`。
- 本轮读取的上游源码原件、SHA256 和对照夹具生成命令保留在 `../deliverables/audio-advanced-20261031/`，以原件哈希固定本次依据，不把可变 master 当版本号。
- Signalsmith Stretch 的音高／包络分离设计、SpeexDSP 的谱域降噪、liquid-dsp 与 r8brain 只用于研究。未集成这些项目的原生引擎或复制其实现；未引入 TarsosDSP／Rubber Band 的 GPL 代码。WSOLA、频谱映射／Wiener、去齿音／分段动态和分区卷积控制代码为本项目实现。

## Sophisticated Backpacks 可选接口适配（2026-11-15）

- 作者 P3pp3rF1y；[官方项目](https://github.com/P3pp3rF1y/SophisticatedBackpacks)，[许可证](https://github.com/P3pp3rF1y/SophisticatedBackpacks/blob/1.21.x/LICENSE.md)：All Rights Reserved。Sophisticated Core 另由其项目许可证约束。
- RF独立编写反射API桥、会话检查及测试，使用公开PlayerInventoryProvider、BackpackContext、BackpackWrapper/BackpackStorage接口；没有复制或打包第三方实现，也不附送、重发布其JAR。
- 隔离依赖版本及官方下载哈希保存在 `../deliverables/building-container-isolation-20261115/reference/`；正式JAR不包含这些依赖。安装者自行获取与当前适配版本相符的正版发布包。
