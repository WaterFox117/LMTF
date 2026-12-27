package app.listentogether.plugin.docktooltip

import app.listentogether.core.plugin.DockTooltipPlugin
import app.listentogether.core.plugin.LmtfPlugin
import app.listentogether.core.plugin.PluginContext

/**
 * 左侧 Dock 悬停提示可选插件。
 *
 * 放入客户端根目录 `plugins/` 重启后生效：
 * - 鼠标悬停在左侧竖坞图标上时，右侧轻巧弹出名称胶囊；
 * - 同时在「设置 → 外观」出现开关与弹出延迟选项。
 */
class DockTooltipClientPlugin : LmtfPlugin {
    override val id: String = "lmtf.dock-tooltip"
    override val name: String = "左侧 Dock 悬停提示"
    override val version: String = "1.0.0"
    override val description: String =
        "鼠标悬停在左侧竖坞图标上时在右侧浮现名称提示，并可在设置 → 外观中调整。"

    override fun onLoad(context: PluginContext) {
        context.log("启用左侧 Dock 悬停提示")
        context.registerDockTooltip(DefaultDockTooltip())
    }
}

private class DefaultDockTooltip : DockTooltipPlugin {
    override val title: String = "左侧 Dock 悬停提示"
    override val description: String = "鼠标停留在左侧竖坞图标上时，在右侧轻巧浮现对应页面名称。"
    override val defaultDelayMs: Int = 180

    override fun labelFor(itemKey: String, defaultLabel: String): String = when (itemKey) {
        "stage" -> "正在播放 · 舞台"
        "home" -> "发现音乐"
        "search" -> "搜索曲库"
        "party" -> "一起听房间"
        "queue" -> "播放队列"
        "settings" -> "应用设置"
        else -> defaultLabel
    }
}
