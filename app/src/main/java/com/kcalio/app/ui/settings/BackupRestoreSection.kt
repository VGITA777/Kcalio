package com.kcalio.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.kcalio.app.R
import java.time.LocalDate

/**
 * Screen-level holder for backup/export `ActivityResultLauncher`s so they are registered once
 * at `SettingsScreen` root rather than re-registering on every `LazyColumn` scroll pass.
 */
class SettingsVaultLaunchers(
    val launchBackupSqlite: () -> Unit,
    val launchRestoreSqlite: () -> Unit,
    val launchExportJson: () -> Unit,
    val launchExportDiaryCsv: () -> Unit,
    val launchExportWeightCsv: () -> Unit,
)

@Composable
internal fun rememberSettingsVaultLaunchers(
    onBackupSqlite: (Uri) -> Unit,
    onRestoreUriPicked: (Uri) -> Unit,
    onExportJson: (Uri) -> Unit,
    onExportDiaryCsv: (Uri) -> Unit,
    onExportWeightCsv: (Uri) -> Unit,
): SettingsVaultLaunchers {
    val currentBackup by rememberUpdatedState(onBackupSqlite)
    val currentRestorePicked by rememberUpdatedState(onRestoreUriPicked)
    val currentExportJson by rememberUpdatedState(onExportJson)
    val currentExportDiaryCsv by rememberUpdatedState(onExportDiaryCsv)
    val currentExportWeightCsv by rememberUpdatedState(onExportWeightCsv)

    val backupSqliteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-sqlite3"),
    ) { uri -> if (uri != null) currentBackup(uri) }

    val restoreSqliteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) currentRestorePicked(uri) }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> if (uri != null) currentExportJson(uri) }

    val exportDiaryCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> if (uri != null) currentExportDiaryCsv(uri) }

    val exportWeightCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> if (uri != null) currentExportWeightCsv(uri) }

    return remember(
        backupSqliteLauncher,
        restoreSqliteLauncher,
        exportJsonLauncher,
        exportDiaryCsvLauncher,
        exportWeightCsvLauncher,
    ) {
        SettingsVaultLaunchers(
            launchBackupSqlite = {
                backupSqliteLauncher.launch("kcalio-backup-${LocalDate.now()}.sqlite")
            },
            launchRestoreSqlite = {
                restoreSqliteLauncher.launch(RESTORE_MIME_TYPES)
            },
            launchExportJson = {
                exportJsonLauncher.launch("kcalio-export-${LocalDate.now()}.json")
            },
            launchExportDiaryCsv = {
                exportDiaryCsvLauncher.launch("kcalio-diary-${LocalDate.now()}.csv")
            },
            launchExportWeightCsv = {
                exportWeightCsvLauncher.launch("kcalio-weight-${LocalDate.now()}.csv")
            },
        )
    }
}

private val RESTORE_MIME_TYPES = arrayOf(
    "application/x-sqlite3",
    "application/vnd.sqlite3",
    "application/octet-stream",
    "*/*",
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    hoistedLaunchers: SettingsVaultLaunchers? = null,
    showHeader: Boolean = true,
) {
    var localPendingRestoreUriString by rememberSaveable { mutableStateOf<String?>(null) }

    val launchers = hoistedLaunchers ?: rememberSettingsVaultLaunchers(
        onBackupSqlite = onBackupSqlite,
        onRestoreUriPicked = { uri -> localPendingRestoreUriString = uri.toString() },
        onExportJson = onExportJson,
        onExportDiaryCsv = onExportDiaryCsv,
        onExportWeightCsv = onExportWeightCsv,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showHeader) {
            Text(
                text = stringResource(R.string.settings_vault_heading),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
        }

        if (isVaultBusy) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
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

        if (vaultStatusMessage != null) {
            val containerColor = if (vaultStatusMessage.isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.secondaryContainer
            }
            val contentColor = if (vaultStatusMessage.isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            }
            val iconRes = if (vaultStatusMessage.isError) R.drawable.ic_warning else R.drawable.ic_check

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(containerColor)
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
                    text = vaultStatusMessage.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                    modifier = Modifier.weight(1f),
                )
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

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.settings_vault_backup_subheading),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SettingsSegmentedRow(
                    title = stringResource(R.string.settings_vault_backup_sqlite_title),
                    supportingText = stringResource(R.string.settings_vault_backup_sqlite_summary),
                    onClick = launchers.launchBackupSqlite,
                    enabled = !isVaultBusy,
                    index = 0,
                    count = 2,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_archive),
                            contentDescription = null,
                        )
                    },
                )

                SettingsSegmentedRow(
                    title = stringResource(R.string.settings_vault_restore_sqlite_title),
                    supportingText = stringResource(R.string.settings_vault_restore_sqlite_summary),
                    onClick = launchers.launchRestoreSqlite,
                    enabled = !isVaultBusy,
                    index = 1,
                    count = 2,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_history),
                            contentDescription = null,
                        )
                    },
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.settings_vault_export_subheading),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SettingsSegmentedRow(
                    title = stringResource(R.string.settings_vault_export_json_title),
                    supportingText = stringResource(R.string.settings_vault_export_json_summary),
                    onClick = launchers.launchExportJson,
                    enabled = !isVaultBusy,
                    index = 0,
                    count = 3,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_nutrition),
                            contentDescription = null,
                        )
                    },
                )

                SettingsSegmentedRow(
                    title = stringResource(R.string.settings_vault_export_diary_csv_title),
                    supportingText = stringResource(R.string.settings_vault_export_diary_csv_summary),
                    onClick = launchers.launchExportDiaryCsv,
                    enabled = !isVaultBusy,
                    index = 1,
                    count = 3,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_menu_book),
                            contentDescription = null,
                        )
                    },
                )

                SettingsSegmentedRow(
                    title = stringResource(R.string.settings_vault_export_weight_csv_title),
                    supportingText = stringResource(R.string.settings_vault_export_weight_csv_summary),
                    onClick = launchers.launchExportWeightCsv,
                    enabled = !isVaultBusy,
                    index = 2,
                    count = 3,
                    leadingContent = {
                        Icon(
                            painter = painterResource(R.drawable.ic_monitor_weight),
                            contentDescription = null,
                        )
                    },
                )
            }
        }
    }

    if (localPendingRestoreUriString != null) {
        RestoreDatabaseConfirmDialog(
            onConfirm = {
                val uri = localPendingRestoreUriString?.toUri()
                localPendingRestoreUriString = null
                if (uri != null) onRestoreSqlite(uri)
            },
            onDismiss = { localPendingRestoreUriString = null },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RestoreDatabaseConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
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
                onClick = onConfirm,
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
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_restore_dialog_cancel))
            }
        },
    )
}
