import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform") version "2.1.21"
    kotlin("plugin.serialization") version "2.1.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21"
    id("org.jetbrains.compose") version "1.8.2"
    id("com.android.application") version "8.7.3"
}

group = "app.listentogether"
version = "1.6.0"

kotlin {
    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvmToolchain(21)

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(compose.materialIconsExtended)
                implementation(compose.ui)
                implementation(compose.components.resources)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
                implementation("io.ktor:ktor-client-core:3.1.3")
                implementation("io.ktor:ktor-client-content-negotiation:3.1.3")
                implementation("io.ktor:ktor-serialization-kotlinx-json:3.1.3")
                implementation("com.google.zxing:core:3.5.3")
            }
        }

        // 桌面与 Android 都是 JVM：TCP 房间、二维码、网易云加密、HTTP 工厂这些
        // 「和 UI / 系统无关」的实现放这里，两个平台共用一份，不再各写一遍。
        val jvmSharedMain by creating {
            dependsOn(commonMain)
            dependencies {
                implementation("io.ktor:ktor-client-cio:3.1.3")
                // 自建房间服务端走 WebSocket；Firebase 走 REST/SSE
                implementation("io.ktor:ktor-client-websockets:3.1.3")
            }
        }

        val desktopMain by getting {
            dependsOn(jvmSharedMain)
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
                implementation("javazoom:jlayer:1.0.1")
                // FLAC 解码：提供 Java Sound SPI，AudioSystem 能直接读 .flac
                implementation("org.jflac:jflac-codec:1.5.2")
                implementation("org.slf4j:slf4j-simple:2.0.17")
                implementation("net.java.dev.jna:jna:5.14.0")
                implementation("net.java.dev.jna:jna-platform:5.14.0")
                // ASIO 驱动枚举 / 输出（Windows JNI），原生库随 resources 一起打包
                implementation(files("libs/JAsioHost.jar"))
            }
        }

        val androidMain by getting {
            dependsOn(jvmSharedMain)
            dependencies {
                implementation("androidx.activity:activity-compose:1.9.3")
                implementation("androidx.core:core-ktx:1.15.0")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
                implementation("androidx.media3:media3-exoplayer:1.5.1")
                implementation("androidx.media3:media3-common:1.5.1")
            }
        }
    }
}

android {
    namespace = "app.listentogether"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.listentogether"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.6.0"
    }

    sourceSets["main"].manifest.srcFile("src/androidMain/AndroidManifest.xml")
    sourceSets["main"].res.srcDirs("src/androidMain/res")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/AL2.0",
            "META-INF/LGPL2.1",
            "META-INF/LICENSE.md",
            "META-INF/LICENSE-notice.md",
            "META-INF/INDEX.LIST",
        )
    }
}

compose.desktop {
    application {
        mainClass = "app.listentogether.MainKt"
        // 打包后 $APPDIR 由 jpackage 展开；开发时从项目根目录的 libs 找 jasiohost64.dll
        jvmArgs += listOf("-Djava.library.path=\$APPDIR;libs")

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb)
            packageName = "ListenTogether"
            packageVersion = "1.6.0"
            description = "一起听 - 网易云 / QQ 音乐桌面播放器"
            vendor = "ListenTogether"
            modules("java.desktop", "java.net.http", "jdk.unsupported")

            windows {
                iconFile.set(project.file("src/desktopMain/resources/icon.ico"))
                menuGroup = "一起听"
                shortcut = true
                dirChooser = true
                perUserInstall = true
            }
            linux {
                packageName = "listentogether"
                menuGroup = "Audio"
                shortcut = true
            }
        }
    }
}

/** 把 ASIO 原生库放进打包后的 app 目录；createDistributable 生成 app image 后执行。 */
tasks.matching { it.name == "createDistributable" }.configureEach {
    doLast {
        val appDir = layout.buildDirectory.dir("compose/binaries/main/app/ListenTogether/app").get().asFile
        appDir.mkdirs()
        rootProject.file("libs/jasiohost64.dll").copyTo(File(appDir, "jasiohost64.dll"), overwrite = true)
    }
}

/** 音频引擎冒烟测试：gradlew audioSmoke */
tasks.register<JavaExec>("audioSmoke") {
    group = "verification"
    description = "下载一段 15 秒 MP3，验证 JLayer 解码、暂停、恢复和跳转"
    val mainCompilation = kotlin.targets.getByName("desktop").compilations.getByName("main")
    classpath = files(mainCompilation.output.allOutputs, mainCompilation.runtimeDependencyFiles)
    mainClass.set("app.listentogether.AudioSmokeKt")
    args = listOf(
        (project.findProperty("audioUrl") as? String)
            ?: "https://download.samplelib.com/mp3/sample-15s.mp3",
    )
}

/** 网易云播放地址诊断：gradlew neteaseProbe -Pcookie=<path> -Pid=29999176 */
tasks.register<JavaExec>("neteaseProbe") {
    group = "verification"
    description = "用真实 Cookie 请求网易云播放地址，打印真实异常"
    val mainCompilation = kotlin.targets.getByName("desktop").compilations.getByName("main")
    classpath = files(mainCompilation.output.allOutputs, mainCompilation.runtimeDependencyFiles)
    mainClass.set("app.listentogether.NeteaseProbeKt")
    args = listOf(
        (project.findProperty("cookie") as? String) ?: "",
        (project.findProperty("id") as? String) ?: "29999176",
    )
}

/** 自建房间服务端：`gradlew :server:run`（默认 0.0.0.0:8090） */






