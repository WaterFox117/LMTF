# 音频解码：foobar2000 的做法与本项目的取舍

> 调研对象：本机 `E:\foobar2000`（foobar2000 v2，x64）。目的是弄清楚它「怎么解码、怎么输出」，
> 再把能落地、性价比高的部分搬到 LMTF 的 `DesktopAudioEngine` 里。
> 只做架构层面的借鉴，不涉及任何 foobar2000 代码。

## 一、foobar2000 的组成（本机实测）

`components/` 里是各功能组件：

| 组件 | 作用 |
|---|---|
| `foo_input_std.dll` | 所有内置解码器都在这一个 DLL 里（FLAC / MP3 / AAC / Vorbis / Opus / APE / WavPack / AIFF / DSD…） |
| `foo_dsp_std.dll`、`foo_dsp_eq.dll` | DSP 链：重采样、均衡器、音量、声道处理 |
| `foo_out_upnp.dll` | 网络输出；本地 WASAPI / DirectSound 输出在主程序里 |
| `foo_ui_std.dll` | 默认界面 |
| `foo_converter.dll` / `foo_fileops.dll` / `foo_unpack.dll` | 转码、文件操作、解压 |

二进制里的字符串也能对上：`foo_input_std.dll` 中出现 `libFLAC`、`ffmpeg`、`opus`、`vorbis`、
`wavpack`、`ape`、`aiff`、`dsd`；主程序里出现 `WASAPI`、`exclusive`、`ReplayGain`。

主程序的 WASAPI 输出还带这些可调项（字符串里能直接看到）：

```
output.exclusive.enabled
output.exclusive.overrides.useEvent       # 事件驱动（而不是轮询）
output.exclusive.overrides.prerollMS      # 预滚
output.exclusive.overrides.hardwareBufferMS
```

## 二、它的解码/输出模型（要点）

1. **三段分离**：input（解码器）→ DSP → output，各自独立线程。解码器是「拉」的：
   上层要多少 PCM 就往解码器要多少，解码线程不直接碰声卡。
2. **解码与输出之间有缓冲区**：输出线程按硬件节奏取数据，解码器可以提前解码若干毫秒；
   网盘/慢盘解码或 seek 时，输出不中断。
3. **按采样精确 seek**：input 组件实现按 sample 定位（FLAC 用 seektable，MP3 用帧索引/CBR 估算），
   seek 返回对齐后的实际位置，播放进度按实际位置算。
4. **输出走 WASAPI（可选独占）**：事件驱动 + preroll + 可调硬件缓冲；独占模式下绕开系统混音。
5. **ReplayGain / 无缝播放**在播放核心层统一处理，解码器只负责出 PCM。

## 三、LMTF 现在是什么样

`DesktopAudioEngine`：

- `play()` 先下载到本地缓存，再用 `PlaybackThread` 解码；
- MP3 用 JLayer、FLAC 用 jflac，解码线程**直接写 `SourceDataLine`**；
- seek 是「从文件头重新解码、丢弃前面的帧」（FLAC 也是），长文件跳转很慢；
- 输出固定 16bit PCM，24bit 源在 FLAC 路径里取高 16 位。

## 四、这次移植什么

| foobar2000 的做法 | LMTF 的落地 | 状态 |
|---|---|---|
| 按采样精确 seek | FLAC 改用 `RandomFileInputStream` + `FLACDecoder.seek(sample)`，落到最近的 seek point（实测目标 120000 → 实际 119808），进度按实际位置算 | ✅ 本轮 |
| 解码/输出解耦 | 解码线程 + 环形缓冲（PCM 队列），输出线程按声卡节奏取 | 下一轮 |
| 预滚（preroll） | 开播前先填满约 200ms 再 start 输出 | 下一轮 |
| WASAPI 独占 | 需要 JNI/COM，暂不做；Java Sound 保持共享模式 | 不做 |
| ReplayGain | 需要先扫描增益，暂不做 | 不做 |

不照搬的部分写清楚，是为了避免以后又有人问「为什么不直接抄 foobar」：
它的输入插件是 C++ SDK + libFLAC/ffmpeg，我们是 JVM；能对齐的是**架构**（分段、缓冲、按采样 seek），
不是具体实现。
