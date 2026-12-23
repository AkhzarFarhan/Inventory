package com.shopledger.pos.core.sync

import com.shopledger.pos.core.contacts.PickPhoneContact

/**
 * Catches typing mistakes in details that end up on every bill. A wrong UPI ID sends the customer's money to nobody, or
 * to somebody else. Blank is always fine: none of these is required.
 */
object ShopDetailsRules {
    private val UPI = Regex("^[A-Za-z0-9._-]{2,256}@[A-Za-z][A-Za-z0-9.-]{1,64}$")
    private val GSTIN = Regex("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][0-9A-Z]Z[0-9A-Z]$")

    fun isUpiOk(value: String): Boolean = value.isBlank() || UPI.matches(value.trim())

    fun isWhatsAppOk(value: String): Boolean =
        value.isBlank() || PickPhoneContact.cleanIndianMobile(value).let { it.length == 10 && it[0] in '6'..'9' }

    fun isGstinOk(value: String): Boolean = value.isBlank() || GSTIN.matches(value.trim().uppercase())
}
