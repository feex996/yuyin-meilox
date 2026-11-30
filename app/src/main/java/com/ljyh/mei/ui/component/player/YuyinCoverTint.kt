package com.ljyh.mei.ui.component.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.ljyh.mei.ui.screen.playlist.DetailArtworkViewModel
import kotlinx.coroutines.CancellationException

/**
 * 余音：当前封面的主色（静态取色）。复用 [DetailArtworkViewModel] → ColorRepository 的内存 + 数据库缓存，
 * 同一张封面只解码一次 128px 小图；不做逐帧动画，换歌时由调用方做一次颜色过渡。
 * [enabled] 为 false 或取色失败时返回 null，调用方回退到原来的样式。
 */
@Composable
internal fun rememberYuyinCoverSeed(coverUrl: String?, enabled: Boolean, key: String): Color? {
    val colors: DetailArtworkViewModel = hiltViewModel(key = key)
    val url = coverUrl.orEmpty()
    var seed by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(url, enabled) {
        if (!enabled) {
            seed = null
            return@LaunchedEffect
        }
        if (url.isBlank()) return@LaunchedEffect
        colors.getCachedColor(url)?.takeUnless { it == Color.Black }?.let { seed = it }
        try {
            val extracted = colors.getOrExtractColor(url)
            if (extracted != Color.Black) seed = extracted
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 取色失败时保留上一首的颜色，避免闪回默认背景。
        }
    }
    return seed
}
