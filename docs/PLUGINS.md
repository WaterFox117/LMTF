# 插件开发（同聆屿 · Resonant Fennec Plugin API v1）

> 状态：v1，接口在 `app.listentogether.core.plugin`（客户端）和
> `app.listentogether.server.plugin`（服务端）包里，随程序一起发布。
> 客户端扩展点：音频后处理（PCM）、歌词源、**房间聊天**、**房间互动**、**音乐情绪沉浸**、**左侧 Dock 悬停提示**；
> 服务端扩展点：**房间聊天**、**通用房间扩展通道（`ServerRoomExtension`）**、**插件自定义 HTTP 路由（`/api/plugin/<pluginId>/*`）**。
> 改宿主 UI 或替换音源实现仍不开放，留到后续版本。

## 一、最小客户端插件（可直接用 docs/plugin-example）

仓库里有一份可编译的示例：[docs/plugin-example](plugin-example/)。

```powershell
.\docs\plugin-example\build.ps1 -JavaHome "C:\Program Files\Java\jdk-21"
```

一个插件就是一个 jar，里面：

1. 实现 `app.listentogether.core.plugin.LmtfPlugin`；
2. 在 `META-INF/services/app.listentogether.core.plugin.LmtfPlugin` 里写上实现类的全名；
3. 放进**程序根目录**的 `plugins/` 文件夹（和 `ResonantFennec.exe` 同级；便携版就是解压目录下的 `plugins/`，首次启动会自动创建，设置 → 关于 → 插件 里能看到实际路径），重启程序。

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

## 二、接口说明（客户端）

| 类型 | 作用 |
|---|---|
| `LmtfPlugin` | 入口：`id`/`name`/`version`/`description` + `onLoad(context)`。`id` 建议 `作者.插件名`，同时是数据目录名。 |
| `PluginContext` | `appVersion`、`dataDir`（插件自己的目录，已创建）、`log(message)`、`registerAudioProcessor`、`registerLyricsProvider`、`registerRoomChat` |
| `AudioProcessor` | `open(sampleRate, channels, bits)` 返回 false 表示不参与当前流；`process(ShortArray, frames)` 就地改 16bit 交错 PCM；`close()` |
| `LyricsProvider` | `fetch(trackId, title, artist)` 返回 LRC 文本；内置歌词为空时按注册顺序询问，在后台线程调用 |
| `RoomChatPlugin` | 房间聊天卡片：文案、快捷短语、发送前 / 显示前处理；消息收发和卡片切换仍由宿主负责 |
| `RoomChatAdapter` | 只关心其中一两个回调时的空实现，可以直接继承 |
| `RoomInteractionPlugin` | 房间互动插件：右键自己的房间成员胶囊展开二级菜单，向全房触发互动特效（如送爱心 / 点赞 / 泼墨水） |
| `BackdropMoodPlugin` | 音乐情绪沉浸：从降采样封面像素提取双色氛围，舞台页全屏渲染、其他页收敛在底部播放胶囊内 |
| `DockTooltipPlugin` | 左侧 Dock 悬停提示（可选插件）：悬停竖坞图标时在右侧浮现名称胶囊，并在设置 → 外观显示专属选项 |

约束：

- `process` 在音频回调线程里跑，**不要阻塞**，不要做 IO；单块通常几百到几千个采样。
- `open`/`close` 在每次开始/结束播放时调用，适合分配缓冲。
- 插件里抛出的异常会被宿主捕获并记日志，不会让播放中断。

## 三、房间聊天插件（客户端 + 服务端双端）

### 客户端一半

```kotlin
class MyChatPlugin : LmtfPlugin {
    override val id = "my.chat"
    override val name = "我的聊天"
    override val version = "1.0.0"

    override fun onLoad(context: PluginContext) {
        context.registerRoomChat(object : RoomChatAdapter() {
            override val title = "房间聊天"
            override val placeholder = "说点什么…"
            override fun quickReplies() = listOf("好听", "求歌单")
            override fun beforeSend(text: String): String? = text.trim().take(500)
            override fun onMessage(message: PartyChatMessage): PartyChatMessage? = message
        })
    }
}
```

- 宿主**只在有插件注册时**才在房间左侧的主卡片区增加「聊天」卡，和「待播放队列」共用同一个位置；
  没有注册就只有待播放队列，卡片右上角也不会出现切换按钮。
- 卡片右上角有一个右下角带小三角的切换按钮：左键切到下一张可用卡，右键展开 Photoshop 工具组式的
  二级菜单直接选择卡片；只有一张可用卡片时这个按钮不显示。
- 面板布局、配色、输入框、消息列表由宿主统一实现，插件只改文案 / 快捷短语和消息处理。
- `beforeSend` 返回 null 或空白表示丢弃；`onMessage` 返回 null 表示不显示这条消息。
- 消息收发仍走宿主 `PartyService`，插件不直接碰 WebSocket；服务端用同一个 `id` 注册另一半。

### 服务端一半

服务端插件 jar 放到**服务端启动目录**的 `plugins/` 下（也可以用环境变量 `RF_PLUGINS` / `LMTF_PLUGINS`
或 `-Drf.plugins=<目录>` / `-Dlmtf.plugins=<目录>` 指定）；目录不存在时服务端第一次启动会自动创建，日志里会打印
每个插件的加载结果。单个 jar 失败只记日志，不影响服务和其它插件。

```kotlin
class MyChatServerPlugin : ServerPlugin {
    override val id = "my.chat"
    override val name = "我的聊天"
    override val version = "1.0.0"

    override fun onLoad(context: ServerPluginContext) {
        context.log("聊天服务端已启用")
        context.registerRoomChat(object : RoomChatHandlerAdapter() {
            override fun onChat(event: RoomChatEvent): List<RoomChatMessage>? {
                val message = event.message.copy(text = event.message.text.trim())
                return listOf(message)
            }
        })
    }
}
```

服务端接口：

| 类型 | 作用 |
|---|---|
| `ServerPlugin` | 入口：`id`/`name`/`version`/`description` + `onLoad(context)` |
| `ServerPluginContext` | `serverVersion`、`dataDir`、`log(message)`、`registerRoomChat`、`registerRoomExtension`、`registerHttpHandler` |
| `RoomChatHandler` | `onChat`、`history`、`exportHistory`、`onJoin`、`onLeave`、`onRoomClosed`；`RoomChatHandlerAdapter` 是空实现 |
| `ServerRoomExtension` | **推荐给所有新服务端插件**：接入通用 `type = "plugin"` WebSocket 房间消息总线与进离房/关房生命周期，通过 `RoomPluginHost` 广播或单发消息，无需修改服务端主程序 |
| `ServerPluginHttpHandler` | 注册插件专属 HTTP 接口（自动挂载到 `/api/plugin/<pluginId>/*`），适合导出、查询、配置等需求 |
| `RoomChatEvent` | `room` / `sender` / `message` 三个只读快照 |
| `RoomChatMessage` | `id` / `fromId` / `from` / `text` / `at` / `system`；`id`、`at` 留空时宿主补齐 |

回调约定：

- `onChat(event)` 返回要广播的消息列表（通常第一条是改写后的用户消息，后面可以追加
  `system = true` 的系统 / 机器人消息）；返回 `null` 或空列表表示丢弃。
- 新成员握手后，宿主先调用 `history(room, member)` 把历史只发给该成员，再广播
  `onJoin(room, member)` 的返回值；成员离开时广播 `onLeave(room, member)` 的返回值。
- 临时房间房主离开、Web 控制台删除房间时会调用 `onRoomClosed(room)`，插件可以清掉
  自己的房间级状态。
- 回调和 WebSocket 在同一个房间协程里**同步调用**，不要做阻塞 IO；需要保存状态时自己保证线程安全。
- 一个服务端只启用**第一个**注册的聊天处理器；后注册的会记日志并被忽略。
- 插件抛异常时宿主会记日志：`onChat` 回退为转发原消息，其它回调按空列表处理。

聊天消息在协议上会和旧版兼容地多出两个可选字段：

- `fromId`：发送者成员 id（`system` 消息为空），客户端用来判断是不是自己发的；
- `system`：`true` 时客户端按系统提示显示。

宿主会在交给插件前把用户消息 trim 并截到 500 字，插件返回的消息也会再次裁剪、去空并补齐
`id` / `at`；单次 `onChat` / `onJoin` / `onLeave` 最多取最后 20 条，历史补发最多取最近 200 条。

## 四、仓库自带的第一方聊天插件（双端同一份 jar）

`room-chat-plugin` 模块就是同时包含两半的参考实现：客户端 `RoomChatClientPlugin` 启用聊天卡片，
服务端 `RoomChatServerPlugin` 提供历史、进离房提示和命令。官方 Windows zip / MSI 和服务端 zip
已经自带这个 jar（客户端程序根目录 `plugins/`、服务端发布包根目录 `plugins/`），不用再手动安装；
只有自己重新构建插件或删掉之后才需要手动复制。

```powershell
# 在仓库根目录
.\gradlew.bat --offline -g .gradle-home :room-chat-plugin:jar
# 产物：room-chat-plugin/build/libs/room-chat-plugin.jar
```

官方发布包已经自带这个 jar；只在自行构建或想手动启用时执行：

1. 把同一个 `room-chat-plugin.jar` 复制到**客户端程序根目录**的 `plugins/`（与 `ResonantFennec.exe` 同级）；
2. 再复制到**服务端启动目录**的 `plugins/`；
3. 重启客户端和服务端。客户端日志出现 `plugin [lmtf.room-chat] 注册房间聊天 房间聊天`，
   服务端日志出现 `server plugin [lmtf.room-chat] 注册房间聊天`，房间左侧卡片右上角就有切换按钮。

功能：

- 每个房间保留最近 80 条内存历史，新成员进房时补发（不落盘，重启清空）；
- 成员进房 / 离房产生系统提示；
- `/help` 查看帮助；`/roll [最小 最大]` 掷骰子；`/clear` 仅房主可用，清空该房间历史；
- 同一成员在同一房间 300ms 内连发会被丢弃（防止刷屏）；
- 客户端提供「好听」「求歌单」「/roll」快捷短语。

说明：服务端那一半负责历史 / 命令 / 限速，客户端那一半负责启用聊天卡片。只装一侧时，
没有客户端插件就没有聊天卡片；只装客户端而服务端没装时，消息仍按宿主内置的聊天转发收发，
只是没有历史、进离房提示和命令。

## 五、编译

客户端插件只依赖宿主 jar 里的 API，不需要额外打包运行库以外的依赖：

```bash
# 用发布包里的 jar 当 classpath（或自己 build 出来的 uber jar）
javac -cp ListenTogether-windows-x64-1.5.2.jar -d out DemoPlugin.java
jar --create --file demo-plugin.jar -C out . -C resources META-INF
```

把 `demo-plugin.jar` 放进 `<程序根目录>/plugins/`，重启后 `app.log` 里会出现：

```
plugin 已加载 id=demo.volume name=演示插件 v=1.0.0
plugin [demo.volume] 注册音频处理器 half-volume
audio.processors=[half-volume]
```

双端插件推荐像 `room-chat-plugin` 一样用 Gradle 子工程编译：客户端 API 用
`compileOnly(project(":"))`，服务端 API 用 `compileOnly(project(":server"))`，两个
`META-INF/services/...` 文件分别写客户端 / 服务端实现类。

## 六、调试

- 客户端插件日志带 `[插件 id]` 前缀，服务端插件日志由 `ServerPluginContext.log` 输出；
  直接在 `app.log` / 服务端控制台里搜；
- 加载失败（类找不到、依赖缺失、`onLoad` 抛异常）只影响这一个 jar，其它插件照常加载；
  设置 → 关于 → 插件 会显示失败插件和简短原因，完整堆栈在 `app.log`；
- 客户端插件数据目录：`<程序根目录>/plugins/data/<插件 id>/`；
- 服务端插件数据目录：`<启动目录>/plugins/data/<插件 id>/`；
- 房间聊天服务端插件需要和客户端插件使用**同一个插件 id** 才能配合，例如 `lmtf.room-chat`。

## 七、以后可能加的扩展点（v2 讨论）

- 自定义音源（需要把 `MusicSource` 从 enum 改成开放 id，属于破坏性改动）；
- 主题 / 皮肤；
- 播放列表导入导出；
- 桌面通知、SMTC（Windows 媒体控制）；
- 更多服务端扩展点（房间生命周期、自定义消息类型）。

这些都需要先把内部模型开放出来，v1 先只做房间聊天这一条双端扩展点。
