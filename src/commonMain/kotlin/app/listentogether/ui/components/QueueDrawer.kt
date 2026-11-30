package app.listentogether.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Icon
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
import app.listentogether.core.Track
import app.listentogether.ui.LocalApp
import app.listentogether.ui.theme.AppColors

@Composable
fun QueueDrawer() {
    val app = LocalApp.current
    val state by app.player.state.collectAsState()
    Row(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(Color(0x55000000))
                .clickable { app.queueOpen = false },
        )
        Column(
            Modifier
                .width(390.dp)
                .fillMaxHeight()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFA15111F), Color(0xFC0C0A13)),
                    ),
                )
                .padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.QueueMusic, null, tint = AppColors.accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(9.dp))
                Text("播放队列", color = AppColors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Text("${state.queue.size} 首", color = AppColors.textFaint, fontSize = 11.sp, modifier = Modifier.weight(1f))
                if (state.queue.isNotEmpty()) {
                    Text(
                        "清空",
                        color = AppColors.textDim,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { app.player.clearQueue() }
                            .padding(6.dp),
                    )
                }
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.07f))
                        .clickable { app.queueOpen = false },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("×", color = AppColors.textDim, fontSize = 16.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            if (state.queue.isEmpty()) {
                EmptyState(
                    "队列是空的",
                    "在歌单或搜索里点一首歌开始",
                    Modifier.fillMaxSize(),
                    icon = Icons.Rounded.QueueMusic,
                )
            } else {
                LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(state.queue, key = { _, t -> t.key }) { index, track ->
                        QueueRow(
                            track = track,
                            index = index,
                            isCurrent = state.current?.key == track.key,
                            onClick = { app.player.playAt(index) },
                            onRemove = { app.player.removeFromQueue(index) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueRow(
    track: Track,
    index: Int,
    isCurrent: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isCurrent) AppColors.accent.copy(alpha = 0.1f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (isCurrent) "▸" else (index + 1).toString(),
            color = if (isCurrent) AppColors.accent else AppColors.textFaint,
            fontSize = 10.sp,
            modifier = Modifier.width(20.dp),
        )
        CoverArt(track.coverUrl, Modifier.size(38.dp), corner = 8.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                track.name,
                color = if (isCurrent) AppColors.accentSoft else AppColors.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(track.artists, color = AppColors.textFaint, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            Icons.Rounded.DeleteOutline,
            "移除",
            tint = AppColors.textFaint,
            modifier = Modifier
                .size(18.dp)
                .clickable(onClick = onRemove),
        )
    }
}
