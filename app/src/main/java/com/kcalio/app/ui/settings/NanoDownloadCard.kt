package com.kcalio.app.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kcalio.app.R
import com.kcalio.app.domain.model.NanoAvailabilityState
import com.kcalio.app.ui.theme.DataNumeralMediumStyle

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun NanoDownloadCard(
    availabilityState: NanoAvailabilityState,
    onStartDownload: () -> Unit,
    onRefreshStatus: () -> Unit,
    modifier: Modifier = Modifier,
    emphasizePrimaryAction: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.settings_nano_heading),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                    .semantics { heading() },
            )

            NanoStatusPill(state = availabilityState)
        }

        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            val motionScheme = MaterialTheme.motionScheme
            AnimatedContent(
                targetState = availabilityState,
                transitionSpec = {
                    (fadeIn(motionScheme.fastEffectsSpec()) togetherWith
                        fadeOut(motionScheme.fastEffectsSpec())).using(
                        SizeTransform(
                            sizeAnimationSpec = { _, _ -> motionScheme.fastSpatialSpec() },
                        ),
                    )
                },
                label = "nano_availability_content",
            ) { state ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (state) {
                        NanoAvailabilityState.Checking -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                LoadingIndicator(modifier = Modifier.size(20.dp))
                                Text(
                                    text = stringResource(R.string.settings_nano_status_checking),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                NanoRefreshButton(
                                    enabled = true,
                                    onRefreshStatus = onRefreshStatus,
                                )
                            }
                        }

                        NanoAvailabilityState.Available -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_nano_available_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                NanoRefreshButton(
                                    enabled = true,
                                    onRefreshStatus = onRefreshStatus,
                                )
                            }
                        }

                        NanoAvailabilityState.Downloadable -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_nano_downloadable_body),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                NanoRefreshButton(
                                    enabled = true,
                                    onRefreshStatus = onRefreshStatus,
                                )
                            }
                            val buttonHeight = ButtonDefaults.MinHeight
                            if (emphasizePrimaryAction) {
                                Button(
                                    onClick = onStartDownload,
                                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_auto_awesome),
                                        contentDescription = null,
                                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.settings_nano_download_cta),
                                        style = ButtonDefaults.textStyleFor(buttonHeight),
                                    )
                                }
                            } else {
                                FilledTonalButton(
                                    onClick = onStartDownload,
                                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_auto_awesome),
                                        contentDescription = null,
                                        modifier = Modifier.size(ButtonDefaults.iconSizeFor(buttonHeight)),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.settings_nano_download_cta),
                                        style = ButtonDefaults.textStyleFor(buttonHeight),
                                    )
                                }
                            }
                        }

                        is NanoAvailabilityState.Downloading -> {
                            val progressLabel = formatDownloadedBytes(state.totalBytesDownloaded)
                            Text(
                                text = stringResource(R.string.settings_nano_downloading_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            LinearWavyProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        contentDescription = progressLabel
                                    },
                            )
                            Text(
                                text = progressLabel,
                                style = DataNumeralMediumStyle,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }

                        is NanoAvailabilityState.Unavailable -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_warning),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = state.reason?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.settings_nano_unavailable_default),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                NanoRefreshButton(
                                    enabled = true,
                                    onRefreshStatus = onRefreshStatus,
                                )
                            }
                        }

                        is NanoAvailabilityState.DownloadFailed -> {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.errorContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_warning),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = state.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val buttonHeight = ButtonDefaults.MinHeight
                                FilledTonalButton(
                                    onClick = onStartDownload,
                                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_nano_retry_cta),
                                        style = ButtonDefaults.textStyleFor(buttonHeight),
                                    )
                                }
                                NanoRefreshButton(
                                    enabled = true,
                                    onRefreshStatus = onRefreshStatus,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun NanoRefreshButton(
    enabled: Boolean,
    onRefreshStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            TooltipAnchorPosition.Below,
        ),
        tooltip = {
            PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                Text(stringResource(R.string.settings_nano_refresh))
            }
        },
        state = rememberTooltipState(),
    ) {
        IconButton(
            onClick = onRefreshStatus,
            enabled = enabled,
            shapes = IconButtonDefaults.shapes(),
            modifier = modifier,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_refresh),
                contentDescription = stringResource(R.string.settings_nano_refresh),
            )
        }
    }
}

@Composable
private fun NanoStatusPill(
    state: NanoAvailabilityState,
    modifier: Modifier = Modifier,
) {
    val (containerColor, contentColor, label) = when (state) {
        NanoAvailabilityState.Checking -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
            stringResource(R.string.settings_nano_status_checking),
        )

        NanoAvailabilityState.Available -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            stringResource(R.string.settings_nano_status_available),
        )

        NanoAvailabilityState.Downloadable -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            stringResource(R.string.settings_nano_status_downloadable),
        )

        is NanoAvailabilityState.Downloading -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            stringResource(R.string.settings_nano_status_downloading),
        )

        is NanoAvailabilityState.Unavailable -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
            stringResource(R.string.settings_nano_status_unavailable),
        )

        is NanoAvailabilityState.DownloadFailed -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            stringResource(R.string.settings_nano_status_failed),
        )
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (state is NanoAvailabilityState.Available) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
            )
        }
    }
}

@Composable
private fun formatDownloadedBytes(totalBytes: Long?): String {
    if (totalBytes == null || totalBytes <= 0L) {
        return stringResource(R.string.settings_nano_downloading_preparing)
    }
    return if (totalBytes < 1_048_576L) {
        val kb = (totalBytes / 1024L).coerceAtLeast(1L)
        stringResource(R.string.settings_nano_downloading_progress_kb, kb)
    } else {
        val mb = totalBytes.toDouble() / (1024.0 * 1024.0)
        stringResource(R.string.settings_nano_downloading_progress_mb, mb)
    }
}
