package com.kcalio.app.ui.settings.legal

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.ColorScheme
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
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Shapes
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastAny
import com.kcalio.app.R
import com.kcalio.app.ui.components.horizontalFadingEdge
import com.kcalio.app.ui.components.rememberWindowBreakpoints
import com.kcalio.app.ui.settings.ExternalLinkIconBadgeShape
import com.kcalio.app.ui.settings.KcalioProjectLinks
import com.kcalio.app.ui.settings.SettingsExternalLinkRow
import com.kcalio.app.ui.settings.SettingsSegmentedRow
import com.kcalio.app.ui.settings.SettingsSegmentedSingleShape
import com.kcalio.app.ui.settings.settingsSegmentedShape
import com.kcalio.app.ui.theme.DataNumeralSmallStyle
import com.kcalio.app.ui.theme.KcalioTheme
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private val LegalCodeTokenChipShape = RoundedCornerShape(8.dp)
private val LegalSectionNumberBadgeShape = RoundedCornerShape(10.dp)
private val LegalCalloutCardShape = RoundedCornerShape(20.dp)
private val LegalTocRowShape = RoundedCornerShape(14.dp)
private val LegalExpandedReadingPaneShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

private val BoldSpanStyle = SpanStyle(fontWeight = FontWeight.SemiBold)
private val ItalicSpanStyle = SpanStyle(fontStyle = FontStyle.Italic)
private val BoldItalicSpanStyle = SpanStyle(
    fontWeight = FontWeight.SemiBold,
    fontStyle = FontStyle.Italic,
)

private val SectionTopGap = 24.dp
private val BlockTopGap = 12.dp
private val ExternalLinkTopGap = 8.dp

private const val HERO_LIST_INDEX = 0
private const val NO_PINNED_TOC_SECTION = -1

private const val CONTENT_TYPE_HERO = 0
private const val CONTENT_TYPE_SECTION_HEADER = 1
private const val CONTENT_TYPE_SECONDARY_NOTICE = 2
private const val CONTENT_TYPE_SUBSECTION_HEADING = 3
private const val CONTENT_TYPE_BOLD_HEADING = 4
private const val CONTENT_TYPE_PARAGRAPH = 5
private const val CONTENT_TYPE_CALLOUT = 6
private const val CONTENT_TYPE_SEGMENTED_DETAIL_ROW = 7
private const val CONTENT_TYPE_PLAIN_BULLET_CARD = 8
private const val CONTENT_TYPE_TABLE_CARD_ROW = 9
private const val CONTENT_TYPE_IN_APP_CROSS_LINK = 10
private const val CONTENT_TYPE_EXTERNAL_LINK_ROW = 11

private const val LINK_TONE_PRIMARY = 0
private const val LINK_TONE_ON_SECONDARY = 1
private const val LINK_TONE_ON_TERTIARY = 2

private class LegalProgrammaticJumpTracker(var activeCount: Int = 0)

internal enum class LegalAccentTone {
    SECONDARY,
    TERTIARY,
}

internal enum class LegalSectionEmphasis {
    STANDARD,
    SECONDARY_NOTICE,
    TERTIARY_CALLOUT_LEAD,
}

@Immutable
internal data class LegalInAppCrossLink(
    val matchTargetUrl: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val supportingRes: Int,
    @param:DrawableRes val iconRes: Int,
    val accentTone: LegalAccentTone,
    val onClick: () -> Unit,
)

internal data class LegalScreenConfig(
    @param:StringRes val topBarTitleRes: Int,
    @param:StringRes val subtitleFormatRes: Int,
    @param:StringRes val heroTitleRes: Int,
    @param:StringRes val openOnlineActionRes: Int,
    @param:StringRes val readOnlineTitleRes: Int,
    @param:DrawableRes val heroIconRes: Int,
    val accentTone: LegalAccentTone,
    val onlineUrl: String,
    val onlineDisplayHost: String,
    val topBarTitleMaxLines: Int = 1,
    val heroBulletIcons: List<Int> = emptyList(),
    val shortTocLabelsByNormalizedHeading: Map<String, String> = emptyMap(),
    val sectionEmphasisProvider: (LegalSection) -> LegalSectionEmphasis = { LegalSectionEmphasis.STANDARD },
    val inAppCrossLink: LegalInAppCrossLink? = null,
) {
    fun tocLabelFor(section: LegalSection): String =
        shortTocLabelsByNormalizedHeading[section.title.lowercase()]
            ?: section.title
}

/**
 * Fine-grained, homogeneously typed reading items flattened once from [LegalDocument] so
 * `LazyColumn` composes and recycles small individual blocks/rows rather than monolithic sections.
 */
private sealed interface LegalReadingItem {
    val key: Int
    val contentType: Int
    val sectionIndex: Int
    val topSpacing: Dp

    data class Hero(
        override val key: Int,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_HERO
        override val sectionIndex: Int get() = 0
        override val topSpacing: Dp get() = 0.dp
    }

    data class SectionHeader(
        override val key: Int,
        override val sectionIndex: Int,
        val numberLabel: String,
        val title: String,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_SECTION_HEADER
    }

    data class SecondaryProseNotice(
        override val key: Int,
        override val sectionIndex: Int,
        val paragraphs: List<LegalBlock.Paragraph>,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_SECONDARY_NOTICE
    }

    data class SubsectionHeading(
        override val key: Int,
        override val sectionIndex: Int,
        val code: String?,
        val plainTitle: String,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_SUBSECTION_HEADING
    }

    data class StandaloneBoldHeading(
        override val key: Int,
        override val sectionIndex: Int,
        val headingText: String,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_BOLD_HEADING
    }

    data class Paragraph(
        override val key: Int,
        override val sectionIndex: Int,
        val spans: List<LegalInlineSpan>,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_PARAGRAPH
    }

    data class Callout(
        override val key: Int,
        override val sectionIndex: Int,
        val blocks: List<LegalBlock>,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_CALLOUT
    }

    data class SegmentedDetailRow(
        override val key: Int,
        override val sectionIndex: Int,
        val item: LegalListItem,
        val ordered: Boolean,
        val indexInGroup: Int,
        val groupSize: Int,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_SEGMENTED_DETAIL_ROW
    }

    data class PlainBulletCard(
        override val key: Int,
        override val sectionIndex: Int,
        val items: List<LegalListItem>,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_PLAIN_BULLET_CARD
    }

    data class TableCardRow(
        override val key: Int,
        override val sectionIndex: Int,
        val headers: List<String>,
        val row: List<List<LegalInlineSpan>>,
        val rowIndex: Int,
        val rowCount: Int,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_TABLE_CARD_ROW
    }

    data class InAppCrossLinkRow(
        override val key: Int,
        override val sectionIndex: Int,
        val crossLink: LegalInAppCrossLink,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_IN_APP_CROSS_LINK
    }

    data class ExternalLinkRow(
        override val key: Int,
        override val sectionIndex: Int,
        val link: LegalExternalLink,
        @param:DrawableRes val iconRes: Int,
        override val topSpacing: Dp,
    ) : LegalReadingItem {
        override val contentType: Int get() = CONTENT_TYPE_EXTERNAL_LINK_ROW
    }
}

private class LegalDocumentDisplayPlan(
    val items: List<LegalReadingItem>,
    val sectionStartItemIndices: IntArray,
    val tocLabels: List<String>,
    val lastSectionIndex: Int,
) {
    fun sectionIndexForItem(itemIndex: Int): Int {
        if (items.isEmpty()) return 0
        return items[itemIndex.coerceIn(0, items.lastIndex)].sectionIndex
    }

    fun jumpTargetItemIndex(sectionIndex: Int): Int {
        if (sectionIndex <= 0 || sectionStartItemIndices.isEmpty()) return HERO_LIST_INDEX
        return sectionStartItemIndices[sectionIndex.coerceIn(0, sectionStartItemIndices.lastIndex)]
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun buildLegalDocumentDisplayPlan(
    document: LegalDocument,
    config: LegalScreenConfig,
): LegalDocumentDisplayPlan {
    val sections = document.sections
    val crossLink = config.inAppCrossLink
    val crossLinkTargetSectionId = crossLink?.matchTargetUrl?.let { targetUrl ->
        sections.firstOrNull { section ->
            section.extractedLinks.any { it.url == targetUrl }
        }?.id
    }

    val segmentedGap = ListItemDefaults.SegmentedGap
    val items = ArrayList<LegalReadingItem>(sections.size * 6 + 4)
    val sectionStartItemIndices = IntArray(sections.size)
    val tocLabels = ArrayList<String>(sections.size)
    var nextKey = 0

    items.add(LegalReadingItem.Hero(key = nextKey++))

    for (sectionIndex in sections.indices) {
        val section = sections[sectionIndex]
        tocLabels.add(config.tocLabelFor(section))
        sectionStartItemIndices[sectionIndex] = items.size

        items.add(
            LegalReadingItem.SectionHeader(
                key = nextKey++,
                sectionIndex = sectionIndex,
                numberLabel = section.numberLabel,
                title = section.title,
                topSpacing = SectionTopGap,
            ),
        )

        val emphasis = config.sectionEmphasisProvider(section)
        val blocks = section.blocks
        val isSingleProseNotice = emphasis == LegalSectionEmphasis.SECONDARY_NOTICE &&
            blocks.isNotEmpty() &&
            blocks.all { it is LegalBlock.Paragraph }

        if (isSingleProseNotice) {
            val paragraphs = ArrayList<LegalBlock.Paragraph>(blocks.size)
            for (bIdx in blocks.indices) {
                paragraphs.add(blocks[bIdx] as LegalBlock.Paragraph)
            }
            items.add(
                LegalReadingItem.SecondaryProseNotice(
                    key = nextKey++,
                    sectionIndex = sectionIndex,
                    paragraphs = paragraphs,
                    topSpacing = BlockTopGap,
                ),
            )
        } else {
            for (blockIndex in blocks.indices) {
                val block = blocks[blockIndex]
                val emphasizeFirstParagraph = emphasis == LegalSectionEmphasis.TERTIARY_CALLOUT_LEAD &&
                    blockIndex == 0 &&
                    block is LegalBlock.Paragraph

                if (emphasizeFirstParagraph) {
                    items.add(
                        LegalReadingItem.Callout(
                            key = nextKey++,
                            sectionIndex = sectionIndex,
                            blocks = listOf(block),
                            topSpacing = BlockTopGap,
                        ),
                    )
                    continue
                }

                when (block) {
                    is LegalBlock.SubsectionHeading -> {
                        items.add(
                            LegalReadingItem.SubsectionHeading(
                                key = nextKey++,
                                sectionIndex = sectionIndex,
                                code = block.code,
                                plainTitle = block.title.toPlainText(),
                                topSpacing = BlockTopGap,
                            ),
                        )
                    }

                    is LegalBlock.Paragraph -> {
                        if (isStandaloneBoldHeading(block.spans)) {
                            items.add(
                                LegalReadingItem.StandaloneBoldHeading(
                                    key = nextKey++,
                                    sectionIndex = sectionIndex,
                                    headingText = block.spans.toPlainText().removeSuffix(":"),
                                    topSpacing = BlockTopGap,
                                ),
                            )
                        } else {
                            items.add(
                                LegalReadingItem.Paragraph(
                                    key = nextKey++,
                                    sectionIndex = sectionIndex,
                                    spans = block.spans,
                                    topSpacing = BlockTopGap,
                                ),
                            )
                        }
                    }

                    is LegalBlock.Callout -> {
                        items.add(
                            LegalReadingItem.Callout(
                                key = nextKey++,
                                sectionIndex = sectionIndex,
                                blocks = block.blocks,
                                topSpacing = BlockTopGap,
                            ),
                        )
                    }

                    is LegalBlock.BulletList -> {
                        val useSegmentedCards = block.ordered || block.items.any {
                            it.leadTitle != null ||
                                it.subBullets.isNotEmpty() ||
                                it.trailingParagraphs.isNotEmpty()
                        }
                        if (useSegmentedCards) {
                            val groupSize = block.items.size
                            for (itemIndex in block.items.indices) {
                                items.add(
                                    LegalReadingItem.SegmentedDetailRow(
                                        key = nextKey++,
                                        sectionIndex = sectionIndex,
                                        item = block.items[itemIndex],
                                        ordered = block.ordered,
                                        indexInGroup = itemIndex,
                                        groupSize = groupSize,
                                        topSpacing = if (itemIndex == 0) BlockTopGap else segmentedGap,
                                    ),
                                )
                            }
                        } else {
                            items.add(
                                LegalReadingItem.PlainBulletCard(
                                    key = nextKey++,
                                    sectionIndex = sectionIndex,
                                    items = block.items,
                                    topSpacing = BlockTopGap,
                                ),
                            )
                        }
                    }

                    is LegalBlock.LinkList -> {
                        for (linkIndex in block.items.indices) {
                            val link = block.items[linkIndex]
                            items.add(
                                LegalReadingItem.ExternalLinkRow(
                                    key = nextKey++,
                                    sectionIndex = sectionIndex,
                                    link = link,
                                    iconRes = resolveExternalLinkIcon(link.url),
                                    topSpacing = if (linkIndex == 0) BlockTopGap else ExternalLinkTopGap,
                                ),
                            )
                        }
                    }

                    is LegalBlock.Table -> {
                        val rowCount = block.rows.size
                        for (rowIndex in block.rows.indices) {
                            items.add(
                                LegalReadingItem.TableCardRow(
                                    key = nextKey++,
                                    sectionIndex = sectionIndex,
                                    headers = block.headers,
                                    row = block.rows[rowIndex],
                                    rowIndex = rowIndex,
                                    rowCount = rowCount,
                                    topSpacing = if (rowIndex == 0) BlockTopGap else segmentedGap,
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (crossLink != null && section.id == crossLinkTargetSectionId) {
            items.add(
                LegalReadingItem.InAppCrossLinkRow(
                    key = nextKey++,
                    sectionIndex = sectionIndex,
                    crossLink = crossLink,
                    topSpacing = BlockTopGap,
                ),
            )
        }

        if (section.extractedLinks.isNotEmpty()) {
            for (linkIndex in section.extractedLinks.indices) {
                val link = section.extractedLinks[linkIndex]
                items.add(
                    LegalReadingItem.ExternalLinkRow(
                        key = nextKey++,
                        sectionIndex = sectionIndex,
                        link = link,
                        iconRes = resolveExternalLinkIcon(link.url),
                        topSpacing = if (linkIndex == 0) BlockTopGap else ExternalLinkTopGap,
                    ),
                )
            }
        }
    }

    return LegalDocumentDisplayPlan(
        items = items,
        sectionStartItemIndices = sectionStartItemIndices,
        tocLabels = tocLabels,
        lastSectionIndex = sections.lastIndex.coerceAtLeast(0),
    )
}

/**
 * Hoisted CompositionLocal values, reusable text span styles, and icon painters resolved once at
 * screen root and propagated as a parameter so lazy items perform zero per-item CompositionLocal
 * or resource lookups during scroll and prefetch.
 */
private class LegalReaderResources(
    val colorScheme: ColorScheme,
    val typography: Typography,
    val shapes: Shapes,
    val emblemShape: Shape,
    val cardContainerColor: Color,
    val nestedPlateColor: Color,
    val opensInBrowserLabel: String,
    val codeSpanStyleOnNested: SpanStyle,
    val codeSpanStyleOnCard: SpanStyle,
    val codeSpanStyleOnNotice: SpanStyle,
    val primaryLinkRegular: TextLinkStyles,
    val primaryLinkBold: TextLinkStyles,
    val primaryLinkItalic: TextLinkStyles,
    val primaryLinkBoldItalic: TextLinkStyles,
    val onSecondaryLinkRegular: TextLinkStyles,
    val onSecondaryLinkBold: TextLinkStyles,
    val onSecondaryLinkItalic: TextLinkStyles,
    val onSecondaryLinkBoldItalic: TextLinkStyles,
    val onTertiaryLinkRegular: TextLinkStyles,
    val onTertiaryLinkBold: TextLinkStyles,
    val onTertiaryLinkItalic: TextLinkStyles,
    val onTertiaryLinkBoldItalic: TextLinkStyles,
    val checkPainter: Painter,
    val warningPainter: Painter,
    val openInNewPainter: Painter,
    val privacyTipPainter: Painter,
    val descriptionPainter: Painter,
    val menuBookPainter: Painter,
    val keyPainter: Painter,
    val autoAwesomePainter: Painter,
    val githubPainter: Painter,
    val publicPainter: Painter,
    val visibilityOffPainter: Painter,
    val archivePainter: Painter,
) {
    fun linkStyles(tone: Int, bold: Boolean, italic: Boolean): TextLinkStyles = when (tone) {
        LINK_TONE_ON_SECONDARY -> when {
            bold && italic -> onSecondaryLinkBoldItalic
            bold -> onSecondaryLinkBold
            italic -> onSecondaryLinkItalic
            else -> onSecondaryLinkRegular
        }

        LINK_TONE_ON_TERTIARY -> when {
            bold && italic -> onTertiaryLinkBoldItalic
            bold -> onTertiaryLinkBold
            italic -> onTertiaryLinkItalic
            else -> onTertiaryLinkRegular
        }

        else -> when {
            bold && italic -> primaryLinkBoldItalic
            bold -> primaryLinkBold
            italic -> primaryLinkItalic
            else -> primaryLinkRegular
        }
    }

    fun codeSpanStyle(backgroundColor: Color): SpanStyle = when (backgroundColor) {
        nestedPlateColor -> codeSpanStyleOnNested
        cardContainerColor -> codeSpanStyleOnCard
        colorScheme.surfaceContainerLowest -> codeSpanStyleOnNotice
        else -> codeSpanStyleOnNested.copy(background = backgroundColor)
    }

    fun cachedIconPainterOrNull(@DrawableRes resId: Int): Painter? = when (resId) {
        R.drawable.ic_check -> checkPainter
        R.drawable.ic_warning -> warningPainter
        R.drawable.ic_open_in_new -> openInNewPainter
        R.drawable.ic_privacy_tip -> privacyTipPainter
        R.drawable.ic_description -> descriptionPainter
        R.drawable.ic_menu_book -> menuBookPainter
        R.drawable.ic_key -> keyPainter
        R.drawable.ic_auto_awesome -> autoAwesomePainter
        R.drawable.ic_github -> githubPainter
        R.drawable.ic_public -> publicPainter
        R.drawable.ic_visibility_off -> visibilityOffPainter
        R.drawable.ic_archive -> archivePainter
        else -> null
    }
}

private fun createLinkStyles(color: Color, bold: Boolean, italic: Boolean): TextLinkStyles =
    TextLinkStyles(
        style = SpanStyle(
            color = color,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
            fontStyle = if (italic) FontStyle.Italic else null,
            textDecoration = TextDecoration.Underline,
        ),
    )

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun rememberLegalReaderResources(
    cardContainerColor: Color,
    nestedPlateColor: Color,
    opensInBrowserLabel: String,
): LegalReaderResources {
    val colorScheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val shapes = MaterialTheme.shapes
    val emblemShape = MaterialShapes.Cookie7Sided.toShape()

    val checkPainter = painterResource(R.drawable.ic_check)
    val warningPainter = painterResource(R.drawable.ic_warning)
    val openInNewPainter = painterResource(R.drawable.ic_open_in_new)
    val privacyTipPainter = painterResource(R.drawable.ic_privacy_tip)
    val descriptionPainter = painterResource(R.drawable.ic_description)
    val menuBookPainter = painterResource(R.drawable.ic_menu_book)
    val keyPainter = painterResource(R.drawable.ic_key)
    val autoAwesomePainter = painterResource(R.drawable.ic_auto_awesome)
    val githubPainter = painterResource(R.drawable.ic_github)
    val publicPainter = painterResource(R.drawable.ic_public)
    val visibilityOffPainter = painterResource(R.drawable.ic_visibility_off)
    val archivePainter = painterResource(R.drawable.ic_archive)

    return remember(
        colorScheme,
        typography,
        shapes,
        emblemShape,
        cardContainerColor,
        nestedPlateColor,
        opensInBrowserLabel,
        checkPainter,
        warningPainter,
        openInNewPainter,
        privacyTipPainter,
        descriptionPainter,
        menuBookPainter,
        keyPainter,
        autoAwesomePainter,
        githubPainter,
        publicPainter,
        visibilityOffPainter,
        archivePainter,
    ) {
        val codeBase = SpanStyle(
            fontFamily = DataNumeralSmallStyle.fontFamily,
            fontSize = DataNumeralSmallStyle.fontSize,
            fontFeatureSettings = DataNumeralSmallStyle.fontFeatureSettings,
            color = colorScheme.onSurface,
        )
        LegalReaderResources(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            emblemShape = emblemShape,
            cardContainerColor = cardContainerColor,
            nestedPlateColor = nestedPlateColor,
            opensInBrowserLabel = opensInBrowserLabel,
            codeSpanStyleOnNested = codeBase.copy(background = nestedPlateColor),
            codeSpanStyleOnCard = codeBase.copy(background = cardContainerColor),
            codeSpanStyleOnNotice = codeBase.copy(background = colorScheme.surfaceContainerLowest),
            primaryLinkRegular = createLinkStyles(colorScheme.primary, bold = false, italic = false),
            primaryLinkBold = createLinkStyles(colorScheme.primary, bold = true, italic = false),
            primaryLinkItalic = createLinkStyles(colorScheme.primary, bold = false, italic = true),
            primaryLinkBoldItalic = createLinkStyles(colorScheme.primary, bold = true, italic = true),
            onSecondaryLinkRegular = createLinkStyles(colorScheme.onSecondaryContainer, bold = false, italic = false),
            onSecondaryLinkBold = createLinkStyles(colorScheme.onSecondaryContainer, bold = true, italic = false),
            onSecondaryLinkItalic = createLinkStyles(colorScheme.onSecondaryContainer, bold = false, italic = true),
            onSecondaryLinkBoldItalic = createLinkStyles(colorScheme.onSecondaryContainer, bold = true, italic = true),
            onTertiaryLinkRegular = createLinkStyles(colorScheme.onTertiaryContainer, bold = false, italic = false),
            onTertiaryLinkBold = createLinkStyles(colorScheme.onTertiaryContainer, bold = true, italic = false),
            onTertiaryLinkItalic = createLinkStyles(colorScheme.onTertiaryContainer, bold = false, italic = true),
            onTertiaryLinkBoldItalic = createLinkStyles(colorScheme.onTertiaryContainer, bold = true, italic = true),
            checkPainter = checkPainter,
            warningPainter = warningPainter,
            openInNewPainter = openInNewPainter,
            privacyTipPainter = privacyTipPainter,
            descriptionPainter = descriptionPainter,
            menuBookPainter = menuBookPainter,
            keyPainter = keyPainter,
            autoAwesomePainter = autoAwesomePainter,
            githubPainter = githubPainter,
            publicPainter = publicPainter,
            visibilityOffPainter = visibilityOffPainter,
            archivePainter = archivePainter,
        )
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
internal fun LegalDocumentScreen(
    document: LegalDocument,
    config: LegalScreenConfig,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    initialSectionNumber: Int? = null,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val breakpoints = rememberWindowBreakpoints()
    val isExpandedTwoPane = breakpoints.isExpandedTwoPane
    val horizontalMargin = breakpoints.horizontalMargin

    val displayPlan = remember(document, config) {
        buildLegalDocumentDisplayPlan(document = document, config = config)
    }

    val initialSectionIndex = remember(document, initialSectionNumber) {
        if (initialSectionNumber == null) {
            0
        } else {
            document.sections.indexOfFirst { it.number == initialSectionNumber }.coerceAtLeast(0)
        }
    }
    val initialListIndex = remember(initialSectionNumber, initialSectionIndex, displayPlan) {
        if (initialSectionNumber == null || initialSectionIndex == 0) {
            HERO_LIST_INDEX
        } else {
            displayPlan.jumpTargetItemIndex(initialSectionIndex)
        }
    }
    val contentListState = rememberLazyListState(initialFirstVisibleItemIndex = initialListIndex)
    val compactTocRowState = rememberLazyListState(initialFirstVisibleItemIndex = initialSectionIndex)
    val coroutineScope = rememberCoroutineScope()
    val layoutDirection = LocalLayoutDirection.current

    // Preserves TOC highlight when tapping short bottom sections whose item index cannot reach
    // firstVisibleItemIndex because the LazyColumn hits its bottom bound first.
    var pinnedBottomTocSection by remember { mutableIntStateOf(NO_PINNED_TOC_SECTION) }
    val programmaticJumpTracker = remember { LegalProgrammaticJumpTracker() }

    LaunchedEffect(contentListState) {
        snapshotFlow { contentListState.isScrollInProgress }.collect { scrolling ->
            if (scrolling &&
                programmaticJumpTracker.activeCount == 0 &&
                pinnedBottomTocSection != NO_PINNED_TOC_SECTION
            ) {
                pinnedBottomTocSection = NO_PINNED_TOC_SECTION
            }
        }
    }

    val uriHandler = LocalUriHandler.current
    val snackbarHostState = remember { SnackbarHostState() }
    val noBrowserMessage = stringResource(R.string.settings_external_link_no_browser)
    val opensInBrowserLabel = stringResource(R.string.settings_external_link_opens_browser)
    val openOnlineLabel = stringResource(config.openOnlineActionRes)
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
    val onOpenOnlineDocument = remember(openExternalUrl, config.onlineUrl) {
        { openExternalUrl(config.onlineUrl) }
    }

    // derivedStateOf caches the active section index across flattened items within the same
    // section so scrolling past sibling blocks does not invalidate all TOC chips or snapshotFlow.
    val activeSectionIndexState = remember(contentListState, displayPlan) {
        derivedStateOf {
            val canScrollForward = contentListState.canScrollForward
            val pinned = pinnedBottomTocSection
            if (pinned != NO_PINNED_TOC_SECTION && !canScrollForward) {
                val isVisible = contentListState.layoutInfo.visibleItemsInfo.fastAny { info ->
                    displayPlan.sectionIndexForItem(info.index) == pinned
                }
                if (isVisible) {
                    return@derivedStateOf pinned.coerceIn(0, displayPlan.lastSectionIndex)
                }
            }
            val firstVisibleIndex = contentListState.firstVisibleItemIndex
            if (!canScrollForward && firstVisibleIndex > HERO_LIST_INDEX) {
                return@derivedStateOf displayPlan.lastSectionIndex
            }
            displayPlan.sectionIndexForItem(firstVisibleIndex)
        }
    }

    val onJumpToSection: (Int) -> Unit = remember(contentListState, coroutineScope, displayPlan) {
        { sectionIndex ->
            val targetItem = displayPlan.jumpTargetItemIndex(sectionIndex)
            pinnedBottomTocSection = sectionIndex
            coroutineScope.launch {
                programmaticJumpTracker.activeCount++
                try {
                    contentListState.animateScrollToItem(targetItem)
                } finally {
                    programmaticJumpTracker.activeCount--
                }
            }
        }
    }

    val isDark = KcalioTheme.isDark
    val cardContainerColor = if (isExpandedTwoPane) {
        if (isDark) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        }
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val nestedPlateColor = if (isExpandedTwoPane) {
        if (isDark) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val readerResources = rememberLegalReaderResources(
        cardContainerColor = cardContainerColor,
        nestedPlateColor = nestedPlateColor,
        opensInBrowserLabel = opensInBrowserLabel,
    )

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = readerResources.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            val subtitleText = document.metadata.lastUpdatedShort
                ?: document.metadata.lastUpdated
            MediumFlexibleTopAppBar(
                title = {
                    Text(
                        text = stringResource(config.topBarTitleRes),
                        maxLines = config.topBarTitleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                subtitle = subtitleText?.let { date ->
                    {
                        Text(
                            text = stringResource(config.subtitleFormatRes, date),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
                            onClick = onOpenOnlineDocument,
                            shapes = IconButtonDefaults.shapes(),
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            Icon(
                                painter = readerResources.openInNewPainter,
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
                    ExpandedIdentityCard(
                        metadata = document.metadata,
                        config = config,
                        resources = readerResources,
                    )

                    ExpandedTableOfContents(
                        sections = document.sections,
                        tocLabels = displayPlan.tocLabels,
                        activeSectionIndexState = activeSectionIndexState,
                        resources = readerResources,
                        onSelectSection = onJumpToSection,
                    )

                    SettingsExternalLinkRow(
                        title = stringResource(config.readOnlineTitleRes),
                        urlLabel = config.onlineDisplayHost,
                        leadingIconRes = R.drawable.ic_github,
                        opensInBrowserLabel = opensInBrowserLabel,
                        onClick = onOpenOnlineDocument,
                    )

                    Spacer(modifier = Modifier.height(24.dp + bottomInset))
                }

                Surface(
                    shape = LegalExpandedReadingPaneShape,
                    color = readerResources.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    LegalDocumentReadingList(
                        document = document,
                        config = config,
                        displayPlan = displayPlan,
                        resources = readerResources,
                        listState = contentListState,
                        maxContentWidthDp = 520,
                        showHeroMetadataPills = false,
                        contentPadding = PaddingValues(
                            start = 28.dp,
                            top = 24.dp,
                            end = 28.dp,
                            bottom = 32.dp + bottomInset,
                        ),
                        onOpenExternalUrl = openExternalUrl,
                    )
                }
            }
        } else {
            Column(modifier = contentModifier) {
                if (document.sections.isNotEmpty()) {
                    CompactSectionJumpBar(
                        sections = document.sections,
                        tocLabels = displayPlan.tocLabels,
                        tocRowState = compactTocRowState,
                        activeSectionIndexState = activeSectionIndexState,
                        horizontalPadding = horizontalMargin,
                        resources = readerResources,
                        onSelectSection = onJumpToSection,
                    )
                }

                LegalDocumentReadingList(
                    document = document,
                    config = config,
                    displayPlan = displayPlan,
                    resources = readerResources,
                    listState = contentListState,
                    maxContentWidthDp = if (breakpoints.isWideSinglePane) 420 else null,
                    showHeroMetadataPills = true,
                    contentPadding = PaddingValues(
                        start = horizontalMargin,
                        top = 12.dp,
                        end = horizontalMargin,
                        bottom = 32.dp + bottomInset,
                    ),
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
    sections: List<LegalSection>,
    tocLabels: List<String>,
    tocRowState: LazyListState,
    activeSectionIndexState: State<Int>,
    horizontalPadding: Dp,
    resources: LegalReaderResources,
    onSelectSection: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(tocRowState, activeSectionIndexState) {
        snapshotFlow { activeSectionIndexState.value }
            .collectLatest { activeIndex ->
                val targetIndex = (activeIndex - 1).coerceAtLeast(0)
                if (tocRowState.firstVisibleItemIndex != targetIndex ||
                    tocRowState.firstVisibleItemScrollOffset != 0
                ) {
                    tocRowState.animateScrollToItem(index = targetIndex)
                }
            }
    }

    val chipColors = FilterChipDefaults.tonalFilterChipColors()

    LazyRow(
        state = tocRowState,
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .horizontalFadingEdge(
                listState = tocRowState,
                surfaceColor = resources.colorScheme.surface,
            ),
    ) {
        itemsIndexed(
            items = sections,
            key = { _, section -> section.number },
            contentType = { _, _ -> 0 },
        ) { index, section ->
            LegalTocFilterChip(
                index = index,
                numberLabel = section.numberLabel,
                label = tocLabels[index],
                activeSectionIndexState = activeSectionIndexState,
                checkPainter = resources.checkPainter,
                labelStyle = resources.typography.labelLarge,
                chipColors = chipColors,
                onSelectSection = onSelectSection,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LegalTocFilterChip(
    index: Int,
    numberLabel: String,
    label: String,
    activeSectionIndexState: State<Int>,
    checkPainter: Painter,
    labelStyle: TextStyle,
    chipColors: SelectableChipColors,
    onSelectSection: (Int) -> Unit,
) {
    val isSelected by remember(index, activeSectionIndexState) {
        computedStateOf { activeSectionIndexState.value == index }
    }
    FilterChip(
        selected = isSelected,
        onClick = { onSelectSection(index) },
        shapes = FilterChipDefaults.shapes(),
        colors = chipColors,
        leadingIcon = if (isSelected) {
            {
                Icon(
                    painter = checkPainter,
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
                    text = numberLabel,
                    style = DataNumeralSmallStyle,
                    maxLines = 1,
                )
                Text(
                    text = label,
                    style = labelStyle,
                    maxLines = 1,
                )
            }
        },
        modifier = Modifier.semantics { role = Role.RadioButton },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpandedIdentityCard(
    metadata: LegalDocumentMetadata,
    config: LegalScreenConfig,
    resources: LegalReaderResources,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    val badgeBg = accentContainerColor(config.accentTone, colorScheme)
    val badgeFg = onAccentContainerColor(config.accentTone, colorScheme)
    val heroIconPainter = resources.cachedIconPainterOrNull(config.heroIconRes)
        ?: painterResource(config.heroIconRes)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colorScheme.surfaceContainerLow, resources.shapes.extraLarge)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = heroIconPainter,
                contentDescription = null,
                tint = badgeFg,
                modifier = Modifier
                    .size(48.dp)
                    .background(badgeBg, resources.emblemShape)
                    .padding(12.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = metadata.appName ?: stringResource(R.string.app_name),
                    style = resources.typography.titleLarge,
                    color = colorScheme.onSurface,
                )
                metadata.packageName?.let { pkg ->
                    Text(
                        text = pkg,
                        style = DataNumeralSmallStyle,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            metadata.effectiveDate?.let { effective ->
                MetadataKeyValueRow(
                    label = stringResource(R.string.privacy_policy_effective_label),
                    value = effective,
                    resources = resources,
                )
            }
            metadata.lastUpdated?.let { updated ->
                MetadataKeyValueRow(
                    label = stringResource(R.string.privacy_policy_updated_label),
                    value = updated,
                    resources = resources,
                )
            }
            metadata.licenseShortName?.let { license ->
                MetadataKeyValueRow(
                    label = stringResource(R.string.terms_of_use_license_label),
                    value = license,
                    resources = resources,
                )
            }
            for (index in metadata.extraFields.indices) {
                val field = metadata.extraFields[index]
                MetadataKeyValueRow(
                    label = field.label,
                    value = field.value,
                    resources = resources,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpandedTableOfContents(
    sections: List<LegalSection>,
    tocLabels: List<String>,
    activeSectionIndexState: State<Int>,
    resources: LegalReaderResources,
    onSelectSection: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.privacy_policy_contents_heading),
            style = resources.typography.titleMediumEmphasized,
            color = resources.colorScheme.onSurface,
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .semantics { heading() },
        )

        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (index in sections.indices) {
                val section = sections[index]
                ExpandedLegalTocRow(
                    index = index,
                    numberLabel = section.numberLabel,
                    label = tocLabels[index],
                    activeSectionIndexState = activeSectionIndexState,
                    resources = resources,
                    onSelectSection = onSelectSection,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ExpandedLegalTocRow(
    index: Int,
    numberLabel: String,
    label: String,
    activeSectionIndexState: State<Int>,
    resources: LegalReaderResources,
    onSelectSection: (Int) -> Unit,
) {
    val isSelected by remember(index, activeSectionIndexState) {
        computedStateOf { activeSectionIndexState.value == index }
    }
    val colorScheme = resources.colorScheme
    val container = if (isSelected) {
        colorScheme.secondaryContainer
    } else {
        Color.Transparent
    }
    val contentColor = if (isSelected) {
        colorScheme.onSecondaryContainer
    } else {
        colorScheme.onSurfaceVariant
    }
    val numberBg = if (isSelected) {
        colorScheme.surfaceContainerLowest
    } else {
        colorScheme.surfaceContainerHigh
    }
    val numberFg = if (isSelected) {
        colorScheme.primary
    } else {
        colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(LegalTocRowShape)
            .background(container)
            .clickable(role = Role.Tab) { onSelectSection(index) }
            .semantics { selected = isSelected }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = numberLabel,
            style = DataNumeralSmallStyle,
            color = numberFg,
            modifier = Modifier
                .background(numberBg, LegalCodeTokenChipShape)
                .padding(horizontal = 7.dp, vertical = 3.dp),
        )
        Text(
            text = label,
            style = if (isSelected) {
                resources.typography.bodyMediumEmphasized
            } else {
                resources.typography.bodyMedium
            },
            color = contentColor,
        )
    }
}

@Composable
private fun LegalDocumentReadingList(
    document: LegalDocument,
    config: LegalScreenConfig,
    displayPlan: LegalDocumentDisplayPlan,
    resources: LegalReaderResources,
    listState: LazyListState,
    maxContentWidthDp: Int?,
    showHeroMetadataPills: Boolean,
    contentPadding: PaddingValues,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val baseItemModifier = remember(maxContentWidthDp) {
        if (maxContentWidthDp != null) {
            Modifier
                .widthIn(max = maxContentWidthDp.dp)
                .fillMaxWidth()
        } else {
            Modifier.fillMaxWidth()
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = contentPadding,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxSize(),
    ) {
        itemsIndexed(
            items = displayPlan.items,
            key = { _, item -> item.key },
            contentType = { _, item -> item.contentType },
        ) { _, item ->
            val itemModifier = if (item.topSpacing > 0.dp) {
                baseItemModifier.padding(top = item.topSpacing)
            } else {
                baseItemModifier
            }

            when (item) {
                is LegalReadingItem.Hero -> {
                    LegalHeroCard(
                        document = document,
                        config = config,
                        resources = resources,
                        showMetadataPills = showHeroMetadataPills,
                        onOpenExternalUrl = onOpenExternalUrl,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.SectionHeader -> {
                    LegalSectionHeader(
                        numberLabel = item.numberLabel,
                        title = item.title,
                        resources = resources,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.SecondaryProseNotice -> {
                    LegalSecondaryProseNoticeCard(
                        paragraphs = item.paragraphs,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.SubsectionHeading -> {
                    LegalSubsectionHeading(
                        code = item.code,
                        title = item.plainTitle,
                        resources = resources,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.StandaloneBoldHeading -> {
                    LegalStandaloneBoldHeading(
                        headingText = item.headingText,
                        resources = resources,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.Paragraph -> {
                    LegalRichText(
                        spans = item.spans,
                        style = resources.typography.bodyMedium,
                        color = resources.colorScheme.onSurfaceVariant,
                        codeBackgroundColor = resources.nestedPlateColor,
                        linkTone = LINK_TONE_PRIMARY,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.Callout -> {
                    LegalCalloutCard(
                        blocks = item.blocks,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.SegmentedDetailRow -> {
                    LegalSegmentedDetailCardRow(
                        item = item.item,
                        ordered = item.ordered,
                        indexInGroup = item.indexInGroup,
                        groupSize = item.groupSize,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.PlainBulletCard -> {
                    LegalPlainBulletCard(
                        items = item.items,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.TableCardRow -> {
                    LegalTableCardRow(
                        headers = item.headers,
                        row = item.row,
                        rowIndex = item.rowIndex,
                        rowCount = item.rowCount,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.InAppCrossLinkRow -> {
                    LegalInAppCrossLinkCard(
                        crossLink = item.crossLink,
                        resources = resources,
                        modifier = itemModifier,
                    )
                }

                is LegalReadingItem.ExternalLinkRow -> {
                    LegalExternalLinkRow(
                        link = item.link,
                        iconRes = item.iconRes,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                        modifier = itemModifier,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun LegalHeroCard(
    document: LegalDocument,
    config: LegalScreenConfig,
    resources: LegalReaderResources,
    showMetadataPills: Boolean,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    val typography = resources.typography
    val badgeBg = accentContainerColor(config.accentTone, colorScheme)
    val badgeFg = onAccentContainerColor(config.accentTone, colorScheme)
    val heroIconPainter = resources.cachedIconPainterOrNull(config.heroIconRes)
        ?: painterResource(config.heroIconRes)

    Column(
        modifier = modifier
            .background(resources.cardContainerColor, resources.shapes.extraLarge)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                painter = heroIconPainter,
                contentDescription = null,
                tint = badgeFg,
                modifier = Modifier
                    .size(48.dp)
                    .background(badgeBg, resources.emblemShape)
                    .padding(12.dp),
            )
            Text(
                text = stringResource(config.heroTitleRes),
                style = typography.headlineSmall,
                color = colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }

        if (showMetadataPills) {
            val metadata = document.metadata
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                metadata.packageName?.let { pkg ->
                    LegalTokenPill(
                        text = pkg,
                        backgroundColor = resources.nestedPlateColor,
                        textColor = colorScheme.onSurface,
                    )
                }
                metadata.effectiveDate?.let { effective ->
                    LegalTokenPill(
                        text = stringResource(R.string.privacy_policy_effective_pill_format, effective),
                        backgroundColor = resources.nestedPlateColor,
                        textColor = colorScheme.onSurface,
                    )
                }
                metadata.licenseShortName?.let { license ->
                    LegalTokenPill(
                        text = license,
                        backgroundColor = resources.nestedPlateColor,
                        textColor = colorScheme.onSurface,
                    )
                }
            }
        }

        for (blockIndex in document.heroPreambleBlocks.indices) {
            when (val block = document.heroPreambleBlocks[blockIndex]) {
                is LegalBlock.Paragraph -> {
                    LegalRichText(
                        spans = block.spans,
                        style = typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                        codeBackgroundColor = resources.nestedPlateColor,
                        linkTone = LINK_TONE_PRIMARY,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                    )
                }

                is LegalBlock.BulletList -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (itemIndex in block.items.indices) {
                            val item = block.items[itemIndex]
                            val iconRes = config.heroBulletIcons.getOrElse(itemIndex) {
                                config.heroIconRes
                            }
                            val bulletPainter = resources.cachedIconPainterOrNull(iconRes)
                                ?: painterResource(iconRes)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(resources.nestedPlateColor, resources.shapes.large)
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    painter = bulletPainter,
                                    contentDescription = null,
                                    tint = badgeFg,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .background(badgeBg, CircleShape)
                                        .padding(8.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    if (item.leadTitle != null) {
                                        Text(
                                            text = item.leadTitle,
                                            style = typography.titleSmallEmphasized,
                                            color = colorScheme.onSurface,
                                        )
                                    }
                                    if (item.bodySpans.isNotEmpty()) {
                                        LegalRichText(
                                            spans = item.bodySpans,
                                            style = typography.bodySmall,
                                            color = colorScheme.onSurfaceVariant,
                                            codeBackgroundColor = resources.cardContainerColor,
                                            linkTone = LINK_TONE_PRIMARY,
                                            resources = resources,
                                            onOpenExternalUrl = onOpenExternalUrl,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                is LegalBlock.Callout -> {
                    LegalCalloutCard(
                        blocks = block.blocks,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                    )
                }

                else -> Unit
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LegalSecondaryProseNoticeCard(
    paragraphs: List<LegalBlock.Paragraph>,
    resources: LegalReaderResources,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    val typography = resources.typography

    Column(
        modifier = modifier
            .background(colorScheme.secondaryContainer, resources.shapes.extraLarge)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (index in paragraphs.indices) {
            LegalRichText(
                spans = paragraphs[index].spans,
                style = if (index == 0 && paragraphs.size > 1) {
                    typography.titleSmallEmphasized
                } else {
                    typography.bodyMedium
                },
                color = colorScheme.onSecondaryContainer,
                codeBackgroundColor = colorScheme.surfaceContainerLowest,
                linkTone = LINK_TONE_ON_SECONDARY,
                resources = resources,
                onOpenExternalUrl = onOpenExternalUrl,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LegalStandaloneBoldHeading(
    headingText: String,
    resources: LegalReaderResources,
    modifier: Modifier = Modifier,
) {
    Text(
        text = headingText,
        style = resources.typography.titleMediumEmphasized,
        color = resources.colorScheme.onSurface,
        modifier = modifier
            .padding(top = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun LegalSectionHeader(
    numberLabel: String,
    title: String,
    resources: LegalReaderResources,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = numberLabel,
            style = DataNumeralSmallStyle,
            color = colorScheme.onSecondaryContainer,
            modifier = Modifier
                .background(colorScheme.secondaryContainer, LegalSectionNumberBadgeShape)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Text(
            text = title,
            style = resources.typography.titleLarge,
            color = colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LegalSubsectionHeading(
    code: String?,
    title: String,
    resources: LegalReaderResources,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    Row(
        modifier = modifier
            .padding(top = 4.dp)
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (code != null) {
            Text(
                text = code,
                style = DataNumeralSmallStyle,
                color = colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Text(
            text = title,
            style = resources.typography.titleMediumEmphasized,
            color = colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LegalCalloutCard(
    blocks: List<LegalBlock>,
    resources: LegalReaderResources,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    val typography = resources.typography

    Row(
        modifier = modifier
            .background(colorScheme.tertiaryContainer, LegalCalloutCardShape)
            .padding(16.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = resources.warningPainter,
            contentDescription = null,
            tint = colorScheme.onTertiaryContainer,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (index in blocks.indices) {
                when (val block = blocks[index]) {
                    is LegalBlock.Paragraph -> {
                        LegalRichText(
                            spans = block.spans,
                            style = typography.bodyMedium,
                            color = colorScheme.onTertiaryContainer,
                            codeBackgroundColor = resources.nestedPlateColor,
                            linkTone = LINK_TONE_ON_TERTIARY,
                            resources = resources,
                            onOpenExternalUrl = onOpenExternalUrl,
                        )
                    }

                    is LegalBlock.BulletList -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (itemIndex in block.items.indices) {
                                val item = block.items[itemIndex]
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Text(
                                        text = if (block.ordered) "${itemIndex + 1}." else "•",
                                        style = typography.bodySmallEmphasized,
                                        color = colorScheme.onTertiaryContainer,
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        item.leadTitle?.let { title ->
                                            Text(
                                                text = title,
                                                style = typography.titleSmallEmphasized,
                                                color = colorScheme.onTertiaryContainer,
                                            )
                                        }
                                        if (item.bodySpans.isNotEmpty()) {
                                            LegalRichText(
                                                spans = item.bodySpans,
                                                style = typography.bodySmall,
                                                color = colorScheme.onTertiaryContainer,
                                                codeBackgroundColor = resources.nestedPlateColor,
                                                linkTone = LINK_TONE_ON_TERTIARY,
                                                resources = resources,
                                                onOpenExternalUrl = onOpenExternalUrl,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LegalSegmentedDetailCardRow(
    item: LegalListItem,
    ordered: Boolean,
    indexInGroup: Int,
    groupSize: Int,
    resources: LegalReaderResources,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    val typography = resources.typography
    val shape = settingsSegmentedShape(index = indexInGroup, count = groupSize)

    Row(
        modifier = modifier
            .background(resources.cardContainerColor, shape)
            .padding(16.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (ordered) {
            Text(
                text = "${indexInGroup + 1}",
                style = DataNumeralSmallStyle,
                color = colorScheme.onSecondaryContainer,
                modifier = Modifier
                    .background(colorScheme.secondaryContainer, CircleShape)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (item.leadTitle != null) {
                Text(
                    text = item.leadTitle,
                    style = typography.titleSmallEmphasized,
                    color = colorScheme.onSurface,
                )
            }
            if (item.bodySpans.isNotEmpty()) {
                LegalRichText(
                    spans = item.bodySpans,
                    style = typography.bodySmall,
                    color = if (item.leadTitle != null) {
                        colorScheme.onSurfaceVariant
                    } else {
                        colorScheme.onSurface
                    },
                    codeBackgroundColor = resources.nestedPlateColor,
                    linkTone = LINK_TONE_PRIMARY,
                    resources = resources,
                    onOpenExternalUrl = onOpenExternalUrl,
                )
            }
            if (item.subBullets.isNotEmpty()) {
                Column(
                    modifier = Modifier.padding(top = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (subIndex in item.subBullets.indices) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = "•",
                                style = typography.bodySmallEmphasized,
                                color = colorScheme.primary,
                            )
                            LegalRichText(
                                spans = item.subBullets[subIndex],
                                style = typography.bodySmall,
                                color = colorScheme.onSurface,
                                codeBackgroundColor = resources.nestedPlateColor,
                                linkTone = LINK_TONE_PRIMARY,
                                resources = resources,
                                onOpenExternalUrl = onOpenExternalUrl,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
            if (item.trailingParagraphs.isNotEmpty()) {
                if (item.subBullets.isNotEmpty()) {
                    HorizontalDivider(
                        color = colorScheme.outlineVariant,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
                for (paraIndex in item.trailingParagraphs.indices) {
                    val paraSpans = item.trailingParagraphs[paraIndex]
                    val singleCode = paraSpans.singleOrNull() as? LegalInlineSpan.Code
                    if (singleCode != null) {
                        Text(
                            text = formatWrappableToken(singleCode.code),
                            style = DataNumeralSmallStyle,
                            color = colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(resources.nestedPlateColor, resources.shapes.medium)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    } else {
                        LegalRichText(
                            spans = paraSpans,
                            style = typography.bodySmall,
                            color = colorScheme.onSurface,
                            codeBackgroundColor = resources.nestedPlateColor,
                            linkTone = LINK_TONE_PRIMARY,
                            resources = resources,
                            onOpenExternalUrl = onOpenExternalUrl,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegalPlainBulletCard(
    items: List<LegalListItem>,
    resources: LegalReaderResources,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    val typography = resources.typography

    Column(
        modifier = modifier
            .background(resources.cardContainerColor, resources.shapes.extraLarge)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (index in items.indices) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "•",
                    style = typography.bodyMedium,
                    color = colorScheme.primary,
                )
                LegalRichText(
                    spans = items[index].bodySpans,
                    style = typography.bodySmall,
                    color = colorScheme.onSurface,
                    codeBackgroundColor = resources.nestedPlateColor,
                    linkTone = LINK_TONE_PRIMARY,
                    resources = resources,
                    onOpenExternalUrl = onOpenExternalUrl,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LegalTableCardRow(
    headers: List<String>,
    row: List<List<LegalInlineSpan>>,
    rowIndex: Int,
    rowCount: Int,
    resources: LegalReaderResources,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    val typography = resources.typography
    val shape: Shape = settingsSegmentedShape(index = rowIndex, count = rowCount)

    Column(
        modifier = modifier
            .background(resources.cardContainerColor, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val primaryCell = row.firstOrNull().orEmpty()
        val singleCodePrimary = primaryCell.singleOrNull() as? LegalInlineSpan.Code
        if (singleCodePrimary != null) {
            LegalTokenPill(
                text = formatWrappableToken(singleCodePrimary.code),
                backgroundColor = resources.nestedPlateColor,
                textColor = colorScheme.onSurface,
            )
        } else if (primaryCell.isNotEmpty()) {
            LegalRichText(
                spans = primaryCell,
                style = typography.titleSmallEmphasized,
                color = colorScheme.onSurface,
                codeBackgroundColor = resources.nestedPlateColor,
                linkTone = LINK_TONE_PRIMARY,
                resources = resources,
                onOpenExternalUrl = onOpenExternalUrl,
            )
        }

        val isSimpleTwoColumn = headers.size == 2
        for (colIndex in 1 until row.size) {
            val cellSpans = row[colIndex]
            if (cellSpans.isEmpty()) continue
            val headerLabel = headers.getOrNull(colIndex)
            if (isSimpleTwoColumn) {
                LegalRichText(
                    spans = cellSpans,
                    style = typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    codeBackgroundColor = resources.nestedPlateColor,
                    linkTone = LINK_TONE_PRIMARY,
                    resources = resources,
                    onOpenExternalUrl = onOpenExternalUrl,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!headerLabel.isNullOrBlank()) {
                        Text(
                            text = headerLabel,
                            style = typography.labelSmallEmphasized,
                            color = colorScheme.primary,
                        )
                    }
                    LegalRichText(
                        spans = cellSpans,
                        style = typography.bodySmall,
                        color = if (colIndex == row.lastIndex) {
                            colorScheme.onSurfaceVariant
                        } else {
                            colorScheme.onSurface
                        },
                        codeBackgroundColor = resources.nestedPlateColor,
                        linkTone = LINK_TONE_PRIMARY,
                        resources = resources,
                        onOpenExternalUrl = onOpenExternalUrl,
                    )
                }
            }
        }
    }
}

@Composable
private fun LegalInAppCrossLinkCard(
    crossLink: LegalInAppCrossLink,
    resources: LegalReaderResources,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    val badgeBg = accentContainerColor(crossLink.accentTone, colorScheme)
    val badgeFg = onAccentContainerColor(crossLink.accentTone, colorScheme)
    val iconPainter = resources.cachedIconPainterOrNull(crossLink.iconRes)
        ?: painterResource(crossLink.iconRes)

    SettingsSegmentedRow(
        title = stringResource(crossLink.titleRes),
        supportingText = stringResource(crossLink.supportingRes),
        onClick = crossLink.onClick,
        index = 0,
        count = 1,
        modifier = modifier,
        leadingContent = {
            Icon(
                painter = iconPainter,
                contentDescription = null,
                tint = badgeFg,
                modifier = Modifier
                    .size(40.dp)
                    .background(badgeBg, CircleShape)
                    .padding(10.dp),
            )
        },
    )
}

/**
 * Lightweight external-link row using hoisted [LegalReaderResources] and direct icon modifiers
 * (avoiding an extra wrapper `Box` and per-item CompositionLocal/painterResource lookups inside
 * `LazyColumn`).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LegalExternalLinkRow(
    link: LegalExternalLink,
    @DrawableRes iconRes: Int,
    resources: LegalReaderResources,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = resources.colorScheme
    val typography = resources.typography
    val shape = SettingsSegmentedSingleShape
    val leadingPainter = resources.cachedIconPainterOrNull(iconRes)
        ?: painterResource(iconRes)

    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(colorScheme.surfaceContainerLowest)
            .border(
                width = 1.dp,
                color = colorScheme.outlineVariant,
                shape = shape,
            )
            .clickable(role = Role.Button) { onOpenExternalUrl(link.url) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            painter = leadingPainter,
            contentDescription = null,
            tint = colorScheme.onSecondaryContainer,
            modifier = Modifier
                .size(36.dp)
                .background(colorScheme.secondaryContainer, ExternalLinkIconBadgeShape)
                .padding(9.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = link.title,
                style = typography.titleSmallEmphasized,
                color = colorScheme.onSurface,
            )
            if (!link.supportingLabel.isNullOrBlank()) {
                Text(
                    text = link.supportingLabel,
                    style = typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = link.displayHost,
                style = DataNumeralSmallStyle,
                color = colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            painter = resources.openInNewPainter,
            contentDescription = resources.opensInBrowserLabel,
            tint = colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun LegalRichText(
    spans: List<LegalInlineSpan>,
    style: TextStyle,
    color: Color,
    codeBackgroundColor: Color,
    linkTone: Int,
    resources: LegalReaderResources,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Fast path: plain unstyled text renders directly without remember slot or AnnotatedString.
    if (spans.size == 1) {
        val single = spans[0]
        if (single is LegalInlineSpan.Text && !single.bold && !single.italic) {
            Text(
                text = single.text,
                style = style,
                color = color,
                modifier = modifier,
            )
            return
        }
    }

    val codeSpanStyle = resources.codeSpanStyle(codeBackgroundColor)
    val annotated: AnnotatedString = remember(
        spans,
        codeSpanStyle,
        linkTone,
        resources,
        onOpenExternalUrl,
    ) {
        buildAnnotatedString {
            for (index in spans.indices) {
                when (val span = spans[index]) {
                    is LegalInlineSpan.Text -> {
                        when {
                            span.bold && span.italic -> {
                                withStyle(BoldItalicSpanStyle) { append(span.text) }
                            }

                            span.bold -> {
                                withStyle(BoldSpanStyle) { append(span.text) }
                            }

                            span.italic -> {
                                withStyle(ItalicSpanStyle) { append(span.text) }
                            }

                            else -> append(span.text)
                        }
                    }

                    is LegalInlineSpan.Code -> {
                        withStyle(codeSpanStyle) {
                            append('\u00A0')
                            append(formatWrappableToken(span.code))
                            append('\u00A0')
                        }
                    }

                    is LegalInlineSpan.Link -> {
                        withLink(
                            LinkAnnotation.Url(
                                url = span.url,
                                styles = resources.linkStyles(
                                    tone = linkTone,
                                    bold = span.bold,
                                    italic = span.italic,
                                ),
                                linkInteractionListener = { onOpenExternalUrl(span.url) },
                            ),
                        ) {
                            append(span.label)
                        }
                    }
                }
            }
        }
    }

    Text(
        text = annotated,
        style = style,
        color = color,
        modifier = modifier,
    )
}

@Composable
private fun LegalTokenPill(
    text: String,
    backgroundColor: Color,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = DataNumeralSmallStyle,
        color = textColor,
        modifier = modifier
            .background(backgroundColor, LegalCodeTokenChipShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun MetadataKeyValueRow(
    label: String,
    value: String,
    resources: LegalReaderResources,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = resources.typography.labelSmall,
            color = resources.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = DataNumeralSmallStyle,
            color = resources.colorScheme.onSurface,
        )
    }
}

private fun accentContainerColor(tone: LegalAccentTone, colorScheme: ColorScheme): Color =
    when (tone) {
        LegalAccentTone.SECONDARY -> colorScheme.secondaryContainer
        LegalAccentTone.TERTIARY -> colorScheme.tertiaryContainer
    }

private fun onAccentContainerColor(tone: LegalAccentTone, colorScheme: ColorScheme): Color =
    when (tone) {
        LegalAccentTone.SECONDARY -> colorScheme.onSecondaryContainer
        LegalAccentTone.TERTIARY -> colorScheme.onTertiaryContainer
    }

private fun isStandaloneBoldHeading(spans: List<LegalInlineSpan>): Boolean {
    val only = spans.singleOrNull() as? LegalInlineSpan.Text ?: return false
    return only.bold && !only.italic && only.text.length <= 80 && only.text.trimEnd().endsWith(":")
}

private fun formatWrappableToken(token: String): String {
    if (token.indexOf('.') == -1 && token.indexOf('/') == -1) return token
    return token
        .replace(".", ".\u200B")
        .replace("/", "/\u200B")
}

@DrawableRes
private fun resolveExternalLinkIcon(url: String): Int {
    val lower = url.lowercase()
    return when {
        lower.endsWith("privacy_policy.md") || lower.contains("ml-kit/guides") -> R.drawable.ic_privacy_tip
        lower.endsWith("terms_of_use.md") -> R.drawable.ic_description
        lower.endsWith("/license") || lower.contains("gemini-api/terms") -> R.drawable.ic_menu_book
        lower.contains("aistudio.google.com") -> R.drawable.ic_key
        lower.contains("ai.google.dev/gemini-api/docs") -> R.drawable.ic_auto_awesome
        lower.contains("github.com") && !lower.contains("/issues") -> R.drawable.ic_github
        else -> R.drawable.ic_public
    }
}
