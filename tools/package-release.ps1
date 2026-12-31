# 同聆屿 · Resonant Fennec 新版完整打包入口
#
# 用法（仓库根目录）：
#   pwsh tools/package-release.ps1
#   pwsh tools/package-release.ps1 -SkipMsi      # 只更新便携版 + 服务端
#
# 默认依次做：Windows 便携 zip、MSI、服务端 zip、dist 文档副本、SHA256SUMS.txt。
# 版本号沿用 build.gradle.kts 的当前版本（改进不升版本号，直接顶掉当前版本产物）。
param(
    [switch]$SkipPortable,
    [switch]$SkipMsi,
    [switch]$SkipServer
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$distDir = Join-Path $root 'dist'
$version = (Select-String -Path (Join-Path $root 'build.gradle.kts') -Pattern '^version = "(.+)"$').Matches[0].Groups[1].Value

function Write-Step($text) { Write-Host "==> $text" -ForegroundColor Cyan }

if (-not $SkipPortable) {
    & (Join-Path $PSScriptRoot 'package-portable.ps1')
    if ($LASTEXITCODE -ne 0) { throw "便携版打包失败（$LASTEXITCODE）" }
}
if (-not $SkipMsi) {
    & (Join-Path $PSScriptRoot 'package-msi.ps1')
    if ($LASTEXITCODE -ne 0) { throw "MSI 打包失败（$LASTEXITCODE）" }
}
if (-not $SkipServer) {
    & (Join-Path $PSScriptRoot 'package-server.ps1')
    if ($LASTEXITCODE -ne 0) { throw "服务端打包失败（$LASTEXITCODE）" }
}

Write-Step '构建可选客户端插件（输出到 dist\optional-plugins\）'
$optArgs = @('--console=plain', ':dock-tooltip-plugin:jar', ':season-snow-plugin:jar')
if (Test-Path (Join-Path $root '.gradle-home')) { $optArgs = @('-g', '.gradle-home') + $optArgs }
& (Join-Path $root 'gradlew.bat') @optArgs
if ($LASTEXITCODE -ne 0) { throw "可选插件构建失败（$LASTEXITCODE）" }
$optDir = Join-Path $distDir 'optional-plugins'
New-Item -ItemType Directory -Force -Path $optDir | Out-Null
Copy-Item -LiteralPath (Join-Path $root 'dock-tooltip-plugin\build\libs\dock-tooltip-plugin.jar') -Destination $optDir -Force
Copy-Item -LiteralPath (Join-Path $root 'season-snow-plugin\build\libs\season-snow-plugin.jar') -Destination $optDir -Force

Write-Step '同步 dist 文档'
Copy-Item -LiteralPath (Join-Path $root 'README.md') -Destination (Join-Path $distDir 'README.md') -Force
Copy-Item -LiteralPath (Join-Path $root 'PRIVACY.md') -Destination (Join-Path $distDir 'PRIVACY.md') -Force
Copy-Item -LiteralPath (Join-Path $root 'THIRD_PARTY_NOTICES.md') -Destination (Join-Path $distDir 'THIRD_PARTY_NOTICES.md') -Force
Copy-Item -LiteralPath (Join-Path $root 'LICENSE') -Destination (Join-Path $distDir 'LICENSE') -Force
Copy-Item -LiteralPath (Join-Path $root 'packaging\使用说明.txt') -Destination (Join-Path $distDir '使用说明.txt') -Force
$distDocs = Join-Path $distDir 'docs'
New-Item -ItemType Directory -Force -Path $distDocs | Out-Null
foreach ($name in @('ARCHITECTURE.md', 'DESIGN.md', 'PLUGINS.md', 'PROGRESS.md', 'SERVER.md')) {
    Copy-Item -LiteralPath (Join-Path $root "docs\$name") -Destination (Join-Path $distDocs $name) -Force
}

Write-Step '更新 SHA256SUMS.txt'
$artifacts = @(
    "ResonantFennec-$version.msi",
    "ResonantFennec-windows-x64-$version.zip",
    "resonant-fennec-server-$version.zip"
)
$lines = foreach ($name in $artifacts) {
    $path = Join-Path $distDir $name
    if (-not (Test-Path -LiteralPath $path)) { throw "缺少发布产物：$path" }
    $hash = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $name"
}
Set-Content -LiteralPath (Join-Path $distDir 'SHA256SUMS.txt') -Value $lines -Encoding ASCII

Write-Step '同步 dist 下现有解压目录（被运行中进程占用的文件会跳过并列出）'
$syncErrors = New-Object System.Collections.Generic.List[string]
function Try-CopyFile([string]$src, [string]$dst, [string]$label) {
    try {
        if (Test-Path -LiteralPath $dst) {
            $s = Get-Item -LiteralPath $src
            $d = Get-Item -LiteralPath $dst
            if ($s.Length -eq $d.Length) {
                $srcHash = (Get-FileHash -LiteralPath $src -Algorithm SHA256).Hash
                $dstHash = (Get-FileHash -LiteralPath $dst -Algorithm SHA256).Hash
                if ($srcHash -eq $dstHash) { return }
            }
        }
        $parent = Split-Path -Parent $dst
        if ($parent) { New-Item -ItemType Directory -Force -Path $parent | Out-Null }
        Copy-Item -LiteralPath $src -Destination $dst -Force -ErrorAction Stop
    } catch {
        $syncErrors.Add("$label：$($_.Exception.Message)")
    }
}

$clientExtracted = Join-Path $distDir "ResonantFennec-windows-x64-$version\ResonantFennec-windows-x64"
$clientImage = Join-Path $root 'build\compose\binaries\main\app\ResonantFennec'
if ((Test-Path -LiteralPath $clientExtracted) -and (Test-Path -LiteralPath $clientImage)) {
    foreach ($file in Get-ChildItem -LiteralPath (Join-Path $clientImage 'app') -File) {
        Try-CopyFile $file.FullName (Join-Path $clientExtracted "app\$($file.Name)") "客户端 app\$($file.Name)"
    }
    $imagePlugins = Join-Path $clientImage 'plugins'
    if (Test-Path -LiteralPath $imagePlugins) {
        foreach ($file in Get-ChildItem -LiteralPath $imagePlugins -File) {
            Try-CopyFile $file.FullName (Join-Path $clientExtracted "plugins\$($file.Name)") "客户端 plugins\$($file.Name)"
        }
    }
    $exe = Join-Path $clientImage 'ResonantFennec.exe'
    if (Test-Path -LiteralPath $exe) {
        Try-CopyFile $exe (Join-Path $clientExtracted 'ResonantFennec.exe') '客户端 ResonantFennec.exe'
    }
}

$serverExtracted = Join-Path $distDir "resonant-fennec-server-$version"
if (Test-Path -LiteralPath $serverExtracted) {
    $serverFiles = @(
        @((Join-Path $root 'server\build\libs\resonant-fennec-server.jar'), 'resonant-fennec-server.jar'),
        @((Join-Path $root 'server\launcher\使用说明.txt'), '使用说明.txt'),
        @((Join-Path $root 'server\launcher\server.conf'), 'server.conf'),
        @((Join-Path $root 'server\launcher\start.bat'), 'start.bat'),
        @((Join-Path $root 'server\launcher\start.sh'), 'start.sh'),
        @((Join-Path $root 'server\Dockerfile'), 'Dockerfile'),
        @((Join-Path $root 'server\docker-compose.yml'), 'docker-compose.yml'),
        @((Join-Path $root 'server\plugins\README.txt'), 'plugins\README.txt'),
        @((Join-Path $root 'room-chat-plugin\build\libs\room-chat-plugin.jar'), 'plugins\room-chat-plugin.jar'),
        @((Join-Path $root 'room-interact-plugin\build\libs\room-interact-plugin.jar'), 'plugins\room-interact-plugin.jar')
    )
    foreach ($pair in $serverFiles) {
        if (Test-Path -LiteralPath $pair[0]) {
            Try-CopyFile $pair[0] (Join-Path $serverExtracted $pair[1]) "服务端 $($pair[1])"
        }
    }
}
if ($syncErrors.Count -gt 0) {
    Write-Warning "以下文件被占用或复制失败，关闭对应程序后重新解压 / 再跑一次打包即可："
    $syncErrors | ForEach-Object { Write-Host "  - $_" -ForegroundColor Yellow }
} else {
    Write-Host '解压目录已同步（有就更新，没有就跳过）。'
}

Write-Step "完成：$version（dist\）"
Get-ChildItem -LiteralPath $distDir -Filter "*$version*" | Select-Object Name, Length, LastWriteTime
