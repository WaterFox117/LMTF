package app.listentogether.ui.pages

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.MusicSource
import app.listentogether.core.Page
import app.listentogether.core.Playlist
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.EmptyState
import app.listentogether.ui.components.ErrorState
import app.listentogether.ui.components.GhostPill
import app.listentogether.ui.components.GlassSurface
import app.listentogether.ui.components.LoadingState
import app.listentogether.ui.components.PrimaryPill
import app.listentogether.ui.components.SectionTitle
import app.listentogether.ui.components.SourceBadge
import app.listentogether.ui.theme.AppColors

@Composable
fun HomePage() {
    val app = LocalApp.current
    val home = app.home
    val refreshTransition = rememberInfiniteTransition(label = "home-refresh")
    val refreshAngle by refreshTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(760, easing = LinearEasing), RepeatMode.Restart),
        label = "home-refresh-angle",
    )
    BoxWithConstraints(Modifier.fillMaxSize()) {
    // 手机竖屏 2 列（3 列会把封面压到 80dp 以下），桌面窗口保持原样。
    val compact = LocalIsCompact.current
    val columns = when {
        compact || maxWidth < 600.dp -> 2
        maxWidth < 900.dp -> 3
        else -> 4
    }
    val showVinyl = !compact && maxWidth > 760.dp
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = if (compact) 20.dp else 30.dp,
            end = if (compact) 20.dp else 30.dp,
            top = if (compact) 18.dp else 24.dp,
            bottom = if (compact) 156.dp else 120.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(if (compact) 20.dp else 26.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("发现音乐", style = MaterialTheme.typography.headlineLarge, color = AppColors.text)
                    Spacer(Modifier.height(5.dp))
                    val greetName = app.config.nickname.trim()
                    Text(
                        if (greetName.isEmpty()) "你好，今天想和朋友们一起听点什么？" else "你好，$greetName。今天想和朋友们一起听点什么？",
                        color = AppColors.textDim,
                        fontSize = 13.sp,
                    )
                }
                val isQq = home.source == MusicSource.QQ
                if (compact) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(AppColors.hover)
                            .border(1.dp, AppColors.borderSoft, RoundedCornerShape(50))
                            .clickable { app.toggleHomeSource() }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (isQq) "QQ" else "网易云",
                            color = AppColors.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(5.dp))
                        Icon(
                            Icons.Rounded.SwapHoriz,
                            if (isQq) "切换到网易云发现页" else "切换到 QQ 音乐发现页",
                            tint = AppColors.textDim,
                            modifier = Modifier
                                .size(15.dp)
                                .rotate(if (home.loading) refreshAngle else 0f),
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(AppColors.hover)
                            .clickable { app.toggleHomeSource() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.SwapHoriz,
                            if (isQq) "切换到网易云发现页" else "切换到 QQ 音乐发现页",
                            tint = AppColors.textDim,
                            modifier = Modifier
                                .size(16.dp)
                                .rotate(if (home.loading) refreshAngle else 0f),
                        )
                    }
                }
            }
        }

        item { HeroCard(home.playlists.firstOrNull(), showVinyl) }

        if (home.loading && home.playlists.isEmpty()) {
            item { LoadingState(text = "正在为你挑选歌单…") }
        } else if (home.error != null && home.playlists.isEmpty()) {
            item { ErrorState(home.error) { app.loadHome() } }
        } else {
            item {
                SectionTitle(
                    "推荐歌单",
                    if (home.source == MusicSource.QQ) "QQ 音乐热门精选歌单" else "根据你的口味挑选",
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SourceBadge(home.source)
                            Text("${home.playlists.size} 个", color = AppColors.textFaint, fontSize = 12.sp)
                        }
                    },
                )
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    home.playlists.chunked(columns).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { playlist ->
                                PlaylistCard(playlist, Modifier.weight(1f))
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (home.playlists.isEmpty()) {
                        EmptyState("还没有推荐", "稍后再刷新看看", Modifier.height(220.dp))
                    }
                }
            }

            if (home.toplists.isNotEmpty()) {
                item {
                    SectionTitle(
                        "排行榜",
                        "这一刻大家都在听",
                        trailing = { Text("实时热度", color = AppColors.textFaint, fontSize = 12.sp) },
                    )
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(home.toplists, key = { "${it.source}-${it.id}" }) { playlist ->
                            ChartCard(playlist)
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun HeroCard(playlist: Playlist?, showVinyl: Boolean = true) {
    val app = LocalApp.current
    val compact = LocalIsCompact.current
    val loader = LocalImageLoader.current
    val cover by produceState<ImageBitmap?>(initialValue = null, playlist?.coverUrl) {
        value = playlist?.coverUrl?.takeIf { it.isNotBlank() }?.let { runCatching { loader.load(it) }.getOrNull() }
    }
    // 无论浅色还是深色主题，这张主卡都保持深色：和周围浅色界面形成对比，成为视觉落点。
    Box(
        Modifier
            .fillMaxWidth()
            .then(if (compact) Modifier else Modifier.height(210.dp))
            .clip(RoundedCornerShape(if (compact) 24.dp else 28.dp))
            .background(Color(0xFF1E1226)),
    ) {
        val image = cover
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alpha = 0.32f,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xEE241022), Color(0xAA201135), Color(0x55101020)),
                    ),
                ),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 22.dp else 40.dp, vertical = if (compact) 22.dp else 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "挑一首，现在就听",
                    color = Color.White,
                    fontSize = if (compact) 24.sp else 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp,
                )
                Spacer(Modifier.height(if (compact) 8.dp else 10.dp))
                Text(
                    if (compact) {
                        "网易云和 QQ 音乐曲库都在这儿，随时和朋友同步到同一秒。"
                    } else {
                        "网易云和 QQ 音乐的曲库都在这儿。想自己听就随便挑一首，想和朋友一起就开个房间，大家同步到同一秒。"
                    },
                    color = Color.White.copy(alpha = 0.74f),
                    fontSize = if (compact) 12.sp else 13.sp,
                    lineHeight = if (compact) 18.sp else 20.sp,
                )
                Spacer(Modifier.height(if (compact) 18.dp else 24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryPill("随便听听", { app.surpriseMe() }, icon = Icons.Rounded.PlayArrow)
                    DarkGhostPill("搜索歌曲", { app.page = Page.Search }, icon = Icons.Rounded.Search)
                }
            }
            if (showVinyl) Vinyl(cover)
        }
    }
}

@Composable
private fun DarkGhostPill(text: String, onClick: () -> Unit, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.12f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(7.dp))
        }
        Text(text, color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Vinyl(cover: ImageBitmap?) {
    Box(Modifier.size(158.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(158.dp)
                .clip(CircleShape)
                .background(Color(0xFF0E0A14)),
        )
        Box(
            Modifier
                .size(132.dp)
                .clip(CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.06f), CircleShape),
        )
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = null,
                modifier = Modifier.size(82.dp).clip(CircleShape),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                Modifier.size(82.dp).clip(CircleShape).background(AppColors.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF23101A), modifier = Modifier.size(28.dp))
            }
        }
    }
}
@Composable
private fun PlaylistCard(playlist: Playlist, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val scale by animateFloatAsState(if (hovered) 1.025f else 1f, label = "coverScale")
    Column(
        modifier
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null) { app.openPlaylist(playlist) },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .scale(scale)
                .clip(RoundedCornerShape(18.dp)),
        ) {
            CoverArt(playlist.coverUrl, Modifier.fillMaxSize(), corner = 18.dp)
            if (hovered) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xAA08070D)),
                            ),
                        ),
                )
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(AppColors.accent, AppColors.violet))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, "播放", tint = Color(0xFF1A0710), modifier = Modifier.size(21.dp))
                }
            }
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp),
            ) {
                SourceBadge(playlist.source)
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            playlist.name,
            color = AppColors.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            if (playlist.trackCount > 0) "${playlist.trackCount} 首" else "精选歌单",
            color = AppColors.textFaint,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun ChartCard(playlist: Playlist) {
    val app = LocalApp.current
    val compact = LocalIsCompact.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    GlassSurface(
        Modifier
            .width(if (compact) 252.dp else 286.dp)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null) { app.openPlaylist(playlist) },
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverArt(playlist.coverUrl, Modifier.size(64.dp), corner = 12.dp, showIcon = false, thumbnail = true)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    playlist.name,
                    color = AppColors.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SourceBadge(playlist.source)
                    if (playlist.trackCount > 0) {
                        Spacer(Modifier.width(6.dp))
                        Text("${playlist.trackCount} 首", color = AppColors.textFaint, fontSize = 10.sp)
                    }
                }
            }
            Icon(
                Icons.Rounded.PlayArrow,
                null,
                tint = if (hovered) AppColors.accent else AppColors.textFaint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
