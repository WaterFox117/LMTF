# 同聆屿 · Resonant Fennec Windows MSI 打包脚本
#
# 为什么不用 `gradlew packageMsi`：
#   jpackage 调 light.exe 时会执行 ICE 校验（ICE05/06/07/09），这些校验要通过 Windows
#   Installer 服务跑一遍临时数据库。在部分机器 / 非交互会话里服务访问被拒（Error 1719），
#   light 直接以 216 退出，jpackage 就报 "msi 无效参数支持"。
#   这里的做法是：让 jpackage 先生成镜像和 wixobj（用 --temp 保留中间产物），
#   再由脚本自己用 `light -sval` 跳过 ICE 校验把 MSI 链出来。
#
# 用法（仓库根目录）：
#   pwsh tools/package-msi.ps1
#
# 前置：WiX 3.x。脚本会优先用 tools/wix314，缺失时自动从 GitHub 下载 wix314-binaries.zip。

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$wix = Join-Path $root 'tools\wix314'
$work = Join-Path $root 'build\msi-build'
$input = Join-Path $work 'input'
$tmp = Join-Path $work 'temp'
$outDir = Join-Path $root 'build\compose\binaries\main\msi'
$distDir = Join-Path $root 'dist'

function Write-Step($text) { Write-Host "==> $text" -ForegroundColor Cyan }

# ---------------------------------------------------------------- WiX
if (-not (Test-Path (Join-Path $wix 'light.exe'))) {
    Write-Step '下载 WiX 3.14'
    $tools = Join-Path $root 'tools'
    New-Item -ItemType Directory -Force $tools | Out-Null
    $zip = Join-Path $tools 'wix314-binaries.zip'
    if (-not (Test-Path $zip)) {
        Invoke-WebRequest -Uri 'https://github.com/wixtoolset/wix3/releases/download/wix3141rtm/wix314-binaries.zip' -OutFile $zip
    }
    Expand-Archive -Path $zip -DestinationPath $wix -Force
}
$env:PATH = "$wix;$env:PATH"
$env:WIX = $wix

# light.exe 会往 TEMP 里建临时 MSI 数据库；系统 TEMP 权限异常时先失败 1719，
# 所以统一指到仓库内的目录，顺手也让构建产物可查。
$localTemp = Join-Path $work 'system-temp'
New-Item -ItemType Directory -Force $localTemp | Out-Null
$env:TEMP = $localTemp
$env:TMP = $localTemp

# ---------------------------------------------------------------- 打包镜像
$version = (Select-String -Path (Join-Path $root 'build.gradle.kts') -Pattern '^version = "(.+)"$').Matches[0].Groups[1].Value
Write-Step "构建便携镜像 $version"
$gradleArgs = @('--console=plain', 'createDistributable')
if (Test-Path (Join-Path $root '.gradle-home')) { $gradleArgs = @('-g', '.gradle-home') + $gradleArgs }
& (Join-Path $root 'gradlew.bat') @gradleArgs
if ($LASTEXITCODE -ne 0) { throw "createDistributable 失败（$LASTEXITCODE）" }

$appDir = Join-Path $root 'build\compose\binaries\main\app\ResonantFennec\app'
$mainJar = Get-ChildItem $appDir -Filter "resonant-fennec-desktop-$version-*.jar" | Select-Object -First 1
if (-not $mainJar) { throw "找不到主 jar：$appDir" }

# 自定义 WiX：安装时选择用户数据目录，默认 %APPDATA%\ResonantFennec。
$customWix = Join-Path $root 'packaging\wix'
$resourceDir = Join-Path $root 'build\compose\tmp\resources'
if (Test-Path $customWix) {
    New-Item -ItemType Directory -Force $resourceDir | Out-Null
    # chat-plugin.wxs 是 package-msi 自己编译的独立片段，不能作为 jpackage 的资源文件一起塞进去。
    Copy-Item (Join-Path $customWix 'main.wxs') $resourceDir -Force
    Copy-Item (Join-Path $customWix 'ui.wxf') $resourceDir -Force
    Copy-Item (Join-Path $customWix 'InstallDirNotEmptyDlg.wxs') $resourceDir -Force
}

# jpackage 的 --input 里不能再有它自己生成的 ResonantFennec.cfg，否则会撞文件名
if (Test-Path $input) { Remove-Item $input -Recurse -Force }
New-Item -ItemType Directory -Force $input | Out-Null
Copy-Item (Join-Path $appDir '*') $input -Recurse -Force
Remove-Item (Join-Path $input 'ResonantFennec.cfg') -Force -ErrorAction SilentlyContinue
Remove-Item (Join-Path $input 'ListenTogether.cfg') -Force -ErrorAction SilentlyContinue
Remove-Item (Join-Path $input '.jpackage.xml') -Force -ErrorAction SilentlyContinue

# ---------------------------------------------------------------- jpackage（到 light 会失败，属预期）
if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
New-Item -ItemType Directory -Force $outDir | Out-Null

function Q([string]$p) { '"' + $p.Replace('\', '\\') + '"' }
$argsFile = Join-Path $work 'jpackage.args.txt'
@(
    '--input', (Q $input),
    '--runtime-image', (Q (Join-Path $root 'build\compose\tmp\main\runtime')),
    '--resource-dir', (Q (Join-Path $root 'build\compose\tmp\resources')),
    # 注意 $APPDIR\\resources 里的双反斜杠：这是 jpackage 的参数文件（Java argsfile），
    # 单写 \r 会被当成回车转义，.cfg 里就会变成两行，启动时报「找不到主类 esources」。
    '--java-options', '"''-Dcompose.application.resources.dir=$APPDIR\\resources''"',
    # ASIO 原生库 jasiohost64.dll 和 jar 一起放在 app 目录
    '--java-options', '"''-Djava.library.path=$APPDIR''"',
    '--main-jar', ('"' + $mainJar.Name + '"'),
    '--main-class', '"app.listentogether.MainKt"',
    '--icon', (Q (Join-Path $root 'src\desktopMain\resources\icon.ico')),
    '--java-options', '"''-Dcompose.application.configure.swing.globals=true''"',
    '--java-options', '"''-Dskiko.library.path=$APPDIR''"',
    '--win-dir-chooser', '--win-shortcut', '--win-menu',
    '--win-menu-group', '"同聆屿"',
    '--type', '"msi"',
    '--dest', (Q $outDir),
    '--name', '"ResonantFennec"',
    '--description', '"同聆屿 · Resonant Fennec - 网易云 / QQ 音乐桌面播放器"',
    '--app-version', ('"' + $version + '"'),
    '--vendor', '"Resonant Fennec"',
    # --temp 保留中间产物：jpackage 的 light 一定会在 ICE 校验挂掉，后面要复用 wixobj
    '--temp', (Q $tmp)
) | Set-Content -Path $argsFile -Encoding UTF8

$jpackage = Join-Path (Split-Path (Get-Command java).Source) 'jpackage.exe'
if (-not (Test-Path $jpackage)) { $jpackage = 'jpackage' }
Write-Step 'jpackage 生成镜像与 wixobj（预计在 light 处失败）'
& $jpackage "@$argsFile" 2>&1 | Out-Host
$wixobj = Join-Path $tmp 'wixobj'
if (-not (Test-Path (Join-Path $wixobj 'main.wixobj'))) { throw 'jpackage 没有留下 wixobj，无法继续' }

# ---------------------------------------------------------------- 手工链 MSI（跳过 ICE）
$msi = Join-Path $outDir "ResonantFennec-$version.msi"
if (Test-Path $msi) { Remove-Item $msi -Force }
Write-Step 'light -sval 链接 MSI'
$imageDir = Join-Path $tmp 'images\win-msi.image\ResonantFennec'
$config = Join-Path $tmp 'config'

# 插件 jar 放在安装根目录 plugins/ 下（客户端只扫描程序根目录的 plugins/）。
$pluginJar = Join-Path $root 'room-chat-plugin\build\libs\room-chat-plugin.jar'
$interactPluginJar = Join-Path $root 'room-interact-plugin\build\libs\room-interact-plugin.jar'
$moodPluginJar = Join-Path $root 'mood-backdrop-plugin\build\libs\mood-backdrop-plugin.jar'
$snowPluginJar = Join-Path $root 'season-snow-plugin\build\libs\season-snow-plugin.jar'
if (-not (Test-Path $pluginJar)) { throw "找不到插件 jar：$pluginJar（createDistributable 应已构建 room-chat-plugin）" }
if (-not (Test-Path $interactPluginJar)) { throw "找不到插件 jar：$interactPluginJar（createDistributable 应已构建 room-interact-plugin）" }
if (-not (Test-Path $moodPluginJar)) { throw "找不到插件 jar：$moodPluginJar（createDistributable 应已构建 mood-backdrop-plugin）" }
if (-not (Test-Path $snowPluginJar)) { throw "找不到插件 jar：$snowPluginJar（createDistributable 应已构建 season-snow-plugin）" }
$imagePlugins = Join-Path $imageDir 'plugins'
New-Item -ItemType Directory -Force -Path $imagePlugins | Out-Null
Copy-Item $pluginJar $imagePlugins -Force
Copy-Item $interactPluginJar $imagePlugins -Force
Copy-Item $moodPluginJar $imagePlugins -Force
Copy-Item $snowPluginJar $imagePlugins -Force
$pluginWixobj = Join-Path $wixobj 'chat-plugin.wixobj'
& (Join-Path $wix 'candle.exe') -nologo -arch x64 `
    "-dRoomChatPluginJar=$pluginJar" `
    "-dRoomInteractPluginJar=$interactPluginJar" `
    "-dMoodBackdropPluginJar=$moodPluginJar" `
    "-dSeasonSnowPluginJar=$snowPluginJar" `
    -out $pluginWixobj (Join-Path $customWix 'chat-plugin.wxs')
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $pluginWixobj)) { throw "插件 WiX 片段编译失败（$LASTEXITCODE）" }

Push-Location $imageDir
try {
    & (Join-Path $wix 'light.exe') -nologo -spdb -sval `
        -ext WixUtilExtension -ext WixUIExtension `
        -b $config `
        -sice:ICE27 -sice:ICE91 `
        -loc (Join-Path $config 'MsiInstallerStrings_de.wxl') `
        -loc (Join-Path $config 'MsiInstallerStrings_en.wxl') `
        -loc (Join-Path $config 'MsiInstallerStrings_ja.wxl') `
        -loc (Join-Path $config 'MsiInstallerStrings_zh_CN.wxl') `
        -cultures:zh-cn `
        -out $msi `
        (Join-Path $wixobj 'main.wixobj') (Join-Path $wixobj 'bundle.wixobj') `
        (Join-Path $wixobj 'ui.wixobj') (Join-Path $wixobj 'InstallDirNotEmptyDlg.wixobj') `
        $pluginWixobj
    if ($LASTEXITCODE -ne 0) { throw "light 失败（$LASTEXITCODE）" }
} finally {
    Pop-Location
}

if (-not (Test-Path $msi)) { throw '没有生成 MSI' }
Write-Step "MSI: $msi（$([math]::Round((Get-Item $msi).Length / 1MB, 1)) MB）"

if (Test-Path $distDir) {
    Copy-Item $msi $distDir -Force
    Write-Step "已复制到 dist\$(Split-Path $msi -Leaf)"
}
