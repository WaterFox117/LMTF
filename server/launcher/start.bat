@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

if not exist "lmtf-server.jar" (
  echo [错误] 找不到 lmtf-server.jar
  echo 请把 start.bat 和 lmtf-server.jar 放在同一个文件夹里再运行。
  echo.
  pause
  exit /b 1
)

set "JAVA_EXE="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE set "JAVA_EXE=java"

set "PORT_SHOWN=8090"
if defined LMTF_PORT set "PORT_SHOWN=%LMTF_PORT%"

echo ============================================
echo   一起听 · 房间服务端
echo ============================================
echo   Java : "%JAVA_EXE%"
echo   端口 : %PORT_SHOWN%
echo   自检 : http://127.0.0.1:%PORT_SHOWN%/health
echo   停止 : 按 Ctrl+C
echo.

"%JAVA_EXE%" -Xms64m -Xmx256m -jar "lmtf-server.jar" %*
set "CODE=%ERRORLEVEL%"

echo.
if not "%CODE%"=="0" goto :failed
echo 服务端已正常退出。
echo.
pause
exit /b 0

:failed
echo [失败] 服务端退出，代码 %CODE%。
echo.
echo 最常见的原因：没有装 Java 17 或更高版本，或者 PATH 里的 java 是旧版本。
echo 当前这个 java 的版本信息：
"%JAVA_EXE%" -version 2>&1
echo.
echo 解决办法：装一个 JRE 17+（推荐 21），或者设置 JAVA_HOME 指向它，再重新双击。
echo.
pause
exit /b %CODE%
