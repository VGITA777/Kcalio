package com.kcalio.app.ui.components

import android.annotation.SuppressLint
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Window-level layout breakpoints resolved directly from [LocalWindowInfo] without introducing a
 * root-level `BoxWithConstraints` (`SubcomposeLayout`) deferral pass.
 */
internal data class WindowBreakpoints(
    val widthDp: Dp,
    val heightDp: Dp,
) {
    val isExpandedTwoPane: Boolean
        get() = widthDp >= 840.dp && heightDp >= 480.dp

    val isLargeWindow: Boolean
        get() = widthDp >= 1200.dp

    val isWideSinglePane: Boolean
        get() = widthDp >= 600.dp

    val useNavigationRail: Boolean
        get() = widthDp >= 600.dp && heightDp >= 480.dp

    val defaultRailExpanded: Boolean
        get() = widthDp >= 1200.dp && heightDp >= 480.dp

    val horizontalMargin: Dp
        get() = if (isWideSinglePane) 24.dp else 16.dp

    fun withContentWidthOffset(railWidthDp: Dp): WindowBreakpoints =
        copy(widthDp = (widthDp - railWidthDp).coerceAtLeast(0.dp))
}

@Composable
internal fun rememberWindowBreakpoints(): WindowBreakpoints {
    val windowSizePx = LocalWindowInfo.current.containerSize
    if (windowSizePx.width > 0 && windowSizePx.height > 0) {
        val density = LocalDensity.current
        return WindowBreakpoints(
            widthDp = with(density) { windowSizePx.width.toDp() },
            heightDp = with(density) { windowSizePx.height.toDp() },
        )
    }
    // Only subscribe to LocalConfiguration when LocalWindowInfo hasn't reported size yet (e.g. previews).
    @SuppressLint("ConfigurationScreenWidthHeight")
    val configuration = LocalConfiguration.current
    @SuppressLint("ConfigurationScreenWidthHeight")
    return WindowBreakpoints(
        widthDp = configuration.screenWidthDp.dp,
        heightDp = configuration.screenHeightDp.dp,
    )
}
