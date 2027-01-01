package app.listentogether.platform

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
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
 * Android 音频引擎：Media3 ExoPlayer + SimpleCache。
 * 支持边下边播、自动本地缓存、音频焦点管理与耳机拔出自动暂停。
 */
@OptIn(UnstableApi::class)
class AndroidAudioEngine(private val context: Context) : AudioEngine {

    private var listener: AudioEngine.Listener? = null
    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ticker: Job? = null
    private var prepared = false
    private var startedToken = 0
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
                            startTicker()
                        }

                        Player.STATE_BUFFERING -> {
                            bufferingNotified = true
                            val pct = (exo.bufferedPercentage.coerceIn(0, 100)) / 100f
                            listener?.onBuffering(pct)
                            startTicker()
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

        val upstreamFactory = DefaultDataSource.Factory(context, httpFactory)
        val cacheFactory = CacheDataSource.Factory()
            .setCache(AndroidMediaCache.get(context))
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val sourceFactory = DefaultMediaSourceFactory(cacheFactory)
        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .setCustomCacheKey(cachePath.substringAfterLast('/').substringAfterLast('\\').ifBlank { url })
            .build()

        exo.setMediaSource(sourceFactory.createMediaSource(mediaItem))
        exo.prepare()
        exo.playWhenReady = autoPlay
        if (startMs > 0) exo.seekTo(startMs)
        if (!autoPlay) exo.pause()
        startTicker()
    }

    override fun pause() {
        player?.pause()
    }

    override fun resume() {
        player?.let { exo ->
            if (exo.playbackState == Player.STATE_ENDED) {
                exo.seekTo(0)
            }
            exo.play()
        }
    }

    override fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs.coerceAtLeast(0))
    }

    override fun stop() {
        stopTicker()
        prepared = false
        startedToken = 0
        bufferingNotified = false
        player?.stop()
    }

    override fun setVolume(volume: Float) {
        player?.volume = volume.coerceIn(0f, 1f)
    }

    override fun release() {
        stopTicker()
        player?.release()
        player = null
    }

    override fun currentPositionMs(): Long = player?.currentPosition?.coerceAtLeast(0) ?: 0L

    override fun isPlaying(): Boolean = player?.isPlaying == true

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(250)
                val exo = player ?: break
                if (exo.playbackState == Player.STATE_BUFFERING) {
                    val pct = (exo.bufferedPercentage.coerceIn(0, 100)) / 100f
                    listener?.onBuffering(pct)
                }
                val duration = exo.duration.coerceAtLeast(0)
                listener?.onProgress(exo.currentPosition.coerceAtLeast(0), duration)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }
}
