#!/bin/sh
# 同聆屿 · Resonant Fennec 房间服务端（Linux / macOS 启动脚本）
# 要求：JRE / JDK 17 或更高版本。
# Java 路径等配置写在同目录的 server.conf；java= 留空默认用系统 PATH，起不来再退回 JAVA_HOME。

DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$DIR" || exit 1

if [ ! -f "resonant-fennec-server.jar" ]; then
  echo "[错误] 找不到 resonant-fennec-server.jar，请把脚本和 jar 放在同一个目录。"
  exit 1
fi

# ---- 读取 server.conf（key=value，# 开头是注释）----
CFG_FILE="$DIR/server.conf"
CFG_JAVA=""
CFG_PORT=""
CFG_HOST=""
CFG_JVM_ARGS=""
if [ -f "$CFG_FILE" ]; then
  while IFS= read -r line || [ -n "$line" ]; do
    line=$(printf '%s' "$line" | tr -d '\r')
    case "$line" in
      ''|'#'*) continue ;;
    esac
    case "$line" in
      *=*) ;;
      *) continue ;;
    esac
    key=${line%%=*}
    val=${line#*=}
    key=$(printf '%s' "$key" | tr -d '[:space:]' | tr '[:upper:]' '[:lower:]')
    # 去掉值首尾空白
    val=${val#"${val%%[![:space:]]*}"}
    val=${val%"${val##*[![:space:]]}"}
    # 去掉可选的成对引号
    case "$val" in
      \"*\") val=${val#\"}; val=${val%\"} ;;
    esac
    case "$key" in
      java) CFG_JAVA=$val ;;
      port) CFG_PORT=$val ;;
      host) CFG_HOST=$val ;;
      jvm_args) CFG_JVM_ARGS=$val ;;
    esac
  done < "$CFG_FILE"
fi

# ---- 选 java：server.conf 填了就用它；留空先用系统 PATH，起不来再退回 JAVA_HOME ----
JAVA=""
JAVA_SOURCE="系统 PATH"
if [ -n "$CFG_JAVA" ]; then
  if [ -x "$CFG_JAVA/bin/java" ]; then
    JAVA="$CFG_JAVA/bin/java"
    JAVA_SOURCE="server.conf"
  elif [ -f "$CFG_JAVA" ]; then
    JAVA="$CFG_JAVA"
    JAVA_SOURCE="server.conf"
  elif command -v "$CFG_JAVA" >/dev/null 2>&1; then
    JAVA="$CFG_JAVA"
    JAVA_SOURCE="server.conf"
  else
    echo "[警告] server.conf 里的 java 不存在：$CFG_JAVA"
    echo "        改按系统默认的 java 启动。"
    echo ""
  fi
fi
if [ -z "$JAVA" ]; then
  JAVA=java
  if ! "$JAVA" -version >/dev/null 2>&1; then
    if [ -n "$JAVA_HOME" ] && [ -x "${JAVA_HOME%/}/bin/java" ]; then
      echo "[提示] 系统 PATH 里的 java 起不来，改用 JAVA_HOME：${JAVA_HOME%/}"
      echo ""
      JAVA="${JAVA_HOME%/}/bin/java"
      JAVA_SOURCE="JAVA_HOME"
    fi
  fi
fi

if [ -z "$CFG_JVM_ARGS" ]; then
  CFG_JVM_ARGS="-Xms64m -Xmx256m"
fi

PORT_SHOWN=${RF_PORT:-${LMTF_PORT:-${CFG_PORT:-8848}}}
echo "============================================"
echo "  同聆屿 · 房间服务端 (Resonant Fennec)"
echo "============================================"
echo "  配置 : $CFG_FILE"
echo "  Java : $JAVA  [$JAVA_SOURCE]"
echo "  端口 : $PORT_SHOWN"
echo "  自检 : http://127.0.0.1:$PORT_SHOWN/health"
echo "  停止 : 按 Ctrl+C"
echo ""

# CFG_JVM_ARGS 需要按空格拆成多个参数，故意不加引号
# shellcheck disable=SC2086
"$JAVA" $CFG_JVM_ARGS -jar "resonant-fennec-server.jar" "$@"
CODE=$?

echo ""
if [ "$CODE" -ne 0 ]; then
  echo "[失败] 服务端退出，代码 $CODE。"
  echo ""
  echo "最常见的原因：java 版本太旧（需要 17 或更高），或者 java= 填错了。"
  echo "当前使用的 java："
  "$JAVA" -version 2>&1 || true
  echo ""
  echo "解决办法：装一个 JRE 17+，然后打开同目录的 server.conf，"
  echo "把 java= 改成新装的路径（例如 /usr/lib/jvm/java-21-openjdk-amd64）；"
  echo "java= 留空时先用系统 PATH，起不来再退回 JAVA_HOME。"
  exit "$CODE"
fi
echo "服务端已正常退出。"
