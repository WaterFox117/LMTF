# 一键编译示例插件（在项目根目录执行）
#   .\docs\plugin-example\build.ps1
#   .\docs\plugin-example\build.ps1 -Jar build\compose\jars\ListenTogether-windows-x64-1.5.3.jar
param(
    [string]$Jar = "build/compose/jars/ListenTogether-windows-x64-1.5.3.jar",
    [string]$JavaHome = $env:JAVA_HOME
)

$root = Split-Path $PSScriptRoot -Parent | Split-Path -Parent
$javac = if ($JavaHome) { Join-Path $JavaHome "bin\javac.exe" } else { "javac" }
$jarTool = if ($JavaHome) { Join-Path $JavaHome "bin\jar.exe" } else { "jar" }

Push-Location $root
try {
    if (-not (Get-Command $javac -ErrorAction SilentlyContinue)) {
        throw "找不到 javac，请安装 JDK 21 并设置 JAVA_HOME（或用 -JavaHome 指定）"
    }
    $out = "build/plugin-example-out"
    Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force -Path $out | Out-Null

    & $javac -encoding UTF-8 -cp $Jar -d $out "docs/plugin-example/DemoPlugin.java"
    if ($LASTEXITCODE -ne 0) { throw "javac 失败" }

    $pluginJar = "build/demo-plugin.jar"
    Remove-Item $pluginJar -Force -ErrorAction SilentlyContinue
    & $jarTool --create --file $pluginJar -C $out . -C "docs/plugin-example/resources" META-INF
    if ($LASTEXITCODE -ne 0) { throw "jar 失败" }

    Write-Host "已生成 $pluginJar"
    Write-Host "把它复制到 <程序根目录>/plugins/（与 ListenTogether.exe 同级）后重启程序即可（设置 → 关于 → 插件 里能看到）。"
} finally {
    Pop-Location
}
