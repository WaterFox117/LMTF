# 同聆屿 · Resonant Fennec 房间服务端

> 一起听只有自建服务器这一套：一条 WebSocket，房间在服务端内存里，只转发“第几首、第几秒”。
> 客户端只连自建服务器，不再提供托管数据库或局域网直连方案。
>
> 服务端启动时会自动创建一个**公共房间**（`public`），所有客户端默认显示它的加入卡片；
> 需要口令的**私人房间**仍然通过「私人房间」页创建 / 加入。

## 所有客户端共用一个服务端

设计上就是**一个服务端、所有平台共用**：

- 服务端不区分平台，`Windows / Linux / macOS / Android` 客户端连的是同一个进程、同一批房间，
  Windows 房主 + Android 成员可以进同一个 6 位口令房间；
- 客户端默认地址只写在 **一处**：`core/party/PartyDefaults.kt` 的 `SERVER_URL`，
  桌面和 Android 打包时都读它。部署好自己的服务器后，改这一行、重新出桌面包和 APK，
  所有客户端就都指向同一台服务器，用户不需要自己填地址；
- 用户仍可在「设置 → 房间服务器」里改成别的地址（公司内网、临时服务器），但默认值始终是同一个；
- 房间是服务器上的全局资源：一台服务器可以同时开任意多个房间，房间之间互不干扰。

> 发布版里这个常量目前是 `ws://127.0.0.1:8848`（本机自测用）。要对外发布，把它改成你的
> `wss://` 地址再打包即可——这是唯一需要改的地方。

## 为什么是服务器

局域网方案要求两台电脑在同一个网络，或者自己做端口转发；托管数据库方案要建项目、配规则，还受
第三方网络影响。自建服务器只需要一台常开的机器（家里的旧电脑、云主机都行），客户端填一个
`ws://` 地址就能用。

## 启动（跨平台）

服务端是**纯 JVM 的单文件包**，不依赖任何 Windows 专有实现：

```bash
# 1) 打成单文件 jar（Windows / Linux / macOS 通用）
./gradlew :server:fatJar
# 产物：server/build/libs/resonant-fennec-server.jar（约 15 MB，含全部依赖）

# 2) 有 Java 17+ 的机器直接跑
java -jar server/build/libs/resonant-fennec-server.jar

# 换端口 / 只监听本机（旧变量 LMTF_PORT / LMTF_HOST 同样兼容）
RF_PORT=9000 java -jar server/build/libs/resonant-fennec-server.jar
RF_HOST=127.0.0.1 java -jar server/build/libs/resonant-fennec-server.jar
```

Windows 上如果 `java` 指向的是很老的版本（`C:\Program Files\Common Files\Oracle\Java\javapath`
经常是 Java 8），不用改系统环境变量：发布包里的 `server.conf` 可以直接指定 Java 路径，
`start.bat` / `start.sh` 会读它。见下一节。

### 配置文件 server.conf（推荐）

发布包根目录的 `server.conf` 和 `resonant-fennec-server.jar` 放在一起，改完重启即可：

```ini
# Java：填 java.exe 的完整路径，或 JDK/JRE 目录；留空 = 用系统 PATH 里的 java
java=

# 端口：命令行参数 > 环境变量 RF_PORT（兼容 LMTF_PORT）> 这里 > 8848
port=8848

# 监听地址：环境变量 RF_HOST（兼容 LMTF_HOST）> 这里 > 0.0.0.0
host=0.0.0.0

# 启动 jar 时的 JVM 参数
jvm_args=-Xms64m -Xmx256m
```

- `java=` 留空时默认用系统 `PATH` 里的 java；PATH 里的 java 起不来时自动退回 `JAVA_HOME`；
- 想固定版本就填路径，目录和可执行文件都行：
  `java=C:\Program Files\Java\jdk-21`、`java=/usr/lib/jvm/java-21-openjdk-amd64`；
- `start.bat` / `start.sh` 读这份文件；直接 `java -jar resonant-fennec-server.jar` 时，服务端也会从
  jar 同目录或当前目录读 `server.conf`（`port` / `host` 生效，`java` / `jvm_args` 只对启动脚本有效）；
- 也可以用 `-Drf.config=<路径>`（兼容 `-Dlmtf.config=<路径>`）指定另一份配置文件；Docker 镜像没有这份文件，继续用环境变量。

### 公共房间

服务端每次启动都会创建一个公共房间（内部口令 `public`，名称「公共房间」）：

- 客户端进入「一起听」默认看到公共房间的加入卡片，只需要填昵称，不需要口令；
- 第一个进入的成员自动成为房主；房主离开后，下一位成员自动接管，播放状态和队列保留；
- 房间没人时也不会关闭，下一次启动会重新创建；
- 公共房间不写入 `rooms.json`，Web 控制台也不能删除它。

`public` 这个内部口令在客户端 `PartyDefaults.PUBLIC_ROOM_CODE` 和服务端 `ServerMain.kt` 里各有一份，
改的时候两边要同步。

### 服务器公告（默认文字，可选图片轮播）

房间右侧的卡片是服主的公告区，**服务端不内置任何图片，默认模式是文字公告**，不会产生图片流量：

- 在 Web 控制台「服务器公告」里选择模式：
  - **文字公告**（默认）：填一段文字，客户端只拿文字；
  - **图片轮播**：服主在 Web 控制台上传图片，客户端才会按需下载；
- 公告设置保存在启动目录的 `notice.json`（`{"mode":"text|images","text":"..."}`）；
- 上传的图片保存在启动目录的 `notice-images/`，也支持手动把 `png / jpg / jpeg / webp / gif`
  放进去；Docker 部署时挂载到容器的 `/app/notice-images`（工作目录 `/app`）；
- `GET /api/notice` 返回 `{"mode","text","images":[{"name","hash","url"}]}`，`hash` 是文件内容的 SHA-256；
  `POST /api/notice` 保存模式与文字；`POST /api/notice/images` 上传图片（JSON 里的 base64）；
  `DELETE /api/notice/images/{name}` 删除图片；`GET /api/notice/image?name=<文件名>&v=<hash>` 取图；
- 图片模式下客户端每次进入房间只拉清单，不预下载图片；轮播真正要显示当前那张时才按需下载，
  按「服务器地址 + 图片哈希」缓存到本地缓存目录：哈希没变就不重复下载，变了才补下新图并清掉
  这台服务器下的旧图；缓存路径形如 `cache/notice_images/<host_port>/<sha256>.img`；
- 图片模式但没有可用图片（上传失败 / 拉取失败）时，客户端退回文字公告；文字也为空就显示占位。

### 常驻私人房间的房主验证器（TOTP）

Web 控制台新创建的常驻私人房间会强制绑定手机验证器，创建是两步流程：

- 先输入口令 / 名称点「生成绑定二维码」：`POST /api/rooms/begin` 只生成临时会话和二维码，
  此时**房间还没有创建**；
- 控制台显示 `otpauth://` 二维码和 Base32 密钥，用手机验证器扫码或手动输入；
- 再输入手机上的 6 位验证码并点「验证并创建」：`POST /api/totp/confirm` 验证通过后才真正创建房间，
  成功后二维码弹窗自动关闭；验证码错误会留在弹窗内重试；
- **加入方式决定身份**：不填验证码也能直接加入，以普通成员身份进房，没有房主权限；
  加入时带上正确的 6 位 TOTP（30 秒一步、HMAC-SHA1、6 位、允许 ±1 步偏差）才会成为房主并获得控制权限；
- **权限只在进房这一关决定**：房间里不提供中途提权；想拿到房主权限必须退出房间，
  重新加入时填写验证码。验证码填错会拒绝这次加入（`TOTP_INVALID`），留空则正常以普通成员加入；
- 多人分别带着有效验证码加入时**可以同时拥有房主权限**；
- 验证成功后，服务端在 `welcome` 里把 `hostSecret` 下发给这台客户端，客户端把密钥用
  AES-256-GCM 加密后缓存在本地（`totp_key.txt` + `totp_vault.json`，按服务器地址 + 房间口令隔离）；
  以后加入同一房间会自动带上本地算出的验证码，直接以房主身份进入；本地缓存失效时服务端拒绝并清掉缓存；
- 房主离开后房间仍保留；TOTP 房间普通成员不会被请出，其他已验证房主会自动接管；
  一个房主都不在时播放状态清空，等下一次有人带验证码加入；
- 旧版已存在的常驻私人房间可在 Web 控制台点「绑定验证器」，同样扫码并输入 6 位验证码确认后补上；
- 公共房间和客户端临时创建的私人房间不启用 TOTP。

WebSocket 协议：连接参数 `totp`；以房主身份进房时 `welcome` 带 `hostSecret`；
验证码错误时先发 `{"type":"error","code":"TOTP_INVALID","message":"..."}` 再关闭。
房间内不再有 `verify` 消息。

### Web 控制台与常驻房间

服务端启动后，浏览器打开 `http://<服务器地址>:8848/`：

- 查看房间列表：口令、名称、房主、在线成员、待播放数量、是否正在播放；
- **创建常驻房间**：输入 4–8 位数字口令和可选名称，房间会写入启动目录的 `rooms.json`，
  服务端重启后仍然存在；
- 删除房间：房间里的客户端会收到关闭通知并断开（公共房间不可删除）；
- 常驻房间不依赖客户端创建，也没有固定房主：绑定了 TOTP 的房间，任何人不验证都能进，
  但只有持码并通过验证的成员才是房主（可多人同时是房主）；未绑 TOTP 的旧房间 / 公共房间仍是
  **第一个加入的成员自动成为房主**；
  房主离开后房间仍然保留；TOTP 房间普通成员不会被请出，未绑 TOTP 的旧常驻房间仍按旧行为请出其他成员；
- 客户端「私人房间 → 创建房间」产生的临时房间行为不变：房主离开就关闭；
- `rooms.json` 只保存常驻房间的口令、名称和创建时间；成员、当前播放状态不跨重启保留。

Web 控制台现已内置**路径安全入口（`/安全口令`）+ 管理员账号/密码**双重保护（密码 PBKDF2-HMAC-SHA256 加盐加密落盘 `admin.json`，含 HttpOnly Session 与防爆破限流）：
- 首次启动时终端会交互询问是否启用面板 GUI 安全口令（`y/n`）；启用后输入口令（例如 `my-panel`，大写自动转小写，不支持浏览器网址栏特殊字符时会提示重输），直接访问 `http://<地址>:<端口>/` 会被拦截提示需要面板安全口令，必须访问 `http://<地址>:<端口>/<安全口令>` 才能进入管理员登录页；
- 登录后可在 Web 控制台右上角「安全设置」随时修改账号、密码与路径安全口令；忘记密码或口令时可在 `server.conf`（`admin_user` / `admin_password` / `panel_secret`，`panel_secret=off` 关闭路径入口）或环境变量覆盖后重启重置；
- 客户端所需的 `/health`、`/api/notice`（只读）、`/room/{code}` 和 `/ws` 保持免登录，不影响正常进房听歌。


### 没有 Java：Docker（任何支持 Docker 的系统）

```bash
./gradlew :server:fatJar
docker build -t resonant-fennec-server ./server
docker run -d --name resonant-fennec-server -p 8848:8848 --restart unless-stopped resonant-fennec-server
```

或者用 compose：

```bash
docker compose -f server/docker-compose.yml up -d --build
```

镜像基于 `eclipse-temurin:21-jre-alpine`，Linux / macOS / Windows（Docker Desktop）都能跑。

### Linux 一键自动更新脚本（`~/update_rf.sh`）

新版脚本不依赖 `jq`（直接用系统自带的 `wget`、`grep`、`sed` 解析 GitHub API）：不传参数时自动拉取 `WaterFox117/ResonantFennec` 最新正式 Release，传入版本号时按指定版本部署（兼容 `1.9.1` 与 `v1.9.1`），并配合 `systemd` 服务 `resonant-fennec` 自动停启与查状态：

```bash
cat << 'EOF' > ~/update_rf.sh
#!/bin/bash
set -e

REPO="WaterFox117/ResonantFennec"
SERVICE_NAME="resonant-fennec"
APP_DIR="$HOME/resonant-fennec-server"
TMP_DIR="$HOME/rf-update-tmp"

if [ -n "$1" ]; then
  # 兼容手动传入 1.9.1 或 v1.9.1
  VERSION="${1#v}"
  echo "==> 使用指定版本: v${VERSION}"
else
  echo "==> 未指定版本号，正在从 GitHub 获取最新 Release..."
  API_URL="https://api.github.com/repos/${REPO}/releases/latest"
  LATEST_TAG=$(wget -qO- --header="Accept: application/vnd.github+json" "$API_URL" \
    | grep -m1 '"tag_name":' \
    | sed -E 's/.*"tag_name"[[:space:]]*:[[:space:]]*"([^"]+)".*/\1/')

  if [ -z "$LATEST_TAG" ]; then
    echo "错误：无法获取最新 Release 版本号（请检查网络、仓库是否已发布正式 Release，或手动传入版本号）。"
    exit 1
  fi

  VERSION="${LATEST_TAG#v}"
  echo "==> 检测到最新版本: v${VERSION}"
fi

ZIP_FILE="$HOME/resonant-fennec-server-${VERSION}.zip"
URL="https://github.com/${REPO}/releases/download/v${VERSION}/resonant-fennec-server-${VERSION}.zip"

echo "==> 1. 正在下载 v${VERSION}..."
wget -O "$ZIP_FILE" "$URL"

echo "==> 2. 正在解压到临时目录..."
rm -rf "$TMP_DIR"
unzip -q "$ZIP_FILE" -d "$TMP_DIR"

echo "==> 3. 正在停止服务 (${SERVICE_NAME})..."
sudo systemctl stop "$SERVICE_NAME"

echo "==> 4. 清空旧目录并部署新版本..."
rm -rf "$APP_DIR"
mkdir -p "$APP_DIR"

SUB_DIR=$(find "$TMP_DIR" -mindepth 1 -maxdepth 1 -type d)
ITEM_COUNT=$(find "$TMP_DIR" -mindepth 1 -maxdepth 1 | wc -l)
if [ "$ITEM_COUNT" -eq 1 ] && [ -n "$SUB_DIR" ]; then
  cp -a "$SUB_DIR"/. "$APP_DIR"/
else
  cp -a "$TMP_DIR"/. "$APP_DIR"/
fi

if [ -f "$APP_DIR/start.sh" ]; then
  sed -i 's/\r$//' "$APP_DIR/start.sh"
  chmod +x "$APP_DIR/start.sh"
fi

echo "==> 5. 清理临时文件..."
rm -rf "$TMP_DIR" "$ZIP_FILE"

echo "==> 6. 正在启动服务 (${SERVICE_NAME})..."
sudo systemctl start "$SERVICE_NAME"
sleep 2

echo "==> 7. 当前运行状态："
systemctl status "$SERVICE_NAME" --no-pager -l
EOF

chmod +x ~/update_rf.sh
```

验证 `bash -n ~/update_rf.sh` 无报错后，直接运行即可自动升级最新正式版（或传入指定版本号回退/安装）：

```bash
~/update_rf.sh
# 或指定版本：
~/update_rf.sh 1.9.1
```

注意事项：
- **仅识别正式 Release**：`/releases/latest` 默认忽略 Pre-release 与 Draft，预发布版请手动传版本号运行；
- **API 频次限制**：未登录 IP 限制为每小时 60 次请求；如需放进 `crontab` 定时巡检，建议间隔 10 分钟以上并比对本地版本；
- **保留服主数据**：若保留有自定义 `server.conf`、`rooms.json`、`admin.json`、`notice.json` 或 `notice-images/`，请先备份再覆盖。

### 开发时直接跑

```bash
./gradlew :server:run
```

自检：

```bash
curl http://127.0.0.1:8848/health
# {"ok":true,"rooms":1}   # 公共房间算一个
```

### 服务端插件（房间聊天）

服务端启动时会扫描**启动目录**下的 `plugins/*.jar`（目录不存在时第一次启动会自动创建；
可用环境变量 `RF_PLUGINS` / `LMTF_PLUGINS` 或 `-Drf.plugins=<目录>` / `-Dlmtf.plugins=<目录>` 改目录），用 `ServiceLoader` 加载实现
`app.listentogether.server.plugin.ServerPlugin` 的插件；插件数据目录是
`plugins/data/<插件 id>/`。单个插件失败只记日志，不影响服务和其它插件。接口说明、示例和
客户端那一半见 [PLUGINS.md](PLUGINS.md)。

- 没有聊天插件时，`chat` 仍按内置逻辑转发（原有客户端不受影响）；
- 注册了聊天处理器后，`chat` 会先交给插件处理：插件可改写 / 丢弃 / 追加系统消息，
  `onJoin` / `onLeave` 产生进离房提示，`history` 在新成员进房时补发历史；
- 仓库自带的 `room-chat-plugin` 提供最近 80 条房间历史、进离房提示、`/roll`、`/help`、
  `/clear` 和 300ms 防刷；把 `room-chat-plugin/build/libs/room-chat-plugin.jar` 复制到
  服务端 `plugins/` 后重启即可；
- 历史只保存在插件内存里，服务端重启清空；服务端协议仍然不落库；
- Docker：`Dockerfile` 会把本目录的 `plugins/` 复制进 `/app/plugins/`，`docker-compose.yml` 也会把
  `./plugins` 挂到 `/app/plugins/`；源码目录默认只有说明文件，发布 zip 里的插件目录自带
  `room-chat-plugin.jar`。

### 公网部署

1. 云主机安全组 / 防火墙放行端口（默认 8848）；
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
| `welcome` | 握手回包：`room`、`uid`、`host`、`hostId`、`memberControl`、`addControl`、`playNowControl`、`members[]`、`queueRev`、`queueItems[]`、`playback` |
| `members` | 成员、谁在主持、以及三项权限开关：播放控制（`memberControl`）、添加歌曲（`addControl`）、直接点播（`playNowControl`） |
| `queue_v2` | 服务端权威队列全量广播：`rev`、`items[]`（每项含服务端生成的全局唯一 `itemId`、`source`/`id`/`mediaId`、`addedById`/`addedByName`/`addedAt`，不去重）以及最新 `playback` |
| `playback` | 轻量播放游标与进度同步：`currentItemId`、`playSeq`、`playing`、`pos`、`at`、`repeat`、`shuffle`、`queueRev` |
| `notice` | 服务端针对单条指令的权限/状态提示：`level`（`info` / `error`）+ `message` |
| `chat` | 聊天：`id` / `fromId` / `from` / `text` / `at`，可选 `system`（系统提示）；带聊天插件时新成员进房会补发历史 |
| `closed` | 房间关闭（房主离开） |
| `pong` | 心跳回包（带原样返回的 `t`，客户端算延迟） |

### 客户端 → 服务端

| type | 谁能发 | 说明 |
|---|---|---|
| `room_cmd` | 房主 / 成员（服务端鉴权） | 原子房间队列与播放指令：`ADD_TAIL`（队尾入队，不去重）、`PLAY_NOW`（当前曲后立即插播，不清空队列）、`PLAY_ITEM`（按 `itemId` 跳播）、`REPLACE_QUEUE`（仅房主整表替换）、`REMOVE_ITEM`（房主删任意/成员撤回自己点的歌）、`CLEAR_QUEUE`（仅房主清空全部或待播）、`TOGGLE`、`SEEK`、`NEXT`（支持 `fromItemId` 自动切歌幂等）、`PREV`、`SET_MODE`、`HEARTBEAT`（主房主定时校准进度） |
| `chat` | 所有人 | `text`，最长 500 字 |
| `allow` | 房主 | 是否允许成员控制播放（暂停/继续、拖进度、切歌、播放模式） |
| `allowAdd` | 房主 | 是否允许成员添加歌曲到待播队尾 |
| `allowPlayNow` | 房主 | 是否允许成员直接点播/插播切歌；关闭时点击歌曲自动转为加入待播队尾 |
| `ping` | 所有人 | 心跳 |

### 省带宽的三条规则

1. **只传身份**：`queueItems` 里只有 `itemId / source / id / mediaId` 与点歌人信息，
   歌名、歌手、封面、歌词都不传；接收端查本地缓存，查不到再按 id 回源。
2. **队列与播放态分离广播**：队列变更才发 `queue_v2`，平时 4 秒一次的进度校准和暂停/跳转只发轻量 `playback`（约百字节）。
3. **服务端权威仲裁**：队列实例 ID 与权限全部由服务端统一生成和校验，支持同曲连续点播、多房主幂等切歌，避免客户端本地队列与房间互相覆盖。

## 房间生命周期

- 公共房间在每次服务端启动时创建，不落库；房主离开 → 下一位成员自动接管，房间不关闭；
- 普通私人房间在内存里，进程重启就没了（不落库、不做历史）；房主离开 → 房间立即关闭，所有人收到 `closed`；
- Web 控制台创建的常驻私人房间保存在 `rooms.json`，重启后仍存在；房主离开 → 房间保留，
  其他成员收到 `closed` 并断开；之后新成员加入时自动接管房主；
- 成员断线只影响成员列表，房主可以继续放；
- 心跳 20 秒，40 秒收不到就断开。

## 已知限制

- 没有鉴权 / 限流，公网部署请自己加反代；聊天插件只做 300ms 防刷，不是完整内容审核；
- 聊天历史是插件内存数据，服务端重启或房间关闭后清空；
- 单人房间也会占内存，没有空闲回收（房主离开就会释放）；
- 只支持 WebSocket，没有 HTTP API（除了 `/health` 和 `/room/{code}` 两个只读接口）。
