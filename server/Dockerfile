# 同聆屿 · Resonant Fennec 房间服务端（跨平台镜像）
#
# 构建（先出 fat jar）：
#   ./gradlew :server:fatJar
#   docker build -t resonant-fennec-server ./server
#
# 运行：
#   docker run -d --name resonant-fennec-server -p 8848:8848 --restart unless-stopped resonant-fennec-server
#
# 换端口：-e RF_PORT=9000 -p 9000:9000（同时兼容旧环境变量 LMTF_PORT）
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app
COPY build/libs/resonant-fennec-server.jar /app/resonant-fennec-server.jar
# 发布 zip 里的 plugins/ 自带内置插件；源码目录默认只有说明文件。
COPY plugins /app/plugins

ENV RF_PORT=8848 \
    RF_HOST=0.0.0.0

EXPOSE 8848
ENTRYPOINT ["java", "-Xms64m", "-Xmx256m", "-jar", "/app/resonant-fennec-server.jar"]
