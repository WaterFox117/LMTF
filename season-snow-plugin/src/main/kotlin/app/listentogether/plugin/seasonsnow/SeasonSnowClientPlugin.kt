package app.listentogether.plugin.seasonsnow

import app.listentogether.core.plugin.LmtfPlugin
import app.listentogether.core.plugin.PluginContext
import app.listentogether.core.plugin.SeasonCapsuleTheme
import app.listentogether.core.plugin.SeasonThemePlugin

/**
 * 同聆屿 · 季节主题可选插件：冬日落雪。
 *
 * 为底部播放胶囊卡片（PlayerBar）渲染轻柔飘落的细雪、晶莹雪花晶体以及胶囊顶边自然起伏的积雪帽，
 * 可在「设置 → 插件」中随时启用或禁用，或在「设置 → 外观」中调节雪花密度。
 */
class SeasonSnowClientPlugin : LmtfPlugin {
    override val id: String = "lmtf.season-snow"
    override val name: String = "冬日落雪 · 季节主题"
    override val version: String = "1.0.0"
    override val description: String = "为底部播放胶囊卡片添上冬日落雪与顶部柔和起伏积雪，可在设置中随时启停或调整密度。"

    override fun onLoad(context: PluginContext) {
        context.registerSeasonTheme(
            object : SeasonThemePlugin {
                override val title: String = "冬日落雪 · 季节主题"
                override val description: String = "在底部播放胶囊上方飘落细雪并覆上一层自然起伏积雪，营造冬日氛围。"

                override fun capsuleTheme(isLight: Boolean): SeasonCapsuleTheme = SeasonCapsuleTheme(
                    kind = "snow",
                    particleCount = 38,
                    showTopDrift = true,
                    driftHeightDp = 9.5f,
                    skyHeightDp = 46f,
                    speedScale = 1.0f,
                )
            },
        )
        context.log("冬日落雪季节主题插件已就绪")
    }
}
