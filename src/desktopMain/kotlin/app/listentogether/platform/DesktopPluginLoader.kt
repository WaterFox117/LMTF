package app.listentogether.platform

import app.listentogether.core.Log
import app.listentogether.core.plugin.LmtfPlugin
import app.listentogether.core.plugin.PluginManager
import java.io.File
import java.net.URLClassLoader
import java.util.ServiceLoader

/**
 * 从程序目录的 plugins 文件夹（每个 jar 一个插件）加载第三方插件。
 *
 * 约定（写给插件作者）：
 * 1. jar 里 `META-INF/services/app.listentogether.core.plugin.LmtfPlugin` 写上实现类全名；
 * 2. 实现 `LmtfPlugin`，在 `onLoad` 里通过 `PluginContext` 注册音频处理器或歌词源；
 * 3. 依赖的只有宿主自己的类，不需要额外打包 Kotlin 标准库之外的运行库。
 *
 * 单个插件失败只记日志，不影响其它插件和程序启动。
 */
object DesktopPluginLoader {

    fun load(manager: PluginManager, pluginsDir: File, appVersion: String): Int {
        if (!pluginsDir.exists()) {
            pluginsDir.mkdirs()
            return 0
        }
        val jars = pluginsDir.listFiles { file -> file.isFile && file.extension.equals("jar", true) }
            ?: return 0
        var loaded = 0
        for (jar in jars.sortedBy { it.name }) {
            runCatching {
                val loader = URLClassLoader(arrayOf(jar.toURI().toURL()), DesktopPluginLoader::class.java.classLoader)
                val services = ServiceLoader.load(LmtfPlugin::class.java, loader)
                var found = 0
                for (plugin in services) {
                    found++
                    val dataDir = File(pluginsDir, "data/${plugin.id}")
                    dataDir.mkdirs()
                    if (manager.register(plugin, dataDir.absolutePath, appVersion)) loaded++
                }
                if (found == 0) Log.i("plugin $jar 里没有找到 LmtfPlugin 实现")
            }.onFailure { error ->
                Log.e("plugin 加载失败 $jar", error)
            }
        }
        Log.i("plugin 扫描完成 dir=$pluginsDir loaded=$loaded")
        return loaded
    }

    fun pluginsDir(appDir: String): File = File(appDir, "plugins")
}
