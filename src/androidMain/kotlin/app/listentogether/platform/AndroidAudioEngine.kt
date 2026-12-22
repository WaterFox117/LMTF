package app.listentogether.platform

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import app.listentogether.core.Log
import app.listentogether.core.player.AudioEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Android 音频引擎：Media3 ExoPlayer。
 *
 * 与桌面端不同，这里不做「先下载到缓存文件再解码」：
 * ExoPlayer 自己带缓冲、断点续传和 HTTP Range，直播/边下边播都比手写缓存稳；
 * `cachePath` 参数保留给以后接 SimpleCache 用（当前忽略）。
 */
class AndroidAudioEngine(private val context: Context) : AudioEngine {

    private var listener: AudioEngine.Listener? = null
    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ticker: Job? = null
    private var prepared = false
    private var startedToken = 0
    /** ExoPlayer 缓冲结束后要补一次 onStarted，把 buffering 状态清掉（一起听 seek 后会走这里）。 */
    private var bufferingNotified = false

    override fun setListener(listener: AudioEngine.Listener?) {
        this.listener = listener
    }

    private fun player(): ExoPlayer = player ?: ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()
        .also { exo ->
            player = exo
            exo.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    when (state) {
                        Player.STATE_READY -> {
                            prepared = true
                            val token = startedToken
                            startedToken = 0
                            if (token > 0 || bufferingNotified) {
                                bufferingNotified = false
                                listener?.onStarted()
                            }
                            tick()
                        }

                        Player.STATE_BUFFERING -> {
                            bufferingNotified = true
                            listener?.onBuffering(0f)
                        }
                        Player.STATE_ENDED -> {
                            stopTicker()
                            listener?.onEnded()
                        }

                        Player.STATE_IDLE -> Unit
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (!isPlaying && prepared && exo.playbackState == Player.STATE_READY) {
                        listener?.onPaused()
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    Log.e("android audio error", error)
                    listener?.onError(error.message ?: "播放失败")
                }
            })
        }

    override fun play(
        url: String,
        cachePath: String,
        headers: Map<String, String>,
        startMs: Long,
        autoPlay: Boolean,
    ) {
        val exo = player()
        prepared = false
        startedToken = 1
        bufferingNotified = false
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Chrome/124.0.0.0 Mobile Safari/537.36",
            )
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)
        val sourceFactory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, httpFactory))
        exo.setMediaSource(sourceFactory.createMediaSource(MediaItem.fromUri(url)))
        exo.prepare()
        exo.playWhenReady = autoPlay
        if (startMs > 0) exo.seekTo(startMs)
        if (!autoPlay) exo.pause()
        startTicker()
        Log.i("android audio play url=${url.take(90)} start=$startMs auto=$autoPlay")
    }

    override fun pause() {
        player?.pause()
    }

    override fun resume() {
        player?.play()
    }

    override fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs.coerceAtLeast(0))
        listener?.onProgress(positionMs, player?.duration?.coerceAtLeast(0) ?: 0)
    }

    override fun stop() {
        stopTicker()
        player?.stop()
        prepared = false
    }

    override fun setVolume(volume: Float) {
        player?.volume = volume.coerceIn(0f, 1f)
    }

    override fun release() {
        stopTicker()
        runCatching { player?.release() }
        player = null
    }

    override fun currentPositionMs(): Long = player?.currentPosition?.coerceAtLeast(0) ?: 0L

    override fun isPlaying(): Boolean = player?.isPlaying == true

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(400)
                val exo = player ?: break
                val duration = exo.duration.coerceAtLeast(0)
                listener?.onProgress(exo.currentPosition.coerceAtLeast(0), duration)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    /** ExoPlayer 的 READY 可能在 ticker 启动前后各触发一次，这里只保留一个入口。 */
    private fun tick() {
        startTicker()
    }
}
