# 一起听 · 房间服务端

> 自建服务器是**主方案**：一条 WebSocket，房间在服务端内存里，只转发“第几首、第几秒”。
> Firebase 退成**备用方案**，在没有服务器时临时凑合；局域网直连已经删掉。

## 所有客户端共用一个服务端

设计上就是**一个服务端、所有平台共用**：

- 服务端不区分平台，`Windows / Linux / macOS / Android` 客户端连的是同一个进程、同一批房间，
  Windows 房主 + Android 成员可以进同一个 6 位口令房间；
- 客户端默认地址只写在 **一处**：`core/party/PartyDefaults.kt` 的 `SERVER_URL`，
  桌面和 Android 打包时都读它。部署好自己的服务器后，改这一行、重新出桌面包和 APK，
  所有客户端就都指向同一台服务器，用户不需要自己填地址；
- 用户仍可在「设置 → 房间服务器」里改成别的地址（公司内网、临时服务器），但默认值始终是同一个；
- 房间是服务器上的全局资源：一台服务器可以同时开任意多个房间，房间之间互不干扰。

> 发布版里这个常量目前是 `ws://127.0.0.1:8090`（本机自测用）。要对外发布，把它改成你的
> `wss://` 地址再打包即可——这是唯一需要改的地方。

## 为什么是服务器

局域网方案要求两台电脑在同一个网络，或者自己做端口转发；Firebase 方案要建项目、配规则，还受
Google 网络影响。自建服务器只需要一台常开的机器（家里的旧电脑、云主机都行），客户端填一个
`ws://` 地址就能用，延迟也比 Firebase 低得多。

## 启动（跨平台）

服务端是**纯 JVM 的单文件包**，不依赖任何 Windows 专有实现：

```bash
# 1) 打成单文件 jar（Windows / Linux / macOS 通用）
./gradlew :server:fatJar
# 产物：server/build/libs/lmtf-server.jar（约 15 MB，含全部依赖）

# 2) 有 Java 17+ 的机器直接跑
java -jar server/build/libs/lmtf-server.jar

# 换端口 / 只监听本机
LMTF_PORT=9000 java -jar server/build/libs/lmtf-server.jar
LMTF_HOST=127.0.0.1 java -jar server/build/libs/lmtf-server.jar
```

Windows 上如果 `java` 指向的是很老的版本（`C:\Program Files\Common Files\Oracle\Java\javapath`
经常是 Java 8），不用改系统环境变量：发布包里的 `server.conf` 可以直接指定 Java 路径，
`start.bat` / `start.sh` 会读它。见下一节。

### 配置文件 server.conf（推荐）

发布包根目录的 `server.conf` 和 `lmtf-server.jar` 放在一起，改完重启即可：

```ini
# Java：填 java.exe 的完整路径，或 JDK/JRE 目录；留空 = 用系统 PATH 里的 java
java=

# 端口：命令行参数 > 环境变量 LMTF_PORT > 这里 > 8090
port=8090

# 监听地址：环境变量 LMTF_HOST > 这里 > 0.0.0.0
host=0.0.0.0

# 启动 jar 时的 JVM 参数
jvm_args=-Xms64m -Xmx256m
```

- `java=` 留空时默认用系统 `PATH` 里的 java；PATH 里的 java 起不来时自动退回 `JAVA_HOME`；
- 想固定版本就填路径，目录和可执行文件都行：
  `java=C:\Program Files\Java\jdk-21`、`java=/usr/lib/jvm/java-21-openjdk-amd64`；
- `start.bat` / `start.sh` 读这份文件；直接 `java -jar lmtf-server.jar` 时，服务端也会从
  jar 同目录或当前目录读 `server.conf`（`port` / `host` 生效，`java` / `jvm_args` 只对启动脚本有效）；
- 也可以用 `-Dlmtf.config=<路径>` 指定另一份配置文件；Docker 镜像没有这份文件，继续用环境变量。

### Web 控制台与常驻房间

服务端启动后，浏览器打开 `http://<服务器地址>:8090/`：

- 查看房间列表：口令、名称、房主、在线成员、待播放数量、是否正在播放；
- **创建常驻房间**：输入 4–8 位数字口令和可选名称，房间会写入启动目录的 `rooms.json`，
  服务端重启后仍然存在；
- 删除房间：房间里的客户端会收到关闭通知并断开；
- 常驻房间不依赖客户端创建，也没有固定房主：房间空闲时**第一个加入的成员自动成为房主**；
  房主离开后房间仍然保留（其他成员会被请出房间），之后第一个再加入的成员重新接管；
- 客户端原来「创建房间」产生的临时房间行为不变：房主离开就关闭；
- `rooms.json` 只保存常驻房间的口令、名称和创建时间；成员、当前播放状态不跨重启保留。

Web 控制台和浏览器访问的 HTTP 接口没有鉴权；它只负责房间管理，不传音频、不读 Cookie。
公共部署时建议只在内网或反向代理后面开放。


### 没有 Java：Docker（任何支持 Docker 的系统）

```bash
./gradlew :server:fatJar
docker build -t lmtf-server ./server
docker run -d --name lmtf-server -p 8090:8090 --restart unless-stopped lmtf-server
```

或者用 compose：

```bash
docker compose -f server/docker-compose.yml up -d --build
```

镜像基于 `eclipse-temurin:21-jre-alpine`，Linux / macOS / Windows（Docker Desktop）都能跑。

### 开发时直接跑

```bash
./gradlew :server:run
```

自检：

```bash
curl http://127.0.0.1:8090/health
# {"ok":true,"rooms":0}
```

### 公网部署

1. 云主机安全组 / 防火墙放行端口（默认 8090）；
2. 想用 `wss://` 就在前面挂一层 Nginx / Caddy 做 TLS 和 WebSocket 反代，
   然后把客户端的服务器地址填成 `wss://你的域名`；
3. 服务端**没有鉴权**：知道口令的人都能进房间；常驻房间如果不主动删除，会一直保留在服务端。
   公网暴露前至少加个反代限流，并给 Web 控制台加访问保护，别把它当无认证的长期服务用。

## 协议

### 连接

```
ws(s)://host:port/ws?room=<6位口令>&uid=<客户端唯一id>&name=<昵称>&role=host|guest
```

- `role=host` 创建 / 接管房间；同名房间已有人主持时会被拒绝（`close` 1013）；
- `role=guest` 加入房间，房间不存在也能进（先到先建）；如果房间是 Web 控制台创建的常驻房间
  且当前没有房主，加入的成员会自动成为房主；

### 服务端 → 客户端

| type | 说明 |
|---|---|
| `welcome` | 握手回包：`room`、`uid`、`host`、`memberControl`、`addControl`、`members[]`、可选的 `state` / `queue` / `queueRev` |
| `members` | 成员、谁在主持、是否允许成员控制播放（`memberControl`）、是否允许成员添加歌曲（`addControl`） |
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
| `allowAdd` | 房主 | 是否允许成员添加待播放歌曲（与播放控制互相独立） |
| `ping` | 所有人 | 心跳 |

### 省带宽的三条规则

1. **只传身份**：`state` 里只有 `source / nativeId / mediaId / pos / playing / at`，
   歌名、歌手、封面、歌词都不传；接收端查本地缓存，查不到再按 id 回源。
2. **队列单独发、只在变化时发**：`state` 每几秒一次只有几十字节，队列几 KB 只在换歌单时发一次。
3. **服务端不理解内容**：`state` / `req` / `queue` 对服务端都是不透明 JSON，只做转发和补时间戳，
   协议升级不用改服务端。

## 房间生命周期

- 普通房间在内存里，进程重启就没了（不落库、不做历史）；Web 控制台创建的常驻房间保存在
  `rooms.json`，重启后仍存在；
- 普通房间房主离开 → 房间立即关闭，所有人收到 `closed`；
- 常驻房间房主离开 → 房间保留，其他成员收到 `closed` 并断开；之后新成员加入时自动接管房主；
- 成员断线只影响成员列表，房主可以继续放；
- 心跳 20 秒，40 秒收不到就断开。

## 已知限制

- 没有鉴权 / 限流，公网部署请自己加反代；
- 单人房间也会占内存，没有空闲回收（房主离开就会释放）；
- 只支持 WebSocket，没有 HTTP API（除了 `/health` 和 `/room/{code}` 两个只读接口）。
