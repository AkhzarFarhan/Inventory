package com.shopledger.pos.ui.screens.help

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import com.shopledger.pos.R
import com.shopledger.pos.core.support.ProblemReport
import com.shopledger.pos.ui.theme.SecondaryActionButton
import com.shopledger.pos.ui.theme.SectionCard
import com.shopledger.pos.ui.theme.ShopLedgerTokens

/** The questions shopkeepers ask first. Everything is inside the app, so help works without internet. */
internal enum class HelpTopic(@StringRes val title: Int, @StringRes val steps: Int) {
    SELL(R.string.help_sell_title, R.string.help_sell_steps),
    STOCK_IN(R.string.help_stock_title, R.string.help_stock_steps),
    UDHAR(R.string.help_udhar_title, R.string.help_udhar_steps),
    UPI(R.string.help_upi_title, R.string.help_upi_steps),
    PRINT(R.string.help_print_title, R.string.help_print_steps),
    HIDE_COST(R.string.help_cost_title, R.string.help_cost_steps),
    BACKUP(R.string.help_backup_title, R.string.help_backup_steps),
    NEW_PHONE(R.string.help_phone_title, R.string.help_phone_steps),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val chooser = stringResource(R.string.help_report_chooser)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        HelpContent(onSendReport = { runCatching { ProblemReport.send(context, ProblemReport.build(context), chooser) } })
    }
}

@Composable
internal fun HelpContent(onSendReport: () -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf<HelpTopic?>(null) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = ShopLedgerTokens.spacingL, vertical = ShopLedgerTokens.spacingS),
        verticalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingM),
    ) {
        Text(stringResource(R.string.help_title), style = MaterialTheme.typography.titleLarge)
        SectionCard {
            HelpTopic.entries.forEachIndexed { index, topic ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val expanded = open == topic
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = ShopLedgerTokens.minTouch)
                            .clickable(role = Role.Button) { open = if (expanded) null else topic },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(topic.title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
                    }
                    if (expanded) {
                        Text(
                            stringResource(topic.steps),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = ShopLedgerTokens.spacingM),
                        )
                    }
                }
            }
        }
        SectionCard(title = stringResource(R.string.help_privacy_title)) {
            Text(
                stringResource(R.string.help_privacy_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SectionCard(title = stringResource(R.string.help_report_title)) {
            Text(
                stringResource(R.string.help_report_body),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SecondaryActionButton(
                text = stringResource(R.string.help_report_send),
                onClick = onSendReport,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
