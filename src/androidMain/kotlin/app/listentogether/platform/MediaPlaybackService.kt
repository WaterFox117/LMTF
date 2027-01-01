package app.listentogether.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import app.listentogether.LmtfApplication
import app.listentogether.MainActivity
import app.listentogether.R
import app.listentogether.core.Log
import app.listentogether.core.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 后台音频保活与锁屏媒体通知服务。
 * 直接使用 Android Framework 内置 MediaSession + Notification.MediaStyle，零额外依赖。
 */
class MediaPlaybackService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaSession: MediaSession? = null
    private var isForeground = false
    private var cachedCoverUrl: String = ""
    private var cachedCoverBitmap: Bitmap? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val app = (application as LmtfApplication).app
        val session = MediaSession(this, "ResonantFennecSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    app.player.toggle()
                }

                override fun onPause() {
                    app.player.toggle()
                }

                override fun onSkipToNext() {
                    app.player.next()
                }

                override fun onSkipToPrevious() {
                    app.player.previous()
                }

                override fun onSeekTo(pos: Long) {
                    app.player.seekTo(pos)
                }
            })
            isActive = true
        }
        mediaSession = session

        scope.launch {
            combine(app.player.state, app.party.state) { player, party -> player to party }
                .collect { (player, party) ->
                    val track = player.current
                    if (track == null && !party.inRoom) {
                        if (isForeground) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            isForeground = false
                        }
                        return@collect
                    }
                    val coverUrl = track?.coverUrl.orEmpty()
                    if (coverUrl.isNotBlank() && coverUrl != cachedCoverUrl) {
                        cachedCoverUrl = coverUrl
                        val loader = app.images as? AndroidImageLoader
                        cachedCoverBitmap = loader?.loadAndroidBitmap(coverUrl)
                    } else if (coverUrl.isBlank()) {
                        cachedCoverUrl = ""
                        cachedCoverBitmap = null
                    }
                    updateSession(session, player, cachedCoverBitmap)
                    val notification = buildNotification(session, player, party.inRoom, party.members.size, cachedCoverBitmap)
                    if (!isForeground) {
                        startForegroundCompat(notification)
                        isForeground = true
                    } else {
                        val nm = getSystemService(NotificationManager::class.java)
                        nm?.notify(NOTIF_ID, notification)
                    }
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = (application as LmtfApplication).app
        when (intent?.action) {
            ACTION_PREV -> app.player.previous()
            ACTION_TOGGLE -> app.player.toggle()
            ACTION_NEXT -> app.player.next()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        }.onFailure { Log.e("MediaPlaybackService.startForeground 失败", it) }
    }

    private fun updateSession(session: MediaSession, player: PlayerState, cover: Bitmap?) {
        val track = player.current
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, track?.name ?: "同聆屿 · 一起听")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, track?.artists ?: "正在同步房间")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, if (player.durationMs > 0) player.durationMs else (track?.durationMs ?: 0L))
            .apply {
                if (cover != null) putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
            }
            .build()
        session.setMetadata(metadata)

        val stateCode = when {
            player.buffering -> PlaybackState.STATE_BUFFERING
            player.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO
        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(stateCode, player.positionMs.coerceAtLeast(0L), if (player.playing) 1f else 0f)
            .build()
        session.setPlaybackState(playbackState)
    }

    @Suppress("DEPRECATION")
    private fun buildNotification(
        session: MediaSession,
        player: PlayerState,
        inRoom: Boolean,
        memberCount: Int,
        cover: Bitmap?,
    ): Notification {
        val track = player.current
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val prevIntent = serviceActionIntent(ACTION_PREV, 1)
        val toggleIntent = serviceActionIntent(ACTION_TOGGLE, 2)
        val nextIntent = serviceActionIntent(ACTION_NEXT, 3)

        val title = track?.name ?: "同聆屿 · 一起听"
        val subtitle = buildString {
            append(track?.artists?.ifBlank { "等待排歌" } ?: "房间同步中")
            if (inRoom) append("  ·  一起听 ${memberCount.coerceAtLeast(1)} 人")
        }

        val toggleIcon = if (player.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val toggleLabel = if (player.playing) "暂停" else "播放"

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setLargeIcon(cover)
            .setContentIntent(openIntent)
            .setOngoing(player.playing || inRoom)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_previous, "上一首", prevIntent).build())
            .addAction(Notification.Action.Builder(toggleIcon, toggleLabel, toggleIntent).build())
            .addAction(Notification.Action.Builder(android.R.drawable.ic_media_next, "下一首", nextIntent).build())
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .build()
    }

    private fun serviceActionIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, MediaPlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "媒体播放",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "显示正在播放的歌曲与锁屏控制"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "resonant_fennec_playback"
        private const val NOTIF_ID = 1001
        private const val ACTION_PREV = "app.listentogether.action.PREV"
        private const val ACTION_TOGGLE = "app.listentogether.action.TOGGLE"
        private const val ACTION_NEXT = "app.listentogether.action.NEXT"

        fun ensureStarted(context: Context) {
            runCatching {
                val intent = Intent(context, MediaPlaybackService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { Log.e("MediaPlaybackService.ensureStarted 失败", it) }
        }
    }
}
