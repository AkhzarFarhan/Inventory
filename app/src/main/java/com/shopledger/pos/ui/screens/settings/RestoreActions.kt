package com.shopledger.pos.ui.screens.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties
import com.shopledger.pos.R
import com.shopledger.pos.ui.theme.ShopLedgerTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What a screen can start; the dialogs around it are drawn by [rememberRestoreActions]. */
@Stable
class RestoreActions(
    /** Opens the phone's file picker, then checks and stages the chosen backup. */
    val chooseFile: () -> Unit,
    /** Checks and stages last night's automatic backup. */
    val restoreLatest: () -> Unit,
)

/**
 * The restore steps shared by first-run setup and the Backup screen: pick, "checking…" (blocking), then either the app
 * restarts on its own or a dialog says in plain words what went wrong. Both callbacks return null when the restart is
 * under way (so the checking dialog simply stays until the process ends), otherwise the message to show.
 */
@Composable
fun rememberRestoreActions(
    onRestoreFile: suspend (Uri) -> String?,
    onRestoreLatest: suspend () -> String?,
): RestoreActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by rememberSaveable { mutableStateOf(false) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }

    fun stage(block: suspend () -> String?) {
        scope.launch {
            checking = true
            val error = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                context.getString(R.string.msg_backup_unreadable)
            }
            if (error != null) {
                checking = false
                problem = error
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) stage { onRestoreFile(uri) }
    }

    if (checking) {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(stringResource(R.string.settings_checking_title)) },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ShopLedgerTokens.spacingM),
                ) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.settings_checking_body), style = MaterialTheme.typography.bodyLarge)
                }
            },
            confirmButton = {},
        )
    }
    problem?.let { message ->
        AlertDialog(
            onDismissRequest = { problem = null },
            title = { Text(stringResource(R.string.restore_problem_title)) },
            text = { Text(message, style = MaterialTheme.typography.bodyLarge) },
            confirmButton = {
                TextButton(onClick = { problem = null }, modifier = Modifier.heightIn(min = ShopLedgerTokens.minTouch)) {
                    Text(stringResource(R.string.action_ok), style = MaterialTheme.typography.labelLarge)
                }
            },
        )
    }
    return remember(picker) {
        RestoreActions(
            // Any type: phones and WhatsApp do not know the .slbak ending, and the content is checked before use.
            chooseFile = { picker.launch(arrayOf("*/*")) },
            restoreLatest = { stage(onRestoreLatest) },
        )
    }
}
