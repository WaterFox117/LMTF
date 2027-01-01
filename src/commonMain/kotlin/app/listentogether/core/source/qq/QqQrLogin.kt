package app.listentogether.core.source.qq

import androidx.compose.ui.graphics.ImageBitmap
import app.listentogether.core.net.Http
import app.listentogether.core.platform.ImageLoader
import app.listentogether.core.platform.QrRenderer
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * QQ 音乐 App 扫码登录状态机。
 *
 * 和网易云一样：申请二维码、展示、等手机确认，成功后把凭据写回 QqApi 并交给 AppState 持久化。
 */
class QqQrLogin(
    private val api: QqApi,
    private val http: Http,
    private val images: ImageLoader,
    private val qrRenderer: QrRenderer,
    private val scope: CoroutineScope,
    private val onSuccess: (cookie: String, nickname: String) -> Unit,
) {
    enum class Phase { IDLE, LOADING, WAITING, SCANNED, SUCCESS, EXPIRED, ERROR }

    data class State(
        val phase: Phase = Phase.IDLE,
        val qr: ImageBitmap? = null,
        val message: String = "",
        val nickname: String = "",
        val url: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = State()
    }

    private suspend fun run() {
        _state.value = State(Phase.LOADING, message = "正在获取二维码…")
        val qr = try {
            api.createQr()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = State(Phase.ERROR, message = e.message ?: "获取二维码失败")
            return
        }
        val serverImage = images.loadBytes(qr.png)
        // 接口只给 150×150 的小图，直接放大到大屏会很糊；解出内容后用本地二维码渲染重画。
        var qrUrl = ""
        val image = serverImage?.let { bitmap ->
            val content = decodeQrImage(bitmap)
            if (!content.isNullOrBlank()) qrUrl = content
            if (content.isNullOrBlank()) bitmap else qrRenderer.render(content, 520) ?: bitmap
        }
        val channel = QqQrChannel(http)
        var finished = false
        val result = try {
            withTimeoutOrNull(180_000) {
                channel.listen(
                    qrId = qr.id,
                    onReady = {
                        _state.value = State(
                            Phase.WAITING,
                            qr = image,
                            message = if (image == null) "二维码图片生成失败，请刷新二维码重试" else "打开 QQ 音乐 App，扫一扫登录",
                            url = qrUrl,
                        )
                    },
                    onEvent = { event ->
                        when (event.type) {
                            "scanned" -> {
                                _state.value = _state.value.copy(
                                    phase = Phase.SCANNED,
                                    message = "已扫码，请在手机上确认登录",
                                )
                                true
                            }
                            "timeout" -> {
                                _state.value = _state.value.copy(
                                    phase = Phase.EXPIRED,
                                    message = "二维码已过期，请刷新二维码",
                                )
                                false
                            }
                            "canceled" -> {
                                _state.value = _state.value.copy(
                                    phase = Phase.ERROR,
                                    message = "手机上取消了登录，请刷新二维码重试",
                                )
                                false
                            }
                            "loginFailed" -> {
                                _state.value = _state.value.copy(
                                    phase = Phase.ERROR,
                                    message = "QQ 音乐拒绝了本次登录，请刷新二维码重试",
                                )
                                false
                            }
                            "cookies" -> {
                                _state.value = _state.value.copy(
                                    phase = Phase.SCANNED,
                                    message = "手机已确认，正在校验登录…",
                                )
                                val session = api.completeQrLogin(qr.id, event.payload)
                                api.applySession(session)
                                finished = true
                                val name = session.nickname.ifBlank { "QQ 用户" }
                                _state.value = State(
                                    Phase.SUCCESS,
                                    message = "登录成功",
                                    nickname = name,
                                )
                                onSuccess(session.cookie, name)
                                false
                            }
                            else -> true
                        }
                    },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = State(Phase.ERROR, message = e.message ?: "QQ 音乐登录失败，请刷新二维码重试")
            return
        }
        if (finished) return
        if (result == null) {
            _state.value = State(Phase.EXPIRED, message = "二维码已过期，请刷新二维码")
        } else if (_state.value.phase != Phase.ERROR && _state.value.phase != Phase.EXPIRED) {
            _state.value = _state.value.copy(
                phase = Phase.ERROR,
                message = "QQ 登录连接已断开，请刷新二维码重试",
            )
        }
    }
}

/** 解出 QQ 登录小图里的二维码内容，再用本地渲染重画成清晰的大图。 */
internal fun decodeQrImage(bitmap: ImageBitmap): String? {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return null
    val pixels = IntArray(width * height)
    bitmap.readPixels(pixels)
    decodeQrPixels(pixels, width, height)?.let { return it }
    // 服务端小图有时没有留白，补一圈白边再解一次。
    val pad = maxOf(20, minOf(width, height) / 10)
    val paddedWidth = width + pad * 2
    val paddedHeight = height + pad * 2
    val padded = IntArray(paddedWidth * paddedHeight) { 0xFFFFFFFF.toInt() }
    for (y in 0 until height) {
        pixels.copyInto(padded, (y + pad) * paddedWidth + pad, y * width, (y + 1) * width)
    }
    return decodeQrPixels(padded, paddedWidth, paddedHeight)
}

private fun decodeQrPixels(pixels: IntArray, width: Int, height: Int): String? = runCatching {
    val source = RGBLuminanceSource(width, height, pixels)
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
}.getOrNull()
