package app.listentogether

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import app.listentogether.core.Page
import app.listentogether.ui.mobile.MobileApp
import app.listentogether.ui.theme.AppColors

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = (application as LmtfApplication).app
        setContent {
            SystemBarTint()
            BackHandler {
                when {
                    app.queueOpen -> app.queueOpen = false
                    app.page !is Page.Home -> app.page = Page.Home
                    else -> finish()
                }
            }
            MobileApp(app)
        }
    }

    /** 系统栏透明 + 图标跟随主题：浅色主题下状态栏时间是深色，否则看不见。 */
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
