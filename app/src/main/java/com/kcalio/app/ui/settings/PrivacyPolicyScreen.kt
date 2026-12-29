package com.kcalio.app.ui.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.AppColorPalette
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.launch

private val CodeTokenChipShape = RoundedCornerShape(8.dp)
private val SectionNumberBadgeShape = RoundedCornerShape(10.dp)
private val CalloutCardShape = RoundedCornerShape(20.dp)
private val TocRowShape = RoundedCornerShape(14.dp)
private val ExpandedReadingPaneShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

private const val HERO_LIST_INDEX = 0
private const val FIRST_SECTION_LIST_INDEX = 1

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun PrivacyPolicyScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    initialSection: PrivacyPolicySectionId? = null,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val breakpoints = rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane
    val horizontalMargin = breakpoints.horizontalMargin

    val initialListIndex = remember(initialSection) {
        if (initialSection == null || initialSection == PrivacyPolicySectionId.OVERVIEW) {
            HERO_LIST_INDEX
        } else {
            FIRST_SECTION_LIST_INDEX + initialSection.ordinal
        }
    }
    val contentListState = rememberLazyListState(initialFirstVisibleItemIndex = initialListIndex)
    val compactTocRowState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialSection?.ordinal ?: 0,
    )
    val coroutineScope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current

    // Preserves TOC highlight when tapping short bottom sections (e.g. 12–13) whose item index
    // cannot reach firstVisibleItemIndex because the LazyColumn hits its bottom bound first.
    var pinnedBottomTocSection by remember { mutableStateOf<Int?>(null) }
    var isProgrammaticJump by remember { mutableStateOf(false) }

    LaunchedEffect(contentListState) {
        snapshotFlow { contentListState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !isProgrammaticJump && pinnedBottomTocSection != null) {
                pinnedBottomTocSection = null
            }
        }
    }

    // Hoist LocalUriHandler once at screen root instead of reading inside LazyColumn items.
    val uriHandler = LocalUriHandler.current
    val snackbarHostState = remember { SnackbarHostState() }
    val noBrowserMessage = stringResource(R.string.settings_external_link_no_browser)
    val opensInBrowserLabel = stringResource(R.string.settings_external_link_opens_browser)
    val openOnlineLabel = stringResource(R.string.privacy_policy_open_online_action)
    val currentOnOpenExternalUrl by rememberUpdatedState(onOpenExternalUrl)
    val currentNoBrowserMessage by rememberUpdatedState(noBrowserMessage)

    val openExternalUrl = remember(uriHandler, snackbarHostState, coroutineScope) {
        { url: String ->
            val customHandler = currentOnOpenExternalUrl
            if (customHandler != null) {
                customHandler(url)
            } else if (!KcalioProjectLinks.openExternalUriSafely(uriHandler, url)) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(currentNoBrowserMessage)
                }
            }
        }
    }
    val onOpenOnlinePolicy = remember(openExternalUrl) {
        { openExternalUrl(PrivacyPolicyLinks.ONLINE_POLICY_URL) }
    }

    // Track the currently visible section without recomposing the entire reading column per pixel.
    val activeSectionIndexState = remember(contentListState) {
        computedStateOf {
            val pinned = pinnedBottomTocSection
            if (pinned != null && !contentListState.canScrollForward) {
                val targetListIdx = FIRST_SECTION_LIST_INDEX + pinned
                val isVisible = contentListState.layoutInfo.visibleItemsInfo.any {
                    it.index == targetListIdx
                }
                if (isVisible) {
                    return@computedStateOf pinned.coerceIn(0, PrivacyPolicyDocument.sections.lastIndex)
                }
            }
            if (!contentListState.canScrollForward && contentListState.firstVisibleItemIndex > HERO_LIST_INDEX) {
                return@computedStateOf PrivacyPolicyDocument.sections.lastIndex
            }
            val idx = contentListState.firstVisibleItemIndex - FIRST_SECTION_LIST_INDEX
            idx.coerceIn(0, PrivacyPolicyDocument.sections.lastIndex)
        }
    }

    val onJumpToSection: (Int) -> Unit = remember(contentListState, coroutineScope) {
        { sectionIndex ->
            val targetItem = if (sectionIndex == 0) {
                HERO_LIST_INDEX
            } else {
                FIRST_SECTION_LIST_INDEX + sectionIndex
            }
            pinnedBottomTocSection = sectionIndex
            coroutineScope.launch {
                isProgrammaticJump = true
                try {
                    contentListState.animateScrollToItem(targetItem)
                } finally {
                    isProgrammaticJump = false
                }
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            MediumFlexibleTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.privacy_policy_title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                subtitle = {
                    Text(
                        text = stringResource(
                            R.string.privacy_policy_subtitle_format,
                            PrivacyPolicyDocument.LAST_UPDATED_SHORT,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.navigate_back),
                        )
                    }
                },
                actions = {
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                            TooltipAnchorPosition.Below,
                        ),
                        tooltip = {
                            PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                Text(openOnlineLabel)
                            }
                        },
                        state = rememberTooltipState(),
                    ) {
                        FilledTonalIconButton(
                            onClick = onOpenOnlinePolicy,
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_open_in_new),
                                contentDescription = "$openOnlineLabel, $opensInBrowserLabel",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { innerPadding ->
        // Apply top and horizontal insets to the container while passing bottom navigation-bar
        // insets directly to scrollable contentPadding so reading lists scroll edge-to-edge.
        val bottomInset = innerPadding.calculateBottomPadding()
        val contentModifier = Modifier
            .fillMaxSize()
            .padding(
                start = innerPadding.calculateStartPadding(layoutDirection),
                top = innerPadding.calculateTopPadding(),
                end = innerPadding.calculateEndPadding(layoutDirection),
            )
            .consumeWindowInsets(innerPadding)

        if (isExpandedTwoPane) {
            val leftScrollState = rememberScrollState()
            Row(
                modifier = contentModifier.padding(
                    start = horizontalMargin,
                    top = 12.dp,
                    end = horizontalMargin,
                ),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Column(
                    modifier = Modifier
                        .width(320.dp)
                        .fillMaxHeight()
                        .verticalScroll(leftScrollState),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ExpandedPolicyIdentityCard()

                    ExpandedTableOfContents(
                        activeSectionIndexProvider = { activeSectionIndexState.value },
                        onSelectSection = onJumpToSection,
                    )

                    SettingsExternalLinkRow(
                        title = stringResource(R.string.privacy_policy_read_online_title),
                        urlLabel = PrivacyPolicyLinks.ONLINE_POLICY_DISPLAY_HOST,
                        leadingIconRes = R.drawable.ic_github,
                        opensInBrowserLabel = opensInBrowserLabel,
                        onClick = onOpenOnlinePolicy,
                    )

                    Spacer(modifier = Modifier.height(24.dp + bottomInset))
                }

                Surface(
                    shape = ExpandedReadingPaneShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    val isDark = KcalioTheme.isDark
                    PrivacyPolicyReadingList(
                        listState = contentListState,
                        cardContainerColor = if (isDark) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        nestedPlateColor = if (isDark) {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        maxContentWidthDp = 520,
                        showHeroMetadataPills = false,
                        contentPadding = PaddingValues(
                            start = 28.dp,
                            top = 24.dp,
                            end = 28.dp,
                            bottom = 32.dp + bottomInset,
                        ),
                        opensInBrowserLabel = opensInBrowserLabel,
                        onOpenExternalUrl = openExternalUrl,
                    )
                }
            }
        } else {
            val activeIndex = activeSectionIndexState.value
            LaunchedEffect(activeIndex) {
                compactTocRowState.animateScrollToItem(
                    index = (activeIndex - 1).coerceAtLeast(0),
                )
            }

            Column(modifier = contentModifier) {
                CompactSectionJumpBar(
                    tocRowState = compactTocRowState,
                    activeSectionIndex = activeIndex,
                    horizontalPadding = horizontalMargin,
                    onSelectSection = onJumpToSection,
                )

                PrivacyPolicyReadingList(
                    listState = contentListState,
                    cardContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    nestedPlateColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    maxContentWidthDp = if (breakpoints.isWideSinglePane) 420 else null,
                    showHeroMetadataPills = true,
                    contentPadding = PaddingValues(
                        start = horizontalMargin,
                        top = 12.dp,
                        end = horizontalMargin,
                        bottom = 32.dp + bottomInset,
                    ),
                    opensInBrowserLabel = opensInBrowserLabel,
                    onOpenExternalUrl = openExternalUrl,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CompactSectionJumpBar(
    tocRowState: LazyListState,
    activeSectionIndex: Int,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onSelectSection: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        state = tocRowState,
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalFadingEdge(
                listState = tocRowState,
                surfaceColor = MaterialTheme.colorScheme.surface,
            ),
    ) {
        itemsIndexed(
            items = PrivacyPolicyDocument.sections,
            key = { _, section -> section.name },
            contentType = { _, _ -> "toc_chip" },
        ) { index, section ->
            val isSelected = index == activeSectionIndex
            FilterChip(
                selected = isSelected,
                onClick = { onSelectSection(index) },
                shapes = FilterChipDefaults.shapes(),
                colors = FilterChipDefaults.tonalFilterChipColors(),
                leadingIcon = if (isSelected) {
                    {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            modifier = Modifier.size(FilterChipDefaults.IconSize),
                        )
                    }
                } else {
                    null
                },
                label = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = section.numberLabel,
                            style = DataNumeralSmallStyle,
                            maxLines = 1,
                        )
                        Text(
                            text = section.shortTocTitle,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                },
                modifier = Modifier.semantics { role = Role.RadioButton },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpandedPolicyIdentityCard(
    modifier: Modifier = Modifier,
) {
    val emblemShape = MaterialShapes.Cookie7Sided.toShape()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(emblemShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_privacy_tip),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = PrivacyPolicyDocument.APP_NAME,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = PrivacyPolicyDocument.PACKAGE_NAME,
                    style = DataNumeralSmallStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MetadataKeyValueRow(
                label = stringResource(R.string.privacy_policy_effective_label),
                value = PrivacyPolicyDocument.EFFECTIVE_DATE,
            )
            MetadataKeyValueRow(
                label = stringResource(R.string.privacy_policy_updated_label),
                value = PrivacyPolicyDocument.LAST_UPDATED,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpandedTableOfContents(
    activeSectionIndexProvider: () -> Int,
    onSelectSection: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeIndex = activeSectionIndexProvider()
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.privacy_policy_contents_heading),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .semantics { heading() },
        )

        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (index in PrivacyPolicyDocument.sections.indices) {
                val section = PrivacyPolicyDocument.sections[index]
                val isSelected = index == activeIndex
                val container = if (isSelected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    Color.Transparent
                }
                val contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                val numberBg = if (isSelected) {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
                val numberFg = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(TocRowShape)
                        .background(container)
                        .clickable(role = Role.Tab) { onSelectSection(index) }
                        .semantics { selected = isSelected }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = section.numberLabel,
                        style = DataNumeralSmallStyle,
                        color = numberFg,
                        modifier = Modifier
                            .clip(CodeTokenChipShape)
                            .background(numberBg)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                    Text(
                        text = section.shortTocTitle,
                        style = if (isSelected) {
                            MaterialTheme.typography.bodyMediumEmphasized
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                        color = contentColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun PrivacyPolicyReadingList(
    listState: LazyListState,
    cardContainerColor: Color,
    nestedPlateColor: Color,
    maxContentWidthDp: Int?,
    showHeroMetadataPills: Boolean,
    contentPadding: PaddingValues,
    opensInBrowserLabel: String,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val itemModifier = if (maxContentWidthDp != null) {
        Modifier
            .widthIn(max = maxContentWidthDp.dp)
            .fillMaxWidth()
    } else {
        Modifier.fillMaxWidth()
    }

    LazyColumn(
        state = listState,
        contentPadding = contentPadding,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item(key = "hero", contentType = "hero") {
            PolicyHeroCard(
                containerColor = cardContainerColor,
                nestedPlateColor = nestedPlateColor,
                showMetadataPills = showHeroMetadataPills,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.OVERVIEW.name, contentType = "overview") {
            OverviewSection(
                cardContainerColor = cardContainerColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.LOCAL_STORAGE.name, contentType = "local_storage") {
            LocalStorageSection(
                cardContainerColor = cardContainerColor,
                nestedPlateColor = nestedPlateColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.NOT_COLLECTED.name, contentType = "not_collected") {
            NotCollectedSection(
                cardContainerColor = cardContainerColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.AI_ESTIMATION.name, contentType = "ai_estimation") {
            AiEstimationSection(
                cardContainerColor = cardContainerColor,
                nestedPlateColor = nestedPlateColor,
                opensInBrowserLabel = opensInBrowserLabel,
                onOpenExternalUrl = onOpenExternalUrl,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.PHOTOS_EXIF.name, contentType = "photos_exif") {
            PhotosAndExifSection(
                cardContainerColor = cardContainerColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.PERMISSIONS.name, contentType = "permissions") {
            PermissionsSection(
                cardContainerColor = cardContainerColor,
                nestedPlateColor = nestedPlateColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.SECURITY_BACKUPS.name, contentType = "security_backups") {
            SecurityAndBackupsSection(
                cardContainerColor = cardContainerColor,
                nestedPlateColor = nestedPlateColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.EXTERNAL_LINKS.name, contentType = "external_links") {
            ExternalLinksSection(
                opensInBrowserLabel = opensInBrowserLabel,
                onOpenExternalUrl = onOpenExternalUrl,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.RETENTION_DELETION.name, contentType = "retention_deletion") {
            RetentionAndDeletionSection(
                cardContainerColor = cardContainerColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.HEALTH_NOTICE.name, contentType = "health_notice") {
            ProseNoticeSection(
                section = PrivacyPolicySectionId.HEALTH_NOTICE,
                body = PrivacyPolicyDocument.healthNoticeBody,
                emphasizeAsNotice = true,
                cardContainerColor = cardContainerColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.CHILDRENS_PRIVACY.name, contentType = "childrens_privacy") {
            ProseNoticeSection(
                section = PrivacyPolicySectionId.CHILDRENS_PRIVACY,
                body = PrivacyPolicyDocument.childrenPrivacyBody,
                emphasizeAsNotice = false,
                cardContainerColor = cardContainerColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.CHANGES.name, contentType = "changes") {
            ProseNoticeSection(
                section = PrivacyPolicySectionId.CHANGES,
                body = PrivacyPolicyDocument.changesPolicyBody,
                emphasizeAsNotice = false,
                cardContainerColor = cardContainerColor,
                modifier = itemModifier,
            )
        }

        item(key = PrivacyPolicySectionId.CONTACT.name, contentType = "contact") {
            ContactSection(
                opensInBrowserLabel = opensInBrowserLabel,
                onOpenExternalUrl = onOpenExternalUrl,
                modifier = itemModifier,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun PolicyHeroCard(
    containerColor: Color,
    nestedPlateColor: Color,
    showMetadataPills: Boolean,
    modifier: Modifier = Modifier,
) {
    val emblemShape = MaterialShapes.Cookie7Sided.toShape()

    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .background(containerColor)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(emblemShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_privacy_tip),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(24.dp),
                )
            }
            Text(
                text = stringResource(R.string.privacy_policy_hero_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }

        if (showMetadataPills) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TokenPill(
                    text = PrivacyPolicyDocument.PACKAGE_NAME,
                    backgroundColor = nestedPlateColor,
                )
                TokenPill(
                    text = stringResource(
                        R.string.privacy_policy_effective_pill_format,
                        PrivacyPolicyDocument.EFFECTIVE_DATE,
                    ),
                    backgroundColor = nestedPlateColor,
                )
            }
        }

        Text(
            text = PrivacyPolicyDocument.overviewIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (index in PrivacyPolicyDocument.corePillars.indices) {
                val pillar = PrivacyPolicyDocument.corePillars[index]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .background(nestedPlateColor)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(pillar.iconRes),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = pillar.title,
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = pillar.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewSection(
    cardContainerColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PolicySectionHeader(section = PrivacyPolicySectionId.OVERVIEW)

        Text(
            text = PrivacyPolicyDocument.egressIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SegmentedDetailCards(
            items = PrivacyPolicyDocument.egressCircumstances,
            containerColor = cardContainerColor,
            numbered = true,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun LocalStorageSection(
    cardContainerColor: Color,
    nestedPlateColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PolicySectionHeader(section = PrivacyPolicySectionId.LOCAL_STORAGE)

        Text(
            text = PrivacyPolicyDocument.localStorageIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            val count = PrivacyPolicyDocument.localStorageEntries.size
            for (index in PrivacyPolicyDocument.localStorageEntries.indices) {
                val entry = PrivacyPolicyDocument.localStorageEntries[index]
                StorageInventoryCard(
                    entry = entry,
                    shape = settingsSegmentedShape(index = index, count = count),
                    containerColor = cardContainerColor,
                    tokenBackgroundColor = nestedPlateColor,
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = stringResource(R.string.privacy_policy_non_personal_files_heading),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            val count = PrivacyPolicyDocument.nonPersonalLocalFiles.size
            for (index in PrivacyPolicyDocument.nonPersonalLocalFiles.indices) {
                val entry = PrivacyPolicyDocument.nonPersonalLocalFiles[index]
                StorageInventoryCard(
                    entry = entry,
                    shape = settingsSegmentedShape(index = index, count = count),
                    containerColor = cardContainerColor,
                    tokenBackgroundColor = nestedPlateColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun StorageInventoryCard(
    entry: LocalStorageEntry,
    shape: androidx.compose.ui.graphics.Shape,
    containerColor: Color,
    tokenBackgroundColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = entry.category,
            style = MaterialTheme.typography.titleSmallEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = entry.storageLocation,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            for (tokenIndex in entry.fileTokens.indices) {
                TokenPill(
                    text = entry.fileTokens[tokenIndex],
                    backgroundColor = tokenBackgroundColor,
                )
            }
        }

        Text(
            text = entry.fieldsStored,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        Text(
            text = stringResource(R.string.privacy_policy_purpose_format, entry.purpose),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NotCollectedSection(
    cardContainerColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PolicySectionHeader(section = PrivacyPolicySectionId.NOT_COLLECTED)

        Text(
            text = PrivacyPolicyDocument.notCollectedIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(cardContainerColor)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (index in PrivacyPolicyDocument.notCollectedItems.indices) {
                BulletPointRow(
                    text = PrivacyPolicyDocument.notCollectedItems[index],
                    iconRes = R.drawable.ic_close,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AiEstimationSection(
    cardContainerColor: Color,
    nestedPlateColor: Color,
    opensInBrowserLabel: String,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PolicySectionHeader(section = PrivacyPolicySectionId.AI_ESTIMATION)
            Text(
                text = PrivacyPolicyDocument.aiIntro,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 4.1 On-Device Gemini Nano
        SubsectionHeading(
            code = "4.1",
            title = stringResource(R.string.privacy_policy_ai_nano_heading),
        )

        SegmentedDetailCards(
            items = PrivacyPolicyDocument.aiNanoPoints,
            containerColor = cardContainerColor,
            numbered = false,
        )

        // Honest ML Kit SDK Technical Diagnostics callout
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CalloutCardShape)
                .background(MaterialTheme.colorScheme.tertiaryContainer)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_privacy_tip),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = PrivacyPolicyDocument.mlKitDiagnosticsHeading,
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }

            Text(
                text = PrivacyPolicyDocument.mlKitDiagnosticsIntro,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (index in PrivacyPolicyDocument.mlKitDiagnosticFields.indices) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodySmallEmphasized,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            text = PrivacyPolicyDocument.mlKitDiagnosticFields[index],
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            Text(
                text = PrivacyPolicyDocument.mlKitDiagnosticsAssurance,
                style = MaterialTheme.typography.bodySmallEmphasized,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        }

        ExternalLinkList(
            links = PrivacyPolicyDocument.mlKitExternalLinks,
            opensInBrowserLabel = opensInBrowserLabel,
            onOpenExternalUrl = onOpenExternalUrl,
        )

        // 4.2 Cloud BYOK
        SubsectionHeading(
            code = "4.2",
            title = stringResource(R.string.privacy_policy_ai_byok_heading),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(nestedPlateColor)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.privacy_policy_byok_endpoint_label),
                style = MaterialTheme.typography.labelSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val formattedEndpoint = remember {
                PrivacyPolicyDocument.byokEndpointToken
                    .replace("/", "/\u200B")
                    .replace(".", ".\u200B")
            }
            Text(
                text = formattedEndpoint,
                style = DataNumeralSmallStyle,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        SegmentedDetailCards(
            items = PrivacyPolicyDocument.aiByokPoints,
            containerColor = cardContainerColor,
            numbered = false,
        )

        ExternalLinkList(
            links = PrivacyPolicyDocument.byokExternalLinks,
            opensInBrowserLabel = opensInBrowserLabel,
            onOpenExternalUrl = onOpenExternalUrl,
        )

        // 4.3 Disabled Mode
        SubsectionHeading(
            code = "4.3",
            title = stringResource(R.string.privacy_policy_ai_disabled_heading),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(cardContainerColor)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (index in PrivacyPolicyDocument.aiDisabledPoints.indices) {
                BulletPointRow(
                    text = PrivacyPolicyDocument.aiDisabledPoints[index],
                    iconRes = R.drawable.ic_check,
                )
            }
        }

        // 4.4 Mandatory Review Before Logging
        SubsectionHeading(
            code = "4.4",
            title = stringResource(R.string.privacy_policy_ai_review_heading),
        )

        Text(
            text = PrivacyPolicyDocument.aiReviewNote,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(cardContainerColor)
                .padding(16.dp),
        )
    }
}

@Composable
private fun PhotosAndExifSection(
    cardContainerColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PolicySectionHeader(section = PrivacyPolicySectionId.PHOTOS_EXIF)

        SegmentedDetailCards(
            items = PrivacyPolicyDocument.photoLifecycleItems,
            containerColor = cardContainerColor,
            numbered = false,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun PermissionsSection(
    cardContainerColor: Color,
    nestedPlateColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PolicySectionHeader(section = PrivacyPolicySectionId.PERMISSIONS)
            Text(
                text = PrivacyPolicyDocument.permissionsIntro,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            val count = PrivacyPolicyDocument.declaredPermissions.size
            for (index in PrivacyPolicyDocument.declaredPermissions.indices) {
                PermissionCard(
                    entry = PrivacyPolicyDocument.declaredPermissions[index],
                    shape = settingsSegmentedShape(index = index, count = count),
                    containerColor = cardContainerColor,
                    tokenBackgroundColor = nestedPlateColor,
                )
            }
        }

        Text(
            text = stringResource(R.string.privacy_policy_merged_manifest_heading),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        Text(
            text = PrivacyPolicyDocument.mergedManifestIntro,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            val count = PrivacyPolicyDocument.mergedManifestEntries.size
            for (index in PrivacyPolicyDocument.mergedManifestEntries.indices) {
                PermissionCard(
                    entry = PrivacyPolicyDocument.mergedManifestEntries[index],
                    shape = settingsSegmentedShape(index = index, count = count),
                    containerColor = cardContainerColor,
                    tokenBackgroundColor = nestedPlateColor,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(cardContainerColor)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.privacy_policy_never_requested_heading),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (index in PrivacyPolicyDocument.neverRequestedPermissions.indices) {
                    Text(
                        text = PrivacyPolicyDocument.neverRequestedPermissions[index],
                        style = DataNumeralSmallStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .clip(CodeTokenChipShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = CodeTokenChipShape,
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PermissionCard(
    entry: PermissionDisclosureEntry,
    shape: androidx.compose.ui.graphics.Shape,
    containerColor: Color,
    tokenBackgroundColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Insert soft line-break hints after dots so long Android permission constants
        // wrap cleanly at package boundaries instead of splitting mid-identifier.
        val formattedPermissionName = remember(entry.permissionName) {
            entry.permissionName.replace(".", ".\u200B")
        }
        Text(
            text = formattedPermissionName,
            style = DataNumeralSmallStyle,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .clip(CodeTokenChipShape)
                .background(tokenBackgroundColor)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        if (entry.sourceLabel != null) {
            Text(
                text = stringResource(R.string.privacy_policy_source_library_format, entry.sourceLabel),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            text = entry.purpose,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SecurityAndBackupsSection(
    cardContainerColor: Color,
    nestedPlateColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PolicySectionHeader(section = PrivacyPolicySectionId.SECURITY_BACKUPS)

        // 7.1 API Key Protection
        SubsectionHeading(
            code = "7.1",
            title = stringResource(R.string.privacy_policy_security_key_heading),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(cardContainerColor)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (index in PrivacyPolicyDocument.apiKeySecurityPoints.indices) {
                BulletPointRow(
                    text = PrivacyPolicyDocument.apiKeySecurityPoints[index],
                    iconRes = R.drawable.ic_key,
                )
            }
        }

        // 7.2 Exclusion from Cloud Auto Backup & Device Transfer
        SubsectionHeading(
            code = "7.2",
            title = stringResource(R.string.privacy_policy_security_backup_exclusion_heading),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(cardContainerColor)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TokenPill(
                text = "android:allowBackup=\"false\"",
                backgroundColor = nestedPlateColor,
            )
            for (index in PrivacyPolicyDocument.autoBackupPoints.indices) {
                BulletPointRow(
                    text = PrivacyPolicyDocument.autoBackupPoints[index],
                    iconRes = R.drawable.ic_privacy_tip,
                )
            }
        }

        // 7.3 Manual Backups & Exports
        SubsectionHeading(
            code = "7.3",
            title = stringResource(R.string.privacy_policy_security_manual_exports_heading),
        )

        Text(
            text = PrivacyPolicyDocument.manualExportIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SegmentedDetailCards(
            items = PrivacyPolicyDocument.manualExportItems,
            containerColor = cardContainerColor,
            numbered = false,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CalloutCardShape)
                .background(MaterialTheme.colorScheme.tertiaryContainer)
                .padding(16.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_warning),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = PrivacyPolicyDocument.unencryptedExportWarning,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ExternalLinksSection(
    opensInBrowserLabel: String,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PolicySectionHeader(section = PrivacyPolicySectionId.EXTERNAL_LINKS)

        Text(
            text = PrivacyPolicyDocument.externalLinksIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ExternalLinkList(
            links = PrivacyPolicyDocument.settingsExternalLinks,
            opensInBrowserLabel = opensInBrowserLabel,
            onOpenExternalUrl = onOpenExternalUrl,
        )
    }
}

@Composable
private fun RetentionAndDeletionSection(
    cardContainerColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PolicySectionHeader(section = PrivacyPolicySectionId.RETENTION_DELETION)

        Text(
            text = PrivacyPolicyDocument.retentionIntro,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SegmentedDetailCards(
            items = PrivacyPolicyDocument.retentionControls,
            containerColor = cardContainerColor,
            numbered = false,
        )
    }
}

@Composable
private fun ProseNoticeSection(
    section: PrivacyPolicySectionId,
    body: String,
    emphasizeAsNotice: Boolean,
    cardContainerColor: Color,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (emphasizeAsNotice) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        cardContainerColor
    }
    val fgColor = if (emphasizeAsNotice) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PolicySectionHeader(section = section)

        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = fgColor,
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(bgColor)
                .padding(16.dp),
        )
    }
}

@Composable
private fun ContactSection(
    opensInBrowserLabel: String,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PolicySectionHeader(section = PrivacyPolicySectionId.CONTACT)

        Text(
            text = PrivacyPolicyDocument.contactBody,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        ExternalLinkList(
            links = PrivacyPolicyDocument.contactLinks,
            opensInBrowserLabel = opensInBrowserLabel,
            onOpenExternalUrl = onOpenExternalUrl,
        )
    }
}

@Composable
private fun PolicySectionHeader(
    section: PrivacyPolicySectionId,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = section.numberLabel,
            style = DataNumeralSmallStyle,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier
                .clip(SectionNumberBadgeShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Text(
            text = section.title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SubsectionHeading(
    code: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = code,
            style = DataNumeralSmallStyle,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SegmentedDetailCards(
    items: List<LabeledDetail>,
    containerColor: Color,
    numbered: Boolean,
    modifier: Modifier = Modifier,
) {
    val count = items.size
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        for (index in items.indices) {
            val item = items[index]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(settingsSegmentedShape(index = index, count = count))
                    .background(containerColor)
                    .padding(16.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (numbered) {
                    Text(
                        text = "${index + 1}",
                        style = DataNumeralSmallStyle,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = item.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun BulletPointRow(
    text: String,
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ExternalLinkList(
    links: List<PolicyExternalLinkItem>,
    opensInBrowserLabel: String,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (index in links.indices) {
            val link = links[index]
            SettingsExternalLinkRow(
                title = link.title,
                supportingLabel = link.supportingLabel,
                urlLabel = link.displayHost,
                leadingIconRes = link.iconRes,
                opensInBrowserLabel = opensInBrowserLabel,
                onClick = { onOpenExternalUrl(link.url) },
            )
        }
    }
}

@Composable
private fun TokenPill(
    text: String,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = DataNumeralSmallStyle,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .clip(CodeTokenChipShape)
            .background(backgroundColor)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun MetadataKeyValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = DataNumeralSmallStyle,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Preview(name = "Privacy Policy Compact Light", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun PrivacyPolicyCompactLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(onNavigateBack = {})
    }
}

@Preview(name = "Privacy Policy Compact Dark", widthDp = 412, heightDp = 915, showBackground = true)
@Composable
private fun PrivacyPolicyCompactDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(onNavigateBack = {})
    }
}

@Preview(
    name = "Privacy Policy Compact Large Font",
    widthDp = 360,
    heightDp = 915,
    fontScale = 1.3f,
    showBackground = true,
)
@Composable
private fun PrivacyPolicyCompactLargeFontPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(onNavigateBack = {})
    }
}

@Preview(name = "Privacy Policy AI & ML Kit Section", widthDp = 412, heightDp = 1150, showBackground = true)
@Composable
private fun PrivacyPolicyAiSectionPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(
            onNavigateBack = {},
            initialSection = PrivacyPolicySectionId.AI_ESTIMATION,
        )
    }
}

@Preview(name = "Privacy Policy Permissions Section Dark", widthDp = 412, heightDp = 1150, showBackground = true)
@Composable
private fun PrivacyPolicyPermissionsDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(
            onNavigateBack = {},
            initialSection = PrivacyPolicySectionId.PERMISSIONS,
        )
    }
}

@Preview(name = "Privacy Policy Medium Terracotta", widthDp = 700, heightDp = 1000, showBackground = true)
@Composable
private fun PrivacyPolicyMediumLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.TERRACOTTA_HARVEST) {
        PrivacyPolicyScreen(onNavigateBack = {})
    }
}

@Preview(name = "Privacy Policy Expanded Light", widthDp = 1000, heightDp = 1100, showBackground = true)
@Composable
private fun PrivacyPolicyExpandedLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(onNavigateBack = {})
    }
}

@Preview(name = "Privacy Policy Expanded Dark", widthDp = 1000, heightDp = 1100, showBackground = true)
@Composable
private fun PrivacyPolicyExpandedDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(
            onNavigateBack = {},
            initialSection = PrivacyPolicySectionId.LOCAL_STORAGE,
        )
    }
}

@Preview(name = "Privacy Policy Security & Exports Light", widthDp = 412, heightDp = 1150, showBackground = true)
@Composable
private fun PrivacyPolicySecurityLightPreview() {
    KcalioTheme(darkTheme = false, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(
            onNavigateBack = {},
            initialSection = PrivacyPolicySectionId.SECURITY_BACKUPS,
        )
    }
}

@Preview(name = "Privacy Policy Links & Contact Dark", widthDp = 412, heightDp = 1150, showBackground = true)
@Composable
private fun PrivacyPolicyLinksAndContactDarkPreview() {
    KcalioTheme(darkTheme = true, palette = AppColorPalette.BOTANICAL_SAGE) {
        PrivacyPolicyScreen(
            onNavigateBack = {},
            initialSection = PrivacyPolicySectionId.EXTERNAL_LINKS,
        )
    }
}
