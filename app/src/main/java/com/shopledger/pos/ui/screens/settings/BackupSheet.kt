package com.shopledger.pos.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.shopledger.pos.R
import com.shopledger.pos.core.backup.BackupShare
import com.shopledger.pos.core.backup.OffPhoneBackup
import com.shopledger.pos.core.error.AppErrorManager
import com.shopledger.pos.core.error.FloatingAppMessageHost
import com.shopledger.pos.ui.text.UiText
import com.shopledger.pos.ui.theme.ChipTone
import com.shopledger.pos.ui.theme.ConfirmDialog
import com.shopledger.pos.ui.theme.PrimaryActionButton
import com.shopledger.pos.ui.theme.SecondaryActionButton
import com.shopledger.pos.ui.theme.SectionCard
import com.shopledger.pos.ui.theme.ShopLedgerTokens
import com.shopledger.pos.ui.theme.StatusChip
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Backup and restore. The first thing on it is the one that matters most: is there a copy outside this phone? */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupSheet(
    onExportBackupFile: suspend () -> File?,
    onRestoreBackupFile: suspend (Uri) -> String?,
    latestSnapshotTime: () -> Long?,
    onRestoreLatestSnapshot: suspend () -> String?,
    onImportBackupJson: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val offPhone by OffPhoneBackup.state.collectAsState()
    val lastNight = remember { latestSnapshotTime() }
    val restore = rememberRestoreActions(onRestoreFile = onRestoreBackupFile, onRestoreLatest = onRestoreLatestSnapshot)
    var preparing by remember { mutableStateOf(false) }
    var askIfSaved by rememberSaveable { mutableStateOf(false) }

    // Android does not say whether a file was really sent, so the owner is asked. A wrong "saved" would hide the
    // reminder exactly when it is needed.
    val shareLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { askIfSaved = true }
    if (askIfSaved) {
        ConfirmDialog(
            title = stringResource(R.string.backup_saved_question),
            message = stringResource(R.string.backup_saved_question_body),
            confirmText = stringResource(R.string.backup_saved_yes),
            dismissText = stringResource(R.string.backup_saved_no),
            onConfirm = {
                askIfSaved = false
                OffPhoneBackup.markSaved(context)
            },
            onDismiss = { askIfSaved = false },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        FloatingAppMessageHost()
        BackupContent(
            savedOutsideAt = offPhone.savedAt,
            lastNightAt = lastNight,
            preparing = preparing,
            onSaveCopy = {
                scope.launch {
                    preparing = true
                    val file = onExportBackupFile()
                    preparing = false
                    if (file != null) runCatching {
                        shareLauncher.launch(BackupShare.chooserIntent(context, file, context.getString(R.string.share_backup_chooser)))
                    }.onFailure {
                        AppErrorManager.reportError(UiText.Res(R.string.error_backup_export_failed), UiText.Res(R.string.err_backup_export_detail), it)
                    }
                }
            },
            onRestoreFile = restore.chooseFile,
            onRestoreLastNight = restore.restoreLatest,
            onImportBackupJson = onImportBackupJson,
        )
    }
}

@Composable
internal fun BackupContent(
    savedOutsideAt: Long?,
    lastNightAt: Long?,
    preparing: Boolean,
    onSaveCopy: () -> Unit,
    onRestoreFile: () -> Unit,
    onRestoreLastNight: () -> Unit,
    onImportBackupJson: suspend (String) -> Boolean,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val lastNightText = lastNightAt?.let { backupTimeText(it) }
    var confirmFile by rememberSaveable { mutableStateOf(false) }
    var confirmLastNight by rememberSaveable { mutableStateOf(false) }
    var showImport by rememberSaveable { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    if (confirmFile) {
        ConfirmDialog(
            title = stringResource(R.string.settings_restore_all_title),
            message = stringResource(R.string.settings_restore_all_body),
            confirmText = stringResource(R.string.settings_choose_backup_file),
            destructive = true,
            onConfirm = { confirmFile = false; onRestoreFile() },
            onDismiss = { confirmFile = false },
        )
    }
    if (confirmLastNight && lastNightText != null) {
        ConfirmDialog(
            title = stringResource(R.string.settings_restore_night_title),
            message = stringResource(R.string.settings_restore_night_body, lastNightText),
            confirmText = stringResource(R.string.settings_restore_action),
            destructive = true,
            onConfirm = { confirmLastNight = false; onRestoreLastNight() },
            onDismiss = { confirmLastNight = false },
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = ShopLedgerTokens.spacingL, vertical = ShopLedgerTokens.spacingS),
        verticalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingM),
    ) {
        Text(stringResource(R.string.more_backup), style = MaterialTheme.typography.titleLarge)

        SectionCard(title = stringResource(R.string.backup_outside_title)) {
            if (savedOutsideAt == null) {
                StatusChip(stringResource(R.string.backup_outside_none), ChipTone.WARNING)
            } else {
                StatusChip(stringResource(R.string.backup_outside_last, backupTimeText(savedOutsideAt)), ChipTone.SUCCESS)
            }
            Text(
                stringResource(R.string.backup_outside_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PrimaryActionButton(
                text = stringResource(if (preparing) R.string.backup_preparing else R.string.backup_save_copy),
                icon = Icons.Filled.Share,
                enabled = !preparing,
                onClick = onSaveCopy,
            )
        }

        SectionCard(title = stringResource(R.string.backup_nightly_title)) {
            Text(
                if (lastNightText != null) stringResource(R.string.backup_last, lastNightText)
                else stringResource(R.string.backup_nightly_none),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(title = stringResource(R.string.backup_restore_title)) {
            Text(
                stringResource(R.string.backup_restore_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SecondaryActionButton(
                text = stringResource(R.string.backup_restore_file),
                modifier = Modifier.fillMaxWidth(),
                onClick = { confirmFile = true },
            )
            if (lastNightText != null) {
                SecondaryActionButton(
                    text = stringResource(R.string.settings_restore_night_button, lastNightText),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { confirmLastNight = true },
                )
            }
            TextButton(onClick = { showImport = !showImport }, modifier = Modifier.heightIn(min = ShopLedgerTokens.minTouch)) {
                Text(stringResource(R.string.settings_import_toggle), style = MaterialTheme.typography.labelLarge)
            }
            if (showImport) {
                SettingsField(
                    value = importText,
                    onValueChange = { importText = it },
                    label = stringResource(R.string.settings_import_label),
                    singleLine = false,
                    capitalization = KeyboardCapitalization.None,
                )
                PrimaryActionButton(
                    text = stringResource(R.string.settings_import_button),
                    enabled = importText.isNotBlank(),
                    onClick = {
                        scope.launch {
                            if (onImportBackupJson(importText)) {
                                AppErrorManager.reportSuccess(UiText.Res(R.string.more_backup), UiText.Res(R.string.msg_backup_merged))
                                showImport = false
                                importText = ""
                            } else {
                                AppErrorManager.reportWarning(UiText.Res(R.string.more_backup), UiText.Res(R.string.msg_backup_json_invalid))
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun backupTimeText(millis: Long): String =
    remember(millis) { SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(millis)) }
