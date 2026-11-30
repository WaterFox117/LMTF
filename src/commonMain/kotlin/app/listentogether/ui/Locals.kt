package app.listentogether.ui

import androidx.compose.ui.graphics.ImageBitmap
import app.listentogether.core.AppState
import app.listentogether.core.platform.ImageLoader
import androidx.compose.runtime.staticCompositionLocalOf

val LocalApp = staticCompositionLocalOf<AppState> { error("AppState not provided") }
val LocalImageLoader = staticCompositionLocalOf<ImageLoader> { error("ImageLoader not provided") }
