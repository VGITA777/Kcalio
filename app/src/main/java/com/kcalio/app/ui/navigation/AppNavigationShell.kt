package com.kcalio.app.ui.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.serialization.NavKeySerializer
import com.kcalio.app.R
import com.kcalio.app.ui.components.FormFactorPreviews
import com.kcalio.app.ui.components.WindowBreakpoints
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

val LocalHasBottomNavigationBar = staticCompositionLocalOf { false }
val LocalBottomNavigationBarHeight = staticCompositionLocalOf { 0.dp }
internal val LocalContentWindowBreakpoints = staticCompositionLocalOf<WindowBreakpoints?> { null }

internal val FloatingNavigationPillHeight = 64.dp
internal val FloatingNavigationPillBottomOffset = 12.dp
internal val FloatingNavigationPillOverlayHeight =
    FloatingNavigationPillHeight + FloatingNavigationPillBottomOffset

private val FLOATING_PILL_MAX_WIDTH = 284.dp
private val FLOATING_PILL_INNER_PADDING = 5.dp
private val FLOATING_PILL_ITEM_MIN_HEIGHT = 54.dp
private val FLOATING_PILL_ELEVATION = 6.dp
private val FLOATING_PILL_EDGE_FADE_ABOVE_NAV_BAR = 44.dp

private val COLLAPSED_RAIL_WIDTH_DP = 96.dp
private val EXPANDED_RAIL_WIDTH_DP = 220.dp
private val RAIL_TOGGLE_MIN_WIDTH_DP = 840.dp

internal fun computeFloatingPillIndicatorLeftPx(
    totalWidthPx: Float,
    itemCount: Int,
    pagePosition: Float,
    layoutDirection: LayoutDirection,
): Float {
    if (totalWidthPx <= 0f || itemCount <= 0) return 0f
    val slotWidth = totalWidthPx / itemCount
    val safePosition = if (pagePosition.isNaN()) 0f else pagePosition
    val clampedPosition = safePosition.coerceIn(0f, (itemCount - 1).toFloat())
    return if (layoutDirection == LayoutDirection.Rtl) {
        totalWidthPx - slotWidth - (clampedPosition * slotWidth)
    } else {
        clampedPosition * slotWidth
    }
}

internal fun resolveNearestDestinationIndex(
    pagePosition: Float,
    itemCount: Int,
): Int {
    if (itemCount <= 0 || pagePosition.isNaN()) return 0
    return pagePosition.roundToInt().coerceIn(0, itemCount - 1)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppNavigationShell(
    isTopLevelRoute: Boolean,
    currentTopLevelRoute: NavKey,
    onSelectTopLevel: (Route) -> Unit,
    modifier: Modifier = Modifier,
    pagerPositionProvider: (() -> Float)? = null,
    content: @Composable () -> Unit,
) {
    val breakpoints = rememberWindowBreakpoints()
    val motionScheme = MaterialTheme.motionScheme
    val destinations = TopLevelDestination.entries
    val selectedRouteIndex = TopLevelDestination.indexOf(currentTopLevelRoute)

    if (!breakpoints.useNavigationRail) {
        val overlayHeight = if (isTopLevelRoute) FloatingNavigationPillOverlayHeight else 0.dp
        val surfaceColor = MaterialTheme.colorScheme.surface
        val navBarBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Box(modifier = modifier.fillMaxSize()) {
            CompositionLocalProvider(
                LocalHasBottomNavigationBar provides isTopLevelRoute,
                LocalBottomNavigationBarHeight provides overlayHeight,
                LocalContentWindowBreakpoints provides breakpoints,
            ) {
                content()
            }

            AnimatedVisibility(
                visible = isTopLevelRoute,
                enter = fadeIn(motionScheme.fastEffectsSpec()),
                exit = fadeOut(motionScheme.fastEffectsSpec()),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(navBarBottomInset + FLOATING_PILL_EDGE_FADE_ABOVE_NAV_BAR)
                        .drawWithCache {
                            val edgeBrush = Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.65f to surfaceColor,
                                1.0f to surfaceColor,
                            )
                            onDrawBehind {
                                drawRect(brush = edgeBrush)
                            }
                        },
                )
            }

            AnimatedVisibility(
                visible = isTopLevelRoute,
                enter = fadeIn(motionScheme.fastEffectsSpec()) +
                    slideInVertically(
                        animationSpec = motionScheme.fastSpatialSpec(),
                        initialOffsetY = { fullHeight -> fullHeight },
                    ),
                exit = fadeOut(motionScheme.fastEffectsSpec()) +
                    slideOutVertically(
                        animationSpec = motionScheme.fastSpatialSpec(),
                        targetOffsetY = { fullHeight -> fullHeight },
                    ),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = FloatingNavigationPillBottomOffset),
            ) {
                FloatingNavigationPill(
                    destinations = destinations,
                    selectedIndex = selectedRouteIndex,
                    pagerPositionProvider = pagerPositionProvider,
                    onSelectTopLevel = onSelectTopLevel,
                )
            }
        }
    } else {
        val railState = rememberWideNavigationRailState(
            initialValue = if (breakpoints.defaultRailExpanded) {
                WideNavigationRailValue.Expanded
            } else {
                WideNavigationRailValue.Collapsed
            },
        )
        var lastDefaultExpanded by rememberSaveable {
            mutableStateOf(breakpoints.defaultRailExpanded)
        }
        LaunchedEffect(breakpoints.defaultRailExpanded) {
            if (breakpoints.defaultRailExpanded != lastDefaultExpanded) {
                lastDefaultExpanded = breakpoints.defaultRailExpanded
                if (breakpoints.defaultRailExpanded) {
                    railState.expand()
                } else {
                    railState.collapse()
                }
            }
        }

        val scope = rememberCoroutineScope()
        val isRailExpanded = railState.targetValue == WideNavigationRailValue.Expanded
        val railWidthDp = if (!isTopLevelRoute) {
            0.dp
        } else if (isRailExpanded) {
            EXPANDED_RAIL_WIDTH_DP
        } else {
            COLLAPSED_RAIL_WIDTH_DP
        }
        val activeRailIndex by remember(pagerPositionProvider, selectedRouteIndex, destinations.size) {
            computedStateOf {
                if (pagerPositionProvider != null) {
                    resolveNearestDestinationIndex(pagerPositionProvider(), destinations.size)
                } else {
                    selectedRouteIndex
                }
            }
        }

        Row(modifier = modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = isTopLevelRoute,
                enter = fadeIn(motionScheme.fastEffectsSpec()) +
                    expandHorizontally(
                        animationSpec = motionScheme.fastSpatialSpec(),
                        expandFrom = Alignment.Start,
                    ),
                exit = fadeOut(motionScheme.fastEffectsSpec()) +
                    shrinkHorizontally(
                        animationSpec = motionScheme.fastSpatialSpec(),
                        shrinkTowards = Alignment.Start,
                    ),
            ) {
                val headerContent: (@Composable () -> Unit)? =
                    if (breakpoints.widthDp >= RAIL_TOGGLE_MIN_WIDTH_DP) {
                        {
                            IconButton(
                                onClick = { scope.launch { railState.toggle() } },
                                shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier.padding(start = 24.dp),
                            ) {
                                Icon(
                                    painter = painterResource(
                                        if (isRailExpanded) {
                                            R.drawable.ic_menu_open
                                        } else {
                                            R.drawable.ic_menu
                                        },
                                    ),
                                    contentDescription = stringResource(
                                        if (isRailExpanded) {
                                            R.string.nav_collapse_rail
                                        } else {
                                            R.string.nav_expand_rail
                                        },
                                    ),
                                )
                            }
                        }
                    } else {
                        null
                    }

                WideNavigationRail(
                    state = railState,
                    colors = WideNavigationRailDefaults.colors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                    header = headerContent,
                ) {
                    destinations.forEachIndexed { index, destination ->
                        val selected = activeRailIndex == index
                        val label = stringResource(destination.labelRes)
                        WideNavigationRailItem(
                            selected = selected,
                            onClick = { onSelectTopLevel(destination.route) },
                            railExpanded = isRailExpanded,
                            icon = {
                                Icon(
                                    painter = painterResource(
                                        if (selected) {
                                            destination.selectedIconRes
                                        } else {
                                            destination.unselectedIconRes
                                        },
                                    ),
                                    contentDescription = null,
                                )
                            },
                            label = {
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                CompositionLocalProvider(
                    LocalHasBottomNavigationBar provides false,
                    LocalBottomNavigationBarHeight provides 0.dp,
                    LocalContentWindowBreakpoints provides breakpoints.withContentWidthOffset(railWidthDp),
                ) {
                    content()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FloatingNavigationPill(
    destinations: List<TopLevelDestination>,
    selectedIndex: Int,
    pagerPositionProvider: (() -> Float)?,
    onSelectTopLevel: (Route) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val motionScheme = MaterialTheme.motionScheme
    val itemCount = destinations.size

    // Fallback spring position for previews or non-pager hosts; read strictly in Draw phase.
    val fallbackPositionState = if (pagerPositionProvider == null) {
        animateFloatAsState(
            targetValue = selectedIndex.toFloat(),
            animationSpec = motionScheme.fastSpatialSpec(),
            label = "floating_nav_pill_position",
        )
    } else {
        null
    }

    val resolvedPositionProvider: () -> Float = remember(pagerPositionProvider, fallbackPositionState) {
        pagerPositionProvider ?: { fallbackPositionState?.value ?: 0f }
    }

    // Recomputes only when crossing a 0.5 page midpoint; zero recomposition across swipe frames.
    val highlightedIndex by remember(resolvedPositionProvider, itemCount) {
        computedStateOf {
            resolveNearestDestinationIndex(
                pagePosition = resolvedPositionProvider(),
                itemCount = itemCount,
            )
        }
    }

    val indicatorColor = colorScheme.secondaryContainer
    val activeContentColor = colorScheme.onSecondaryContainer
    val inactiveContentColor = colorScheme.onSurfaceVariant
    val activeLabelStyle = typography.labelMediumEmphasized
    val inactiveLabelStyle = typography.labelMedium

    Surface(
        shape = CircleShape,
        color = colorScheme.surfaceContainer,
        shadowElevation = FLOATING_PILL_ELEVATION,
        border = BorderStroke(1.dp, colorScheme.outlineVariant),
        modifier = modifier
            .widthIn(max = FLOATING_PILL_MAX_WIDTH)
            .fillMaxWidth()
            .heightIn(min = FloatingNavigationPillHeight),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(FLOATING_PILL_INNER_PADDING)
                .selectableGroup()
                .drawBehind {
                    if (itemCount <= 0 || size.width <= 0f || size.height <= 0f) return@drawBehind
                    val slotWidth = size.width / itemCount
                    val indicatorLeft = computeFloatingPillIndicatorLeftPx(
                        totalWidthPx = size.width,
                        itemCount = itemCount,
                        pagePosition = resolvedPositionProvider(),
                        layoutDirection = layoutDirection,
                    )
                    val radius = size.height / 2f
                    drawRoundRect(
                        color = indicatorColor,
                        topLeft = Offset(x = indicatorLeft, y = 0f),
                        size = Size(width = slotWidth, height = size.height),
                        cornerRadius = CornerRadius(x = radius, y = radius),
                    )
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            destinations.forEachIndexed { index, destination ->
                val isSelected = highlightedIndex == index
                val iconPainter = painterResource(
                    if (isSelected) {
                        destination.selectedIconRes
                    } else {
                        destination.unselectedIconRes
                    },
                )
                FloatingNavigationPillItem(
                    label = stringResource(destination.labelRes),
                    iconPainter = iconPainter,
                    isSelected = isSelected,
                    activeColor = activeContentColor,
                    inactiveColor = inactiveContentColor,
                    activeLabelStyle = activeLabelStyle,
                    inactiveLabelStyle = inactiveLabelStyle,
                    onClick = { onSelectTopLevel(destination.route) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FloatingNavigationPillItem(
    label: String,
    iconPainter: Painter,
    isSelected: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    activeLabelStyle: TextStyle,
    inactiveLabelStyle: TextStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentColorState = animateColorAsState(
        targetValue = if (isSelected) activeColor else inactiveColor,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "floating_nav_item_color",
    )

    Column(
        modifier = modifier
            .heightIn(min = FLOATING_PILL_ITEM_MIN_HEIGHT)
            .clip(CircleShape)
            .clickable(
                role = Role.Tab,
                onClick = onClick,
            )
            .semantics {
                selected = isSelected
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .drawBehind {
                    with(iconPainter) {
                        draw(
                            size = size,
                            colorFilter = ColorFilter.tint(contentColorState.value),
                        )
                    }
                },
        )
        BasicText(
            text = label,
            style = if (isSelected) activeLabelStyle else inactiveLabelStyle,
            color = { contentColorState.value },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NavigationShellPreviewBody(
    darkTheme: Boolean,
) {
    KcalioTheme(
        darkTheme = darkTheme,
        dynamicColor = false,
    ) {
        var selectedRoute by rememberSerializable<NavKey>(
            stateSerializer = NavKeySerializer(),
        ) {
            mutableStateOf(Route.Diary)
        }
        AppNavigationShell(
            isTopLevelRoute = true,
            currentTopLevelRoute = selectedRoute,
            onSelectTopLevel = { selectedRoute = it },
        ) {
            val contentBreakpoints = LocalContentWindowBreakpoints.current
            val hasBottomBar = LocalHasBottomNavigationBar.current
            val bottomOverlayHeight = LocalBottomNavigationBarHeight.current
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(contentBreakpoints?.horizontalMargin ?: 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val activeLabel = TopLevelDestination.entries
                        .firstOrNull { it.route == selectedRoute }
                        ?.let { stringResource(it.labelRes) }
                        ?: stringResource(R.string.nav_diary)
                    Text(
                        text = activeLabel,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (hasBottomBar) {
                            "Floating pill mode · ${contentBreakpoints?.widthDp ?: 0.dp} width · $bottomOverlayHeight clearance"
                        } else {
                            "Rail mode · ${contentBreakpoints?.widthDp ?: 0.dp} content width"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@FormFactorPreviews
@Composable
private fun NavigationShellLightPreview() {
    NavigationShellPreviewBody(darkTheme = false)
}

@FormFactorPreviews
@Composable
private fun NavigationShellDarkPreview() {
    NavigationShellPreviewBody(darkTheme = true)
}
