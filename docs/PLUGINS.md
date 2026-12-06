# 插件开发（LMTF Plugin API v1）

> 状态：v1，接口在 `app.listentogether.core.plugin` 包里，随程序一起发布。
> 这一版刻意只开放**两个**扩展点：音频后处理（PCM）和歌词源。改 UI、换音源属于破坏性改动，留到 v2。

## 一、最小插件（可直接用 docs/plugin-example）

仓库里有一份可编译的示例：[docs/plugin-example](plugin-example/)。

```powershell
.\docs\plugin-example\build.ps1 -JavaHome "C:\Program Files\Java\jdk-21"
```

一个插件就是一个 jar，里面：

1. 实现 `app.listentogether.core.plugin.LmtfPlugin`；
2. 在 `META-INF/services/app.listentogether.core.plugin.LmtfPlugin` 里写上实现类的全名；
3. 放进程序数据目录的 `plugins/` 文件夹（设置 → 关于 → 插件 里能看到路径），重启程序。

```java
// 纯 Java 也能写，不强制 Kotlin
public final class DemoPlugin implements LmtfPlugin {
    @Override public String getId() { return "demo.volume"; }
    @Override public String getName() { return "演示插件"; }
    @Override public String getVersion() { return "1.0.0"; }
    @Override public String getDescription() { return "把音量减半，验证插件链路"; }

    @Override public void onLoad(PluginContext ctx) {
        ctx.log("hello from demo plugin");
        ctx.registerAudioProcessor(new AudioProcessor() {
            @Override public String getName() { return "half-volume"; }
            @Override public boolean open(int sampleRate, int channels, int bitsPerSample) {
                return true;
            }
            @Override public void process(short[] pcm, int frames) {
                for (int i = 0; i < pcm.length; i++) pcm[i] = (short) (pcm[i] / 2);
            }
            @Override public void close() { }
        });
    }
}
```

```
META-INF/services/app.listentogether.core.plugin.LmtfPlugin
------------------------------------------------------------
DemoPlugin
```

## 二、接口说明

| 类型 | 作用 |
|---|---|
| `LmtfPlugin` | 入口：`id`/`name`/`version`/`description` + `onLoad(context)`。`id` 建议 `作者.插件名`，同时是数据目录名。 |
| `PluginContext` | `appVersion`、`dataDir`（插件自己的目录，已创建）、`log(message)`、`registerAudioProcessor`、`registerLyricsProvider` |
| `AudioProcessor` | `open(sampleRate, channels, bits)` 返回 false 表示不参与当前流；`process(ShortArray, frames)` 就地改 16bit 交错 PCM；`close()` |
| `LyricsProvider` | `fetch(trackId, title, artist)` 返回 LRC 文本；内置歌词为空时按注册顺序询问，在后台线程调用 |

约束：

- `process` 在音频回调线程里跑，**不要阻塞**，不要做 IO；单块通常几百到几千个采样。
- `open`/`close` 在每次开始/结束播放时调用，适合分配缓冲。
- 插件里抛出的异常会被宿主捕获并记日志，不会让播放中断。

## 三、编译

插件只依赖宿主 jar 里的 API，不需要额外打包运行库以外的依赖：

```bash
# 用发布包里的 jar 当 classpath（或自己 build 出来的 uber jar）
javac -cp ListenTogether-windows-x64-1.5.2.jar -d out DemoPlugin.java
jar --create --file demo-plugin.jar -C out . -C resources META-INF
```

把 `demo-plugin.jar` 放进 `<数据目录>/plugins/`，重启后 `app.log` 里会出现：

```
plugin 已加载 id=demo.volume name=演示插件 v=1.0.0
plugin [demo.volume] 注册音频处理器 half-volume
audio.processors=[half-volume]
```

## 四、调试

- 插件日志会带上 `[插件 id]` 前缀，直接在 `app.log` 里搜；
- 加载失败（类找不到、依赖缺失、`onLoad` 抛异常）只影响这一个 jar，其它插件照常加载；
- 插件数据目录：`<数据目录>/plugins/data/<插件 id>/`。

## 五、以后可能加的扩展点（v2 讨论）

- 自定义音源（需要把 `MusicSource` 从 enum 改成开放 id，属于破坏性改动）；
- 主题 / 皮肤；
- 播放列表导入导出；
- 桌面通知、SMTC（Windows 媒体控制）。

这些都需要先把内部模型开放出来，v1 先不动。

