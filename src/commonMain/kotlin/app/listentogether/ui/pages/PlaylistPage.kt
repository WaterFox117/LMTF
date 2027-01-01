package app.listentogether.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.Playlist
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.components.CircleBackLink
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.ErrorState
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.components.LoadingState
import app.listentogether.ui.components.PrimaryPill
import app.listentogether.ui.components.SourceBadge
import app.listentogether.ui.components.TrackRow
import app.listentogether.ui.theme.AppColors

@Composable
fun PlaylistPage(playlist: Playlist) {
    val app = LocalApp.current
    val ui = app.playlistUi.takeIf { it.playlist?.id == playlist.id } ?: app.playlistUi
    // 只订阅当前曲目和播放状态；进度每 200ms 更新一次，不能带着整页歌单一起重组。
    val currentKey by remember(app.player) {
        app.player.state.map { it.current?.key }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.current?.key)
    val isPlaying by remember(app.player) {
        app.player.state.map { it.playing }.distinctUntilChanged()
    }.collectAsState(initial = app.player.state.value.playing)
    // 1 = 房间外（添加下一首播放）；2 = 房间内有直接点播与加歌权限（加入待播队尾）；0 = 隐藏
    val queueActionMode by remember(app.party) {
        app.party.state.map { ps ->
            when {
                !ps.inRoom -> 1
                ps.isHost || (ps.allowGuestPlayNow && ps.allowGuestAddToQueue) -> 2
                else -> 0
            }
        }.distinctUntilChanged()
    }.collectAsState(
        initial = app.party.state.value.let { ps ->
            when {
                !ps.inRoom -> 1
                ps.isHost || (ps.allowGuestPlayNow && ps.allowGuestAddToQueue) -> 2
                else -> 0
            }
        },
    )

    val compact = LocalIsCompact.current

    Column(
        Modifier
            .fillMaxSize()
            .padding(
                start = if (compact) 20.dp else 30.dp,
                end = if (compact) 20.dp else 30.dp,
                top = if (compact) 16.dp else 20.dp,
            ),
    ) {
        CircleBackLink("歌单", { app.backFromPlaylist() })
        Spacer(Modifier.height(if (compact) 14.dp else 18.dp))

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = if (compact) 156.dp else 120.dp)) {
            item {
                if (compact) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CoverArt(playlist.coverUrl, Modifier.size(116.dp), corner = 20.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            SourceBadge(playlist.source)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                playlist.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = AppColors.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                listOfNotNull(
                                    playlist.creator.takeIf { it.isNotBlank() },
                                    if (playlist.trackCount > 0) "${playlist.trackCount} 首" else null,
                                ).joinToString(" · "),
                                color = AppColors.textDim,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (playlist.description.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            playlist.description,
                            color = AppColors.textFaint,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryPill(
                            "播放全部",
                            { app.playPlaylist(playlist) },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Rounded.PlayArrow,
                        )
                        GhostPill(
                            "随机播放",
                            {
                                val tracks = ui.tracks
                                if (tracks.isNotEmpty()) {
                                    app.player.playPlaylist(tracks, tracks.indices.random(), shuffle = true)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            icon = Icons.Rounded.Shuffle,
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.borderSoft))
                    Spacer(Modifier.height(6.dp))
                } else {
                    Row(verticalAlignment = Alignment.Bottom) {
                        CoverArt(playlist.coverUrl, Modifier.size(184.dp), corner = 24.dp)
                        Spacer(Modifier.width(24.dp))
                        Column(Modifier.weight(1f)) {
                            SourceBadge(playlist.source)
                            Spacer(Modifier.height(12.dp))
                            Text(
                                playlist.name,
                                style = MaterialTheme.typography.headlineMedium,
                                color = AppColors.text,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                listOfNotNull(
                                    playlist.creator.takeIf { it.isNotBlank() },
                                    if (playlist.trackCount > 0) "${playlist.trackCount} 首" else null,
                                ).joinToString(" · "),
                                color = AppColors.textDim,
                                fontSize = 12.sp,
                            )
                            if (playlist.description.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    playlist.description,
                                    color = AppColors.textFaint,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(20.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                PrimaryPill(
                                    "播放全部",
                                    { app.playPlaylist(playlist) },
                                    icon = Icons.Rounded.PlayArrow,
                                )
                                GhostPill(
                                    "随机播放",
                                    {
                                        val tracks = ui.tracks
                                        if (tracks.isNotEmpty()) {
                                            app.player.playPlaylist(tracks, tracks.indices.random(), shuffle = true)
                                        }
                                    },
                                    icon = Icons.Rounded.Shuffle,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(26.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                        Text("歌曲", color = AppColors.textFaint, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        Text("专辑", color = AppColors.textFaint, fontSize = 11.sp, modifier = Modifier.weight(0.66f))
                        Text("时长", color = AppColors.textFaint, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(AppColors.borderSoft))
                    Spacer(Modifier.height(6.dp))
                }
            }

            when {
                ui.loading -> item { LoadingState(text = "正在加载歌曲…") }
                ui.error != null -> item { ErrorState(ui.error) { app.openPlaylist(playlist) } }
                else -> itemsIndexed(ui.tracks, key = { index, t -> "${t.key}-$index" }) { index, track ->
                    TrackRow(
                        track = track,
                        index = index,
                        isCurrent = currentKey == track.key,
                        isPlaying = isPlaying,
                        onClick = { app.player.playFromList(track) },
                        onAddToQueue = if (queueActionMode == 0) null else ({ app.player.addToQueue(track) }),
                        addToQueueIcon = if (queueActionMode == 2) Icons.Rounded.PlaylistAdd else Icons.Rounded.QueuePlayNext,
                        addToQueueDescription = if (queueActionMode == 2) "加入房间队列" else "添加下一首播放",
                    )
                }
            }
        }
    }
}
