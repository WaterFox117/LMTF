# 第三方组件与许可

本项目以 GPL-3.0 发布。下列组件通过 Gradle 依赖引入或随运行时一起分发，其许可如下（以各项目官方声明为准）。

| 组件 | 版本 | 许可 | 用途 |
|---|---|---|---|
| Kotlin / kotlinx.coroutines / kotlinx.serialization | 2.1.21 / 1.10.2 / 1.8.1 | Apache-2.0 | 语言与异步、序列化 |
| Compose Multiplatform | 1.8.2 | Apache-2.0 | 桌面 UI |
| Ktor Client | 3.1.3 | Apache-2.0 | HTTP |
| JLayer | 1.0.1 | LGPL-2.1 | MP3 解码 |
| ZXing core | 3.5.3 | Apache-2.0 | 二维码生成 |
| SLF4J | 2.0.17 | MIT | 日志门面 |
| Skiko | 0.9.4.2 | Apache-2.0 | Compose 图形运行时 |
| Media3 ExoPlayer | 1.5.1 | Apache-2.0 | Android 音频播放 |
| AndroidX Activity / Core | 1.9.3 / 1.15.0 | Apache-2.0 | Android 生命周期与 Compose 入口 |
| JAsioHost | mhroth/jasiohost | LGPL-3.0 | Windows ASIO 驱动枚举与独占输出（随包附带 jasiohost64.dll） |

## 字体

界面使用系统字体回退（Windows 为 Microsoft YaHei UI，Linux 建议安装 `fonts-noto-cjk`），项目不附带商业字体。

## 参考与致谢

- [DangoMusic](https://github.com/Sorihiko/DangoMusic)（GPL-3.0）：界面风格与“一起听”产品形态的参考；本项目的代码、协议与实现均为独立编写。
- [JAsioHost](https://github.com/mhroth/jasiohost)（LGPL-3.0）：ASIO 驱动的 Java 接口与原生库；许可文本见 `libs/JAsioHost-COPYING.LESSER`。
- 各音乐平台的名称、接口与内容版权归对应公司及版权方所有。

## 音乐版权

本项目不附带任何音频文件。播放地址由各平台接口实时返回，用户需自行拥有对应账号与收听权限。请勿将本项目用于商业分发或绕过付费内容。
