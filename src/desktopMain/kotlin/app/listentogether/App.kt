package app.listentogether

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import java.awt.Cursor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowState
import app.listentogether.core.AppState
import app.listentogether.core.Log
import app.listentogether.core.Startup
import app.listentogether.core.Page
import app.listentogether.platform.DpiAwareness
import app.listentogether.platform.WindowsGlass
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.components.Backdrop
import app.listentogether.ui.components.LoginOverlay
import app.listentogether.ui.components.NowPlayingOverlay
import app.listentogether.ui.components.PlayerBar
import app.listentogether.ui.components.PlayerBarHeight
import app.listentogether.ui.components.QueueDrawer
import app.listentogether.ui.components.Dock
import app.listentogether.ui.components.ToastHost
import app.listentogether.ui.pages.HomePage
import app.listentogether.ui.pages.PartyPage
import app.listentogether.ui.pages.PlaylistPage
import app.listentogether.ui.pages.SearchPage
import app.listentogether.ui.pages.SettingsPage
import app.listentogether.ui.pages.StagePage
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.ListenTheme
import java.awt.Frame
import java.awt.MouseInfo
import java.awt.Point
import org.jetbrains.skiko.GraphicsApi
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures

@Composable
fun App(app: AppState, window: ComposeWindow, windowState: WindowState, uiScale: Float = 1f, onExit: () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalApp provides app,
        LocalImageLoader provides app.images,
        // AWT 关掉了自己的高 DPI 缩放（组件尺寸就是设备像素），缩放全部由 Compose 的
        // density 承担：这样 Skia 表面 = 窗口设备像素，布局 = 像素 / uiScale，两者才对得上。
        LocalDensity provides androidx.compose.ui.unit.Density(uiScale),
    ) {
        ListenTheme {
            val player by app.player.state.collectAsState()
            val cover = player.current?.coverUrl.orEmpty()
            val density = LocalDensity.current.density
            val glassRadius = (16 * density).toInt()
            // Compose Desktop 在 Windows 上只有 DIRECT3D 渲染器才拿得到逐像素透明窗口：
            // OpenGL / 软件渲染下它根本不把窗口背景设成透明，transparent 等于没生效。
            val d3d = runCatching { window.renderApi == GraphicsApi.DIRECT3D }.getOrDefault(false)
            // 窗口能不能真透明，只看 Compose/Skiko 的渲染器（D3D 才会把窗口背景设成透明）。
            var windowTransparent by remember { mutableStateOf(false) }
            // 亚克力是否挂上：决定背景是“薄纱 + 桌面模糊”还是“接近不透明的磨砂”。
            var acrylicOn by remember { mutableStateOf(false) }
            // 最小化前临时切成不透明实底并刷新两帧，防止 Windows 任务栏缩略图因失去 DWM 亚克力合成而发灰发暗。
            var preparingMinimize by remember { mutableStateOf(false) }
            val uiScope = rememberCoroutineScope()
            val isMinimized = windowState.isMinimized
            val renderOpaque = isMinimized || preparingMinimize

            // 启动打点：首次组合 / 首帧真正上屏的时间
            LaunchedEffect(Unit) {
                Startup.mark("first-composition")
                androidx.compose.runtime.withFrameNanos { }
                Startup.mark("first-frame")
            }

            // 诊断 DPI 问题：窗口 stabilize 后再记一次真实尺寸、Compose 密度、AWT 缩放和显示器缩放。
            val dpiWarned = remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(400)
                val monitorScale = DpiAwareness.monitorScaleFactor()
                Log.i(
                    "window actual=${window.width}x${window.height} density=$density " +
                        "gcScale=${window.graphicsConfiguration.defaultTransform.scaleX} " +
                        "monitorScale=$monitorScale",
                )
                // 高 DPI 排查：窗口（设备像素）和 Skia 绘制表面是不是同一个尺寸。
                runCatching {
                    val pane = window.contentPane
                    Log.i("pane=${pane.width}x${pane.height} window=${window.width}x${window.height}")
                    fun walk(c: java.awt.Container) {
                        for (child in c.components) {
                            if (child is org.jetbrains.skiko.SkiaLayer) {
                                Log.i(
                                    "skiaLayer=${child.width}x${child.height} scale=${child.contentScale} " +
                                        "api=${runCatching { child.renderApi }.getOrNull()}",
                                )
                            }
                            if (child is java.awt.Container) walk(child)
                        }
                    }
                    walk(pane)
                }

                // 系统缩放了、但 Compose 密度还是 1.0 → 进程被系统当成 DPI unaware，
                // 透明窗口只会画左上角一块。此时应用内改不了感知，只能提示用户改兼容性设置。
                if (!dpiWarned.value && density < 1.05f && monitorScale > 1.1f) {
                    dpiWarned.value = true
                    Log.i("dpi mismatch: density=$density monitorScale=$monitorScale — 提示用户修改 DPI 兼容性设置")
                    javax.swing.SwingUtilities.invokeLater {
                        javax.swing.JOptionPane.showMessageDialog(
                            window,
                            "检测到 Windows 缩放与程序渲染不一致，界面可能只显示左上角一块。\n\n" +
                                "请这样做：\n" +
                                "1. 右键启动程序（或 java.exe）→ 属性 → 兼容性 → 更改高 DPI 设置；\n" +
                                "2. 取消“替代高 DPI 缩放行为”，或把它改为“应用程序”；\n" +
                                "3. Windows 设置 → 系统 → 显示 → 高级缩放设置 → 关闭“修复应用缩放问题”。\n\n" +
                                "改完重新打开程序即可。",
                            "同聆屿 · DPI 缩放异常",
                            javax.swing.JOptionPane.WARNING_MESSAGE,
                        )
                    }
                }
            }

            // 液态玻璃 / 浅色主题交给 DWM 做真正的“透到桌面并模糊”，深色主题用不透明底；
            // 最小化时撤掉亚克力并切回不透明底，恢复后再重新挂回亚克力。
            LaunchedEffect(app.themeKey, isMinimized) {
                val light = app.themeKey.equals("LIGHT", ignoreCase = true)
                val glass = app.themeKey.equals("GLASS", ignoreCase = true)
                val wantBlur = light || glass
                if (isMinimized) {
                    WindowsGlass.clear(window)
                    return@LaunchedEffect
                }
                preparingMinimize = false
                windowTransparent = wantBlur && d3d
                acrylicOn = if (windowTransparent) {
                    WindowsGlass.apply(
                        window,
                        // 把主要底色不透明度放进 Compose 自身纹理，DWM 只补轻微磨砂层：
                        // 正常显示时质感不变，即使从任务栏直接点图标最小化，缩略图也不会发黑发灰。
                        if (light) 0x45FFFFFF.toInt() else 0x400B0912.toInt(),
                        glassRadius,
                    )
                } else {
                    false
                }
                if (!wantBlur) WindowsGlass.clear(window)
                WindowsGlass.roundCorners(window, glassRadius)
                Log.i(
                    "glass theme=${app.themeKey} transparent=$windowTransparent acrylic=$acrylicOn " +
                        "d3d=$d3d renderApi=${runCatching { window.renderApi }.getOrNull()}",
                )
                kotlinx.coroutines.delay(500)
                val apiNow = runCatching { window.renderApi }.getOrNull()
                if (windowTransparent && apiNow != null && apiNow != GraphicsApi.DIRECT3D) {
                    windowTransparent = false
                    acrylicOn = false
                    Log.i("acrylic off: renderApi fell back to $apiNow")
                }
            }
            DisposableEffect(window) {
                val listener = object : java.awt.event.ComponentAdapter() {
                    override fun componentResized(e: java.awt.event.ComponentEvent) {
                        WindowsGlass.roundCorners(window, glassRadius)
                    }
                }
                window.addComponentListener(listener)
                onDispose { window.removeComponentListener(listener) }
            }
            BoxWithConstraints(Modifier.fillMaxSize().background(Color.Transparent)) {
                val compact = maxWidth < 980.dp
                val sidebarWidth = if (compact) 198.dp else 228.dp
                // 窄窗口时收紧左侧留白，保证 1366×768、125%/150% 缩放下也不挤
                val contentStart = if (maxWidth < 940.dp) 86.dp else 96.dp
                val onStage = app.page is Page.Stage
                // 播放胶囊只在非舞台页出现：去「正在播放」时向下沉、淡出，回来时再从底部升上来。
                // 离场稍快、进场稍慢；两段都用有限动画，避免收起来的过程拖泥带水。
                val barProgress by animateFloatAsState(
                    targetValue = if (onStage) 0f else 1f,
                    animationSpec = tween(
                        durationMillis = if (onStage) 240 else 300,
                        easing = if (onStage) FastOutLinearInEasing else LinearOutSlowInEasing,
                    ),
                    label = "playerBar",
                )
                // 圆角只由窗口形状负责（SetWindowRgn + Win11 DWM 圆角）。这里再 clip 一层会和
                // 系统圆角半径不一致，两层曲线之间会露出一圈黑色/透明白边。
                Box(Modifier.fillMaxSize()) {
                    Backdrop(
                        coverUrl = cover,
                        transparent = windowTransparent && !renderOpaque,
                        acrylic = acrylicOn && !renderOpaque,
                        allowMood = onStage,
                    )
                    Column(Modifier.fillMaxSize()) {
                        TitleBar(
                            window = window,
                            windowState = windowState,
                            onMinimize = {
                                uiScope.launch {
                                    preparingMinimize = true
                                    WindowsGlass.clear(window)
                                    androidx.compose.runtime.withFrameNanos { }
                                    androidx.compose.runtime.withFrameNanos { }
                                    window.isMinimized = true
                                }
                            },
                            onExit = onExit,
                            sidebarWidth = sidebarWidth,
                        )
                        val pagePadding = 30.dp
                        val capsuleOverhang = 20.dp
                        val barTopGap = 10.dp
                        val barBottomGap = 16.dp
                        val barArea = PlayerBarHeight + barTopGap + barBottomGap
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .padding(start = contentStart, end = 18.dp)
                                    .then(
                                        if (barProgress > 0.01f) {
                                            Modifier
                                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                                .drawWithContent {
                                                    drawContent()
                                                    // 列表实打实滑入实底播放胶囊后方再被挡住；只在胶囊正背后靠下的隐蔽段
                                                    // 用 DstIn 擦除归零，这样胶囊上方零割裂、胶囊底部 16dp 悬浮缝隙也绝不漏字。
                                                    val shiftPx = (barArea * (1f - barProgress)).toPx()
                                                    val fadeStartY = (size.height - (barBottomGap + PlayerBarHeight * 0.52f).toPx() + shiftPx)
                                                        .coerceIn(0f, size.height)
                                                    val fadeEndY = (size.height - (barBottomGap + 6.dp).toPx() + shiftPx)
                                                        .coerceIn(fadeStartY + 1f, size.height + 1f)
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
                                                }
                                        } else {
                                            Modifier
                                        },
                                    ),
                            ) {
                                if (app.config.pageTransition == "STYLE_2") {
                                    // 二式（新版）：区分平级导航轻滑与歌单/舞台钻取纵深缩放。
                                    AnimatedContent(
                                        targetState = app.page,
                                        transitionSpec = {
                                            val targetIsDetail = targetState is Page.Stage || targetState is Page.PlaylistDetail
                                            val initialIsDetail = initialState is Page.Stage || initialState is Page.PlaylistDetail
                                            when {
                                                targetIsDetail && !initialIsDetail -> {
                                                    (fadeIn(tween(240, easing = LinearOutSlowInEasing)) +
                                                        scaleIn(tween(260, easing = LinearOutSlowInEasing), initialScale = 0.965f)) togetherWith
                                                        (fadeOut(tween(160, easing = FastOutLinearInEasing)) +
                                                            scaleOut(tween(180, easing = FastOutLinearInEasing), targetScale = 1.02f))
                                                }
                                                !targetIsDetail && initialIsDetail -> {
                                                    (fadeIn(tween(230, easing = LinearOutSlowInEasing)) +
                                                        scaleIn(tween(240, easing = LinearOutSlowInEasing), initialScale = 1.02f)) togetherWith
                                                        (fadeOut(tween(160, easing = FastOutLinearInEasing)) +
                                                            scaleOut(tween(180, easing = FastOutLinearInEasing), targetScale = 0.965f))
                                                }
                                                else -> {
                                                    val dir = if (pageOrder(targetState) >= pageOrder(initialState)) 1 else -1
                                                    (fadeIn(tween(210, easing = LinearOutSlowInEasing)) +
                                                        slideInVertically(tween(230, easing = LinearOutSlowInEasing)) {
                                                            dir * (it / 32).coerceIn(10, 24)
                                                        }) togetherWith
                                                        (fadeOut(tween(150, easing = FastOutLinearInEasing)) +
                                                            slideOutVertically(tween(160, easing = FastOutLinearInEasing)) {
                                                                -dir * (it / 40).coerceIn(8, 18)
                                                            })
                                                }
                                            }
                                        },
                                        label = "page-style-2",
                                    ) { page ->
                                        PageHost(page)
                                    }
                                } else {
                                    // 一式（旧版，默认）：原汁原味柔和 Crossfade。
                                    Crossfade(app.page, label = "page") { page ->
                                        PageHost(page)
                                    }
                                }
                            }
                            // 播放胶囊悬浮在内容区底部上方，页面内容可自然延伸到胶囊后方，不再在胶囊上方提前硬切出白边。
                            if (barProgress > 0.001f) {
                                Box(
                                    Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .height(barArea * barProgress)
                                        .then(if (barProgress < 0.999f) Modifier.clipToBounds() else Modifier),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .requiredHeight(barArea)
                                            .alpha(barProgress)
                                            .padding(
                                                start = contentStart + pagePadding - capsuleOverhang,
                                                end = 18.dp + pagePadding - capsuleOverhang,
                                                top = barTopGap,
                                                bottom = barBottomGap,
                                            ),
                                    ) {
                                        PlayerBar(compact = compact)
                                    }
                                }
                            }
                        }
                    }
                    // 坞的对齐基准是“内容区中心”（不含底部播放条），和旧版一致；
                    // 切到/切离舞台页时用 spring 平滑滑过去，而不是瞬移。                    val dockLift by androidx.compose.animation.core.animateDpAsState(
                        targetValue = if (app.page !is Page.Stage) 53.dp else 0.dp,
                        animationSpec = androidx.compose.animation.core.spring(
                            dampingRatio = 0.85f,
                            stiffness = 380f,
                        ),
                        label = "dockLift",
                    )
                    Dock(
                        Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 16.dp)
                            .offset(y = -dockLift),
                    )

                    // 队列面板自己处理遮罩淡入淡出和面板左右滑动，这里保持常驻（关闭时无内容、不拦点击）。
                    QueueDrawer()
                    if (app.loginOpen) {
                        LoginOverlay()
                    }
                    ToastHost(Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp))
                    ResizeHandles(window)

                    // 首帧后跑一小段不可见的动画：让 Compose 动画和 Skia 绘制路径先完成 JIT，
                    // 免得用户第一次悬停 / 切页时才卡一下（本机实测能消掉首交互的顿挫）。
                    val warm = remember { androidx.compose.animation.core.Animatable(0f) }
                    LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(120)
                        warm.animateTo(
                            1f,
                            androidx.compose.animation.core.tween(
                                durationMillis = 600,
                                easing = androidx.compose.animation.core.LinearEasing,
                            ),
                        )
                        Startup.mark("warmup-done")
                    }
                    Box(
                        Modifier
                            .size(2.dp)
                            .offset(x = (warm.value * 24).dp)
                            .alpha(0.01f)
                            .background(Color.White),
                    )
                }
            }
        }
    }
}

@Composable
private fun TitleBar(
    window: ComposeWindow,
    windowState: WindowState,
    onMinimize: () -> Unit,
    onExit: () -> Unit,
    sidebarWidth: androidx.compose.ui.unit.Dp,
) {
    var maximized by remember { mutableStateOf(false) }
    val screenBounds = window.graphicsConfiguration.bounds
    var dragStartWindow by remember { mutableStateOf(Point(0, 0)) }
    var dragStartMouse by remember { mutableStateOf(Point(0, 0)) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(AppColors.panelFill),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val brandIcon = remember {
            runCatching {
                Thread.currentThread().contextClassLoader
                    ?.getResourceAsStream("icon.png")
                    ?.use { javax.imageio.ImageIO.read(it) }
                    ?.toComposeImageBitmap()
            }.getOrNull()
        }
        Row(
            Modifier.widthIn(min = sidebarWidth).padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (brandIcon != null) {
                Image(
                    bitmap = brandIcon,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(AppColors.accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MusicNote, null, tint = Color(0xFF1A0710), modifier = Modifier.size(15.dp))
                }
            }
            Spacer(Modifier.width(9.dp))
            Text("同聆屿", color = AppColors.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(7.dp))
            Text("RESONANT FENNEC", color = AppColors.textFaint, fontSize = 8.sp, letterSpacing = 1.sp)
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = {
                            dragStartWindow = window.location
                            dragStartMouse = MouseInfo.getPointerInfo()?.location ?: window.location
                        },
                    ) { change, _ ->
                        change.consume()
                        if (!maximized) {
                            // 用屏幕绝对鼠标位置，窗口位置和 MouseInfo 是同一套 AWT 坐标，天然 1:1。
                            val mouse = MouseInfo.getPointerInfo()?.location ?: return@detectDragGestures
                            val minX = screenBounds.x - window.width + 120
                            val maxX = screenBounds.x + screenBounds.width - 120
                            val minY = screenBounds.y
                            val maxY = screenBounds.y + screenBounds.height - 80
                            val nx = (dragStartWindow.x + mouse.x - dragStartMouse.x).coerceIn(minX, maxX)
                            val ny = (dragStartWindow.y + mouse.y - dragStartMouse.y).coerceIn(minY, maxY)
                            window.setLocation(nx, ny)
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            maximized = !maximized
                            window.extendedState = if (maximized) Frame.MAXIMIZED_BOTH else Frame.NORMAL
                        },
                    )
                },
        )

        // 三个窗口按钮贴住窗口右边：悬停底色由窗口圆角裁切，和系统标题栏一致（图四的效果）。
        Row(verticalAlignment = Alignment.CenterVertically) {
            WindowButton(Icons.Rounded.Remove, "最小化") { onMinimize() }
            WindowButton(if (maximized) Icons.Rounded.CropSquare else Icons.Rounded.CropSquare, "最大化") {
                maximized = !maximized
                window.extendedState = if (maximized) Frame.MAXIMIZED_BOTH else Frame.NORMAL
            }
            WindowButton(Icons.Rounded.Close, "关闭", danger = true) { onExit() }
        }
    }
}

@Composable
private fun WindowButton(icon: ImageVector, description: String, danger: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .size(width = 42.dp, height = 44.dp)
            .background(
                when {
                    danger && hovered -> Color(0xFFE81123)
                    // 和坞里按钮的悬停保持一致：浅色主题下白色叠加是看不见的，用主题的 hover 色。
                    hovered -> AppColors.hover
                    else -> Color.Transparent
                },
            )
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            description,
            tint = if (danger && hovered) Color.White else AppColors.textDim,
            modifier = Modifier.size(15.dp),
        )
    }
}

/** 无边框窗口的拖拽缩放热区（右、下、左与右下角）。 */
@Composable
private fun BoxScope.ResizeHandles(window: ComposeWindow) {
    val scale = window.graphicsConfiguration.defaultTransform.scaleX.coerceAtLeast(1.0)

    fun applyResize(dx: Float, dy: Float, left: Boolean, top: Boolean) {
        val dw = (dx / scale).toInt()
        val dh = (dy / scale).toInt()
        var x = window.x
        var y = window.y
        var w = window.width
        var h = window.height
        if (left) {
            x += dw
            w -= dw
        } else {
            w += dw
        }
        if (top) {
            y += dh
            h -= dh
        } else {
            h += dh
        }
        if (w >= 700 && h >= 440) window.setBounds(x, y, w, h)
    }

    val rightCursor = Modifier.pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
    val bottomCursor = Modifier.pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.S_RESIZE_CURSOR)))
    val cornerCursor = Modifier.pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR)))

    Box(
        Modifier
            .align(Alignment.CenterEnd)
            .width(7.dp)
            .fillMaxHeight()
            .then(rightCursor)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    applyResize(drag.x, drag.y, left = false, top = false)
                }
            },
    )
    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .height(7.dp)
            .fillMaxWidth()
            .then(bottomCursor)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    applyResize(drag.x, drag.y, left = false, top = false)
                }
            },
    )
    Box(
        Modifier
            .align(Alignment.BottomEnd)
            .size(16.dp)
            .then(cornerCursor)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    applyResize(drag.x, drag.y, left = false, top = false)
                }
            },
    )
    Box(
        Modifier
            .align(Alignment.CenterStart)
            .width(6.dp)
            .fillMaxHeight()
            .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.W_RESIZE_CURSOR)))
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    applyResize(drag.x, drag.y, left = true, top = false)
                }
            },
    )
}

@Composable
private fun PageHost(page: Page) {
    when (page) {
        is Page.Stage -> StagePage()
        is Page.Home -> HomePage()
        is Page.Search -> SearchPage()
        is Page.Party -> PartyPage()
        is Page.Settings -> SettingsPage()
        is Page.PlaylistDetail -> PlaylistPage(page.playlist)
    }
}

private fun pageOrder(page: Page): Int = when (page) {
    is Page.Stage -> 0
    is Page.Home -> 1
    is Page.Search -> 2
    is Page.Party -> 3
    is Page.Settings -> 4
    is Page.PlaylistDetail -> 5
}

