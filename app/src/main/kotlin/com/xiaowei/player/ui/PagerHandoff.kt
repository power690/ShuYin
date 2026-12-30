package com.xiaowei.player.ui

import android.os.SystemClock
import android.view.ViewConfiguration
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round

val LocalMainPagerState = compositionLocalOf<PagerState?> { null }

@Composable
fun Modifier.pagerHandoff(innerCanScroll: (Float) -> Boolean): Modifier {
    val outer = LocalMainPagerState.current ?: return this
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val minFling = ViewConfiguration.get(LocalContext.current).scaledMinimumFlingVelocity
    val canScroll by rememberUpdatedState(innerCanScroll)
    val connection = remember(outer, rtl, minFling) {
        object : NestedScrollConnection {
            private var gestureStartedAtEnd = false
            private var lastDeltaTime = 0L

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.x == 0f) return Offset.Zero
                val now = SystemClock.uptimeMillis()
                if (now - lastDeltaTime > 150L) gestureStartedAtEnd = !canScroll(available.x)
                lastDeltaTime = now
                if (!gestureStartedAtEnd) return Offset.Zero
                val consumed = if (rtl) outer.dispatchRawDelta(available.x) else -outer.dispatchRawDelta(-available.x)
                return Offset(consumed, 0f)
            }

            override suspend fun onPreFling(available: Velocity): Velocity = finishHandoff(available)

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = finishHandoff(available)

            private suspend fun finishHandoff(available: Velocity): Velocity {
                val allowed = gestureStartedAtEnd
                gestureStartedAtEnd = false
                if (!allowed) return Velocity.Zero
                if (outer.isScrollInProgress) return available
                val velocity = if (rtl) available.x else -available.x
                val position = outer.currentPage + outer.currentPageOffsetFraction
                val target = when {
                    abs(velocity) < minFling -> round(position).toInt()
                    velocity > 0f -> floor(position).toInt() + 1
                    else -> ceil(position).toInt() - 1
                }.coerceIn(0, outer.pageCount - 1)
                outer.animateScrollToPage(target)
                return available
            }
        }
    }
    return this.nestedScroll(connection)
}
