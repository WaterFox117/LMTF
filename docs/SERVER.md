# 一起听 · 房间服务端

> 自建服务器是**主方案**：一条 WebSocket，房间在服务端内存里，只转发“第几首、第几秒”。
> Firebase 退成**备用方案**，在没有服务器时临时凑合；局域网直连已经删掉。

## 为什么是服务器

局域网方案要求两台电脑在同一个网络，或者自己做端口转发；Firebase 方案要建项目、配规则，还受
Google 网络影响。自建服务器只需要一台常开的机器（家里的旧电脑、云主机都行），客户端填一个
`ws://` 地址就能用，延迟也比 Firebase 低得多。

## 启动

```bash
# 仓库根目录，默认监听 0.0.0.0:8090
./gradlew :server:run

# 换端口
LMTF_PORT=9000 ./gradlew :server:run
# 只监听本机（前面挂 Nginx 时用）
LMTF_HOST=127.0.0.1 ./gradlew :server:run
```

自检：

```bash
curl http://127.0.0.1:8090/health
# {"ok":true,"rooms":0}
```

打包成可分发目录（带运行时，不需要目标机器装 JDK）：

```bash
./gradlew :server:installDist
# server/build/install/server/bin/server
```

### 公网部署

1. 云主机安全组 / 防火墙放行端口（默认 8090）；
2. 想用 `wss://` 就在前面挂一层 Nginx / Caddy 做 TLS 和 WebSocket 反代，
   然后把客户端的服务器地址填成 `wss://你的域名`；
3. 服务端**没有鉴权**：知道口令的人都能进房间，房间本身也只活到房主离开。
   公网暴露前至少加个反代限流，别把它当长期服务用。

## 协议

### 连接

```
ws(s)://host:port/ws?room=<6位口令>&uid=<客户端唯一id>&name=<昵称>&role=host|guest
```

- `role=host` 创建房间；同名房间已有人主持时会被拒绝（`close` 1013）；
- `role=guest` 加入房间，房间不存在也能进（先到先建），房主进来后自动成为房主视角。

### 服务端 → 客户端

| type | 说明 |
|---|---|
| `welcome` | 握手回包：`room`、`uid`、`host`、`memberControl`、`members[]`、可选的 `state` / `queue` / `queueRev` |
| `members` | 成员、谁在主持、是否允许成员控制播放 |
| `state` | 房主的播放状态（原样转发，`state.at` 由服务端盖时间戳） |
| `queue` | 队列（`tracks` 是 `NETEASE\|id\|mediaId` 行格式，只在变化时发） |
| `req` | 成员发出的播放指令（转给房主） |
| `chat` | 聊天：`id` / `from` / `text` / `at` |
| `closed` | 房间关闭（房主离开） |
| `pong` | 心跳回包（带原样返回的 `t`，客户端算延迟） |

### 客户端 → 服务端

| type | 谁能发 | 说明 |
|---|---|---|
| `state` | 房主 | 播放状态，服务端把 `state.at` 换成自己的时间后转发 |
| `queue` | 房主 | `rev` + `tracks`，只在队列变化时发一次 |
| `req` | 成员 | 播放指令（`CloudRequest` 结构，见 `core/party/CloudModels.kt`） |
| `chat` | 所有人 | `text`，最长 500 字 |
| `allow` | 房主 | 是否允许成员控制播放 |
| `ping` | 所有人 | 心跳 |

### 省带宽的三条规则

1. **只传身份**：`state` 里只有 `source / nativeId / mediaId / pos / playing / at`，
   歌名、歌手、封面、歌词都不传；接收端查本地缓存，查不到再按 id 回源。
2. **队列单独发、只在变化时发**：`state` 每几秒一次只有几十字节，队列几 KB 只在换歌单时发一次。
3. **服务端不理解内容**：`state` / `req` / `queue` 对服务端都是不透明 JSON，只做转发和补时间戳，
   协议升级不用改服务端。

## 房间生命周期

- 房间在内存里，**进程重启就没了**（不落库、不做历史）；
- 房主离开 → 房间立即关闭，所有人收到 `closed`；
- 成员断线只影响成员列表，房主可以继续放；
- 心跳 20 秒，40 秒收不到就断开。

## 已知限制

- 没有鉴权 / 限流，公网部署请自己加反代；
- 单人房间也会占内存，没有空闲回收（房主离开就会释放）；
- 只支持 WebSocket，没有 HTTP API（除了 `/health` 和 `/room/{code}` 两个只读接口）。
