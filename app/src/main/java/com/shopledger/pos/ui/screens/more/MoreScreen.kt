package com.shopledger.pos.ui.screens.more

import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.shopledger.pos.BuildConfig
import com.shopledger.pos.core.backup.OffPhoneBackup
import com.shopledger.pos.core.nlp.ShopVertical
import com.shopledger.pos.core.security.OwnerPinGuard
import com.shopledger.pos.core.sync.ShopDetailsRules
import com.shopledger.pos.ui.screens.setup.PIN_MAX
import com.shopledger.pos.ui.screens.setup.PIN_MIN
import com.shopledger.pos.ui.text.labelRes
import com.shopledger.pos.ui.theme.ChipTone
import com.shopledger.pos.ui.theme.StatusChip
import java.text.SimpleDateFormat
import java.util.Date
import com.shopledger.pos.data.command.CommandException
import com.shopledger.pos.ui.text.resolve
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import com.shopledger.pos.R
import com.shopledger.pos.core.sync.SyncManager
import com.shopledger.pos.core.update.AppUpdateManager
import com.shopledger.pos.core.update.UpdateStatus
import com.shopledger.pos.ui.i18n.AppLanguage
import com.shopledger.pos.ui.theme.PrimaryActionButton
import com.shopledger.pos.ui.theme.SecondaryActionButton
import com.shopledger.pos.ui.theme.SectionCard
import com.shopledger.pos.ui.theme.ShopLedgerTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * More tab: shop details, backup, owner mode, language and help. Longer editors open as sheets; [onOpenBackup] and
 * [onOpenCostCode] ask for the owner PIN first when it is needed, so the buttons always do something.
 */
@Composable
fun MoreScreen(
    isSellerUnlocked: Boolean,
    onToggleSeller: () -> Unit,
    language: AppLanguage,
    onLanguageSelected: (AppLanguage) -> Unit,
    loadDeviceCode: suspend () -> String,
    onSaveDeviceCode: suspend (String) -> String,
    onOpenBackup: () -> Unit,
    onOpenCostCode: () -> Unit,
    onOpenHelp: () -> Unit,
    onRunSetupAgain: () -> Unit,
    setupIncludesPin: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val updateStatus by AppUpdateManager.status.collectAsState()
    val updateWaiting = updateStatus !is UpdateStatus.Idle && updateStatus !is UpdateStatus.UpToDate && updateStatus !is UpdateStatus.Error
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(ShopLedgerTokens.spacingL),
        verticalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingM),
    ) {
        item { Text(stringResource(R.string.more_title), style = MaterialTheme.typography.headlineSmall) }
        // An update that is waiting goes to the top: the home screen sends the owner here for it.
        if (updateWaiting) item(key = "about") { AboutCard(updateStatus) }
        item { ShopCard(loadDeviceCode, onSaveDeviceCode) }
        item { BackupCard(onOpenBackup) }
        item { SecurityCard(isSellerUnlocked, onToggleSeller) }
        item {
            ActionCard(
                title = stringResource(R.string.more_cost_code),
                hint = stringResource(R.string.more_cost_code_hint),
                buttonText = stringResource(R.string.more_cost_code_open),
                onClick = onOpenCostCode,
            )
        }
        item { LanguageCard(language, onLanguageSelected) }
        item {
            ActionCard(
                title = stringResource(R.string.help_title),
                hint = stringResource(R.string.more_help_hint),
                buttonText = stringResource(R.string.more_help_open),
                onClick = onOpenHelp,
            )
        }
        item {
            ActionCard(
                title = stringResource(R.string.setup_run_again),
                hint = stringResource(if (setupIncludesPin) R.string.setup_run_again_hint else R.string.setup_run_again_hint_no_pin),
                buttonText = stringResource(R.string.setup_run_again),
                onClick = onRunSetupAgain,
            )
        }
        if (!updateWaiting) item(key = "about") { AboutCard(updateStatus) }
    }
}

@Composable
private fun ShopCard(loadDeviceCode: suspend () -> String, onSaveDeviceCode: suspend (String) -> String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeVertical by SyncManager.shopVerticalFlow.collectAsState()
    var name by remember { mutableStateOf(SyncManager.getSellerName(context)) }
    var whatsApp by remember { mutableStateOf(SyncManager.getSellerWhatsAppNumber(context)) }
    var upi by remember { mutableStateOf(SyncManager.getUpiId(context)) }
    var gstin by remember { mutableStateOf(SyncManager.getGstin(context)) }
    var counterCode by remember { mutableStateOf(SyncManager.getDeviceShortCode(context)) }
    var storedCounterCode by remember { mutableStateOf(counterCode) }
    var counterWasFocused by remember { mutableStateOf(false) }
    var counterSave by remember { mutableStateOf<Job?>(null) }
    val emptyMessage = stringResource(R.string.shop_counter_code_empty)
    val failedMessage = stringResource(R.string.shop_counter_code_failed)

    LaunchedEffect(Unit) {
        runCatching { loadDeviceCode() }.onSuccess { counterCode = it; storedCounterCode = it }
    }
    // Saved once when editing ends; an earlier in-flight save is cancelled first so saves cannot finish out of order.
    val commitCounterCode: () -> Unit = {
        val code = counterCode
        if (code.isEmpty()) {
            counterCode = storedCounterCode
            Toast.makeText(context, emptyMessage, Toast.LENGTH_SHORT).show()
        } else if (code != storedCounterCode) {
            counterSave?.cancel()
            counterSave = scope.launch {
                runCatching { onSaveDeviceCode(code) }
                    .onSuccess { saved ->
                        storedCounterCode = saved
                        counterCode = saved
                        SyncManager.saveDeviceShortCode(context, saved)
                    }
                    .onFailure {
                        if (it is CancellationException) throw it
                        counterCode = storedCounterCode
                        Toast.makeText(context, (it as? CommandException)?.uiText?.resolve(context) ?: failedMessage, Toast.LENGTH_LONG).show()
                    }
            }
        }
    }

    SectionCard(title = stringResource(R.string.more_shop)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it; SyncManager.saveSellerName(context, it) },
            label = { Text(stringResource(R.string.shop_name)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = whatsApp,
            onValueChange = { whatsApp = it; SyncManager.saveSellerWhatsAppNumber(context, it) },
            label = { Text(stringResource(R.string.shop_whatsapp)) },
            isError = !ShopDetailsRules.isWhatsAppOk(whatsApp),
            supportingText = hintIf(!ShopDetailsRules.isWhatsAppOk(whatsApp), R.string.shop_whatsapp_check),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = upi,
            onValueChange = { upi = it; SyncManager.saveUpiId(context, it) },
            label = { Text(stringResource(R.string.shop_upi)) },
            placeholder = { Text(stringResource(R.string.settings_upi_hint)) },
            isError = !ShopDetailsRules.isUpiOk(upi),
            supportingText = hintIf(!ShopDetailsRules.isUpiOk(upi), R.string.shop_upi_check),
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = gstin,
            onValueChange = { gstin = it; SyncManager.saveGstin(context, it) },
            label = { Text(stringResource(R.string.shop_gstin)) },
            isError = !ShopDetailsRules.isGstinOk(gstin),
            supportingText = hintIf(!ShopDetailsRules.isGstinOk(gstin), R.string.shop_gstin_check),
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.settings_trade_title), style = MaterialTheme.typography.titleMedium)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingS),
        ) {
            ShopVertical.entries.forEach { vertical ->
                FilterChip(
                    selected = vertical == activeVertical,
                    onClick = { SyncManager.saveShopVertical(context, vertical) },
                    label = { Text(stringResource(vertical.labelRes()), style = MaterialTheme.typography.labelLarge) },
                    modifier = Modifier.heightIn(min = ShopLedgerTokens.minTouch),
                )
            }
        }
        OutlinedTextField(
            value = counterCode,
            onValueChange = { typed ->
                counterCode = typed.uppercase(Locale.ROOT).filter { it in 'A'..'Z' || it in '0'..'9' }.take(4)
            },
            label = { Text(stringResource(R.string.shop_counter_code)) },
            supportingText = { Text(stringResource(R.string.shop_counter_code_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { commitCounterCode() }),
            modifier = Modifier.fillMaxWidth().onFocusChanged { f ->
                if (counterWasFocused && !f.isFocused) commitCounterCode()
                counterWasFocused = f.isFocused
            },
        )
    }
}

private fun hintIf(show: Boolean, @StringRes text: Int): (@Composable () -> Unit)? =
    if (show) { { Text(stringResource(text)) } } else null

@Composable
private fun LanguageCard(current: AppLanguage, onSelected: (AppLanguage) -> Unit) {
    SectionCard(title = stringResource(R.string.settings_language)) {
        Column(Modifier.selectableGroup()) {
            listOf(
                AppLanguage.ENGLISH to stringResource(R.string.language_english),
                AppLanguage.HINDI to stringResource(R.string.language_hindi),
            ).forEach { (lang, label) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = ShopLedgerTokens.minTouch)
                        .selectable(selected = lang == current, role = Role.RadioButton, onClick = { onSelected(lang) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = lang == current, onClick = null)
                    Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = ShopLedgerTokens.spacingM))
                }
            }
        }
    }
}

@Composable
private fun SecurityCard(isSellerUnlocked: Boolean, onToggleSeller: () -> Unit) {
    val context = LocalContext.current
    val pinHash by SyncManager.ownerPinHashFlow.collectAsState()
    val pinGuard = remember(context) { OwnerPinGuard.forApp(context) }
    var newPin by remember { mutableStateOf("") }
    val saved = stringResource(R.string.owner_pin_saved)
    val cleared = stringResource(R.string.owner_pin_cleared)

    SectionCard(title = stringResource(R.string.more_security)) {
        Row(Modifier.fillMaxWidth().heightIn(min = ShopLedgerTokens.minTouch), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.seller_mode), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.seller_mode_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = isSellerUnlocked, onCheckedChange = { onToggleSeller() })
        }
        val removedAt = remember(pinHash) { pinGuard.removedWithScreenLockAt }
        if (pinHash.isBlank() && removedAt != null) {
            Text(
                stringResource(R.string.pin_removed_notice, dateText(removedAt)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (pinHash.isNotBlank() && !isSellerUnlocked) {
            Text(
                stringResource(R.string.owner_pin_locked_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        // Shown as typed: the owner is alone with the phone here, and a mistyped hidden PIN would lock them out.
        OutlinedTextField(
            value = newPin,
            onValueChange = { newPin = it.filter { c -> c in '0'..'9' }.take(PIN_MAX) },
            label = { Text(stringResource(if (pinHash.isBlank()) R.string.owner_pin_set else R.string.owner_pin_change)) },
            placeholder = { Text(stringResource(R.string.owner_pin_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth(),
        )
        if (newPin.isNotEmpty()) {
            SecondaryActionButton(
                text = stringResource(R.string.owner_pin_button_set),
                enabled = newPin.length in PIN_MIN..PIN_MAX,
                onClick = {
                    SyncManager.saveOwnerPin(context, newPin)
                    pinGuard.reset()
                    pinGuard.removedWithScreenLockAt = null
                    Toast.makeText(context, saved, Toast.LENGTH_SHORT).show()
                    newPin = ""
                },
            )
        } else if (pinHash.isNotBlank()) {
            SecondaryActionButton(
                text = stringResource(R.string.owner_pin_button_clear),
                onClick = {
                    SyncManager.saveOwnerPin(context, "")
                    pinGuard.reset()
                    Toast.makeText(context, cleared, Toast.LENGTH_SHORT).show()
                },
            )
        }
    }
}

@Composable
private fun ActionCard(title: String, hint: String, buttonText: String, onClick: () -> Unit) {
    SectionCard(title = title) {
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SecondaryActionButton(text = buttonText, onClick = onClick)
    }
}

@Composable
private fun BackupCard(onOpen: () -> Unit) {
    val offPhone by OffPhoneBackup.state.collectAsState()
    SectionCard(title = stringResource(R.string.more_backup)) {
        val savedAt = offPhone.savedAt
        if (savedAt == null) {
            StatusChip(stringResource(R.string.backup_outside_none), ChipTone.WARNING)
        } else {
            StatusChip(stringResource(R.string.backup_outside_last, dateText(savedAt)), ChipTone.SUCCESS)
        }
        Text(
            stringResource(R.string.more_backup_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SecondaryActionButton(text = stringResource(R.string.more_backup_open), onClick = onOpen)
    }
}

@Composable
private fun dateText(millis: Long): String =
    remember(millis) { SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(millis)) }

@Composable
private fun AboutCard(status: UpdateStatus) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (versionName, versionCode) = remember { AppUpdateManager.getCurrentVersionInfo(context) }
    val upToDate = stringResource(R.string.update_up_to_date)
    val permission = stringResource(R.string.update_permission)

    SectionCard(title = stringResource(R.string.more_about)) {
        Text(stringResource(R.string.more_version, versionName, versionCode.toString()), style = MaterialTheme.typography.bodyLarge)
        // The Play Store build is updated by the Play Store.
        if (!BuildConfig.SELF_UPDATE) return@SectionCard
        when (val s = status) {
            is UpdateStatus.Idle, is UpdateStatus.UpToDate -> {
                if (s is UpdateStatus.UpToDate) {
                    Text(upToDate, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SecondaryActionButton(
                    text = stringResource(R.string.update_check),
                    onClick = {
                        scope.launch {
                            val result = AppUpdateManager.checkForUpdates(context)
                            if (result is UpdateStatus.UpToDate) Toast.makeText(context, upToDate, Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
            is UpdateStatus.Checking -> Text(stringResource(R.string.update_checking), style = MaterialTheme.typography.bodyMedium)
            is UpdateStatus.UpdateAvailable -> {
                Text(stringResource(R.string.update_available, s.latestVersion), style = MaterialTheme.typography.bodyLarge)
                PrimaryActionButton(
                    text = stringResource(R.string.update_download),
                    onClick = { scope.launch { AppUpdateManager.downloadUpdate(context, s.downloadUrl) } },
                )
            }
            is UpdateStatus.Downloading -> {
                Text(stringResource(R.string.update_downloading, (s.progress * 100).toInt()), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(progress = { s.progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            }
            is UpdateStatus.ReadyToInstall -> PrimaryActionButton(
                text = stringResource(R.string.update_ready),
                onClick = {
                    if (AppUpdateManager.canInstallPackages(context)) {
                        AppUpdateManager.installApk(context, s.apkFile)
                    } else {
                        Toast.makeText(context, permission, Toast.LENGTH_LONG).show()
                        AppUpdateManager.openInstallPermissionSettings(context)
                    }
                },
            )
            is UpdateStatus.NeedsReinstall -> {
                Text(stringResource(R.string.update_reinstall_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.update_reinstall_steps), style = MaterialTheme.typography.bodyLarge)
                SecondaryActionButton(
                    text = stringResource(R.string.update_reinstall_open),
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.downloadUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    },
                )
            }
            is UpdateStatus.Error -> {
                Text(stringResource(R.string.update_failed), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                SecondaryActionButton(
                    text = stringResource(R.string.action_retry),
                    onClick = {
                        AppUpdateManager.resetStatus()
                        scope.launch {
                            val result = AppUpdateManager.checkForUpdates(context)
                            if (result is UpdateStatus.UpToDate) Toast.makeText(context, upToDate, Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
    }
}
