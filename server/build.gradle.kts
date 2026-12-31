plugins {
    // 版本由根工程统一提供（同一个 Gradle 构建里插件类路径是共享的）
    kotlin("jvm")
    kotlin("plugin.serialization")
    application
}

group = "app.listentogether"
version = "1.9.1"

repositories {
    mavenCentral()
}

dependencies {
    implementation("io.ktor:ktor-server-core-jvm:3.1.3")
    implementation("io.ktor:ktor-server-netty-jvm:3.1.3")
    implementation("io.ktor:ktor-server-websockets-jvm:3.1.3")
    implementation("io.ktor:ktor-server-content-negotiation-jvm:3.1.3")
    implementation("io.ktor:ktor-serialization-kotlinx-json-jvm:3.1.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("com.google.zxing:core:3.5.3")
    implementation("ch.qos.logback:logback-classic:1.5.12")
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass.set("app.listentogether.server.ServerMainKt")
}

/**
 * 跨平台单文件包：所有依赖打成一个 jar。
 *
 * 为什么不用 shadow 插件：只有一个 main 模块，Gradle 自带的 Jar 任务就能干完，
 * 少一个第三方插件、少一份依赖树。产物 `resonant-fennec-server.jar` 在 Windows / Linux / macOS
 * 上用法完全一样：`java -jar resonant-fennec-server.jar`（需要 JRE 17+）。
 *
 * 目标机器连 Java 都不想装时，用同目录的 Dockerfile —— 任何支持 Docker 的系统都能跑。
 */
tasks.register<Jar>("fatJar") {
    group = "distribution"
    description = "把所有依赖打成一个可执行 jar（跨平台）"
    archiveFileName.set("resonant-fennec-server.jar")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes["Main-Class"] = "app.listentogether.server.ServerMainKt"
        attributes["Implementation-Version"] = project.version
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/INDEX.LIST")
    }
}
