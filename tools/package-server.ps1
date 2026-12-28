# 同聆屿 · Resonant Fennec 房间服务端发布包打包脚本
#
# 用法（仓库根目录）：
#   pwsh tools/package-server.ps1
#
# 输出：dist\resonant-fennec-server-<version>.zip（zip 根目录直接是 jar / 启动脚本 / plugins/）。
# 只需要 JDK 21；默认用工程内 .gradle-home 缓存。

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$version = (Select-String -Path (Join-Path $root 'server\build.gradle.kts') -Pattern '^version = "(.+)"$').Matches[0].Groups[1].Value
$distDir = Join-Path $root 'dist'
$stageRoot = Join-Path $root 'build\server-package-stage'
$stage = Join-Path $stageRoot 'resonant-fennec-server'
$zip = Join-Path $distDir "resonant-fennec-server-$version.zip"

function Write-Step($text) { Write-Host "==> $text" -ForegroundColor Cyan }

Write-Step "构建服务端 fatJar 和房间内置插件"
$gradleArgs = @('--console=plain', ':server:fatJar', ':room-chat-plugin:jar', ':room-interact-plugin:jar')
if (Test-Path (Join-Path $root '.gradle-home')) { $gradleArgs = @('-g', '.gradle-home') + $gradleArgs }
& (Join-Path $root 'gradlew.bat') @gradleArgs
if ($LASTEXITCODE -ne 0) { throw "Gradle 构建失败（$LASTEXITCODE）" }

$jar = Join-Path $root 'server\build\libs\resonant-fennec-server.jar'
if (-not (Test-Path $jar)) { throw "找不到服务端 jar：$jar" }
$pluginJar = Join-Path $root 'room-chat-plugin\build\libs\room-chat-plugin.jar'
if (-not (Test-Path $pluginJar)) { throw "找不到插件 jar：$pluginJar" }
$interactPluginJar = Join-Path $root 'room-interact-plugin\build\libs\room-interact-plugin.jar'
if (-not (Test-Path $interactPluginJar)) { throw "找不到插件 jar：$interactPluginJar" }

if (Test-Path -LiteralPath $stageRoot) { Remove-Item -LiteralPath $stageRoot -Recurse -Force }
New-Item -ItemType Directory -Force -Path $stage | Out-Null

Copy-Item -LiteralPath $jar -Destination $stage -Force
Copy-Item -LiteralPath (Join-Path $root 'server\launcher\使用说明.txt') -Destination $stage -Force
Copy-Item -LiteralPath (Join-Path $root 'server\launcher\server.conf') -Destination $stage -Force
Copy-Item -LiteralPath (Join-Path $root 'server\launcher\start.bat') -Destination $stage -Force
Copy-Item -LiteralPath (Join-Path $root 'server\launcher\start.sh') -Destination $stage -Force
Copy-Item -LiteralPath (Join-Path $root 'server\Dockerfile') -Destination $stage -Force
Copy-Item -LiteralPath (Join-Path $root 'server\docker-compose.yml') -Destination $stage -Force

$plugins = Join-Path $stage 'plugins'
New-Item -ItemType Directory -Force -Path $plugins | Out-Null
Copy-Item -LiteralPath $pluginJar -Destination $plugins -Force
Copy-Item -LiteralPath $interactPluginJar -Destination $plugins -Force

New-Item -ItemType Directory -Force -Path $distDir | Out-Null
if (Test-Path -LiteralPath $zip) { Remove-Item -LiteralPath $zip -Force }
Compress-Archive -Path (Join-Path $stage '*') -DestinationPath $zip -CompressionLevel Optimal
Remove-Item -LiteralPath $stageRoot -Recurse -Force
Write-Step "zip: $zip（$([math]::Round((Get-Item $zip).Length / 1MB, 1)) MB）"
