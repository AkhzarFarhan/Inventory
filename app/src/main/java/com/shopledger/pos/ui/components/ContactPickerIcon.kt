package com.shopledger.pos.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.shopledger.pos.R
import com.shopledger.pos.core.contacts.PickPhoneContact
import com.shopledger.pos.core.contacts.PickedContact

/** Goes at the end of a phone field: picks a saved contact instead of typing ten digits. */
@Composable
fun ContactPickerIcon(onPicked: (PickedContact) -> Unit) {
    val context = LocalContext.current
    val currentOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(remember(context) { PickPhoneContact(context.applicationContext) }) { contact ->
        if (contact != null) currentOnPicked(contact)
    }
    // Phones without a contacts app simply keep the typed field.
    IconButton(onClick = { runCatching { launcher.launch(Unit) } }) {
        Icon(Icons.Filled.Contacts, contentDescription = stringResource(R.string.cd_pick_contact))
    }
}
