package com.kcalio.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.kcalio.app.R
import java.time.LocalDate

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun BackupRestoreSection(
    isVaultBusy: Boolean,
    vaultStatusMessage: VaultStatusMessage?,
    onBackupSqlite: (Uri) -> Unit,
    onRestoreSqlite: (Uri) -> Unit,
    onExportJson: (Uri) -> Unit,
    onExportDiaryCsv: (Uri) -> Unit,
    onExportWeightCsv: (Uri) -> Unit,
    onDismissVaultMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingRestoreUriString by rememberSaveable { mutableStateOf<String?>(null) }

    val backupSqliteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-sqlite3"),
    ) { uri ->
        if (uri != null) {
            onBackupSqlite(uri)
        }
    }

    val restoreSqliteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            pendingRestoreUriString = uri.toString()
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            onExportJson(uri)
        }
    }

    val exportDiaryCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            onExportDiaryCsv(uri)
        }
    }

    val exportWeightCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri != null) {
            onExportWeightCsv(uri)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_vault_heading),
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )

        AnimatedVisibility(
            visible = isVaultBusy,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LoadingIndicator(modifier = Modifier.size(22.dp))
                    Text(
                        text = stringResource(R.string.settings_vault_busy),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = vaultStatusMessage != null,
            enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
                expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
            exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
                shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()),
        ) {
            val status = vaultStatusMessage ?: return@AnimatedVisibility
            val containerColor = if (status.isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            }
            val contentColor = if (status.isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            }
            val iconRes = if (status.isError) R.drawable.ic_warning else R.drawable.ic_check

            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = containerColor,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = status.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                        modifier = Modifier.weight(1f),
                    )
                    TooltipBox(
                        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
                            TooltipAnchorPosition.Below,
                        ),
                        tooltip = {
                            PlainTooltip(caretShape = TooltipDefaults.caretShape()) {
                                Text(stringResource(R.string.settings_vault_dismiss))
                            }
                        },
                        state = rememberTooltipState(),
                    ) {
                        IconButton(
                            onClick = onDismissVaultMessage,
                            shapes = IconButtonDefaults.shapes(),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = stringResource(R.string.settings_vault_dismiss),
                                tint = contentColor,
                            )
                        }
                    }
                }
            }
        }

        val itemColors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.settings_vault_backup_subheading),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SegmentedListItem(
                    onClick = {
                        val dateStamp = LocalDate.now().toString()
                        backupSqliteLauncher.launch("kcalio-backup-$dateStamp.sqlite")
                    },
                    enabled = !isVaultBusy,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                    colors = itemColors,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_archive),
                            contentDescription = null,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(R.string.settings_vault_backup_sqlite_summary),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                ) {
                    Text(stringResource(R.string.settings_vault_backup_sqlite_title))
                }

                SegmentedListItem(
                    onClick = {
                        restoreSqliteLauncher.launch(
                            arrayOf(
                                "application/x-sqlite3",
                                "application/vnd.sqlite3",
                                "application/octet-stream",
                                "*/*",
                            ),
                        )
                    },
                    enabled = !isVaultBusy,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                    colors = itemColors,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_history),
                            contentDescription = null,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(R.string.settings_vault_restore_sqlite_summary),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                ) {
                    Text(stringResource(R.string.settings_vault_restore_sqlite_title))
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.settings_vault_export_subheading),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SegmentedListItem(
                    onClick = {
                        val dateStamp = LocalDate.now().toString()
                        exportJsonLauncher.launch("kcalio-export-$dateStamp.json")
                    },
                    enabled = !isVaultBusy,
                    shapes = ListItemDefaults.segmentedShapes(index = 0, count = 3),
                    colors = itemColors,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_nutrition),
                            contentDescription = null,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(R.string.settings_vault_export_json_summary),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                ) {
                    Text(stringResource(R.string.settings_vault_export_json_title))
                }

                SegmentedListItem(
                    onClick = {
                        val dateStamp = LocalDate.now().toString()
                        exportDiaryCsvLauncher.launch("kcalio-diary-$dateStamp.csv")
                    },
                    enabled = !isVaultBusy,
                    shapes = ListItemDefaults.segmentedShapes(index = 1, count = 3),
                    colors = itemColors,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_menu_book),
                            contentDescription = null,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(R.string.settings_vault_export_diary_csv_summary),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                ) {
                    Text(stringResource(R.string.settings_vault_export_diary_csv_title))
                }

                SegmentedListItem(
                    onClick = {
                        val dateStamp = LocalDate.now().toString()
                        exportWeightCsvLauncher.launch("kcalio-weight-$dateStamp.csv")
                    },
                    enabled = !isVaultBusy,
                    shapes = ListItemDefaults.segmentedShapes(index = 2, count = 3),
                    colors = itemColors,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_monitor_weight),
                            contentDescription = null,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = stringResource(R.string.settings_vault_export_weight_csv_summary),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                ) {
                    Text(stringResource(R.string.settings_vault_export_weight_csv_title))
                }
            }
        }
    }

    if (pendingRestoreUriString != null) {
        AlertDialog(
            onDismissRequest = { pendingRestoreUriString = null },
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                )
            },
            title = {
                Text(stringResource(R.string.settings_restore_dialog_title))
            },
            text = {
                Text(stringResource(R.string.settings_restore_dialog_body))
            },
            confirmButton = {
                val buttonHeight = ButtonDefaults.MinHeight
                Button(
                    onClick = {
                        val uri = pendingRestoreUriString?.toUri()
                        pendingRestoreUriString = null
                        if (uri != null) {
                            onRestoreSqlite(uri)
                        }
                    },
                    shapes = ButtonDefaults.shapesFor(buttonHeight),
                    contentPadding = ButtonDefaults.contentPaddingFor(buttonHeight),
                ) {
                    Text(
                        text = stringResource(R.string.settings_restore_dialog_confirm),
                        style = ButtonDefaults.textStyleFor(buttonHeight),
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingRestoreUriString = null },
                ) {
                    Text(stringResource(R.string.settings_restore_dialog_cancel))
                }
            },
        )
    }
}
