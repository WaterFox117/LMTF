# 同聆屿 · Resonant Fennec

> **一座与同好共振听歌的静谧小岛。**
>
> 想听歌的时候，不再纠结切换哪个 App：网易云音乐与 QQ 音乐曲库聚合在同一个干净的窗口里，点一下就能播放；
> 想和朋友一起听，进入同一个公共房间或分享 6 位口令，大家就能跨网络同步到同一秒——每个人用自己的账号取流，不共享 Cookie，音频也不经过服务器。
>
> 它只专注做好两件事：**把歌优雅地放好**，和**把此刻的旋律与情绪同步给身旁的人**。
>
> **同聆屿 · Resonant Fennec**（前代项目代号 `LMTF`）基于 Kotlin Multiplatform 与 Compose Multiplatform 构建，支持 Windows / Linux 桌面端（及独立 `android` 分支）。

[![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/Compose%20Multiplatform-1.8-4285F4)](https://www.jetbrains.com/lp/compose-multiplatform/)
[![License](https://img.shields.io/badge/license-GPL--3.0-FF6B9D)](LICENSE)
[![Release](https://img.shields.io/github/v/release/WaterFox117/ResonantFennec)](https://github.com/WaterFox117/ResonantFennec/releases)
[![build-desktop](https://github.com/WaterFox117/ResonantFennec/actions/workflows/build-desktop.yml/badge.svg)](https://github.com/WaterFox117/ResonantFennec/actions/workflows/build-desktop.yml)

## 下载

到 [Releases](https://github.com/WaterFox117/ResonantFennec/releases) 下载，第一次用建议装 MSI，装完从开始菜单就能打开：

- `ResonantFennec-1.9.1.msi`：Windows 安装包（推荐）；
- `ResonantFennec-windows-x64-1.9.1.zip`：免安装版，解压后双击 `ResonantFennec.exe`（Windows x64）；
- `resonant-fennec-server-1.9.1.zip`：同聆屿房间服务端（自建服务器用；Windows / Linux / macOS / Docker 都可跑）；
- `dock-tooltip-plugin.jar`：可选客户端插件（放进客户端根目录 `plugins/` 启用左侧 Dock 悬停名称提示）；
- `season-snow-plugin.jar`：冬日落雪季节主题插件（官方客户端安装包与便携版已内置，也单独提供便于按需取用）；
- `SHA256SUMS.txt`：校验值，介意完整性可以核一下。

> 不用装 Java：两个包都自带运行时。1.5.3 起不再发布 jar。
>
> MSI 是系统级安装，安装和卸载都会弹一次 UAC 管理员确认；免安装 zip 不需要。

> **代码签名**：Windows 构建目前未签名，SmartScreen 可能提示「未知发布者」；签名申请状态见 [docs/SIGNING.md](docs/SIGNING.md)。

你听的歌、登录的账号、房间里的播放进度都在本机处理，隐私说明见 [PRIVACY.md](PRIVACY.md)。

![首页](docs/screenshots/home.png)

| 搜索 | 正在播放 |
|:---:|:---:|
| ![](docs/screenshots/search.png) | ![](docs/screenshots/now-playing.png) |

| 一起听 | 设置 |
|:---:|:---:|
| ![](docs/screenshots/party.png) | ![](docs/screenshots/settings.png) |

> 以上截图为 **v1.9.1** 实机界面渲染（默认浅色主题，另有「液态玻璃」「深色」两套可选）；为规避第三方版权与隐私风险，展示中的封面、曲目与歌词均为原创演示素材。

## 功能

- **一个搜索框，两个平台**：网易云音乐与 QQ 音乐聚合搜索（歌名、歌手、专辑、歌单），哪边有版权就用哪边播放；发现音乐页右上角支持一键在 **网易云 ↔ QQ 音乐** 发现页之间切换。
- **高规格本地播放器**：支持 MP3 与 FLAC 无损边下边播与本地缓存、可指定声卡 / DAC（含 Windows ASIO 独占输出）且无缝续播、蓝牙耳机唤醒防吞前奏、逐字歌词 + 翻译高亮与点击跳转。
- **和朋友一起听（自建权威房间服务端）**：
  - **跨平台共用同一服务端**：Windows / Linux / Android 连同一台房间服务器即可进入公共房间或 6 位口令私人房间；服务端采用权威队列协议（`queue_v2` + 轻量 `playback`），支持同曲连续点播、插播与多房主幂等切歌；
  - **三项精细房主权限**：房主可通过紧凑迷你胶囊开关分别控制「允许成员控制播放」「允许成员添加歌曲」「允许成员直接点播」（关闭直接点播时成员点歌自动转入待播队尾）；
  - **安全可控的 Web 控制台**：服务端内置 Web 控制台，支持常驻房间管理、TOTP 房主验证器绑定、文字/图片公告配置与一键导出房间聊天记录 `.txt`，并自带**路径安全入口（`/<安全口令>`）+ 管理员账号/密码**双重保护；
  - **不共享账号、不转发音频**：每位听友使用各自账号本地取流，服务器只转发歌曲身份、播放进度、聊天与通用插件消息。
- **丰富的第一方插件生态（可按需开关）**：
  - 默认内置 `room-chat-plugin`（房间聊天卡片、悬停输入框浮现动态追踪预设气泡、本地持久化记录）、`room-interact-plugin`（右键自己成员胶囊向全房触发爱心 / 点赞 / 泼墨水特效）、`mood-backdrop-plugin`（音乐情绪沉浸：舞台页全屏柔光，浏览页收敛在播放胶囊内）与 `season-snow-plugin`（底部播放胶囊冬日落雪与起伏积雪装扮，可调雪花密度）；
  - 另提供可选 `dock-tooltip-plugin`（左侧竖坞悬停名称提示）；**设置 → 关于 → 插件** 支持卡片式独立启用/禁用任意插件，服务端提供通用插件通道与 HTTP 路由，扩展新插件无需改服务端核心。
- **精致无割裂的界面体验**：无边框圆角窗口、左侧悬浮竖坞、实底防透字悬浮播放胶囊（页面内容自然滑入胶囊背后渐隐，无割裂白边）、圆角悬浮队列岛、大封面上下羽化歌词舞台；提供「浅色 / 液态玻璃 / 深色」三套主题与「一式 / 二式」页面转场一键切换，支持自由选择系统字体与房间头像来源（网易云 / QQ 音乐）。
- **顶部灵动岛**：播放时最小化窗口，屏幕顶部出现纯深底 + 极淡封面微光的灵动岛（封面、歌名、三根对称音浪），切歌自动展开信息卡，点击展开带主题粉主控键与精致进度线的控制台，支持透明度、缩放、点击穿透等细致调校。
- **账号多设备漫游**：网易云音乐与 QQ 音乐均支持 App 扫码登录与自动续期，支持一键复制 / 导入登录状态，换台电脑免重复扫码。

## 运行

### 环境

- JDK **21**（项目使用 Java 21 toolchain）
- Windows 10/11 或主流 Linux 桌面（X11 / Wayland）
- 网络可访问 `music.163.com`、`y.qq.com`、`c.y.qq.com`、`u.y.qq.com`
- Linux 中文界面建议安装 `fonts-noto-cjk`（否则可能显示方框）

### 从源码运行

```bash
# Windows
gradlew.bat run

# Linux / macOS
./gradlew run
```

首次构建需要下载 Gradle 依赖与 Compose / Skiko 运行时，耗时几分钟。Linux 下如果 `gradlew` 没有执行权限，先运行 `chmod +x gradlew`。

## 使用已构建的 Windows 版本

Release 里的 Windows x64 便携版是一个 zip，解压后得到 `ResonantFennec-windows-x64/`：

- `ResonantFennec-windows-x64-1.9.1.zip`：免安装版，解压后双击 `ResonantFennec.exe`；
- `ResonantFennec-1.9.1.msi`：系统级安装包，安装/卸载会弹 UAC 管理员确认；
- 需要自己打包时，便携版用 `pwsh tools/package-portable.ps1`，安装包用 `pwsh tools/package-msi.ps1`。

整个 `ResonantFennec-windows-x64` 文件夹可以拷贝到其他 Windows 电脑直接运行，不需要安装 JDK。

> **数据目录**：安装版默认把账号、缓存和日志放在 `%APPDATA%\ResonantFennec`（首次从旧版 `ListenTogether` 升级时会自动平滑迁移配置与本地聊天记录），安装时可以选择其他目录；zip 便携版固定在解压目录的 `userdata/`。登录状态不会被打进安装包，卸载或删除便携版 `userdata` 后需要重新登录。


### 构建 Windows 便携版

```bash
gradlew.bat createDistributable
```

输出：`build/compose/binaries/main/app/ResonantFennec/ResonantFennec.exe`。整个 `ResonantFennec` 文件夹可以直接拷贝到其他 Windows 电脑运行（需要 x64）。

### 构建 Linux 版本

```bash
sudo apt install -y fakeroot dpkg-dev   # Debian / Ubuntu
./gradlew createDistributable           # 免安装目录
./gradlew packageDeb                    # .deb 安装包
```

`createDistributable` 输出：`build/compose/binaries/main/app/ResonantFennec/bin/ResonantFennec`。

### 构建安装包

```bash
pwsh tools/package-portable.ps1   # Windows：便携版 zip，带 portable.flag
pwsh tools/package-msi.ps1        # Windows：系统级 MSI，安装时可选用户数据目录
./gradlew packageDeb              # Linux
```

`package-msi.ps1` 会自己准备 WiX 3.14（缺了就从 GitHub 下载到 `tools/wix314`），先出便携镜像，
再用 jpackage 生成镜像和 wixobj，最后手工 `light -sval` 链出 MSI。自定义安装页和
`data_dir.txt` 的写入逻辑在 `packaging/wix/`。

> 为什么不直接 `gradlew packageMsi`：jpackage 调 light 时会跑 ICE 校验（ICE05/06/07/09），
> 这些校验要通过 Windows Installer 服务建临时数据库，在部分机器或非交互会话里会被拒
> （Error 1719），light 以 216 退出，jpackage 就报「不支持的参数」。脚本跳过 ICE 校验即可，
> 校验本身只做静态检查，不影响安装包能用。
>
> 另一条路：jpackage 自己下载的 WiX 有时版本不对，`packageMsi` 会直接失败——用便携版或这个脚本都行。

### 跨平台可执行 jar（仅开发自用，不再随 Release 发布）

```bash
./gradlew packageUberJarForCurrentOS
```

输出在 `build/compose/jars/`。注意：Compose 的 fat jar 只包含**当前操作系统**的 Skiko 原生库，Linux 版需要在 Linux 上构建，Windows 版需要在 Windows 上构建。

## 使用

### 网易云音乐

1. 点击左下角头像或设置里的“扫码登录”。
2. 打开网易云音乐 App 扫描二维码，并在手机上确认。
3. 登录成功后推荐歌单、个人歌单和播放权限会自动刷新。

> 网易云现在对未登录请求基本不再返回播放地址，**播放必须登录**；能播放哪些歌取决于账号本身的版权 / 会员状态。

### QQ 音乐

1. 点击左下角头像或设置里的“扫码登录”，切到 **QQ 扫码**。
2. 打开 QQ 音乐 App 扫描二维码，并在手机上确认。
3. 登录成功后即可播放账号有权限的歌曲；搜索和歌词不需要登录。

> 扫码换到的登录凭证约三天有效，程序会保存续期凭证并在到期前自动续期。

Cookie 只保存在本机配置目录，不会上传，也不会在“一起听”中共享。

### 一起听

页面右上角可以在「公共房间」和「私人房间」之间切换，**默认停在公共房间**。两种房间都跑在同一台房间服务器上：先启动服务端，再在「设置 → 房间服务器」填地址即可。

#### 下载与部署房间服务器

不需要克隆源码，也不需要装 Gradle —— 直接下载 [Releases](https://github.com/WaterFox117/ResonantFennec/releases) 里的服务端压缩包 `resonant-fennec-server-<版本号>.zip` 即可（仅需 **JRE / JDK 17+**，推荐 **21**）。

##### 方式 A：Linux 云主机部署 + 开机自启（推荐，与下方自动更新脚本配套）

1. **安装 Java 21 与解压工具**：

   ```bash
   # Ubuntu / Debian
   sudo apt update && sudo apt install -y openjdk-21-jre-headless wget unzip

   # CentOS / Rocky / AlmaLinux
   sudo dnf install -y java-21-openjdk-headless wget unzip
   ```

2. **下载并解压最新服务端到 `~/resonant-fennec-server`**：

   ```bash
   mkdir -p ~/resonant-fennec-server
   wget -O ~/resonant-fennec-server.zip \
     https://github.com/WaterFox117/ResonantFennec/releases/download/v1.9.1/resonant-fennec-server-1.9.1.zip
   unzip -q -o ~/resonant-fennec-server.zip -d ~/resonant-fennec-server
   rm -f ~/resonant-fennec-server.zip
   sed -i 's/\r$//' ~/resonant-fennec-server/start.sh
   chmod +x ~/resonant-fennec-server/start.sh
   ```

3. **首次试跑并自检**（顺便在终端里记下自动生成的初始管理员密码，以及按需设置面板安全口令）：

   ```bash
   cd ~/resonant-fennec-server && ./start.sh
   ```

   看到服务启动日志后，可另开终端执行 `curl http://127.0.0.1:8848/health`（返回 `{"ok":true,...}` 即成功），确认无误后按 `Ctrl+C` 停止，准备交给后台服务常驻。

4. **配置 `systemd` 后台常驻与开机自启**（命令会自动填入当前用户名和家目录，直接整段复制运行即可）：

   ```bash
   sudo tee /etc/systemd/system/resonant-fennec.service > /dev/null << EOF
   [Unit]
   Description=Resonant Fennec Room Server
   After=network-online.target
   Wants=network-online.target

   [Service]
   Type=simple
   User=$(whoami)
   WorkingDirectory=$HOME/resonant-fennec-server
   ExecStart=$HOME/resonant-fennec-server/start.sh
   Restart=always
   RestartSec=3

   [Install]
   WantedBy=multi-user.target
   EOF

   sudo systemctl daemon-reload
   sudo systemctl enable --now resonant-fennec
   systemctl status resonant-fennec --no-pager -l
   ```

   > 别忘了在云主机安全组和系统防火墙放行 **TCP 8848** 端口（若修改了 `server.conf` 中的 `port=` 则放行对应端口）。

##### 方式 B：Windows 本机或 Docker 快速运行

- **Windows**：从 [Releases](https://github.com/WaterFox117/ResonantFennec/releases) 下载 `resonant-fennec-server-1.9.1.zip`，解压后双击 `start.bat` 即可运行（需已安装 JRE 17+，或在同目录 `server.conf` 的 `java=` 中指定 Java 路径）。
- **Docker**：解压服务端发布包后进入目录，直接运行 `docker compose up -d --build`。
- **源码本地开发调试**：仅在已克隆本仓库进行开发调试时，才需要在仓库根目录运行 `./gradlew :server:run`。

##### 连接客户端

1. 在播放器 **设置 → 一起听 → 房间服务器** 填入地址，例如 `ws://<服务器 IP 或域名>:8848`，点击 **保存地址**，再点 **测试连接** 确认连通；
2. 回到 **一起听** 页面，即可进入公共房间或创建 / 加入私人房间。

> 默认监听 `0.0.0.0:8848`，端口、监听地址与 JVM 参数可在同目录 `server.conf` 中修改（也支持环境变量 `RF_PORT` / `RF_HOST`，兼容旧变量 `LMTF_PORT` / `LMTF_HOST`）。更多协议与反代配置见 [docs/SERVER.md](docs/SERVER.md)。

#### Web 控制台安全入口与管理员账号密码

服务端 Web 控制台内置**路径安全入口（`/<安全口令>`）+ 管理员账号/密码**双重保护，凭据加盐加密保存在启动目录的 `admin.json`：

- **首次启动获取初始凭据**：默认管理员账号为 `admin`，首次启动会自动生成 12 位随机密码并打印在终端日志里（用 `systemd` 后台运行时可执行 `journalctl -u resonant-fennec -n 50 --no-pager` 查看）。交互式终端启动时会询问是否启用路径安全口令；后台无交互启动默认不启用，可按下面任一方式开启。
- **方式一：在 Web 控制台在线修改（推荐）**
  1. 浏览器打开控制台入口（未设口令时为 `http://<服务器>:8848/`，已设口令时为 `http://<服务器>:8848/<安全口令>`）并登录；
  2. 点击页面右上角 **「安全设置」**，即可直接修改管理员账号、登录密码以及开启 / 更换 / 关闭路径安全口令；
  3. 点击保存后立即加密写入 `admin.json`；若修改了路径安全口令，页面会自动跳转到新入口。
- **方式二：通过 `server.conf` 修改或忘记密码 / 口令时重置**
  1. 编辑服务端目录下的 `server.conf`，在末尾填入需要覆盖的项（留空的项保持原值不变）：

     ```ini
     admin_user=admin
     admin_password=你的新密码
     # 启用或修改路径安全入口（自动转小写，仅支持字母、数字、-、_）；填 off 可关闭路径入口
     panel_secret=my-panel
     ```

  2. 保存后重启服务端（如 `sudo systemctl restart resonant-fennec` 或重新运行 `start.sh` / `start.bat`），新凭据会自动加密写入 `admin.json`；
  3. **安全建议**：确认新账号密码能正常登录后，建议把 `server.conf` 里的 `admin_password=` 清空保存，避免明文密码长期留在配置文件里。
- **方式三：通过环境变量覆盖（适合 Docker / systemd）**
  - 支持环境变量 `RF_ADMIN_USER`、`RF_ADMIN_PASSWORD`、`RF_PANEL_SECRET`（优先级高于 `server.conf`，`RF_PANEL_SECRET=off` 表示关闭路径入口），在 `docker-compose.yml` 的 `environment:` 或 `systemd` 服务配置里填写并重启即可生效。

> 客户端进房与同步所需的 `/health`、`/api/notice`（只读）、`/room/{code}` 和 `/ws` 始终免登录，不受控制台密码与路径入口影响。

#### Linux 服务端一键自动更新脚本（`~/update_rf.sh`）

下面脚本不依赖额外工具（无需安装 `jq`，直接用系统自带的 `wget`、`grep` 和 `sed` 解析 GitHub API）：**不传参数时自动拉取 `WaterFox117/ResonantFennec` 最新的正式 Release**，传入版本号时按指定版本部署（兼容 `1.9.1` 和 `v1.9.1` 两种写法），并配合 `systemd` 服务 `resonant-fennec` 自动停启与查状态。

##### 写入脚本并验证

在终端直接运行以下命令写入 `~/update_rf.sh`：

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

> **验证**：运行 `bash -n ~/update_rf.sh`，终端无任何报错即说明语法正确。

##### 执行脚本进行自动更新

以后升级只需运行不带参数的命令：

```bash
~/update_rf.sh
```

若偶尔需要回退或安装指定版本，仍可执行 `~/update_rf.sh 1.9.1`（或 `~/update_rf.sh v1.9.1`）。

> **验证**：终端先打印 `检测到最新版本: v1.9.1`（或当前最新版本号），随后自动下载、重启服务，并在最后显示 `Active: active (running)`。

##### 注意事项

- **仅识别正式 Release**：GitHub 的 `/releases/latest` 接口默认只返回最新的正式版，会自动忽略勾选了 Pre-release 或 Draft 的版本；如果测试时发了预发布版，手动传版本号运行即可。
- **API 频次限制**：GitHub 对未登录 IP 的 API 限制为每小时 60 次请求，日常手动更新完全够用；如果之后要放进 `crontab` 定时自动检查更新，建议间隔设为 10 分钟以上，并加上“本地版本号比对”避免无新版本时反复重启服务。
- **服主数据保留**：脚本第 4 步会清空旧的 `~/resonant-fennec-server` 目录；如果你保留有自定义 `server.conf`、常驻房间 `rooms.json`、控制台账密 `admin.json`、公告 `notice.json` 与 `notice-images/`，请先备份并在更新后还原。

#### 公共房间

服务端启动时会自动创建一个公共房间，不需要口令：

1. 进入「一起听」，默认显示的就是公共房间的加入卡片；
2. 填一个昵称，点「进入公共房间」；
3. 第一个进入的人自动成为房主；房主离开后，下一位成员自动接管，房间本身不会关闭。

所有连接到这台服务器的人共用同一个公共房间，适合熟人之间随手一起听；如果不想被陌生人进来，请用私人房间。

#### 私人房间

1. 房主在“一起听 → 私人房间 → 创建房间”拿到 6 位口令，发给朋友；朋友在“加入房间”填同一个口令即可。
2. 房主可以独立开关“允许成员控制播放”“允许成员添加歌曲”和“允许成员直接点播”；成员能点歌、暂停、跳转；客户端和服务端都装好房间聊天插件（`room-chat-plugin`）后，房间左侧卡片右上角会出现切换按钮，可以切到「聊天」卡片（替换待播放队列的位置），见 [docs/PLUGINS.md](docs/PLUGINS.md)。
3. 房主离开后房间会关闭，想继续听需要重新创建。
4. 服务端 Web 控制台创建的**常驻私人房间**会绑定手机验证器（TOTP）：先扫码 / 手动输入密钥，再输入手机上的 6 位验证码确认，验证通过才会真正创建房间；客户端加入时**填了验证码**才会以房主身份进入并加密记住密钥，之后自动验证；**不填验证码也能进**，只是普通成员、没有房主权限。房主权限只在进房时决定，想中途获得权限需要退出后重新带验证码加入；多人分别验证可同时拥有房主权限。

提示：

- 服务器只转发“第几首、第几秒”、聊天和通用插件消息，**不传音频、不传 Cookie**；发布包已默认自带第一方插件（客户端程序根目录 `plugins/` 含 `room-chat-plugin.jar`、`room-interact-plugin.jar`、`mood-backdrop-plugin.jar`、`season-snow-plugin.jar`，服务端发布包根目录 `plugins/` 含 `room-chat-plugin.jar`、`room-interact-plugin.jar`）。不需要哪个功能可以直接在 **设置 → 关于 → 插件** 里关闭，或删掉对应 jar；可选的 `dock-tooltip-plugin.jar` 放进客户端 `plugins/` 即可启用；
- 房间右侧是服主的公告区：默认文字公告，不传图片；服主可在 Web 控制台切到图片轮播并上传图片，客户端才会按服务器地址和图片哈希缓存，只下载变化的图；
- 两台电脑不用在同一个网络，也不用公网 IP，只要都能连到这台服务器；
- Web 控制台内置路径安全入口（`/<安全口令>`）与管理员账密双重保护；公网部署仍建议配合 Nginx 反向代理与 HTTPS/WSS。

#### 同一账号在多地点登录

网易云 / QQ 都支持同一个账号在多台设备登录。用“设置 → 多设备登录”：

1. 在已登录的设备点 **复制登录状态**。
2. 在另一台设备点 **从剪贴板导入**。
3. 两台设备都进入同一个一起听房间，就能各自取流并同步到同一秒。

登录状态里包含 Cookie，等同账号凭据，只发给自己信任的设备。平台对同时播放的设备数可能有限制，以平台规则为准。

## 项目结构

```
src/
├─ commonMain/kotlin/app/listentogether/
│  ├─ core/
│  │  ├─ model / config / net         数据模型、配置、HTTP、Cookie
│  │  ├─ source/netease              网易云搜索、取流、歌词、歌单、扫码登录
│  │  ├─ source/qq                  QQ 搜索、vkey 取流、歌词、榜单、扫码登录
│  │  ├─ lyrics                      LRC / YRC 解析
│  │  ├─ player                      队列、播放控制、一起听桥接
│  │  ├─ party                       一起听接口、省带宽协议、服务器房间实现
│  │  └─ AppState.kt                 Compose 状态与业务编排
│  ├─ ui/                            主题、通用组件（含灵动岛胶囊）、页面、播放栏、歌词页
│  └─ platform/                      expect 接口（HTTP / 平台 / 图片 / 二维码）
├─ jvmSharedMain/kotlin/app/listentogether/
│  └─ party/ServerPartyService.kt    自建服务器房间（WebSocket，桌面 / Android 共用）
└─ desktopMain/kotlin/app/listentogether/
   ├─ Main.kt                        窗口入口
   ├─ App.kt                         无边框窗口、标题栏、页面容器
   ├─ island/                        灵动岛浮层窗口（透明置顶、窗口区域裁剪、点击穿透）
   └─ platform/                      Java Sound + JLayer 音频、Skia 图片、存储

server/                              一起听房间服务端（Ktor + Netty，独立 JVM 工程）
```

更详细的设计说明见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

## 技术栈

- Kotlin 2.1.21 + Compose Multiplatform 1.8.2
- Ktor Client (CIO) + Ktor Server (Netty) + kotlinx.serialization
- JLayer 1.0.1 + Java Sound（桌面 MP3 解码）
- ZXing core（登录二维码）
- 网易云 / QQ 音乐非官方 Web 接口

## Android 移植

Android 版在 **`android` 分支**上开发，`main` 只保证桌面版干净、可构建、可发布。两个分支共享
`commonMain`（业务模型、接口、播放控制、房间协议、全部 Compose UI），差异只在各自的平台层。

当前状态（2026-12-08）：已能在手机上运行——底部悬浮坞 + 迷你播放器 + 全屏舞台，Media3 ExoPlayer
播放，封面用系统解码，公共房间和私人房间都能连。

```bash
# 需要 Android SDK（local.properties 指向 sdk.dir）
./gradlew :assembleDebug
# 产物：build/outputs/apk/debug/listentogether-debug.apk
adb install -r build/outputs/apk/debug/listentogether-debug.apk
```

结构：

- `jvmSharedMain`：桌面 / Android 共用的一份实现——服务器房间（`ServerPartyService`，WebSocket）、
  ZXing 二维码、网易云 EAPI/weapi 加密、Ktor CIO 客户端。
- `androidMain`：`AndroidStorage`（`filesDir` / `cacheDir`）、`AndroidAudioEngine`（Media3）、
  `AndroidImageLoader`（BitmapFactory）、`MainActivity` / `LmtfApplication`、`MobileApp` 手机外壳。
- `commonMain/ui/mobile`：手机端外壳与全屏舞台；`LocalIsCompact` 控制页面在窄屏下的列数、
  间距和堆叠方式，桌面窗口不受影响。

限制：音频目前是流式播放（没有落地缓存），也还没有前台服务 / 媒体通知；平板与横屏尚未单独排版。


## 开发与验证

```bash
# 解码一段公开的 15 秒 MP3，验证下载、JLayer 解码、暂停、恢复、跳转
./gradlew audioSmoke

# 仅编译
./gradlew compileKotlinDesktop
```

音频冒烟测试会实际播放约几秒钟声音，适合排查声卡 / JLayer 问题。

## 已知限制

- 使用各平台**非官方接口**，接口随时可能变更；仅供个人学习与自用，请支持正版。
- 音频解码支持 MP3 与 FLAC；音质菜单里 MP3 按码率（320k）、FLAC 按采样率（44.1kHz / 48kHz / 96kHz）显示，账号拿不到无损会依次降级。
- 登录后仍无法播放时：先确认歌曲本身在你的账号下可听（会员 / 版权），再到“设置 → 音频输出”确认没有选到 Steam Streaming / VB-Audio 等虚拟设备；网易云取流走的是 EAPI 加密接口。
- 网易云播放必须登录；QQ 播放必须登录（扫码登录），会员歌曲需要对应会员。
- “一起听”的公共房间和私人房间都依赖自建房间服务器（下载发布包里的 `resonant-fennec-server` 运行即可）；客户端只需填写一个服务器地址。
- 界面按桌面键鼠设计，暂未适配触摸 / 小屏。

## 致谢

- UI 风格参考 [DangoMusic](https://github.com/Sorihiko/DangoMusic)（GPL-3.0），本项目的代码为独立实现。
- [JLayer](https://github.com/umjammer/jlayer)（LGPL-2.1）、[ZXing](https://github.com/zxing/zxing)（Apache-2.0）、[Ktor](https://ktor.io/)（Apache-2.0）、[Compose Multiplatform](https://www.jetbrains.com/compose-multiplatform/)（Apache-2.0）。
- 第三方许可详情见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 许可

[GPL-3.0](LICENSE)。音乐内容版权归各平台与版权方所有，本项目不附带任何音频资源。






