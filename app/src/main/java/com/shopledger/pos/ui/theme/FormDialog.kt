package com.shopledger.pos.ui.theme

import android.graphics.Color
import android.view.WindowManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/*
 * Dialogs with a text field. An ordinary dialog window is only as big as its box, so the keyboard covers its buttons and the
 * shopkeeper cannot see Send or Save. Here the window is as tall as the screen (and see-through); the box sits in the part
 * above the keyboard and shrinks to fit, so long contents must scroll.
 */
private val formDialogProperties = DialogProperties(decorFitsSystemWindows = false)

/** The see-through part belongs to the window, so a tap there has to be turned into "tapped outside" by hand. */
private fun Modifier.aboveKeyboard(onTapOutside: () -> Unit): Modifier = composed {
    val tapOutside by rememberUpdatedState(onTapOutside)
    // `composed` runs inside the dialog, so this is the dialog's own window. With a wrap-content height Android keeps the
    // keyboard's size to itself and the box never hears about it.
    val view = LocalView.current
    DisposableEffect(view) {
        (view.parent as? DialogWindowProvider)?.window?.run {
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.MATCH_PARENT)
            // Android 11 and older do not darken the screen behind this kind of window by themselves, and paint its bars.
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.6f)
            @Suppress("DEPRECATION")
            statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            navigationBarColor = Color.TRANSPARENT
        }
        onDispose { }
    }
    Modifier
        .fillMaxHeight()
        .pointerInput(Unit) { detectTapGestures { tapOutside() } }
        .safeDrawingPadding()
        .wrapContentHeight()
        .pointerInput(Unit) { detectTapGestures { } }
}

/** [AlertDialog] for asking the user to type something. */
@Composable
fun FormAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = Modifier.aboveKeyboard(onDismissRequest),
        dismissButton = dismissButton,
        title = title,
        text = text,
        properties = formDialogProperties,
    )
}

/** Plain [Dialog] for a custom box with text fields. */
@Composable
fun FormDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismissRequest, properties = formDialogProperties) {
        Box(Modifier.aboveKeyboard(onDismissRequest)) { content() }
    }
}
