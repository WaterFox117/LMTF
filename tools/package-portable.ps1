# 同聆屿 · Resonant Fennec Windows 便携版 zip 打包脚本
#
# 用法（仓库根目录）：
#   pwsh tools/package-portable.ps1
#
# 输出：dist\ResonantFennec-windows-x64-<version>.zip
# zip 根目录会带 portable.flag，客户端据此把数据固定写到解压目录的 userdata。

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$version = (Select-String -Path (Join-Path $root 'build.gradle.kts') -Pattern '^version = "(.+)"$').Matches[0].Groups[1].Value
$distDir = Join-Path $root 'dist'

function Write-Step($text) { Write-Host "==> $text" -ForegroundColor Cyan }

Write-Step "构建便携镜像 $version"
$gradleArgs = @('--console=plain', 'createDistributable')
if (Test-Path (Join-Path $root '.gradle-home')) { $gradleArgs = @('-g', '.gradle-home') + $gradleArgs }
& (Join-Path $root 'gradlew.bat') @gradleArgs
if ($LASTEXITCODE -ne 0) { throw "createDistributable 失败（$LASTEXITCODE）" }

$src = Join-Path $root 'build\compose\binaries\main\app\ResonantFennec'
$stageRoot = Join-Path $root 'build\portable-stage'
$stage = Join-Path $stageRoot 'ResonantFennec-windows-x64'
$zip = Join-Path $distDir "ResonantFennec-windows-x64-$version.zip"
if (-not (Test-Path (Join-Path $src 'ResonantFennec.exe'))) { throw "找不到便携镜像：$src" }

if (Test-Path -LiteralPath $stageRoot) { Remove-Item -LiteralPath $stageRoot -Recurse -Force }
New-Item -ItemType Directory -Force -Path $stageRoot | Out-Null
Copy-Item -LiteralPath $src -Destination $stage -Recurse -Force
Copy-Item -LiteralPath (Join-Path $root 'packaging\portable.flag') -Destination (Join-Path $stage 'portable.flag') -Force

New-Item -ItemType Directory -Force -Path $distDir | Out-Null
if (Test-Path -LiteralPath $zip) { Remove-Item -LiteralPath $zip -Force }
Compress-Archive -LiteralPath $stage -DestinationPath $zip -CompressionLevel Optimal
Remove-Item -LiteralPath $stageRoot -Recurse -Force
Write-Step "zip: $zip（$([math]::Round((Get-Item $zip).Length / 1MB, 1)) MB）"
