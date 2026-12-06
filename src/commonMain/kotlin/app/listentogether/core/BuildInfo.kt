package app.listentogether.core

/**
 * 构建信息。
 *
 * 版本号在 `build.gradle.kts` 和这里各有一份——发版时两处一起改（`docs/PROGRESS.md` 里也记了这条规矩）。
 * 放在 commonMain 是为了设置页、日志和以后的插件 API 都能读到。
 */
object BuildInfo {
    const val VERSION = "1.5.3"
}

