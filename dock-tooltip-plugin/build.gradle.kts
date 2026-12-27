plugins {
    kotlin("jvm")
}

group = "app.listentogether.plugins"
version = "1.0.0"

repositories {
    mavenCentral()
}

dependencies {
    compileOnly(project(":"))
}

kotlin {
    jvmToolchain(21)
}

tasks.jar {
    archiveFileName.set("dock-tooltip-plugin.jar")
}
