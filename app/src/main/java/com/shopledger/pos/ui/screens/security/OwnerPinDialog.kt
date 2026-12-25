package com.shopledger.pos.ui.screens.security

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.shopledger.pos.ui.theme.FormAlertDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.shopledger.pos.R
import com.shopledger.pos.core.security.OwnerPinGuard
import com.shopledger.pos.ui.screens.setup.PIN_MAX
import com.shopledger.pos.ui.theme.ShopLedgerTokens
import kotlinx.coroutines.delay
import java.util.Locale

/** Asks for the owner PIN. Wrong PINs are explained under the field; too many of them start a countdown ([guard]). */
@Composable
fun OwnerPinDialog(
    guard: OwnerPinGuard,
    isCorrect: (String) -> Boolean,
    onUnlocked: () -> Unit,
    onForgotPin: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var triesLeft by remember { mutableStateOf<Int?>(null) }
    var waitMillis by remember { mutableLongStateOf(guard.waitMillis()) }
    var waitRound by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val waiting = waitMillis > 0L

    LaunchedEffect(waitRound) {
        while (guard.waitMillis().also { waitMillis = it } > 0L) delay(500)
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun submit() {
        if (waiting || pin.isEmpty()) return
        when (val result = guard.check(pin, isCorrect)) {
            OwnerPinGuard.Result.Correct -> onUnlocked()
            is OwnerPinGuard.Result.Wrong -> triesLeft = result.triesLeft
            is OwnerPinGuard.Result.Wait -> {
                triesLeft = null
                waitMillis = result.millis
                waitRound++
            }
        }
        pin = ""
    }

    FormAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pin_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingS)) {
                Text(stringResource(R.string.pin_message), style = MaterialTheme.typography.bodyLarge)
                val left = triesLeft
                OutlinedTextField(
                    value = pin,
                    onValueChange = { typed ->
                        pin = typed.filter { it in '0'..'9' }.take(PIN_MAX)
                        if (pin.isNotEmpty()) triesLeft = null
                    },
                    label = { Text(stringResource(R.string.pin_label)) },
                    singleLine = true,
                    enabled = !waiting,
                    isError = waiting || left != null,
                    supportingText = when {
                        waiting -> {
                            { Text(stringResource(R.string.pin_wait, countdownText(waitMillis))) }
                        }
                        left != null -> {
                            { Text(stringResource(R.string.pin_wrong_tries, left)) }
                        }
                        else -> null
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                TextButton(onClick = onForgotPin, modifier = Modifier.heightIn(min = ShopLedgerTokens.minTouch)) {
                    Text(stringResource(R.string.pin_forgot), style = MaterialTheme.typography.labelLarge)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { submit() },
                // Older versions allowed shorter PINs, so any length can be tried.
                enabled = !waiting && pin.isNotEmpty(),
                modifier = Modifier.heightIn(min = ShopLedgerTokens.minTouch),
            ) { Text(stringResource(R.string.pin_unlock), style = MaterialTheme.typography.labelLarge) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = ShopLedgerTokens.minTouch)) {
                Text(stringResource(R.string.action_cancel), style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

/** Minutes and seconds, for example 0:30; rounded up so it never shows 0:00 while still waiting. */
internal fun countdownText(millis: Long): String {
    val seconds = (millis + 999) / 1000
    return String.format(Locale.ENGLISH, "%d:%02d", seconds / 60, seconds % 60)
}
