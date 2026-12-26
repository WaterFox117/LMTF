# 一起听 · 房间服务端（跨平台镜像）
#
# 构建（先出 fat jar）：
#   ./gradlew :server:fatJar
#   docker build -t lmtf-server ./server
#
# 运行：
#   docker run -d --name lmtf-server -p 8848:8848 --restart unless-stopped lmtf-server
#
# 换端口：-e LMTF_PORT=9000 -p 9000:9000
FROM eclipse-temurin:21-jre-alpine

WORKDIR /app
COPY build/libs/lmtf-server.jar /app/lmtf-server.jar
# 发布 zip 里的 plugins/ 自带 room-chat-plugin.jar；源码目录默认只有说明文件。
COPY plugins /app/plugins

ENV LMTF_PORT=8848 \
    LMTF_HOST=0.0.0.0

EXPOSE 8848
ENTRYPOINT ["java", "-Xms64m", "-Xmx256m", "-jar", "/app/lmtf-server.jar"]
