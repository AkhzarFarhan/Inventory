package com.shopledger.pos.core.contacts

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.result.contract.ActivityResultContract

data class PickedContact(val name: String, val phone: String)

/**
 * Picks one phone number from the phone's contacts. No contacts permission is needed: Android lets the app read only
 * the single entry the shopkeeper chose. Returns null when they went back or the entry could not be read.
 */
class PickPhoneContact(private val context: Context) : ActivityResultContract<Unit, PickedContact?>() {

    override fun createIntent(context: Context, input: Unit): Intent =
        Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)

    override fun parseResult(resultCode: Int, intent: Intent?): PickedContact? {
        val uri = intent?.data?.takeIf { resultCode == Activity.RESULT_OK } ?: return null
        return runCatching { read(uri) }.getOrNull()
    }

    private fun read(uri: Uri): PickedContact? = context.contentResolver.query(
        uri,
        arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
        null, null, null,
    )?.use { c ->
        if (!c.moveToFirst()) null else PickedContact(c.getString(0).orEmpty().trim(), cleanIndianMobile(c.getString(1).orEmpty()))
    }

    companion object {
        /** "+91 98765-43210" and "098765 43210" become "9876543210"; other numbers only lose spaces and dashes. */
        fun cleanIndianMobile(raw: String): String {
            val digits = raw.filter { it in '0'..'9' }
            val last10 = digits.takeLast(10)
            val prefix = digits.dropLast(10)
            val isIndianMobile = last10.length == 10 && last10[0] in '6'..'9' && prefix in setOf("", "0", "91", "0091", "091")
            return if (isIndianMobile) last10 else (if (raw.trim().startsWith("+")) "+" else "") + digits
        }
    }
}
