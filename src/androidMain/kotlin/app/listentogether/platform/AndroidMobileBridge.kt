package app.listentogether.platform

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import app.listentogether.core.Log
import app.listentogether.core.MusicSource
import app.listentogether.ui.mobile.MobilePlatformBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Android 端专属能力实现：
 * 1. 直接拉起网易云音乐 / QQ 音乐 App 确认登录；
 * 2. 内置 WebView 网页登录网易云并自动捕获 MUSIC_U Cookie；
 * 3. 无权限保存二维码 PNG 到相册 Pictures/ResonantFennec；
 * 4. 读取近期诊断日志。
 */
class AndroidMobileBridge(
    private val context: Context,
    private val storage: AndroidStorage,
) : MobilePlatformBridge {

    override fun openMusicAppLogin(source: MusicSource, url: String): Boolean {
        val clean = url.trim()
        if (clean.isEmpty()) return false
        val uri = runCatching { Uri.parse(clean) }.getOrNull() ?: return false
        val packages = when (source) {
            MusicSource.NETEASE -> listOf("com.netease.cloudmusic")
            MusicSource.QQ -> listOf("com.tencent.qqmusic", "com.tencent.mobileqq")
        }
        val pm = context.packageManager
        for (pkg in packages) {
            val targeted = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (targeted.resolveActivity(pm) != null) {
                return runCatching {
                    context.startActivity(targeted)
                    true
                }.getOrDefault(false)
            }
        }
        // 兜底：让系统浏览器 / 已关联 App 处理
        val fallback = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(fallback)
            true
        }.getOrDefault(false)
    }

    override suspend fun saveQrToGallery(bitmap: ImageBitmap, label: String): Boolean = withContext(Dispatchers.IO) {
        val androidBitmap = runCatching { bitmap.asAndroidBitmap() }.getOrNull() ?: return@withContext false
        val fileName = "resonant_fennec_${label}_${System.currentTimeMillis()}.png"
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ResonantFennec")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                resolver.openOutputStream(uri)?.use { out ->
                    androidBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                val dir = File(context.cacheDir, "shared_qr").apply { mkdirs() }
                val file = File(dir, fileName)
                file.outputStream().use { out ->
                    androidBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                true
            }
        }.onFailure { Log.e("saveQrToGallery 失败", it) }.getOrDefault(false)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun openNeteaseWebLogin(onCookieCaptured: (String) -> Unit): Boolean {
        val activity = AndroidApp.activityOrNull() ?: return false
        val handler = Handler(Looper.getMainLooper())
        var captured = false

        val dialog = Dialog(activity, android.R.style.Theme_Material_Light_NoActionBar)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F2EFF7"))
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(40, 28, 32, 24)
            setBackgroundColor(Color.WHITE)
        }
        val title = TextView(activity).apply {
            text = "网易云音乐网页登录"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1B1725"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = TextView(activity).apply {
            text = "关闭"
            textSize = 14f
            setTextColor(Color.parseColor("#E24E86"))
            setPadding(24, 12, 16, 12)
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(title)
        header.addView(closeBtn)

        val webView = WebView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        fun tryCaptureCookie() {
            if (captured) return
            val raw = runCatching { cookieManager.getCookie("https://music.163.com") }.getOrNull().orEmpty()
            if (raw.contains("MUSIC_U=")) {
                captured = true
                handler.post {
                    onCookieCaptured(raw)
                    runCatching { dialog.dismiss() }
                }
            }
        }

        val poller = object : Runnable {
            override fun run() {
                if (!captured && dialog.isShowing) {
                    tryCaptureCookie()
                    handler.postDelayed(this, 1000L)
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString().orEmpty()
                // 拦截外部 scheme（如 orpheus://），留在网页内完成手机号/验证码登录
                if (url.startsWith("http://") || url.startsWith("https://")) return false
                return true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                tryCaptureCookie()
            }
        }

        dialog.setOnDismissListener {
            handler.removeCallbacks(poller)
            runCatching { webView.destroy() }
        }

        root.addView(header)
        root.addView(webView)
        dialog.setContentView(root)
        dialog.show()
        webView.loadUrl("https://music.163.com/m/login")
        handler.postDelayed(poller, 1200L)
        return true
    }

    override fun readRecentLogs(maxChars: Int): String = storage.readRecentLogs(maxChars)
}
