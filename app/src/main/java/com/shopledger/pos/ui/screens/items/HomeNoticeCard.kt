package com.shopledger.pos.ui.screens.items

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.shopledger.pos.ui.theme.ShopLedgerTokens

/**
 * Something the owner should do, shown above the item list. The home screen gets at most one at a time, so on a small
 * phone the items stay visible.
 */
data class HomeNotice(
    val title: String,
    val message: String,
    val actionText: String,
    val onAction: () -> Unit,
    val laterText: String? = null,
    val onLater: () -> Unit = {},
)

@Composable
internal fun HomeNoticeCard(notice: HomeNotice, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(ShopLedgerTokens.spacingM),
            verticalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingXs),
        ) {
            Text(notice.title, style = MaterialTheme.typography.titleMedium)
            Text(notice.message, style = MaterialTheme.typography.bodyMedium)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingS, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (notice.laterText != null) {
                    TextButton(onClick = notice.onLater, modifier = Modifier.heightIn(min = ShopLedgerTokens.minTouch)) {
                        Text(
                            notice.laterText,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
                Button(
                    onClick = notice.onAction,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.heightIn(min = ShopLedgerTokens.minTouch),
                ) { Text(notice.actionText, style = MaterialTheme.typography.labelLarge) }
            }
        }
    }
}
