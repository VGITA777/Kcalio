package com.kcalio.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

internal val SettingsSegmentedSingleShape = RoundedCornerShape(16.dp)
internal val SettingsSegmentedFirstShape = RoundedCornerShape(
    topStart = 16.dp,
    topEnd = 16.dp,
    bottomStart = 4.dp,
    bottomEnd = 4.dp,
)
internal val SettingsSegmentedMiddleShape = RoundedCornerShape(4.dp)
internal val SettingsSegmentedLastShape = RoundedCornerShape(
    topStart = 4.dp,
    topEnd = 4.dp,
    bottomStart = 16.dp,
    bottomEnd = 16.dp,
)

internal fun settingsSegmentedShape(index: Int, count: Int): Shape = when {
    count <= 1 -> SettingsSegmentedSingleShape
    index == 0 -> SettingsSegmentedFirstShape
    index == count - 1 -> SettingsSegmentedLastShape
    else -> SettingsSegmentedMiddleShape
}

/**
 * Lightweight M3 Expressive segmented settings row.
 *
 * Replaces heavyweight `SegmentedListItem` inside scrolling `LazyColumn`s to eliminate per-row
 * `Surface` / shape-morphing transition overhead during lazy prefetch and theme switches while
 * preserving segmented corner geometry, semantic tonal roles, ripple feedback, and 56dp+ targets.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsSegmentedRow(
    title: String,
    supportingText: String,
    onClick: () -> Unit,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    enabled: Boolean = true,
    supportingStyle: TextStyle = MaterialTheme.typography.bodySmall,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val isSelected = selected == true
    val shape = settingsSegmentedShape(index = index, count = count)
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val supportingColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val leadingColor = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val baseModifier = modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .clip(shape)
        .background(containerColor)
        .clickable(enabled = enabled, onClick = onClick)
    val semanticModifier = if (selected != null) {
        baseModifier.semantics { this.selected = selected }
    } else {
        baseModifier
    }

    Row(
        modifier = semanticModifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (leadingContent != null) {
            CompositionLocalProvider(LocalContentColor provides leadingColor) {
                Box(contentAlignment = Alignment.Center) {
                    leadingContent()
                }
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = if (isSelected) {
                    MaterialTheme.typography.bodyLargeEmphasized
                } else {
                    MaterialTheme.typography.bodyLarge
                },
                color = contentColor,
            )
            Text(
                text = supportingText,
                style = supportingStyle,
                color = supportingColor,
            )
        }
        if (trailingContent != null) {
            CompositionLocalProvider(LocalContentColor provides contentColor) {
                trailingContent()
            }
        }
    }
}
