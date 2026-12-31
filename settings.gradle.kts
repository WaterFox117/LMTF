rootProject.name = "resonant-fennec"

// 自建房间服务端：单独一个 JVM 工程，`./gradlew :server:run`
include(":server")
// 第一方示例插件：同一份 jar 同时包含客户端和服务端两个房间聊天插件。
include(":room-chat-plugin")
// 第一方房间互动插件：右键自己的胶囊送爱心 / 点赞 / 泼墨水（双端共用同一份 jar）。
include(":room-interact-plugin")
// 客户端插件：根据当前专辑封面提取柔和情绪氛围色（音乐情绪沉浸）。
include(":mood-backdrop-plugin")
// 客户端可选插件：鼠标悬停左侧 Dock 图标时在右侧弹出名称提示。
include(":dock-tooltip-plugin")
// 客户端季节主题可选插件：底部播放胶囊卡片冬日落雪与顶部柔和积雪效果。
include(":season-snow-plugin")

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        maven("https://maven.pkg.jetbrains.space/public/p/compose/dev")
    }
}
