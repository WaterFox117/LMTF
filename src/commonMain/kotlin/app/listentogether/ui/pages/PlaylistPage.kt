package app.listentogether.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.Page
import app.listentogether.core.Playlist
import app.listentogether.ui.LocalApp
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
    val player by app.player.state.collectAsState()

    Column(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(AppColors.hover)
                    .clickable { app.page = Page.Home },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.ArrowBack, "返回", tint = AppColors.textDim, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text("歌单", color = AppColors.textDim, fontSize = 12.sp)
        }
        Spacer(Modifier.height(18.dp))

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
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
                                        app.player.toggleShuffle()
                                        app.player.playTrack(tracks.random(), tracks)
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
                Spacer(Modifier.height(4.dp))
            }

            when {
                ui.loading -> item { LoadingState(text = "正在加载歌曲…") }
                ui.error != null -> item { ErrorState(ui.error) { app.openPlaylist(playlist) } }
                else -> itemsIndexed(ui.tracks, key = { _, t -> t.key }) { index, track ->
                    TrackRow(
                        track = track,
                        index = index,
                        isCurrent = player.current?.key == track.key,
                        isPlaying = player.playing,
                        // 点单曲只把这“一首”放进待播放列表；“播放全部/随机”才带整张歌单。
                        onClick = { app.player.playTrack(track) },
                        onAddToQueue = { app.player.addToQueue(track) },
                    )
                }
            }
        }
    }
}
