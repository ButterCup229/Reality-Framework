# 音效预设与 PR 参数转换

音频、BGM、视频音轨与 Simple Voice Chat 发言／收听使用每流独立的 PCM 处理器。JSON 描述处理顺序与数值，不包含可执行代码。原版／其他 Mod 的 MC 播放通道使用原生增益、低通与高通；不把此处所有软件效果混同为游戏总线能力。

## 已有算法与选择

| 项目 | 核对的源码／许可 | 当前使用方式 |
| --- | --- | --- |
| [NARA-WPE](https://github.com/fgnt/nara_wpe) | `OnlineWPE`，MIT | 实际移植单声道复数预测／逆协方差递推；固定数组，增加静音和非有限状态保护 |
| [Project Nayuki FFT](https://github.com/nayuki/Nayuki-web-published-code/tree/master/free-small-fft-in-multiple-languages) | `Fft.java`，MIT | 实际采用 radix-2 核心；固定尺寸、预计算表、归一化逆变换 |
| [SpeexDSP](https://github.com/xiph/speexdsp) | `preprocess.c`，BSD | 研究降噪；其部分去混响代码禁用，未将其当成可用引擎；未复制源码 |
| [JSyn](https://github.com/philburk/jsyn) | PlateReverb、AllPassDelay、SimpleDelay、PseudoRandom；Apache 2.0 | 实际适配混响槽，保留许可及修改声明，去掉音频设备与线程 |
| [CloudSeedCore](https://github.com/GhostNoteAudio/CloudSeedCore) | ReverbChannel：早期多抽头、扩散、最多 12 条延迟线及后期滤波；MIT | C++ 混响核心可参考，未引入；Cloud Seed 2 插件界面本身不是开源 |
| [Signalsmith Basics](https://github.com/Signalsmith-Audio/basics)、[Stretch](https://github.com/Signalsmith-Audio/signalsmith-stretch) | 混响／动态及变调／语速／共振峰；MIT | 候选 C++ 后端，当前无 JNI／原生依赖，未宣称获得其变调质量 |
| [Airwindows](https://github.com/airwindows/airwindows) | ChorusProc：调制延迟插值与高频补偿；MIT | 参考工程取舍，未复制；当前合唱为有界插值延迟实现 |
| [DSPFilters](https://github.com/vinniefalco/DSPFilters) | RBJ.cpp；MIT | 核对常见 biquad 设计；本项目按公开公式实现参数 EQ |
| [sndfilter](https://github.com/velipso/sndfilter) | compressor.c；仓库声明 0BSD，含其他来源线索 | 不引入，派生源码仍须逐项审核，不能只看顶层许可 |
| [Sound Physics Remastered](https://github.com/henkelmax/sound-physics-remastered) | 世界射线／材质遮挡与 OpenAL EFX 混响；GPLv3 | 用户独立安装，可选接口适配；不复制世界扫描、不接管其混响发送槽 |
| [OpenAL Soft](https://github.com/kcat/openal-soft) | OpenAL EFX；LGPL | 沿 MC 已有底层音频能力；未复制或另带库 |
| [TarsosDSP](https://github.com/JorenSix/TarsosDSP)、[Rubber Band](https://github.com/breakfastquay/rubberband) | GPLv3；GPLv2-or-later／商业许可 | 研究功能，不引入代码或库 |

实际 JSyn 源码固定树与完整许可见 [第三方声明](../THIRD_PARTY_NOTICES.md)。本轮 Sound Physics 的结构研究读的是 master；当前适配目标仍为先前核对的 `1.21.1-1.5.1`，不是对其所有发行版的验收。

## 可组合处理

| 处理 | JSON 类型 |
| --- | --- |
| 旧版一阶低通／高通、回声、颤音、失真 | `lowpass`、`highpass`、`echo`、`tremolo`、`distortion` |
| dB 增益、可设 Q／级数的二阶滤波 | `gain_db`、`lowpass2`、`highpass2` |
| 峰值 EQ、低／高架、陷波 | `peaking_eq`、`low_shelf`、`high_shelf`、`notch` |
| 软拐点压缩、带迟滞噪声门、采样峰值限幅 | `compressor`、`noise_gate`、`limiter` |
| 合唱、镶边、JSyn 板式混响 | `chorus`、`flanger`、`reverb` |
| 低位深／采样保持、环形调制 | `bitcrusher`、`ringmod` |
| 频谱变调、独立共振峰与共振峰保持 | `spectral_voice` |
| 频谱降噪、在线 WPE 去混响 | `spectral_denoise`、`dereverb` |
| 去齿音、三频段压缩、外部侧链压缩 | `deesser`、`multiband_compressor`、`sidechain_compressor` |
| 分区 FFT 卷积混响／滤波 | `convolution` |

参数上下限和默认值由 core `AudioEffectTypes` 与网页 `audio-effects.cjs` 校验。UI 展示单位；整数参数（级数、位深、采样保持）拒绝小数。频率随实际采样率限制在 Nyquist 以内，不凭高频参数生成不存在的频段。

v1 继续接受原 5 类、最多 8 段；v2 最多 16 段，其中混响最多 2 个、回声延迟合计最多 1000 毫秒。旧格式不得夹带新类型。v2 在各段之间保留浮点余量，末尾统一量化，避免先放大再衰减导致中间 PCM 截断；最终过载仍可能削波，可在末尾使用 limiter。限幅器是 sample-peak，不是真峰值／广播响度处理器。

`reverb` 保留算法混响，另有 `convolution` 接收用户 IR。旧“变调”滑块保留轻量算法；新增 `spectral_voice` 用独立 Java phase vocoder 和平滑对数谱包络控制音高／共振峰，不是 Signalsmith 原生引擎。两处音高会叠加，通常选其中一种。当前媒体导入沿用单声道 22050 Hz PCM16；语音 48000 Hz。处理不会恢复导入时已丢失的立体声或频率细节。

新预设：[深水闷声](examples/audio-presets/deep-water.json)、[大厅](examples/audio-presets/hall.json)、[清晰人声](examples/audio-presets/clear-voice.json)。它们是本项目参数组合，不冒充任何商业软件预设。

## 高级音效 v3

目前共 27 类处理。v3 同样最多 16 段，另限 1 个 IR 卷积、3 段频谱处理、整链 64 个关键帧。IR 为内嵌 PCM16，最多 32768 采样且不超过 1.5 秒；网页接受单／双声道 PCM16 或 Float32 WAV，导入转换成单声道 22050 Hz，最长约 1.486 秒。JSON 不接受路径、URL 或可执行插件。没有导入 IR 时使用单位脉冲，不凭空生成房间。

### 变速与自动化

可导入示例：[低沉共振峰](examples/audio-presets/deep-formant.json)、[轻度人声修复](examples/audio-presets/voice-repair.json)、[语音压低 BGM](examples/audio-presets/dialogue-ducking.json)、[三秒逐渐变闷](examples/audio-presets/muffled-transition.json)。

- 音频／BGM 在“导入音频预处理”设置 0.5～2 倍语速后重新导入，以 WSOLA 改变时长、保持音高；结果仍最多 180 秒。它是有限音频导入处理，不持续减速无限麦克风流；视频禁止非 1 倍预处理，避免声画漂移。
- 每个支持的效果下可增加参数曲线。当前支持增益；二阶低／高通的频率和 Q；峰值 EQ 的频率、Q、增益；频谱音高／共振峰；侧链阈值、比例、补偿；去齿音阈值、最大衰减。每效果最多 4 条曲线，每条 1～16 点、0～1800 秒，线性插值，端点外保持。
- 音轨按播放位置计时，暂停后继续、跳转后从对应位置取值；重播／循环重新开始。有限流补偿频谱／卷积算法延迟并保持素材长度，处理器间时钟扣除上游延迟。语音从每段连续通话流开始计时，长停顿／策略变化仍沿用原历史重置规则。

### 侧链与实际播放

检测源：0＝当前输入，1＝本地允许发出的麦克风信号，2＝本地允许收听的语音，3＝正在播放的视听音轨合成电平。它只读已有的电平，不录音、不请求开麦、不按玩家名选择远端音频、不改变收发权限。电平停止更新 200 毫秒后失效。

媒体的外部侧链必须位于链末尾，运行在播放进度上并调整原生音量，避免 MC 提前解码数秒导致过早压低 BGM；不在播放／暂停时不发布活动电平。媒体只保留 20 毫秒 RMS 格，不保存重复 PCM；使用现有客户端播放时钟，非设备采样级同步，界面／游戏卡顿也会影响控制时机。语音侧链直接在音频回调处理。

### 算法延迟与听感

媒体侧链通过原生音量调整输出，仍受 MC 音量上限约束；主要用于压低／恢复音轨，正补偿增益不能绕过该上限。

48000 Hz 实时语音：每个频谱变调阶段增加约 42.7 毫秒，降噪／WPE 各约 21.3 毫秒，分区卷积约 10.7 毫秒；串联相加，另有原语音插件和设备延迟。有限媒体可预读补偿这些算法延迟，但仍需初次计算；为保持素材长度，素材结束后的混响尾音不会自动延长音轨。IR 的预延迟是用户要求的声效，不属于被移除的算法延迟。

降噪为最小统计＋Wiener，WPE 为单声道在线预测，频谱变调为基础相位声码器；没有神经网络降噪、瞬态锁相或专业 DAW 的听感保证。强参数可能损害音乐瞬态或人声，质量需要按素材调节。算法测试证明信号变化和数学对照，不代替真实听音。

## `.prfpset` 的实际兼容范围

文件使用 `PremiereData Version="3"` 的对象引用 XML。已参考 Adobe 的示例以及公开低通／高通、参数 EQ 与语音预设文件；外部文件只用于本地格式核对，不随成品分发。生产测试使用原创简化夹具。

1. 选择预设及其声道版本。单声道／立体声／5.1 常是替代版本，不能把三套全部串联。
2. 按原顺序显示各效果和原参数；优先读取 StartKeyframe，而非可能陈旧的 CurrentValue。
3. 对已确认的 `Internal Lowpass`／`Internal Highpass` 实际 Hz 参数映射为二阶滤波。归一化值、反向值必须填写实际频率；不能因单位标着 Hz 就把 0.25 直接当 Hz。
4. 关键帧、插件私有状态、第三方插件、未识别布局必须手动替代或明确跳过。不会静默忽略后显示“完全兼容”。PR 与本项目算法不同，参数转换不承诺相同听感。
5. 完整通过后才能写回卡片或导出可执行预设 `reality.audio-preset`。原参数报告 `reality.prfpset-report` 只供查看，不能当音效执行。取消或卡片已切换时不写回，不自动应用到游戏。

XML 输入上限 2 MiB／50000 节点／32 层，拒绝外部实体、DTD、重复属性／身份、失效引用与重复效果引用。输出 JSON 上限 128 KiB；不会访问 Adobe 服务、执行表达式或加载 DLL/VST。

离线命令从工程根目录执行，复用网页转换器；输出文件已存在则拒绝覆盖：

```powershell
node tools/convert-prfpset.cjs 输入.prfpset --report 报告.json
node tools/convert-prfpset.cjs 输入.prfpset --preset "2:0" --resolutions 手动设置.json --output 音效.json
```

预设 ID 从报告读取，不固定为 `2:0`。`手动设置.json` 的键是效果 ID，值是本项目效果对象；`null` 表示明确跳过。例如 `{"10":{"type":"lowpass2","parameters":{"frequencyHz":850}}}`。存在未解决项时不会生成音效，命令退出码为 2。

## 验证与边界

定点 Java 测试覆盖频响、动态、分包等价、流隔离、旧版行为、编译与存储、语音及网络参数；JSyn 对照直接执行保留的上游源码，在 44100 Hz 比较采样输出。网页检查实际文件导入、参数补全、取消与过期卡片保护。新增 FFT 与独立 DFT 对照、WPE 与原始 Python 实现对照、分区卷积与时域卷积对照、变调／变速频率与时长、延迟补偿、侧链播放时钟、关键帧、IR 和大媒体包回归。最终记录见 [本批证据](../../deliverables/audio-advanced-20261031/STATUS.md)。这些检查不代替真实麦克风／游戏设备的主观听感或多人网络验收。

可复用性能入口（先构建，使用 Java 21；每次用新的输出目录）：

```powershell
.\tools\measure-audio-dsp.ps1 -OutputDirectory ..\deliverables\本次测量 -Streams 9 -Rounds 7
```

它运行真实 PCM 处理器，先预热再分轮测量 48000 Hz／960 样本，消费全部输出，导出每轮耗时、线程 CPU 时间、分配字节、持有的数值缓冲及 class 哈希。线程 CPU 计时受 Windows 粒度影响，小值可能是 0。数值缓冲不包含对象头或 JVM 开销；整机 CPU 百分比、设备输出、Opus、网络与 FPS 不在此探针范围。不能把不同效果链的开销差异解释成同等听感下的性能提升。
