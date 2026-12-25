package com.shopledger.pos.ui.screens.inventory

import com.shopledger.pos.ui.text.variantLabel
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.ShoppingCartCheckout
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.shopledger.pos.R
import com.shopledger.pos.core.error.AppErrorManager
import com.shopledger.pos.core.error.FloatingAppMessageHost
import com.shopledger.pos.core.format.IndianCurrencyFormatter
import com.shopledger.pos.core.scanner.OnDeviceOrderScannerManager
import com.shopledger.pos.core.scanner.OrderScanResult
import com.shopledger.pos.data.model.CartLineItem
import com.shopledger.pos.data.model.InventoryItemWithVariants
import com.shopledger.pos.ui.text.UiText
import com.shopledger.pos.ui.theme.PrimaryActionButton
import com.shopledger.pos.ui.theme.SecondaryActionButton
import com.shopledger.pos.ui.theme.SectionCard
import com.shopledger.pos.ui.theme.ShopLedgerTokens
import kotlinx.coroutines.launch

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Fills the open cart from an order list: scan it with the camera, pick a photo, or paste the text
 * (for example a customer's WhatsApp message). Reading happens on the phone with Play Services text recognition.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderScanSheet(
    inventory: List<InventoryItemWithVariants>,
    activeCartLabel: String,
    onAddScannedItemsAndOpenCart: (List<CartLineItem>) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    var rawOrderText by remember { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }
    var lastScanResult by remember { mutableStateOf<OrderScanResult?>(null) }

    fun processTextIntoCart(text: String, autoOpenIfClean: Boolean) {
        if (text.isBlank()) {
            AppErrorManager.reportWarning(UiText.Res(R.string.err_empty_order_title), UiText.Res(R.string.msg_empty_order))
            return
        }
        coroutineScope.launch {
            isProcessing = true
            try {
                val result = OnDeviceOrderScannerManager.parseOrderListToCart(
                    rawText = text,
                    inventory = inventory
                )
                lastScanResult = result

                if (autoOpenIfClean && result.matchedCartLines.isNotEmpty() && result.unmatchedLines.isEmpty()) {
                    val count = result.matchedCartLines.size
                    AppErrorManager.reportSuccess(
                        UiText.Res(R.string.msg_cart_ready_title),
                        UiText.Raw(
                            context.resources.getQuantityString(R.plurals.msg_cart_ready, count, activeCartLabel, count)
                        )
                    )
                    onAddScannedItemsAndOpenCart(result.matchedCartLines)
                } else if (result.matchedCartLines.isEmpty()) {
                    AppErrorManager.reportWarning(
                        UiText.Res(R.string.err_no_match_title),
                        UiText.Res(R.string.msg_no_match)
                    )
                }
            } catch (t: Throwable) {
                AppErrorManager.reportError(UiText.Res(R.string.err_order_parse_title), t)
            } finally {
                isProcessing = false
            }
        }
    }

    val cameraFallbackLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            coroutineScope.launch {
                isProcessing = true
                val ocrRes = OnDeviceOrderScannerManager.extractTextFromBitmap(bitmap)
                isProcessing = false
                ocrRes.onSuccess { text ->
                    rawOrderText = text
                    processTextIntoCart(text, autoOpenIfClean = true)
                }.onFailure { err ->
                    AppErrorManager.reportError(UiText.Res(R.string.err_ocr_title), UiText.Res(R.string.stock_in_scan_failed), err)
                }
            }
        }
    }

    val docScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pageUris = scanResult?.pages?.map { it.imageUri }.orEmpty()
            if (pageUris.isNotEmpty()) {
                coroutineScope.launch {
                    isProcessing = true
                    val combined = StringBuilder()
                    var firstError: Throwable? = null
                    for (uri in pageUris) {
                        val ocr = OnDeviceOrderScannerManager.extractTextFromUri(context, uri)
                        ocr.onSuccess { txt ->
                            if (txt.isNotBlank()) combined.appendLine(txt)
                        }.onFailure { if (firstError == null) firstError = it }
                    }
                    isProcessing = false
                    val mergedText = combined.toString().trim()
                    if (mergedText.isNotBlank()) {
                        rawOrderText = mergedText
                        processTextIntoCart(mergedText, autoOpenIfClean = true)
                    } else {
                        AppErrorManager.reportError(
                            UiText.Res(R.string.err_ocr_title),
                            UiText.Res(R.string.stock_in_scan_failed),
                            firstError
                        )
                    }
                }
            }
        }
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                isProcessing = true
                val ocrRes = OnDeviceOrderScannerManager.extractTextFromUri(context, uri)
                isProcessing = false
                ocrRes.onSuccess { text ->
                    rawOrderText = text
                    processTextIntoCart(text, autoOpenIfClean = true)
                }.onFailure { err ->
                    AppErrorManager.reportError(UiText.Res(R.string.err_ocr_title), UiText.Res(R.string.stock_in_scan_failed), err)
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        FloatingAppMessageHost()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ShopLedgerTokens.spacingL, vertical = ShopLedgerTokens.spacingS),
            verticalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingM)
        ) {
            Column {
                Text(
                    text = stringResource(R.string.scan_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.scan_target, activeCartLabel),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 1. Camera / document scan and gallery
            SectionCard(title = stringResource(R.string.scan_step1)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingS)
                ) {
                    PrimaryActionButton(
                        text = stringResource(R.string.scan_camera),
                        icon = Icons.Default.CameraAlt,
                        onClick = {
                            if (activity != null) {
                                val opts = GmsDocumentScannerOptions.Builder()
                                    .setGalleryImportAllowed(true)
                                    .setPageLimit(3)
                                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                                    .build()
                                GmsDocumentScanning.getClient(opts)
                                    .getStartScanIntent(activity)
                                    .addOnSuccessListener { intentSender ->
                                        docScannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                                    }
                                    .addOnFailureListener {
                                        cameraFallbackLauncher.launch(null)
                                    }
                            } else {
                                cameraFallbackLauncher.launch(null)
                            }
                        },
                        enabled = !isProcessing,
                        modifier = Modifier.weight(1f),
                    )

                    SecondaryActionButton(
                        text = stringResource(R.string.scan_gallery),
                        icon = Icons.Default.PhotoLibrary,
                        onClick = { galleryPickerLauncher.launch("image/*") },
                        enabled = !isProcessing,
                        modifier = Modifier.weight(1f).heightIn(min = ShopLedgerTokens.primaryActionHeight),
                    )
                }

                if (isProcessing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingS)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            text = stringResource(R.string.scan_reading),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // 2. Paste / review order list text -> instant cart fill
            SectionCard(title = stringResource(R.string.scan_step2)) {
                OutlinedTextField(
                    value = rawOrderText,
                    onValueChange = { rawOrderText = it },
                    label = { Text(stringResource(R.string.scan_field_lines)) },
                    placeholder = { Text(stringResource(R.string.scan_field_lines_hint)) },
                    singleLine = false,
                    minLines = 3,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                )
                PrimaryActionButton(
                    text = stringResource(R.string.scan_fill_cart, activeCartLabel),
                    icon = Icons.Default.ShoppingCartCheckout,
                    onClick = { processTextIntoCart(rawOrderText, autoOpenIfClean = true) },
                    enabled = rawOrderText.isNotBlank() && !isProcessing,
                )
            }

            // 3. Scan preview and unmatched lines review (shown if partial/manual review needed)
            lastScanResult?.let { result ->
                val hasMatches = result.matchedCartLines.isNotEmpty()
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = if (hasMatches) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = if (hasMatches) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(ShopLedgerTokens.spacingL),
                        verticalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingS)
                    ) {
                        Text(
                            text = pluralStringResource(
                                R.plurals.scan_matched,
                                result.matchedCartLines.size,
                                result.matchedCartLines.size
                            ),
                            style = MaterialTheme.typography.titleMedium,
                        )

                        if (hasMatches) {
                            result.matchedCartLines.forEach { line ->
                                Text(
                                    text = "• ${line.itemName} (${line.variantSummary.variantLabel()}) × ${
                                        IndianCurrencyFormatter.formatQuantity(line.quantity)
                                    } ${line.unit}",
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                            PrimaryActionButton(
                                text = pluralStringResource(
                                    R.plurals.scan_add_open,
                                    result.matchedCartLines.size,
                                    result.matchedCartLines.size,
                                    activeCartLabel
                                ),
                                icon = Icons.Default.CheckCircle,
                                onClick = { onAddScannedItemsAndOpenCart(result.matchedCartLines) },
                            )
                        }

                        if (result.unmatchedLines.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.scan_unmatched),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            result.unmatchedLines.forEach { u ->
                                Text(
                                    text = "– $u",
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(ShopLedgerTokens.spacingL))
        }
    }
}
