@echo off
chcp 65001 >nul
setlocal EnableExtensions EnableDelayedExpansion
cd /d "%~dp0"

if not exist "resonant-fennec-server.jar" (
  echo [错误] 找不到 resonant-fennec-server.jar
  echo 请把 start.bat、server.conf 和 resonant-fennec-server.jar 放在同一个文件夹里再运行。
  echo.
  pause
  exit /b 1
)

rem ---- 读取 server.conf（key=value，# 开头是注释）----
set "CFG_FILE=%~dp0server.conf"
set "CFG_JAVA="
set "CFG_PORT="
set "CFG_HOST="
set "CFG_JVM_ARGS="
if exist "%CFG_FILE%" (
  for /f "usebackq eol=# tokens=1,* delims==" %%A in ("%CFG_FILE%") do (
    set "CFG_KEY=%%A"
    set "CFG_VAL=%%B"
    call :trim CFG_KEY
    call :trim CFG_VAL
    if /i "!CFG_KEY!"=="java" set "CFG_JAVA=!CFG_VAL!"
    if /i "!CFG_KEY!"=="port" set "CFG_PORT=!CFG_VAL!"
    if /i "!CFG_KEY!"=="host" set "CFG_HOST=!CFG_VAL!"
    if /i "!CFG_KEY!"=="jvm_args" set "CFG_JVM_ARGS=!CFG_VAL!"
  )
)

rem ---- 选 java：server.conf 填了就用它；留空先用系统 PATH，起不来再退回 JAVA_HOME ----
set "JAVA_EXE="
set "JAVA_SOURCE=系统 PATH"
if defined CFG_JAVA (
  if exist "!CFG_JAVA!\bin\java.exe" (
    set "JAVA_EXE=!CFG_JAVA!\bin\java.exe"
    set "JAVA_SOURCE=server.conf"
  ) else if exist "!CFG_JAVA!" (
    set "JAVA_EXE=!CFG_JAVA!"
    set "JAVA_SOURCE=server.conf"
  ) else (
    echo [警告] server.conf 里的 java 不存在：!CFG_JAVA!
    echo         改按系统默认的 java 启动。
    echo.
  )
)
if not defined JAVA_EXE (
  set "JAVA_EXE=java"
  "%JAVA_EXE%" -version >nul 2>&1
  if not "!ERRORLEVEL!"=="0" (
    if defined JAVA_HOME (
      set "JAVA_HOME_DIR=!JAVA_HOME!"
      if "!JAVA_HOME_DIR:~-1!"=="\" set "JAVA_HOME_DIR=!JAVA_HOME_DIR:~0,-1!"
      if exist "!JAVA_HOME_DIR!\bin\java.exe" (
        echo [提示] 系统 PATH 里的 java 起不来，改用 JAVA_HOME：!JAVA_HOME_DIR!
        echo.
        set "JAVA_EXE=!JAVA_HOME_DIR!\bin\java.exe"
        set "JAVA_SOURCE=JAVA_HOME"
      )
    )
  )
)
if not defined JAVA_EXE set "JAVA_EXE=java"

if not defined CFG_JVM_ARGS set "CFG_JVM_ARGS=-Xms64m -Xmx256m"

set "PORT_SHOWN=8848"
if defined CFG_PORT set "PORT_SHOWN=!CFG_PORT!"
if defined LMTF_PORT set "PORT_SHOWN=!LMTF_PORT!"
if defined RF_PORT set "PORT_SHOWN=!RF_PORT!"

echo ============================================
echo   同聆屿 · 房间服务端 (Resonant Fennec)
echo ============================================
echo   配置 : %CFG_FILE%
echo   Java : "!JAVA_EXE!"  [!JAVA_SOURCE!]
echo   端口 : !PORT_SHOWN!
echo   自检 : http://127.0.0.1:!PORT_SHOWN!/health
echo   停止 : 按 Ctrl+C
echo.

set "CODE=0"
"!JAVA_EXE!" !CFG_JVM_ARGS! -jar "resonant-fennec-server.jar" %*
set "CODE=!ERRORLEVEL!"

echo.
if not "%CODE%"=="0" goto :failed
echo 服务端已正常退出。
echo.
pause
exit /b 0

:failed
echo [失败] 服务端退出，代码 %CODE%。
echo.
echo 最常见的原因：java 版本太旧（需要 17 或更高），或者 java= 填错了。
echo 当前使用的 java：
echo   "!JAVA_EXE!"
"!JAVA_EXE!" -version 2>&1
echo.
echo 解决办法：
echo   1. 装一个 JRE 17+（推荐 21）；
echo   2. 打开同目录的 server.conf，把 java= 改成新装的路径，例如：
echo        java=C:\Program Files\Java\jdk-21
echo      保存后重新双击 start.bat；java= 留空时先用系统 PATH，起不来再退回 JAVA_HOME。
echo.
pause
exit /b %CODE%

rem ---- 去掉字符串首尾空白和可选引号 ----
:trim
set "TRIM_NAME=%~1"
call set "TRIM_VAL=%%!TRIM_NAME!%%"
if not defined TRIM_VAL goto :eof
:trim_leading
if "!TRIM_VAL:~0,1!"==" " (
  set "TRIM_VAL=!TRIM_VAL:~1!"
  goto :trim_leading
)
:trim_trailing
if "!TRIM_VAL:~-1!"==" " (
  set "TRIM_VAL=!TRIM_VAL:~0,-1!"
  goto :trim_trailing
)
set "TRIM_VAL=!TRIM_VAL:"=!"
set "!TRIM_NAME!=!TRIM_VAL!"
goto :eof
