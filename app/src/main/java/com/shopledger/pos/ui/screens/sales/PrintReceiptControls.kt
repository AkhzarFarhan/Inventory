package com.shopledger.pos.ui.screens.sales

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Print
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.shopledger.pos.R
import com.shopledger.pos.core.error.AppErrorManager
import com.shopledger.pos.core.print.PairedPrinter
import com.shopledger.pos.core.print.PrinterProblem
import com.shopledger.pos.core.print.PrinterStore
import com.shopledger.pos.core.print.ThermalPrinterManager
import com.shopledger.pos.core.share.SaleReceiptData
import com.shopledger.pos.ui.text.UiText
import com.shopledger.pos.ui.theme.SecondaryActionButton
import com.shopledger.pos.ui.theme.SegmentedChoice
import com.shopledger.pos.ui.theme.ShopLedgerTokens
import kotlinx.coroutines.launch

/**
 * The print button. First use: asks for the Bluetooth permission, then which paired device is the printer. After that
 * one tap prints; "Change printer" is there when the shop gets a new one. [beside] shares the row with the print button.
 */
@Composable
internal fun PrintReceiptControls(buildReceipt: () -> SaleReceiptData, beside: @Composable RowScope.() -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var printing by remember { mutableStateOf(false) }
    var remembered by remember { mutableStateOf(PrinterStore.remembered(context)) }
    var choices by remember { mutableStateOf<List<PairedPrinter>?>(null) }
    var openChoicesAfterPermission by remember { mutableStateOf(false) }

    fun report(problem: Throwable) {
        val detail = (problem as? PrinterProblem)?.let { UiText.Res(it.userMessage, it.args) } ?: UiText.Res(R.string.err_print_detail)
        AppErrorManager.reportError(UiText.Res(R.string.err_print_title), detail, problem)
    }

    fun printOn(printer: PairedPrinter) {
        if (printing) return
        printing = true
        val receipt = buildReceipt()
        scope.launch {
            val result = ThermalPrinterManager.print(context, receipt, printer)
            printing = false
            result.onSuccess { name ->
                remembered = printer
                AppErrorManager.reportSuccess(UiText.Res(R.string.msg_print_sent_title), UiText.Res(R.string.msg_print_sent, listOf(name)))
            }.onFailure(::report)
        }
    }

    fun start(chooseAgain: Boolean) {
        val known = PrinterStore.remembered(context)
        if (known != null && !chooseAgain) return printOn(known)
        ThermalPrinterManager.pairedPrinters(context).onSuccess { choices = it }.onFailure(::report)
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start(openChoicesAfterPermission)
        else AppErrorManager.reportWarning(UiText.Res(R.string.err_print_title), UiText.Res(R.string.msg_print_permission))
    }
    val begin: (Boolean) -> Unit = { chooseAgain ->
        if (ThermalPrinterManager.needsPermission(context)) {
            openChoicesAfterPermission = chooseAgain
            permission.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            start(chooseAgain)
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingS)) {
            SecondaryActionButton(
                text = stringResource(if (printing) R.string.receipt_printing else R.string.receipt_print),
                icon = Icons.Filled.Print,
                enabled = !printing,
                onClick = { begin(false) },
                modifier = Modifier.weight(1f),
            )
            beside()
        }
        remembered?.let { printer ->
            TextButton(
                onClick = { begin(true) },
                enabled = !printing,
                modifier = Modifier.fillMaxWidth().heightIn(min = ShopLedgerTokens.minTouch),
            ) { Text(stringResource(R.string.printer_change, printer.name), style = MaterialTheme.typography.labelLarge) }
        }
    }

    choices?.let { printers ->
        PrinterChoiceDialog(
            printers = printers,
            paperWidthMm = PrinterStore.paperWidthMm(context),
            onPaperWidth = { PrinterStore.setPaperWidthMm(context, it) },
            onChoose = { choices = null; printOn(it) },
            onDismiss = { choices = null },
        )
    }
}

@Composable
internal fun PrinterChoiceDialog(
    printers: List<PairedPrinter>,
    paperWidthMm: Int,
    onPaperWidth: (Int) -> Unit,
    onChoose: (PairedPrinter) -> Unit,
    onDismiss: () -> Unit,
) {
    var paper by remember { mutableStateOf(paperWidthMm) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.printer_choose_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingS)) {
                Text(stringResource(R.string.printer_paper), style = MaterialTheme.typography.bodyLarge)
                SegmentedChoice(
                    options = listOf("58 mm", "80 mm"),
                    selectedIndex = if (paper >= 80) 1 else 0,
                    onSelect = { paper = if (it == 1) 80 else 58; onPaperWidth(paper) },
                )
                Text(stringResource(R.string.printer_choose_hint), style = MaterialTheme.typography.bodyLarge)
                printers.forEach { printer ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        printer.name,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ShopLedgerTokens.minTouch)
                            .clickable(role = Role.Button) { onChoose(printer) }
                            .padding(vertical = ShopLedgerTokens.spacingM),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = ShopLedgerTokens.minTouch)) {
                Text(stringResource(R.string.action_cancel), style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}
