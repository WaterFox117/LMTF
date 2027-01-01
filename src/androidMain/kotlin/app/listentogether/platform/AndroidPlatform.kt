package app.listentogether.platform

import android.content.Context
import androidx.activity.ComponentActivity
import java.lang.ref.WeakReference

/** 应用级 Context 与当前可见 Activity 的桥接，供 expect/actual 与登录弹窗使用。 */
object AndroidApp {
    lateinit var context: Context

    @Volatile
    var currentActivity: WeakReference<ComponentActivity>? = null

    fun activityOrNull(): ComponentActivity? = currentActivity?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
}
