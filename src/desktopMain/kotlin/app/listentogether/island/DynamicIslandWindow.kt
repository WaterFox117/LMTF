package app.listentogether.island

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import app.listentogether.core.AppState
import app.listentogether.core.Page
import app.listentogether.platform.WindowsGlass
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.components.IslandMode
import app.listentogether.ui.components.IslandPill
import app.listentogether.ui.components.IslandSize
import app.listentogether.ui.theme.ListenTheme
import java.awt.Toolkit
import kotlinx.coroutines.delay

/** 灵动岛离屏幕上沿的距离（设计稿 dp）。 */
private val TopGap = 12.dp

/**
 * 灵动岛窗口：主窗口最小化、且有歌在放时，在屏幕顶部中间出现的一颗小窗口。
 *
 * 它是一块独立的无边框透明窗口，不占任务栏、不抢焦点：
 *  - 收起态 232×46，展开态 372×88，两者都乘上设置里的缩放；尺寸用 spring 过渡；
 *  - 出现是「从 0.92 放大 + 淡入 + 轻微下落」，消失是先播完淡出再隐藏窗口——
 *    直接把窗口藏起来会硬切，这是之前最突兀的地方；
 *  - 窗口尺寸只在「开始展开」和「收起完成」两个时刻跟着变，避免每帧 setSize 造成闪烁；
 *  - 点击行为可配置：回到主窗口，或展开成可以切歌 / 暂停的小控制台。
 */
@Composable
fun DynamicIslandWindow(
    app: AppState,
    mainWindow: ComposeWindow,
    uiScale: Float,
    minimized: Boolean,
) {
    val player by app.player.state.collectAsState()
    val track = player.current
    val config = app.config
    val scale = config.islandScale.coerceIn(0.8f, 1.4f)
    val opaque = config.islandBackground.equals("black", ignoreCase = true)
    val consoleMode = config.islandClickAction.equals("console", ignoreCase = true)
    val visible = minimized && config.islandOnMinimize && track != null

    // 展开只有一种状态：展开后停留「展开时长」就自己收回。
    // 不管是被切歌通知顶开的，还是点胶囊点开的，都走同一个计时器——
    // 这样设置项的含义就是「展开后停留多久」，而不是「自动展开后停留多久」。
    var expanded by remember { mutableStateOf(false) }
    // 展开后是「信息卡」还是「控制台」：切歌顶开的永远是信息卡，只有主动点击才是控制台
    var console by remember { mutableStateOf(false) }
    // 每次要求展开就 +1：已经展开时再点一次也能重新计时
    var expandTicket by remember { mutableIntStateOf(0) }
    val stayMillis = config.islandNotifyMs.coerceIn(800, 15000).toLong()

    fun expandNow(withConsole: Boolean) {
        expanded = true
        console = withConsole
        expandTicket++
    }

    LaunchedEffect(expanded, expandTicket) {
        if (!expanded) return@LaunchedEffect
        delay(stayMillis)
        expanded = false
    }

    // 切歌 / 暂停 / 继续时短暂展开，其余时间保持胶囊形态。
    // 首次出现不展开：用户是刚最小化，想看的是「现在在放什么」，不是一张卡片。
    // 只认歌和播放状态——缓冲进度会来回跳，不能算「变化」。
    var lastSignal by remember { mutableStateOf<String?>(null) }
    val signal = if (track == null) "" else "${track.key}|${player.playing}"
    LaunchedEffect(signal, visible) {
        val previous = lastSignal
        lastSignal = signal
        if (!visible) {
            // 平时不展开：既省掉不可见窗口的尺寸变更，也保证重新出现时是收起态
            expanded = false
            console = false
            return@LaunchedEffect
        }
        if (config.islandNotify && previous != null && previous != signal) {
            expandNow(withConsole = false)
        }
    }

    val sizeSpec = spring<Dp>(dampingRatio = 0.8f, stiffness = 420f)
    val collapsedWidth = IslandSize.collapsedWidth * scale
    val collapsedHeight = IslandSize.collapsedHeight * scale
    val expandedWidth = IslandSize.expandedWidth * scale
    val expandedHeight = IslandSize.expandedHeight * scale

    val width by animateDpAsState(
        targetValue = if (expanded) expandedWidth else collapsedWidth,
        animationSpec = sizeSpec,
        label = "islandWidth",
    )
    val height by animateDpAsState(
        targetValue = if (expanded) expandedHeight else collapsedHeight,
        animationSpec = sizeSpec,
        label = "islandHeight",
    )

    // 窗口尺寸固定成「展开态」，动画期间完全不动。
    // 之前是展开时窗口跳到大尺寸、收起结束时再跳回小尺寸，中途和结尾各校正一次位置，
    // 看起来就是「最后一下才把位置纠回来」。窗口不动之后，胶囊始终画在窗口里，
    // 四周缩到哪一帧都围绕同一个锚点，不存在跳位。
    // 多出来的透明区域用窗口区域裁掉（见下面的 pillRegion），不会吞掉桌面点击。
    val windowWidth = expandedWidth
    val windowHeight = expandedHeight

    // 出现 / 消失：先让窗口上屏，再演完缩放，最后才隐藏窗口。
    // 出现不是从中间等比放大，而是「从一个圆横向铺开成胶囊」（appear 0 → 1 驱动宽度）。
    // 用 tween 而不是 spring：弹簧会过冲，宽度超过窗口就被硬切了。
    var windowVisible by remember { mutableStateOf(visible) }
    val appear = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) {
            windowVisible = true
            // 等一帧，让窗口先上屏，再从 0 开始演；否则第一帧会直接是全宽地闪出来。
            withFrameNanos { }
            appear.snapTo(0f)
            appear.animateTo(1f, tween(durationMillis = 220))
        } else {
            appear.animateTo(0f, tween(durationMillis = 150))
            windowVisible = false
        }
    }

    // 展开时「顶边不动、往下长」：胶囊在窗口里靠上对齐，高度动画自然就是向下扩张。
    // 宽度仍然以竖直中线为轴对称展开。
    val unroll = appear.value
    val pillWidth = height + (width - height) * unroll

    val screen = remember { Toolkit.getDefaultToolkit().screenSize }
    val initialSize = DpSize(
        (windowWidth.value * uiScale).dp,
        (windowHeight.value * uiScale).dp,
    )
    val windowState = rememberWindowState(
        size = initialSize,
        position = WindowPosition(
            (((screen.width - initialSize.width.value) / 2f).coerceAtLeast(0f)).dp,
            (TopGap.value * uiScale).dp,
        ),
    )

    // 只有「大小」设置变了才动窗口：这是一次设置变更，跳一下比慢慢缩放更合理
    LaunchedEffect(windowWidth, windowHeight, uiScale) {
        val pxWidth = windowWidth.value * uiScale
        val pxHeight = windowHeight.value * uiScale
        val nextSize = DpSize(pxWidth.dp, pxHeight.dp)
        if (windowState.size != nextSize) windowState.size = nextSize
        windowState.position = WindowPosition(
            ((screen.width - pxWidth) / 2f).coerceAtLeast(0f).dp,
            (TopGap.value * uiScale).dp,
        )
    }

    Window(
        onCloseRequest = {},
        state = windowState,
        visible = windowVisible,
        title = "ResonantFennecIsland",
        undecorated = true,
        transparent = true,
        resizable = false,
        focusable = false,
        alwaysOnTop = true,
    ) {
        // 去掉任务栏图标和 Alt+Tab 条目：它是一层浮在桌面上的指示器，不是第二个应用窗口
        LaunchedEffect(window) {
            WindowsGlass.overlay(window)
        }
        // 点击穿透：整块窗口设成 WS_EX_TRANSPARENT，鼠标直接落到后面的窗口
        LaunchedEffect(config.islandClickThrough, windowVisible, window) {
            if (windowVisible) WindowsGlass.setClickThrough(window, config.islandClickThrough)
        }
        // 窗口区域永远跟着胶囊当前的大小走：
        //  - 收起时它决定哪一块能点、哪一块把点击让给桌面；
        //  - 开模糊时它还决定亚克力能露出多少（区域外不该有雾）。
        // 所以逐帧更新（redraw=false，内容本来每帧都在重绘），静止后自然停在最后一个尺寸。
        LaunchedEffect(windowVisible, scale, uiScale) {
            if (!windowVisible) return@LaunchedEffect
            snapshotFlow {
                // 出现动画里胶囊是从一个圆横向铺开的，区域要跟着「实际画出来的宽度」
                val currentWidth = height + (width - height) * appear.value
                currentWidth to height
            }.collect { (currentWidth, currentHeight) ->
                val winW = (windowWidth.value * uiScale).toInt()
                val pillW = (currentWidth.value * uiScale).toInt()
                val pillH = (currentHeight.value * uiScale).toInt()
                val radius = (minOf(currentHeight / 2, 22.dp * scale).value * uiScale).toInt()
                WindowsGlass.pillRegion(
                    window = window,
                    x = (winW - pillW) / 2,
                    y = 0,
                    width = pillW,
                    height = pillH,
                    radiusPx = radius,
                    redraw = false,
                )
            }
        }
        CompositionLocalProvider(
            LocalApp provides app,
            LocalImageLoader provides app.images,
            LocalDensity provides Density(uiScale),
        ) {
            ListenTheme {
                // 顶边对齐：胶囊贴着窗口上沿，展开时向下长
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    IslandPill(
                        state = player,
                        mode = when {
                            !expanded -> IslandMode.COMPACT
                            console -> IslandMode.CONSOLE
                            else -> IslandMode.INFO
                        },
                        width = pillWidth,
                        height = height,
                        scale = scale,
                        opaque = opaque,
                        opacity = config.islandOpacity,
                        showArtistInInfo = config.islandInfoShowArtist,
                        onClick = {
                            if (consoleMode) {
                                // 再点一下收回；信息卡上点一下会升级成控制台
                                if (expanded && console) expanded = false else expandNow(withConsole = true)
                            } else {
                                restore(mainWindow)
                            }
                        },
                        onCoverClick = {
                            // 二级点击：展开控制台后点封面，只回主窗口的播放页（不顺手打开队列）；
                            // 点其他空白处仍由上面的 onClick 收回，控制按钮各自消费点击。
                            app.page = Page.Stage
                            app.queueOpen = false
                            expanded = false
                            restore(mainWindow)
                        },
                        onPrev = { app.player.previous() },
                        onPlayPause = { app.player.toggle() },
                        onNext = { app.player.next() },
                        modifier = Modifier.graphicsLayer { alpha = unroll },
                    )
                }
            }
        }
    }
}

/** 从灵动岛回到主窗口：取消最小化（如果是最大化状态会原样恢复），并置前。 */
private fun restore(window: ComposeWindow) {
    runCatching {
        if (window.isMinimized) window.isMinimized = false
        window.toFront()
        window.requestFocus()
    }
}
