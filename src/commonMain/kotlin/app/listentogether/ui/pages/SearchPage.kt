package app.listentogether.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.MusicSource
import app.listentogether.core.Playlist
import app.listentogether.core.SearchKind
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.EmptyState
import app.listentogether.ui.components.ErrorState
import app.listentogether.ui.components.LoadingState
import app.listentogether.ui.components.SourceBadge
import app.listentogether.ui.components.TagChip
import app.listentogether.ui.components.TrackRow
import app.listentogether.ui.theme.AppColors

@Composable
fun SearchPage() {
    val app = LocalApp.current
    val search = app.search
    val player by app.player.state.collectAsState()
    // 1 = 房间外（添加下一首播放）；2 = 房间内有直接点播与加歌权限（加入待播队尾）；0 = 隐藏（点击歌曲行本身即入队尾或无权限）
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
        Modifier.fillMaxSize().padding(
            start = if (compact) 20.dp else 30.dp,
            end = if (compact) 20.dp else 30.dp,
            top = 24.dp,
            bottom = if (compact) 24.dp else 0.dp,
        ),
    ) {
        Text("搜索", style = MaterialTheme.typography.headlineLarge, color = AppColors.text)
        Spacer(Modifier.height(5.dp))
        Text("想听什么直接搜，网易云和 QQ 音乐一起找", color = AppColors.textDim, fontSize = 13.sp)
        Spacer(Modifier.height(20.dp))

        // 手机竖屏：搜索框占满整行，内容类型 / 音源切换放到下一行右侧；桌面保持同一行。
        val kindSwitch: @Composable () -> Unit = {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(AppColors.hover)
                    .border(1.dp, AppColors.border, RoundedCornerShape(50))
                    .padding(4.dp),
            ) {
                SourceSegment("歌曲", search.kind == SearchKind.SONG) {
                    app.switchSearchKind(SearchKind.SONG)
                }
                SourceSegment("歌单", search.kind == SearchKind.PLAYLIST) {
                    app.switchSearchKind(SearchKind.PLAYLIST)
                }
            }
        }
        val placeholder = if (search.kind == SearchKind.PLAYLIST) "搜索歌单、主题…" else "搜索歌曲、歌手、专辑…"
        val sourceSwitch: @Composable () -> Unit = {
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    // 用主题的 hover 色而不是白色叠加：浅色主题下白色叠加几乎看不见，
                    // 两段控件会失去"是一个整体"的感觉
                    .background(AppColors.hover)
                    .border(1.dp, AppColors.border, RoundedCornerShape(50))
                    .padding(4.dp),
            ) {
                SourceSegment("网易云", search.source == MusicSource.NETEASE) {
                    app.switchSearchSource(MusicSource.NETEASE)
                }
                SourceSegment("QQ 音乐", search.source == MusicSource.QQ) {
                    app.switchSearchSource(MusicSource.QQ)
                }
            }
        }
        if (compact) {
            Column {
                SearchField(
                    value = search.query,
                    placeholder = placeholder,
                    onValueChange = { app.updateSearchQuery(it) },
                    onClear = { app.updateSearchQuery("") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    kindSwitch()
                    Spacer(Modifier.width(8.dp))
                    sourceSwitch()
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SearchField(
                    value = search.query,
                    placeholder = placeholder,
                    onValueChange = { app.updateSearchQuery(it) },
                    onClear = { app.updateSearchQuery("") },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                kindSwitch()
                Spacer(Modifier.width(8.dp))
                sourceSwitch()
            }
        }

        Spacer(Modifier.height(22.dp))
        when {
            search.loading -> LoadingState(text = "正在搜索 ${search.query}…")
            search.error != null -> ErrorState(search.error) { app.performSearch() }
            !search.searched && search.query.isBlank() -> SearchSuggestions()
            search.kind == SearchKind.PLAYLIST -> {
                if (search.playlists.isEmpty()) {
                    EmptyState(
                        "这个关键词没搜到歌单",
                        "换个说法试试，或者切到另一个平台——两边的曲库不完全一样。",
                        Modifier.fillMaxSize(),
                    )
                } else {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "找到 ${search.playlists.size} 个歌单",
                            color = AppColors.textDim,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        SourceBadge(search.source)
                    }
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = if (compact) 24.dp else 120.dp)) {
                        itemsIndexed(search.playlists, key = { _, p -> "${p.source}-${p.id}" }) { _, playlist ->
                            PlaylistResultRow(playlist)
                        }
                    }
                }
            }
            search.results.isEmpty() -> EmptyState(
                "这个关键词没搜到歌",
                "换个说法试试，或者切到另一个平台——两边的曲库不完全一样。",
                Modifier.fillMaxSize(),
            )
            else -> {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "找到 ${search.results.size} 首",
                        color = AppColors.textDim,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    SourceBadge(search.source)
                }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = if (compact) 24.dp else 120.dp)) {
                    itemsIndexed(search.results, key = { index, t -> "${t.key}-$index" }) { index, track ->
                        TrackRow(
                            track = track,
                            index = index,
                            isCurrent = player.current?.key == track.key,
                            isPlaying = player.playing,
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
}

@Composable
private fun PlaylistResultRow(playlist: Playlist) {
    val app = LocalApp.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (hovered) AppColors.hover else Color.Transparent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null) { app.openPlaylist(playlist) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverArt(playlist.coverUrl, Modifier.size(54.dp), corner = 12.dp, thumbnail = true)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                playlist.name,
                color = AppColors.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SourceBadge(playlist.source)
                Spacer(Modifier.width(6.dp))
                val meta = listOfNotNull(
                    playlist.creator.takeIf { it.isNotBlank() },
                    if (playlist.trackCount > 0) "${playlist.trackCount} 首" else null,
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    Text(
                        meta,
                        color = AppColors.textFaint,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (AppColors.isLight) AppColors.surface.copy(alpha = 0.88f) else AppColors.hover)
            .border(1.dp, if (AppColors.isLight) AppColors.panelBorder else AppColors.borderSoft, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = AppColors.textDim, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(12.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            textStyle = TextStyle(fontFamily = AppColors.fontFamily, color = AppColors.text, fontSize = 14.sp),
            cursorBrush = SolidColor(AppColors.accent),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(placeholder, color = AppColors.textFaint, fontSize = 14.sp)
                }
                inner()
            },
        )
        if (value.isNotEmpty()) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(AppColors.hover)
                    .clickable(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "清除", tint = AppColors.textDim, modifier = Modifier.size(13.dp))
            }
        }
    }
}

@Composable
private fun SourceSegment(label: String, selected: Boolean, onClick: () -> Unit) {
    // 选中态用实心强调色（同一屏里的「随便听听」等主按钮也是这个语言），不再用粉→紫渐变：
    // 渐变在这套界面里是唯一一个"第二个强调色"，浅色主题下尤其跳。
    Text(
        label,
        color = if (selected) AppColors.onAccent else AppColors.textDim,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) AppColors.accent else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 8.dp),
    )
}

@Composable
private fun SearchSuggestions() {
    val app = LocalApp.current
    val keywords = listOf("周杰伦", "告五人", "林俊杰", "陈奕迅", "纯音乐", "Taylor Swift", "Lofi", "摇滚")
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Text("试试这些", color = AppColors.textDim, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp))
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            keywords.chunked(4).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { keyword ->
                        TagChip(keyword) {
                            app.updateSearchQuery(keyword)
                            app.performSearch()
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
        Text(
            "网易云和 QQ 音乐在设置里扫码登录后才能播放。\n搜索和歌词不需要登录。",
            color = AppColors.textFaint,
            fontSize = 12.sp,
            lineHeight = 20.sp,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}
