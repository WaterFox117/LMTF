#!/bin/sh
# 一起听 · 房间服务端（Linux / macOS 启动脚本）
# 要求：JRE / JDK 17 或更高版本。设了 JAVA_HOME 就优先用它。

DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$DIR" || exit 1

if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/java" ]; then
  JAVA="$JAVA_HOME/bin/java"
else
  JAVA=java
fi

if [ ! -f "lmtf-server.jar" ]; then
  echo "[错误] 找不到 lmtf-server.jar，请把脚本和 jar 放在同一个目录。"
  exit 1
fi

PORT_SHOWN=${LMTF_PORT:-8090}
echo "============================================"
echo "  一起听 · 房间服务端"
echo "============================================"
echo "  Java : $JAVA"
echo "  端口 : $PORT_SHOWN"
echo "  自检 : http://127.0.0.1:$PORT_SHOWN/health"
echo "  停止 : 按 Ctrl+C"
echo ""

"$JAVA" -Xms64m -Xmx256m -jar "lmtf-server.jar" "$@"
CODE=$?

echo ""
if [ "$CODE" -ne 0 ]; then
  echo "[失败] 服务端退出，代码 $CODE。"
  echo ""
  echo "最常见的原因：没有装 Java 17 或更高版本，或者 PATH 里的 java 是旧版本。"
  echo "当前这个 java 的版本信息："
  "$JAVA" -version 2>&1 || true
  echo ""
  echo "解决办法：装一个 JRE 17+，或 export JAVA_HOME 指向它，再运行 ./start.sh"
  exit "$CODE"
fi
echo "服务端已正常退出。"
