plugins {
    kotlin("jvm")
}

group = "app.listentogether.plugins"
version = "1.0.0"

repositories {
    mavenCentral()
}

dependencies {
    // 只借用宿主和房间服务端的插件 API；宿主运行时已经有 Kotlin 标准库和这些类。
    compileOnly(project(":"))
    compileOnly(project(":server"))
}

kotlin {
    jvmToolchain(21)
}

tasks.jar {
    archiveFileName.set("room-interact-plugin.jar")
}
