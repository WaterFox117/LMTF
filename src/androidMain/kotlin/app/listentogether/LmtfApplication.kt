package app.listentogether

import android.app.Application
import app.listentogether.core.AppState
import app.listentogether.core.BuildInfo
import app.listentogether.core.ConfigManager
import app.listentogether.core.Log
import app.listentogether.core.Page
import app.listentogether.core.net.Http
import app.listentogether.core.party.FirebasePartyService
import app.listentogether.core.platform.createHttpClient
import app.listentogether.party.ServerPartyService
import app.listentogether.platform.AndroidApp
import app.listentogether.platform.AndroidAudioEngine
import app.listentogether.platform.AndroidImageLoader
import app.listentogether.platform.AndroidStorage
import app.listentogether.platform.ZxingQrRenderer
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme

/**
 * AppState 挂在 Application 上，Activity 重建（旋转、深色模式切换）时不会丢播放队列和房间。
 */
class LmtfApplication : Application() {

    lateinit var app: AppState
        private set

    override fun onCreate() {
        super.onCreate()
        AndroidApp.context = this

        val storage = AndroidStorage(this)
        val config = ConfigManager(storage).load()
        AppColors.apply(AppTheme.fromKey(config.theme))
        val http = Http(createHttpClient())
        app = AppState(
            storage = storage,
            http = http,
            images = AndroidImageLoader(http),
            qrRenderer = ZxingQrRenderer(),
            audio = AndroidAudioEngine(this),
            serverParty = ServerPartyService(storage),
            cloudParty = FirebasePartyService(http, storage),
            initialConfig = config,
        )
        // 手机上没有「桌面常驻舞台」的概念：冷启动先进曲库，点迷你播放器才进舞台。
        if (app.page is Page.Stage) app.page = Page.Home
        Log.i("android start version=${BuildInfo.VERSION} theme=${config.theme}")
    }
}
