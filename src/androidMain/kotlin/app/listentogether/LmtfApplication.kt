package app.listentogether

import android.app.Application
import app.listentogether.core.AppState
import app.listentogether.core.BuildInfo
import app.listentogether.core.ConfigManager
import app.listentogether.core.Log
import app.listentogether.core.Page
import app.listentogether.core.net.Http
import app.listentogether.core.platform.createHttpClient
import app.listentogether.core.plugin.PluginManager
import app.listentogether.party.ServerPartyService
import app.listentogether.platform.AndroidApp
import app.listentogether.platform.AndroidAudioEngine
import app.listentogether.platform.AndroidImageLoader
import app.listentogether.platform.AndroidStorage
import app.listentogether.platform.MediaPlaybackService
import app.listentogether.platform.ZxingQrRenderer
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * AppState 挂在 Application 上，屏幕旋转或深色模式切换时不会丢失播放队列与一起听连接。
 */
class LmtfApplication : Application() {

    lateinit var storage: AndroidStorage
        private set

    lateinit var app: AppState
        private set

    override fun onCreate() {
        super.onCreate()
        AndroidApp.context = this

        storage = AndroidStorage(this)
        val config = ConfigManager(storage).load()
        AppColors.apply(AppTheme.fromKey(config.theme))
        val http = Http(createHttpClient())
        app = AppState(
            storage = storage,
            http = http,
            images = AndroidImageLoader(http, storage),
            qrRenderer = ZxingQrRenderer(),
            audio = AndroidAudioEngine(this),
            serverParty = ServerPartyService(storage),
            initialConfig = config,
            plugins = PluginManager(),
        )
        // 手机端冷启动默认进「发现音乐」，点击底部迷你胶囊再展开全屏舞台。
        if (app.page is Page.Stage) app.page = Page.Home

        // 有曲目播放或处于一起听房间时按需拉起前台媒体服务保活。
        app.scope.launch {
            combine(app.player.state, app.party.state) { player, party ->
                (player.current != null && (player.playing || player.buffering)) || party.inRoom
            }.distinctUntilChanged().collect { shouldKeepAlive ->
                if (shouldKeepAlive) {
                    MediaPlaybackService.ensureStarted(this@LmtfApplication)
                }
            }
        }
        Log.i("android start version=${BuildInfo.VERSION} theme=${config.theme}")
    }
}
