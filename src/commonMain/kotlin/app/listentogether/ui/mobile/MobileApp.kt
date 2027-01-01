package app.listentogether.ui.mobile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.listentogether.core.AppState
import app.listentogether.core.Page
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.LocalIsCompact
import app.listentogether.ui.components.Backdrop
import app.listentogether.ui.components.CoverArt
import app.listentogether.ui.components.ToastHost
import app.listentogether.ui.pages.HomePage
import app.listentogether.ui.pages.PlaylistPage
import app.listentogether.ui.pages.SearchPage
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme
import app.listentogether.ui.theme.ListenTheme
import kotlin.math.abs

/**
 * Android 移动端应用外壳（同聆屿 · Resonant Fennec）。
 *
 * 严格遵循 docs/DESIGN.md 三条硬规则：
 * - 列表与内容区保持通透实底，延伸至底部悬浮胶囊后方并做隐蔽 DstIn 渐隐，零硬切白边、零底缝漏字；
 * - 迷你播放胶囊 + 底部悬浮坞采用 100% 不透明实底 + 1dp 细描边，确保浅/深/玻璃三套主题均清晰不透字；
 * - 全屏舞台以弹性动画自底升起，支持封面焦点态与沉浸歌词态双态切换。
 */
@Composable
fun MobileApp(
    app: AppState,
    stageLyricsMode: Boolean = false,
    onStageLyricsModeChange: (Boolean) -> Unit = {},
) {
    CompositionLocalProvider(
        LocalApp provides app,
        LocalImageLoader provides app.images,
        LocalIsCompact provides true,
    ) {
        ListenTheme {
            val player by app.player.state.collectAsState()
            val cover = player.current?.coverUrl.orEmpty()
            val onStage = app.page is Page.Stage
            val hasCurrent = player.current != null
            // 记住舞台背后的浏览页，保证舞台下拉时底层页面始终可见不闪烁。
            val browsePage = if (onStage) (app.stageBackPage ?: Page.Home) else app.page

            Box(Modifier.fillMaxSize().background(AppColors.bg)) {
                Backdrop(coverUrl = cover, transparent = false, acrylic = false, allowMood = false)

                // 浏览内容层：延伸至底部胶囊背后，在胶囊正后方做 DstIn 渐隐裁切
                val chromeReservedDp = if (hasCurrent) 136.dp else 72.dp
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            val fadeStartY = (size.height - chromeReservedDp.toPx()).coerceIn(0f, size.height)
                            val fadeEndY = (size.height - 20.dp.toPx()).coerceIn(fadeStartY + 1f, size.height + 1f)
                            if (fadeStartY < size.height) {
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        colors = listOf(Color.Black, Color.Transparent),
                                        startY = fadeStartY,
                                        endY = fadeEndY,
                                    ),
                                    topLeft = Offset(0f, fadeStartY),
                                    size = size.copy(height = (size.height - fadeStartY).coerceAtLeast(0f)),
                                    blendMode = BlendMode.DstIn,
                                )
                            }
                        },
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawingTop()),
                    ) {
                        if (app.config.pageTransition == "STYLE_2") {
                            AnimatedContent(
                                targetState = browsePage,
                                transitionSpec = {
                                    val targetIsDetail = targetState is Page.PlaylistDetail
                                    val initialIsDetail = initialState is Page.PlaylistDetail
                                    when {
                                        targetIsDetail && !initialIsDetail -> {
                                            (fadeIn(tween(220, easing = LinearOutSlowInEasing)) +
                                                scaleIn(tween(240, easing = LinearOutSlowInEasing), initialScale = 0.965f)) togetherWith
                                                (fadeOut(tween(150, easing = FastOutLinearInEasing)) +
                                                    scaleOut(tween(160, easing = FastOutLinearInEasing), targetScale = 1.02f))
                                        }
                                        !targetIsDetail && initialIsDetail -> {
                                            (fadeIn(tween(210, easing = LinearOutSlowInEasing)) +
                                                scaleIn(tween(220, easing = LinearOutSlowInEasing), initialScale = 1.02f)) togetherWith
                                                (fadeOut(tween(150, easing = FastOutLinearInEasing)) +
                                                    scaleOut(tween(160, easing = FastOutLinearInEasing), targetScale = 0.965f))
                                        }
                                        else -> {
                                            fadeIn(tween(200)) togetherWith fadeOut(tween(140))
                                        }
                                    }
                                },
                                label = "mobile-page-style2",
                            ) { page ->
                                MobilePageHost(page)
                            }
                        } else {
                            Crossfade(browsePage, label = "mobile-page") { page ->
                                MobilePageHost(page)
                            }
                        }
                    }
                }

                // 底部悬浮双胶囊（迷你播放条 + 底部导航坞）
                MobileBottomChrome(
                    app = app,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )

                // 全屏沉浸舞台：自底弹性升起
                AnimatedVisibility(
                    visible = onStage,
                    enter = slideInVertically(
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f),
                        initialOffsetY = { it },
                    ) + fadeIn(tween(180)),
                    exit = slideOutVertically(
                        animationSpec = tween(240, easing = FastOutLinearInEasing),
                        targetOffsetY = { it },
                    ) + fadeOut(tween(160)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    MobileStagePage(
                        lyricsMode = stageLyricsMode,
                        onLyricsModeChange = onStageLyricsModeChange,
                        onClose = {
                            onStageLyricsModeChange(false)
                            app.backFromStage()
                        },
                    )
                }

                // 底部播放队列抽屉
                MobileQueueSheet()

                // 移动端专属登录弹窗
                if (app.loginOpen) {
                    MobileLoginSheet()
                }

                ToastHost(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(horizontal = 20.dp, vertical = if (onStage) 88.dp else 148.dp),
                )
            }
        }
    }
}

@Composable
private fun WindowInsets.Companion.safeDrawingTop(): WindowInsets =
    WindowInsets.statusBars

@Composable
private fun MobilePageHost(page: Page) {
    when (page) {
        is Page.Home, is Page.Stage -> HomePage()
        is Page.Search -> SearchPage()
        is Page.Party -> MobilePartyPage()
        is Page.Settings -> MobileSettingsPage()
        is Page.PlaylistDetail -> PlaylistPage(page.playlist)
    }
}

@Composable
private fun MobileBottomChrome(app: AppState, modifier: Modifier = Modifier) {
    val player by app.player.state.collectAsState()
    Column(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (player.current != null) {
            MobileMiniPlayer(app) { app.page = Page.Stage }
        }
        MobileDock(app)
    }
}

/**
 * 悬浮迷你播放胶囊：
 * - 100% 不透明实底防透字；
 * - 点击或上滑展开全屏舞台；左右轻滑切上一首/下一首；
 * - 房间内显示绿点「一起听 · N」徽标。
 */
@Composable
private fun MobileMiniPlayer(app: AppState, onOpen: () -> Unit) {
    val state by app.player.state.collectAsState()
    val party by app.party.state.collectAsState()
    val track = state.current ?: return
    val duration = if (state.durationMs > 0) state.durationMs else track.durationMs
    val progress = if (duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f

    val capsuleBg = when (AppColors.theme) {
        AppTheme.LIGHT -> AppColors.surface
        AppTheme.DARK -> AppColors.panelFill
        AppTheme.GLASS -> AppColors.surface
    }
    val shape = RoundedCornerShape(20.dp)
    var dragDx by remember { mutableFloatStateOf(0f) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    val swallowClick = remember { MutableInteractionSource() }

    Box(
        Modifier
            .fillMaxWidth()
            .height(60.dp)
            .shadow(16.dp, shape, clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(shape)
            .background(capsuleBg)
            .border(1.dp, AppColors.panelBorder, shape)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        dragDx = 0f
                        dragDy = 0f
                    },
                    onDragEnd = {
                        if (dragDy < -44f && abs(dragDy) > abs(dragDx)) {
                            onOpen()
                        } else if (abs(dragDx) > 72f && abs(dragDx) > abs(dragDy)) {
                            if (dragDx < 0f) app.player.next() else app.player.previous()
                        }
                        dragDx = 0f
                        dragDy = 0f
                    },
                    onDragCancel = {
                        dragDx = 0f
                        dragDy = 0f
                    },
                ) { change, dragAmount ->
                    change.consume()
                    dragDx += dragAmount.x
                    dragDy += dragAmount.y
                }
            }
            .clickable(interactionSource = swallowClick, indication = null, onClick = onOpen),
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 9.dp, end = 8.dp, top = 7.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CoverArt(track.coverUrl, Modifier.size(42.dp), corner = 12.dp, thumbnail = true)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.name,
                    color = AppColors.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (party.inRoom) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(AppColors.success))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "一起听·${party.members.size.coerceAtLeast(1)}  ",
                            color = AppColors.success,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Text(
                        when {
                            state.buffering -> "缓冲中 ${(state.bufferProgress * 100).toInt().coerceIn(0, 100)}%"
                            else -> track.artists.ifBlank { "同聆屿" }
                        },
                        color = AppColors.textDim,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(AppColors.accent)
                    .clickable { app.player.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                if (state.buffering && !state.playing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = AppColors.onAccent,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        if (state.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.playing) "暂停" else "播放",
                        tint = AppColors.onAccent,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            Spacer(Modifier.width(2.dp))
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .clickable { app.player.next() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = "下一首",
                    tint = AppColors.textDim,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        // 底部 2.5dp 精致进度线
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(2.5.dp)
                .background(AppColors.text.copy(alpha = 0.08f)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress)
                    .height(2.5.dp)
                    .background(AppColors.accent),
            )
        }
    }
}

@Composable
private fun MobileDock(app: AppState) {
    val party by app.party.state.collectAsState()
    val tabs = listOf(
        Triple(Page.Home, Icons.Rounded.LibraryMusic, "发现"),
        Triple(Page.Search, Icons.Rounded.Search, "搜索"),
        Triple(Page.Party, Icons.Rounded.Group, "一起听"),
        Triple(Page.Settings, Icons.Rounded.Settings, "设置"),
    )
    val dockBg = when (AppColors.theme) {
        AppTheme.LIGHT -> AppColors.surface
        AppTheme.DARK -> AppColors.panelFill
        AppTheme.GLASS -> AppColors.surface
    }
    val shape = RoundedCornerShape(24.dp)
    val swallowClick = remember { MutableInteractionSource() }

    Row(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .shadow(16.dp, shape, clip = false, ambientColor = AppColors.panelShadow, spotColor = AppColors.panelShadow)
            .clip(shape)
            .background(dockBg)
            .border(1.dp, AppColors.panelBorder, shape)
            .clickable(interactionSource = swallowClick, indication = null) {}
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { (page, icon, label) ->
            val active = when (val cur = app.page) {
                is Page.PlaylistDetail -> (app.playlistBackPage ?: Page.Home)::class == page::class
                else -> cur::class == page::class
            }
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(
                        if (active) AppColors.accent.copy(alpha = if (AppColors.isLight) 0.14f else 0.20f)
                        else Color.Transparent,
                    )
                    .clickable { app.page = page },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box {
                        Icon(
                            icon,
                            contentDescription = label,
                            tint = if (active) AppColors.accent else AppColors.textDim,
                            modifier = Modifier.size(20.dp),
                        )
                        if (page is Page.Party && party.inRoom) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.success),
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        label,
                        color = if (active) AppColors.accent else AppColors.textFaint,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
