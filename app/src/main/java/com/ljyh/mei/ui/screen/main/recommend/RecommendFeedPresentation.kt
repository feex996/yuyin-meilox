package com.ljyh.mei.ui.screen.main.recommend

/** Presentation decisions stay independent of Android and never discard a loaded feed. */
internal enum class RecommendContentState { Feed, Loading, Connecting, PlayerUnavailable, Empty, Failed }

internal fun recommendContentState(
    hasTracks: Boolean,
    loading: Boolean,
    failed: Boolean,
    playerReady: Boolean,
    connectionTimedOut: Boolean,
): RecommendContentState = when {
    hasTracks && playerReady -> RecommendContentState.Feed
    hasTracks && connectionTimedOut -> RecommendContentState.PlayerUnavailable
    hasTracks -> RecommendContentState.Connecting
    loading -> RecommendContentState.Loading
    failed -> RecommendContentState.Failed
    else -> RecommendContentState.Empty
}

internal enum class RecommendTailState { Swipe, Loading, Retry, End, More }

internal fun recommendTailState(
    page: Int,
    count: Int,
    loadingMore: Boolean,
    failed: Boolean,
    exhausted: Boolean,
): RecommendTailState = when {
    count <= 0 || page < count - 1 -> RecommendTailState.Swipe
    loadingMore -> RecommendTailState.Loading
    failed && !exhausted -> RecommendTailState.Retry
    exhausted -> RecommendTailState.End
    else -> RecommendTailState.More
}

internal fun recommendProgressFraction(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0L) 0f else (positionMs.toDouble() / durationMs).coerceIn(0.0, 1.0).toFloat()

/** Append only to the exact queue this feed submitted, never to an edited or external queue. */
internal fun recommendQueueAppendStart(
    submittedIds: List<String>,
    queuedIds: List<String>,
    feedIds: List<String>,
): Int? = submittedIds.size.takeIf { count ->
    count > 0 && queuedIds == submittedIds && feedIds.size > count && feedIds.take(count) == submittedIds
}
