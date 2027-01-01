package app.listentogether

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import app.listentogether.core.Page
import app.listentogether.platform.AndroidApp
import app.listentogether.platform.AndroidMobileBridge
import app.listentogether.ui.mobile.LocalMobileBridge
import app.listentogether.ui.mobile.MobileApp
import app.listentogether.ui.theme.AppColors
import java.lang.ref.WeakReference

class MainActivity : ComponentActivity() {

    private var askedNotificationPermission = false

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* 拒绝时静默降级，不影响播放 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val application = application as LmtfApplication
        val app = application.app
        val bridge = AndroidMobileBridge(this, application.storage)

        setContent {
            SystemBarTint()
            var stageLyricsMode by remember { mutableStateOf(false) }

            val player by app.player.state.collectAsState()
            LaunchedEffect(player.playing) {
                if (player.playing) requestNotificationPermissionOnce()
            }

            BackHandler {
                when {
                    app.loginOpen -> app.closeLogin()
                    app.queueOpen -> app.queueOpen = false
                    app.page is Page.Stage && stageLyricsMode -> stageLyricsMode = false
                    app.page is Page.Stage -> app.backFromStage()
                    app.page is Page.PlaylistDetail -> app.backFromPlaylist()
                    app.page !is Page.Home -> app.page = Page.Home
                    else -> moveTaskToBack(true)
                }
            }

            CompositionLocalProvider(LocalMobileBridge provides bridge) {
                MobileApp(
                    app = app,
                    stageLyricsMode = stageLyricsMode,
                    onStageLyricsModeChange = { stageLyricsMode = it },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        AndroidApp.currentActivity = WeakReference(this)
    }

    override fun onPause() {
        if (AndroidApp.currentActivity?.get() === this) {
            AndroidApp.currentActivity = null
        }
        super.onPause()
    }

    private fun requestNotificationPermissionOnce() {
        if (askedNotificationPermission || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        askedNotificationPermission = true
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @Composable
    private fun SystemBarTint() {
        val light = AppColors.isLight
        LaunchedEffect(light) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }
    }
}
