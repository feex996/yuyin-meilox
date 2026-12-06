package com.ljyh.mei.ui.screen.main.recommend

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.kyant.capsule.ContinuousRoundedRectangle
import com.ljyh.mei.constants.YuyinRecommendCoverTintKey
import com.ljyh.mei.ui.component.player.rememberYuyinCoverSeed
import com.ljyh.mei.utils.color.ColorExtractionUtils
import com.ljyh.mei.utils.rememberPreference
import com.ljyh.mei.R
import com.ljyh.mei.data.model.MediaMetadata
import com.ljyh.mei.data.model.mediaId
import com.ljyh.mei.data.model.toMediaItem
import com.ljyh.mei.data.model.toMediaMetadata
import com.ljyh.mei.data.network.Resource
import com.ljyh.mei.extensions.mediaItems
import com.ljyh.mei.extensions.togglePlayPause
import com.ljyh.mei.playback.PlayerConnection
import com.ljyh.mei.playback.queue.ListQueue
import com.ljyh.mei.source.api.Track
import com.ljyh.mei.ui.component.player.PlayerViewModel
import com.ljyh.mei.ui.local.LocalNavController
import com.ljyh.mei.ui.local.LocalOpenFullPlayer
import com.ljyh.mei.ui.local.LocalPageAppearance
import com.ljyh.mei.ui.local.LocalPlayerAwareWindowInsets
import com.ljyh.mei.ui.local.LocalPlayerConnection
import com.ljyh.mei.ui.local.LocalYuyinNavigation
import com.ljyh.mei.ui.navigation.MeiloXImmersivePageHeader
import com.ljyh.mei.ui.screen.Index
import com.ljyh.mei.ui.screen.Screen
import com.ljyh.mei.ui.screen.source.SourceContentViewModel
import com.ljyh.mei.ui.screen.source.SourceTrackActions
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.icons.SfSymbol
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.media3.common.Player
import com.ljyh.mei.ui.component.utils.LifecycleStartedEffect
import com.ljyh.mei.ui.component.utils.rememberLifecycleStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private val RecommendBaseColor = Color(0xFF111114)

/**
 * 余音「推荐」：仿汽水音乐的全屏单曲推荐流。每页一首歌，上滑下一首、下滑上一首，停稳即播放；
 * 点封面打开现有全屏播放界面。播放走现有 PlayerConnection/ListQueue，不另写播放器。
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun RecommendFeedScreen(viewModel: RecommendFeedViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val player = LocalPlayerConnection.current
    val nav = LocalNavController.current
    val isCurrent = nav.currentRoute == Screen.Recommend.route
    val lifecycleStarted by rememberLifecycleStarted()
    val pageActive = isCurrent && lifecycleStarted
    var showRecent by rememberSaveable(state.providerId, state.batch) { mutableStateOf(false) }
    var connectionTimedOut by remember(player, state.tracks.isNotEmpty()) { mutableStateOf(false) }
    LifecycleStartedEffect(player, state.tracks.isNotEmpty(), isCurrent) {
        if (player == null && state.tracks.isNotEmpty() && isCurrent) {
            delay(8_000)
            connectionTimedOut = true
        }
    }
    val contentState = recommendContentState(
        hasTracks = state.tracks.isNotEmpty(),
        loading = state.loading,
        failed = state.failed,
        playerReady = player != null,
        connectionTimedOut = connectionTimedOut,
    )
    val setPageAppearance = LocalPageAppearance.current
    val appearanceOwner = remember { Any() }
    DisposableEffect(setPageAppearance, appearanceOwner) {
        setPageAppearance(Screen.Recommend.route, appearanceOwner, true)
        onDispose { setPageAppearance(Screen.Recommend.route, appearanceOwner, null) }
    }
    CompositionLocalProvider(
        LocalGlassColors provides defaultGlassColors(true),
        LocalContentColor provides Color.White,
    ) {
        MeiloXImmersivePageHeader()
        val drawerState = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        val navigation = LocalYuyinNavigation.current
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val drawerOpening = drawerState.isOpen || drawerState.targetValue == DrawerValue.Open
        // 系统返回键：抽屉打开时先关抽屉。
        BackHandler(enabled = isCurrent && drawerOpening) {
            scope.launch { drawerState.close() }
        }
        // 离开推荐页（切到其他页面/搜索）时抽屉直接收起，回来时不会还开着。
        LaunchedEffect(isCurrent) {
            if (!isCurrent && drawerState.currentValue != DrawerValue.Closed) drawerState.snapTo(DrawerValue.Closed)
        }
        val openDrawer: () -> Unit = { scope.launch { drawerState.open() } }
        val closeThen: (() -> Unit) -> Unit = { action ->
            scope.launch {
                drawerState.close()
                action()
            }
        }
        ModalNavigationDrawer(
            drawerState = drawerState,
            // 关闭状态下不开整屏横滑（避免和竖向翻页、横向手势冲突），只由左边缘右滑或菜单按钮打开；打开后可横滑关闭。
            gesturesEnabled = drawerState.isOpen,
            scrimColor = Color.Black.copy(alpha = 0.45f),
            drawerContent = {
                RecommendDrawerSheet(
                    onRecommend = { scope.launch { drawerState.close() } },
                    onTab = { index -> closeThen { navigation?.openTab?.invoke(index) } },
                    onSearch = { closeThen { navigation?.openSearch?.invoke() } },
                    onShuffle = { closeThen { viewModel.shuffleNew() } },
                )
            },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(RecommendBaseColor)
                    .leftEdgeSwipeToOpen(enabled = isCurrent && !drawerOpening, rtl = rtl, onOpen = openDrawer),
            ) {
                when (contentState) {
                    RecommendContentState.Feed -> key(state.providerId, state.batch) {
                        RecommendPager(state, requireNotNull(player), viewModel, pageActive && !showRecent)
                    }
                    else -> RecommendStatus(
                        state = contentState,
                        onRetry = viewModel::retry,
                        onSettings = { navigation?.openTab?.invoke(Index.Settings) },
                        onExplore = { navigation?.openTab?.invoke(Index.FindMusic) },
                        onSearch = { navigation?.openSearch?.invoke() },
                    )
                }
                if (isCurrent && !drawerOpening) {
                    // 左边缘让出系统返回手势的一段（Android 每侧最多 200dp），保证右滑能打开抽屉。
                    Box(
                        Modifier
                            .align(Alignment.CenterStart)
                            .width(EdgeSwipeWidth)
                            .height(200.dp)
                            .systemGestureExclusion(),
                    )
                }
                RecommendTopBar(
                    personalized = state.personalized,
                    recentCount = state.recentFavorites.size,
                    shuffleEnabled = !state.loading,
                    onMenu = openDrawer,
                    onRecent = { showRecent = true },
                    onShuffle = viewModel::shuffleNew,
                    onSearch = { navigation?.openSearch?.invoke() },
                )
            }
        }
        if (showRecent && state.recentFavorites.isNotEmpty()) {
            val openFullPlayer = LocalOpenFullPlayer.current
            val recentTitle = stringResource(R.string.yuyin_recommend_recent)
            val recent = remember(state.recentFavorites) { state.recentFavorites.map { it.toMediaMetadata() } }
            RecentFavoritesSheet(
                tracks = recent,
                playerReady = player != null,
                onDismiss = { showRecent = false },
                onSelect = { index ->
                    player?.let { connection ->
                        showRecent = false
                        connection.playQueue(
                            ListQueue(
                                "recommend-recent:${state.providerId}", recentTitle,
                                recent.map { it.mediaId to it.toMediaItem() }, startIndex = index,
                            ),
                            shuffle = false,
                        )
                        scope.launch {
                            withTimeoutOrNull(1_500) {
                                connection.mediaMetadata.first { it?.mediaId == recent[index].mediaId }
                            }
                            if (nav.currentRoute == Screen.Recommend.route) openFullPlayer()
                        }
                    }
                },
            )
        }
    }
}

private val EdgeSwipeWidth = 28.dp

/**
 * 只认从左边缘开始、明显向右的拖动：在 Initial 阶段观察，判定为右滑才消费并打开抽屉；
 * 竖向拖动不消费，交给竖向翻页处理。
 */
private fun Modifier.leftEdgeSwipeToOpen(enabled: Boolean, rtl: Boolean, onOpen: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(rtl) {
        val edge = EdgeSwipeWidth.toPx()
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val fromStart = if (rtl) size.width - down.position.x else down.position.x
            if (fromStart > edge) return@awaitEachGesture
            var dx = 0f
            var dy = 0f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                if (!change.pressed) return@awaitEachGesture
                val delta = change.positionChange()
                dx += if (rtl) -delta.x else delta.x
                dy += delta.y
                if (abs(dy) > slop && abs(dy) >= abs(dx)) return@awaitEachGesture
                if (dx > slop && dx > abs(dy) * 1.5f) {
                    change.consume()
                    onOpen()
                    // 吞掉这次手势剩余的移动，避免页面跟着动。
                    while (true) {
                        val rest = awaitPointerEvent(PointerEventPass.Initial)
                        val c = rest.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        c.consume()
                        if (!c.pressed) return@awaitEachGesture
                    }
                }
            }
        }
    }

@Composable
private fun RecommendTopBar(
    personalized: Boolean,
    recentCount: Int,
    shuffleEnabled: Boolean,
    onMenu: () -> Unit,
    onRecent: () -> Unit,
    onShuffle: () -> Unit,
    onSearch: () -> Unit,
) {
    val recentDescription = stringResource(R.string.yuyin_recommend_recent_description, recentCount)
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        RoundButton(
            size = 48.dp,
            background = Color.Black.copy(alpha = 0.22f),
            description = stringResource(R.string.recommend_open_menu),
            onClick = onMenu,
        ) {
            SfIcon("line.3.horizontal", contentDescription = null, size = 18.dp, tint = Color.White.copy(alpha = 0.92f))
        }
        Column(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                .then(
                    if (recentCount > 0) Modifier.clickable(role = Role.Button, onClick = onRecent)
                        .semantics(mergeDescendants = true) { contentDescription = recentDescription }
                    else Modifier,
                )
                .padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                stringResource(R.string.recommend_queue_title),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(
                    when {
                        recentCount > 0 -> R.string.yuyin_recommend_recent_entry
                        personalized -> R.string.yuyin_recommend_personal_subtitle
                        else -> R.string.yuyin_recommend_subtitle
                    },
                ),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = Color.White.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        RoundButton(
            size = 48.dp,
            background = Color.Black.copy(alpha = 0.22f),
            description = stringResource(R.string.recommend_shuffle),
            enabled = shuffleEnabled,
            onClick = onShuffle,
        ) {
            SfIcon("shuffle", contentDescription = null, size = 18.dp, tint = Color.White.copy(alpha = if (shuffleEnabled) 0.92f else 0.4f))
        }
        RoundButton(
            size = 48.dp,
            background = Color.Black.copy(alpha = 0.22f),
            description = stringResource(R.string.recommend_search),
            onClick = onSearch,
        ) {
            SfIcon(SfSymbol.Search, contentDescription = null, size = 18.dp, tint = Color.White.copy(alpha = 0.92f))
        }
    }
}

/** 侧边抽屉：深色半透明，不做实时模糊，保证流畅。 */
@Composable
private fun RecommendDrawerSheet(
    onRecommend: () -> Unit,
    onTab: (Index) -> Unit,
    onSearch: () -> Unit,
    onShuffle: () -> Unit,
) {
    val itemColors = NavigationDrawerItemDefaults.colors(
        selectedContainerColor = Color.White.copy(alpha = 0.14f),
        unselectedContainerColor = Color.Transparent,
        selectedTextColor = Color.White,
        unselectedTextColor = Color.White.copy(alpha = 0.78f),
        selectedIconColor = Color.White,
        unselectedIconColor = Color.White.copy(alpha = 0.78f),
    )
    ModalDrawerSheet(
        modifier = Modifier.width(280.dp),
        drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
        drawerContainerColor = Color(0xFF17171C).copy(alpha = 0.94f),
        drawerContentColor = Color.White,
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.app_name),
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(16.dp))
            DrawerEntries.forEach { index ->
                val selected = index == Index.Recommend
                NavigationDrawerItem(
                    label = { Text(stringResource(index.labelRes), fontSize = 16.sp) },
                    icon = {
                        SfIcon(
                            index.symbol,
                            contentDescription = null,
                            size = 20.dp,
                            tint = if (selected) Color.White else Color.White.copy(alpha = 0.78f),
                        )
                    },
                    selected = selected,
                    onClick = { if (selected) onRecommend() else onTab(index) },
                    colors = itemColors,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.app_tab_search), fontSize = 16.sp) },
                icon = {
                    SfIcon(SfSymbol.Search, contentDescription = null, size = 20.dp, tint = Color.White.copy(alpha = 0.78f))
                },
                selected = false,
                onClick = onSearch,
                colors = itemColors,
                modifier = Modifier.padding(vertical = 2.dp),
            )
            NavigationDrawerItem(
                label = { Text(stringResource(R.string.recommend_shuffle), fontSize = 16.sp) },
                icon = {
                    SfIcon("shuffle", contentDescription = null, size = 20.dp, tint = Color.White.copy(alpha = 0.78f))
                },
                selected = false,
                onClick = onShuffle,
                colors = itemColors,
                modifier = Modifier.padding(vertical = 2.dp),
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}

private val DrawerEntries = listOf(Index.Recommend, Index.FindMusic, Index.Library, Index.Settings)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun RecommendPager(
    state: RecommendFeedState,
    player: PlayerConnection,
    viewModel: RecommendFeedViewModel,
    isCurrent: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openFullPlayer = LocalOpenFullPlayer.current
    val queueTitle = stringResource(R.string.recommend_queue_title)
    val addedMessage = stringResource(R.string.recommend_added_to_queue)
    val bottomPadding = LocalPlayerAwareWindowInsets.current.asPaddingValues().calculateBottomPadding()
    val tracks = state.tracks
    val metadata = remember(tracks) { tracks.map { it.toMediaMetadata() } }
    val currentMetadata = rememberUpdatedState(metadata)
    val pagerState = rememberPagerState(pageCount = { currentMetadata.value.size })
    val queueId = "recommend-feed:${state.providerId}:${state.batch}"
    val submittedIds = remember(player, queueId) { mutableStateOf<List<String>>(emptyList()) }
    val queueWindows by player.queueWindows.collectAsStateWithLifecycle()
    LaunchedEffect(metadata, queueWindows, isCurrent) {
        if (!isCurrent || player.queueTitle.value != queueTitle) return@LaunchedEffect
        val start = recommendQueueAppendStart(
            submittedIds.value,
            player.player.mediaItems.map { it.mediaId },
            metadata.map { it.mediaId },
        ) ?: return@LaunchedEffect
        submittedIds.value = metadata.map { it.mediaId }
        player.addToQueue(metadata.drop(start).map { it.toMediaItem() })
    }

    // 当前推荐队列里已有这首就直接跳过去，否则用已加载的整串歌曲重建队列（顺序播放，便于自动跟随翻页）。
    val playAt: (Int) -> Unit = remember(player, queueTitle, queueId) {
        { page ->
            val list = currentMetadata.value
            val target = list.getOrNull(page)
            if (target != null) {
                val index = if (player.queueTitle.value == queueTitle) {
                    player.player.mediaItems.indexOfFirst { it.mediaId == target.mediaId }
                } else -1
                if (index >= 0) {
                    player.player.seekTo(index, 0L)
                    player.player.playWhenReady = true
                } else {
                    submittedIds.value = list.map { it.mediaId }
                    player.playQueue(
                        ListQueue(queueId, queueTitle, list.map { it.mediaId to it.toMediaItem() }, startIndex = page),
                        shuffle = false,
                    )
                }
            }
        }
    }

    // 接近末尾时加载更多。
    LifecycleStartedEffect(pagerState, viewModel, isCurrent) {
        if (!isCurrent) return@LifecycleStartedEffect
        snapshotFlow { pagerState.currentPage to pagerState.pageCount }.collect { (page, count) ->
            if (count > 0 && page >= count - 3) viewModel.loadMore()
        }
    }

    // 进入页面 / 翻页停稳后自动播放当前页。进入时若正在播放别的歌曲则不打断，点播放键再切。
    LifecycleStartedEffect(isCurrent, player, playAt) {
        if (!isCurrent) return@LifecycleStartedEffect
        player.service.awaitPlaybackRestore()
        var entering = true
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val list = currentMetadata.value
            val target = list.getOrNull(page) ?: return@collect
            val playingId = player.player.currentMediaItem?.mediaId
            val wasEntering = entering
            entering = false
            if (playingId == target.mediaId) return@collect
            if (wasEntering) {
                val ownIndex = if (player.queueTitle.value == queueTitle) list.indexOfFirst { it.mediaId == playingId } else -1
                if (ownIndex >= 0) {
                    pagerState.scrollToPage(ownIndex)
                    return@collect
                }
                // 「换一批」后，正在播的是旧一批推荐时直接切到新一批第一首；正在播别的歌单则仍不打断。
                if (state.forcePlay && player.queueTitle.value == queueTitle) {
                    playAt(page)
                    return@collect
                }
                if (player.player.playWhenReady && player.player.mediaItemCount > 0) return@collect
            }
            playAt(page)
        }
    }

    // 一首播完自动进入下一首时，页面跟着翻到下一页。
    LifecycleStartedEffect(player, pagerState, isCurrent) {
        if (!isCurrent) return@LifecycleStartedEffect
        var previousId: String? = null
        player.mediaMetadata.collect { current ->
            val id = current?.mediaId
            val list = currentMetadata.value
            val settled = pagerState.settledPage
            if (id != null && previousId != null && previousId == list.getOrNull(settled)?.mediaId &&
                player.queueTitle.value == queueTitle && list.getOrNull(settled + 1)?.mediaId == id &&
                !pagerState.isScrollInProgress
            ) {
                pagerState.animateScrollToPage(settled + 1)
            }
            previousId = id
        }
    }

    val isPlaying by player.isPlaying.collectAsStateWithLifecycle()
    val playingMetadata by player.mediaMetadata.collectAsStateWithLifecycle()
    val playbackState by player.playbackState.collectAsStateWithLifecycle()
    val playbackError by player.error.collectAsStateWithLifecycle()
    val currentActive = rememberUpdatedState(isCurrent)
    val nextLabel = stringResource(R.string.widget_next)
    val previousLabel = stringResource(R.string.widget_previous)
    val defaultReason = if (state.personalized && state.profileTrackCount > 0) {
        stringResource(R.string.yuyin_recommend_profile, state.profileTrackCount)
    } else stringResource(R.string.yuyin_recommend_reason)
    val playerViewModel: PlayerViewModel = hiltViewModel(key = "recommend-feed-like")
    val like by playerViewModel.like.collectAsStateWithLifecycle()
    val canLike by playerViewModel.canLike.collectAsStateWithLifecycle()
    val settledPage = pagerState.settledPage
    val settledItem = metadata.getOrNull(settledPage)
    LaunchedEffect(settledItem, isCurrent) {
        if (settledItem != null && isCurrent) {
            playerViewModel.mediaMetadata = settledItem
            playerViewModel.getLike(settledItem)
        }
    }
    val actions: SourceContentViewModel = hiltViewModel(key = "recommend-track-actions")
    var selection by remember { mutableStateOf<Pair<Track, Rect>?>(null) }
    // 余音：封面取色（Spotify「颜色即情绪」/ QQ 音乐魔法色）。只在翻页停稳后取一次色，静态渐变，不逐帧渲染。
    val coverTintEnabled by rememberPreference(YuyinRecommendCoverTintKey, true)
    val coverSeed = rememberYuyinCoverSeed(settledItem?.coverUrl, coverTintEnabled, "recommend-cover-tint")
    val accent = remember(coverSeed) { coverSeed?.let { ColorExtractionUtils.themeAccentColor(it, isDark = true) } }

    Box(Modifier.fillMaxSize()) {
        RecommendBackdrop(settledItem?.coverUrl.orEmpty(), coverSeed, coverTintEnabled)
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize().semantics {
                customActions = buildList {
                    if (pagerState.settledPage > 0) add(CustomAccessibilityAction(previousLabel) {
                        scope.launch { pagerState.animateScrollToPage(pagerState.settledPage - 1) }
                        true
                    })
                    if (pagerState.settledPage < pagerState.pageCount - 1) add(CustomAccessibilityAction(nextLabel) {
                        scope.launch { pagerState.animateScrollToPage(pagerState.settledPage + 1) }
                        true
                    })
                }
            },
            beyondViewportPageCount = 1,
            key = { index -> currentMetadata.value.getOrNull(index)?.mediaId ?: "page-$index" },
        ) { page ->
            val item = metadata.getOrNull(page)
            if (item != null) {
                val active = page == settledPage
                val ownsPlayback = playingMetadata?.mediaId == item.mediaId
                RecommendPage(
                    item = item,
                    playing = ownsPlayback && isPlaying,
                    buffering = ownsPlayback && isPlaying && playbackState == Player.STATE_BUFFERING,
                    playbackFailed = ownsPlayback && playbackError != null,
                    reason = state.reasons[tracks[page].ref] ?: defaultReason,
                    page = page,
                    count = tracks.size,
                    tailState = recommendTailState(page, tracks.size, state.loadingMore, state.failed, state.exhausted),
                    onDiscoverMore = { if (state.exhausted) viewModel.shuffleNew() else viewModel.loadMore() },
                    liked = active && (like as? Resource.Success)?.data == true,
                    canLike = active && canLike,
                    bottomPadding = bottomPadding,
                    onCover = {
                        if (player.player.currentMediaItem?.mediaId == item.mediaId) openFullPlayer()
                        else scope.launch {
                            playAt(page)
                            withTimeoutOrNull(1_500) {
                                player.mediaMetadata.first { it?.mediaId == item.mediaId }
                            }
                            if (currentActive.value && pagerState.settledPage == page) openFullPlayer()
                        }
                    },
                    onPlayPause = {
                        if (player.player.currentMediaItem?.mediaId == item.mediaId) {
                            if (playbackError != null) {
                                player.player.prepare()
                                player.player.playWhenReady = true
                            } else player.player.togglePlayPause()
                        } else playAt(page)
                    },
                    onLike = { if (active) playerViewModel.like(item) },
                    onAddToQueue = {
                        player.addToQueue(item.toMediaItem())
                        Toast.makeText(context, addedMessage, Toast.LENGTH_SHORT).show()
                    },
                    onMore = { bounds -> tracks.getOrNull(page)?.let { selection = it to bounds } },
                    progressPlayer = if (isCurrent && active && ownsPlayback) player else null,
                    accent = accent,
                )
            }
        }
        SourceTrackActions(selection, { selection = null }, actions)
    }
}

private class BoundsHolder { var rect: Rect = Rect.Zero }

@Composable
private fun RecommendPage(
    item: MediaMetadata,
    playing: Boolean,
    buffering: Boolean,
    playbackFailed: Boolean,
    reason: String,
    page: Int,
    count: Int,
    tailState: RecommendTailState,
    onDiscoverMore: () -> Unit,
    liked: Boolean,
    canLike: Boolean,
    bottomPadding: Dp,
    onCover: () -> Unit,
    onPlayPause: () -> Unit,
    onLike: () -> Unit,
    onAddToQueue: () -> Unit,
    onMore: (Rect) -> Unit,
    progressPlayer: PlayerConnection?,
    accent: Color?,
) {
    val moreBounds = remember { BoundsHolder() }
    val artists = remember(item) { item.artists.joinToString(" / ") { it.name } }
    val likeState = stringResource(if (liked) R.string.yuyin_recommend_liked else R.string.yuyin_recommend_not_liked)
    val coverDescription = stringResource(R.string.yuyin_recommend_cover_action, item.title)
    val preparingDescription = stringResource(R.string.yuyin_recommend_playback_loading)
    val fontScale = LocalDensity.current.fontScale
    val artwork: @Composable (Modifier) -> Unit = { modifier ->
        val interaction = remember { MutableInteractionSource() }
        val shape = ContinuousRoundedRectangle(18.dp)
        RecommendArtwork(
            url = item.coverUrl,
            modifier = modifier.pressScale(interaction, 0.97f)
                .shadow(18.dp, shape, clip = false)
                .clip(shape)
                .border(0.5.dp, Color.White.copy(alpha = 0.14f), shape)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onCover)
                .semantics { contentDescription = coverDescription },
        )
    }
    val information: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SfIcon("sparkles", contentDescription = null, size = 12.dp, tint = Color.White.copy(alpha = 0.68f))
            Text(
                reason,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.68f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title.ifBlank { stringResource(R.string.unknown_song) },
            color = Color.White,
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp, lineHeight = 30.sp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = artists.ifBlank { stringResource(R.string.unknown_artist) },
            color = Color.White.copy(alpha = 0.68f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (playbackFailed) {
            Text(
                stringResource(R.string.yuyin_recommend_playback_failed),
                color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = onPlayPause)
                    .padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else Spacer(Modifier.height(18.dp))
        if (progressPlayer != null) {
            RecommendProgress(progressPlayer, item.mediaId, accent ?: Color.White.copy(alpha = 0.9f))
        } else {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.15f), CircleShape))
        }
        Spacer(Modifier.height(16.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 272.dp
            val likeButton: @Composable () -> Unit = {
                RoundButton(
                    size = 48.dp,
                    background = Color.White.copy(alpha = 0.10f),
                    description = stringResource(if (liked) R.string.widget_remove_favorite else R.string.widget_add_favorite),
                    enabled = canLike,
                    onClick = onLike,
                    modifier = Modifier.semantics { stateDescription = likeState },
                ) {
                    SfIcon(
                        if (liked) "heart.fill" else "heart", contentDescription = null, size = 20.dp,
                        tint = if (liked) Color(0xFFFF4D6D) else Color.White.copy(alpha = if (canLike) 0.9f else 0.4f),
                    )
                }
            }
            val queueButton: @Composable () -> Unit = {
                RoundButton(48.dp, Color.White.copy(alpha = 0.10f), stringResource(R.string.recommend_add_to_queue), onAddToQueue) {
                    SfIcon("text.badge.plus", contentDescription = null, size = 20.dp, tint = Color.White.copy(alpha = 0.9f))
                }
            }
            val fullPlayerButton: @Composable () -> Unit = {
                RoundButton(48.dp, Color.White.copy(alpha = 0.10f), stringResource(R.string.recommend_open_player), onCover) {
                    SfIcon("music.note.list", contentDescription = null, size = 20.dp, tint = Color.White.copy(alpha = 0.9f))
                }
            }
            Column {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    likeButton()
                    if (!narrow) queueButton()
                    RoundButton(
                        size = 64.dp,
                        background = Color.White,
                        description = stringResource(
                            if (playbackFailed) R.string.recommend_retry else if (playing) R.string.recommend_pause else R.string.recommend_play,
                        ),
                        onClick = onPlayPause,
                        modifier = Modifier.semantics { if (buffering) stateDescription = preparingDescription },
                    ) {
                        if (buffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(26.dp), color = RecommendBaseColor, strokeWidth = 2.dp,
                            )
                        } else {
                            SfIcon(
                                if (playing && !playbackFailed) "pause.fill" else "play.fill",
                                contentDescription = null, size = 24.dp, tint = RecommendBaseColor,
                            )
                        }
                    }
                    if (!narrow) fullPlayerButton()
                    RoundButton(
                        size = 48.dp,
                        background = Color.White.copy(alpha = 0.10f),
                        description = stringResource(R.string.recommend_more),
                        onClick = { onMore(moreBounds.rect) },
                        modifier = Modifier.onGloballyPositioned { moreBounds.rect = it.boundsInWindow() },
                    ) {
                        SfIcon("ellipsis", contentDescription = null, size = 20.dp, tint = Color.White.copy(alpha = 0.9f))
                    }
                }
                if (narrow) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        queueButton()
                        fullPlayerButton()
                    }
                }
            }
        }
        RecommendFeedFooter(page, count, tailState, onDiscoverMore)
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().statusBarsPadding()
            .padding(start = 24.dp, end = 24.dp, top = 72.dp, bottom = bottomPadding + 4.dp),
    ) {
        val landscape = maxWidth >= 540.dp && maxWidth > maxHeight
        val compact = maxHeight < 480.dp || fontScale > 1.3f
        val landscapeArtworkSize = minOf(maxWidth * 0.38f, maxHeight).coerceAtLeast(0.dp)
        val compactArtworkSize = minOf(maxWidth * 0.58f, 200.dp)
        if (landscape) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                artwork(Modifier.size(landscapeArtworkSize))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { information() }
            }
        } else if (compact) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                artwork(Modifier.size(compactArtworkSize))
                Spacer(Modifier.height(20.dp))
                Column(Modifier.fillMaxWidth()) { information() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    artwork(Modifier.size(minOf(maxWidth, maxHeight).coerceAtLeast(0.dp)))
                }
                Spacer(Modifier.height(24.dp))
                information()
            }
        }
    }
}

/** The image loader resolves the displayed size; a failed cover keeps the same stable frame. */
@Composable
private fun RecommendArtwork(url: String, modifier: Modifier = Modifier) {
    var hasArtwork by remember(url) { mutableStateOf(false) }
    Box(modifier.background(Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
        if (!hasArtwork) {
            SfIcon(SfSymbol.MusicNote, contentDescription = null, size = 32.dp, tint = Color.White.copy(alpha = 0.32f))
        }
        AsyncImage(
            model = url.takeIf { it.isNotBlank() },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
            onLoading = { hasArtwork = false },
            onSuccess = { hasArtwork = true },
            onError = { hasArtwork = false },
        )
    }
}

@Composable
private fun RecommendFeedFooter(page: Int, count: Int, state: RecommendTailState, onAction: () -> Unit) {
    val actionable = state == RecommendTailState.Retry || state == RecommendTailState.End || state == RecommendTailState.More
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .then(if (actionable) Modifier.clickable(role = Role.Button, onClick = onAction) else Modifier)
            .semantics { if (state != RecommendTailState.Swipe) liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.yuyin_recommend_position, page + 1, count),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.5f),
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        if (state == RecommendTailState.Loading) {
            CircularProgressIndicator(Modifier.size(12.dp), color = Color.White.copy(alpha = 0.65f), strokeWidth = 1.5.dp)
        }
        Text(
            stringResource(
                when (state) {
                    RecommendTailState.Swipe -> R.string.yuyin_recommend_swipe
                    RecommendTailState.Loading -> R.string.yuyin_recommend_more_loading
                    RecommendTailState.Retry -> R.string.yuyin_recommend_more_failed
                    RecommendTailState.End -> R.string.yuyin_recommend_end
                    RecommendTailState.More -> R.string.yuyin_recommend_load_more
                },
            ),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = if (actionable) 0.8f else 0.5f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(3f, fill = false),
        )
    }
}

@Composable
private fun RoundButton(
    size: Dp,
    background: Color,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(size)
            .pressScale(interaction, 0.9f)
            .clip(CircleShape)
            .background(background)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** 余音：按下时轻微缩小（汽水/Spotify 式即时反馈）。缩放只在绘制层读取，不触发重组。 */
@Composable
private fun Modifier.pressScale(interaction: MutableInteractionSource, pressed: Float): Modifier {
    val isPressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) pressed else 1f, tween(if (isPressed) 90 else 160), label = "press-scale")
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Poll only while the visible page is started; position changes are read during drawing. */
@Composable
private fun RecommendProgress(player: PlayerConnection, mediaId: String, fill: Color) {
    val progress = remember(mediaId) { mutableFloatStateOf(0f) }
    LifecycleStartedEffect(player, mediaId) {
        while (isActive) {
            progress.floatValue = recommendProgressFraction(player.player.currentPosition, player.player.duration)
            delay(500)
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.2f))
            .drawBehind {
                drawRect(fill, size = Size(size.width * progress.floatValue, size.height))
            },
    )
}

/**
 * 背景只在翻页停稳后换一次。
 * 余音：封面取色开启时用封面主色生成柔和渐变（顶部封面色 → 底部近黑，封面位置一圈淡淡弥散光），
 * 等待取色时也保持中性渐变，不额外加载全屏模糊封面；仅用户关闭取色时使用模糊背景。
 */
@Composable
private fun RecommendBackdrop(url: String, seed: Color?, coverTint: Boolean) {
    if (coverTint) {
        RecommendColorBackdrop(seed)
        return
    }
    val context = LocalContext.current
    Crossfade(targetState = url, animationSpec = tween(450), label = "recommend-backdrop") { target ->
        if (target.isNotBlank()) {
            val request = remember(target) { ImageRequest.Builder(context).data(target).size(96).build() }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(48.dp),
            )
        } else {
            Box(Modifier.fillMaxSize())
        }
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.5f), Color.Black.copy(alpha = 0.82f)),
            ),
        ),
    )
}

@Composable
private fun RecommendColorBackdrop(seed: Color?) {
    val targetTop = remember(seed) {
        seed?.let { ColorExtractionUtils.detailBackgroundColor(it, isDark = true) } ?: RecommendBaseColor
    }
    val top by animateColorAsState(targetTop, tween(600), label = "recommend-tint-top")
    val glow by animateColorAsState(seed ?: RecommendBaseColor, tween(600), label = "recommend-tint-glow")
    Box(
        Modifier.fillMaxSize().drawWithCache {
            val wash = Brush.verticalGradient(
                0f to top,
                0.55f to lerp(top, RecommendBaseColor, 0.6f),
                1f to RecommendBaseColor,
            )
            val halo = Brush.radialGradient(
                listOf(glow.copy(alpha = 0.26f), glow.copy(alpha = 0f)),
                center = Offset(size.width / 2f, size.height * 0.36f),
                radius = size.width * 0.95f,
            )
            val shade = Brush.verticalGradient(
                listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f), Color.Black.copy(alpha = 0.55f)),
            )
            onDrawBehind {
                drawRect(wash)
                drawRect(halo)
                drawRect(shade)
            }
        },
    )
}

@Composable
private fun RecommendStatus(
    state: RecommendContentState,
    onRetry: () -> Unit,
    onSettings: () -> Unit,
    onExplore: () -> Unit,
    onSearch: () -> Unit,
) {
    val bottom = LocalPlayerAwareWindowInsets.current.asPaddingValues().calculateBottomPadding()
    val loading = state == RecommendContentState.Loading || state == RecommendContentState.Connecting
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(top = 80.dp, bottom = bottom + 16.dp)
            .verticalScroll(rememberScrollState()).padding(horizontal = 32.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(80.dp).background(Color.White.copy(alpha = 0.06f), ContinuousRoundedRectangle(22.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            else SfIcon(
                if (state == RecommendContentState.Failed) "wifi.exclamationmark" else "music.note",
                contentDescription = null, size = 30.dp, tint = Color.White.copy(alpha = 0.7f),
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(
            stringResource(
                when (state) {
                    RecommendContentState.Loading -> R.string.recommend_loading
                    RecommendContentState.Connecting -> R.string.yuyin_recommend_connecting_title
                    RecommendContentState.PlayerUnavailable -> R.string.yuyin_recommend_player_unavailable_title
                    RecommendContentState.Failed -> R.string.yuyin_recommend_failed_title
                    else -> R.string.yuyin_recommend_empty_title
                },
            ),
            style = MaterialTheme.typography.titleLarge, color = Color.White, textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        if (state != RecommendContentState.Loading) {
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(
                    when (state) {
                        RecommendContentState.Connecting -> R.string.yuyin_recommend_connecting_body
                        RecommendContentState.PlayerUnavailable -> R.string.yuyin_recommend_player_unavailable_body
                        RecommendContentState.Failed -> R.string.recommend_failed
                        else -> R.string.yuyin_recommend_empty_body
                    },
                ),
                style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.65f), textAlign = TextAlign.Center,
            )
        }
        if (!loading) {
            Spacer(Modifier.height(24.dp))
            RecommendTextButton(
                text = stringResource(
                    when (state) {
                        RecommendContentState.Failed -> R.string.recommend_retry
                        RecommendContentState.PlayerUnavailable -> R.string.yuyin_recommend_explore
                        else -> R.string.recommend_search
                    },
                ),
                onClick = when (state) {
                    RecommendContentState.Failed -> onRetry
                    RecommendContentState.PlayerUnavailable -> onExplore
                    else -> onSearch
                },
            )
            Spacer(Modifier.height(6.dp))
            RecommendTextButton(stringResource(R.string.yuyin_recommend_source_settings), onSettings, prominent = false)
        }
    }
}

@Composable
private fun RecommendTextButton(text: String, onClick: () -> Unit, prominent: Boolean = true) {
    Box(
        Modifier.heightIn(min = 48.dp).widthIn(min = 144.dp).clip(CircleShape)
            .background(if (prominent) Color.White.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = if (prominent) 1f else 0.65f))
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun RecentFavoritesSheet(
    tracks: List<MediaMetadata>,
    playerReady: Boolean,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF1C1C1E),
        contentColor = Color.White,
    ) {
        Text(
            stringResource(R.string.yuyin_recommend_recent),
            style = MaterialTheme.typography.headlineSmall,
            color = Color.White,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp).semantics { heading() },
        )
        Text(
            stringResource(if (playerReady) R.string.yuyin_recommend_recent_hint else R.string.yuyin_recommend_connecting_body),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.6f),
            modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 16.dp),
        )
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            itemsIndexed(tracks, key = { _, item -> item.mediaId }) { index, item ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = playerReady, role = Role.Button, onClick = { onSelect(index) })
                        .padding(horizontal = 24.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    RecommendArtwork(item.coverUrl, Modifier.size(52.dp).clip(ContinuousRoundedRectangle(8.dp)))
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title.ifBlank { stringResource(R.string.unknown_song) },
                            style = MaterialTheme.typography.bodyMedium, color = Color.White,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            item.artists.joinToString(" / ") { it.name }.ifBlank { stringResource(R.string.unknown_artist) },
                            style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.6f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SfIcon("play.fill", contentDescription = null, size = 14.dp, tint = Color.White.copy(alpha = if (playerReady) 0.7f else 0.3f))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
