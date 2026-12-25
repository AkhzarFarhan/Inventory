package com.shopledger.pos.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.shopledger.pos.R
import com.shopledger.pos.core.cipher.CipherMode
import com.shopledger.pos.core.cipher.CipherReferenceStrip
import com.shopledger.pos.core.cipher.CodedPurchasePriceBadge
import com.shopledger.pos.core.cipher.CostCipherEngine
import com.shopledger.pos.core.sync.SyncManager
import com.shopledger.pos.ui.theme.SectionCard
import com.shopledger.pos.ui.theme.SegmentedChoice
import com.shopledger.pos.ui.theme.ShopLedgerTheme
import com.shopledger.pos.ui.theme.ShopLedgerTokens
import java.util.Locale

/** How the buying price is hidden on item cards: a secret letter code, or dots. Opened only in owner mode. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CostCodeSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) { CostCodeContent() }
}

@Composable
internal fun CostCodeContent(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val mode by SyncManager.cipherModeFlow.collectAsState()
    val savedWord by SyncManager.cipherWord10Flow.collectAsState()
    val savedDigits by SyncManager.customDigitMapFlow.collectAsState()
    var word by remember(savedWord) { mutableStateOf(savedWord) }
    var digits by remember(savedDigits) { mutableStateOf(savedDigits) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = ShopLedgerTokens.spacingL, vertical = ShopLedgerTokens.spacingS),
        verticalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingM),
    ) {
        Text(stringResource(R.string.more_cost_code), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.more_cost_code_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SegmentedChoice(
            options = listOf(stringResource(R.string.settings_cost_mode_code), stringResource(R.string.settings_cost_mode_pin)),
            selectedIndex = if (mode == CipherMode.HIDDEN_PIN) 1 else 0,
            onSelect = { index ->
                SyncManager.saveCustomDigitMap(context, if (index == 1) CipherMode.HIDDEN_PIN else CipherMode.CUSTOM_CODE, digits)
            },
        )
        if (mode != CipherMode.CUSTOM_CODE) return@Column

        SectionCard(title = stringResource(R.string.settings_cipher_key_title)) {
            CipherReferenceStrip(modifier = Modifier.fillMaxWidth())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.settings_preview),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CodedPurchasePriceBadge(purchasePricePaise = 125000L, isSellerUnlocked = false, cipherMode = CipherMode.CUSTOM_CODE)
            }
        }
        SettingsField(
            value = word,
            onValueChange = { raw ->
                val clean = raw.uppercase(Locale.ROOT).filter { !it.isWhitespace() && it !in "[]=" }.take(10)
                word = clean
                if (CostCipherEngine.isValidCipherWord10(clean)) {
                    digits = CostCipherEngine.word10ToDigitMap(clean)
                    SyncManager.saveCustomDigitMap(context, CipherMode.CUSTOM_CODE, digits)
                }
            },
            label = stringResource(R.string.settings_word10_label),
            placeholder = CostCipherEngine.DEFAULT_WORD_10,
            capitalization = KeyboardCapitalization.Characters,
        )
        if (!CostCipherEngine.isValidCipherWord10(word)) {
            Text(
                stringResource(R.string.settings_word10_error),
                style = MaterialTheme.typography.bodyLarge,
                color = ShopLedgerTheme.extra.warning,
            )
        }
        Text(stringResource(R.string.settings_per_digit), style = MaterialTheme.typography.titleMedium)
        listOf("12345", "67890").forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingS)) {
                row.forEach { digit ->
                    val description = stringResource(R.string.settings_digit_label, digit.toString())
                    SettingsField(
                        value = digits[digit].orEmpty(),
                        onValueChange = { typed ->
                            val token = typed.filter { it !in "[]=" }.trim().take(4).uppercase(Locale.ROOT)
                            digits = digits + (digit to token)
                            if (token.isNotEmpty()) SyncManager.saveCustomDigitMap(context, CipherMode.CUSTOM_CODE, digits)
                        },
                        label = digit.toString(),
                        placeholder = CostCipherEngine.defaultDigitMap()[digit].orEmpty(),
                        modifier = Modifier.weight(1f).semantics { contentDescription = description },
                    )
                }
            }
        }
    }
}
