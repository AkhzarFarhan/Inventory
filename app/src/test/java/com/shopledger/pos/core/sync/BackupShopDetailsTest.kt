package com.shopledger.pos.core.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shopledger.pos.core.cipher.CipherMode
import com.shopledger.pos.core.cipher.CostCipherEngine
import com.shopledger.pos.core.nlp.ShopVertical
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Moving to a new phone brings the shop's name, UPI ID and cost code along, but never the owner PIN. */
@RunWith(AndroidJUnit4::class)
class BackupShopDetailsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun newPhone() {
        listOf("shopledger_sync_prefs", "lps_hardware_sync_prefs").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
        SyncManager.init(context)
    }

    @After
    fun cleanUp() = newPhone()

    @Test
    fun aNewPhoneGetsEverythingExceptThePin() {
        SyncManager.saveSellerName(context, "शर्मा किराना")
        SyncManager.saveUpiId(context, "sharma@okicici")
        SyncManager.saveShopVertical(context, ShopVertical.KIRANA)
        SyncManager.saveCustomDigitMap(context, CipherMode.CUSTOM_CODE, CostCipherEngine.word10ToDigitMap("BLACKHORSE"))
        SyncManager.saveOwnerPin(context, "2580")
        val key = SyncManager.cipherWord10Flow.value
        val details = SyncManager.exportShopDetails(context)
        assertFalse(details.keys.any { it.contains("pin") })

        newPhone()
        SyncManager.applyRestoredShopDetails(context, details)

        assertEquals("शर्मा किराना", SyncManager.getSellerName(context))
        assertEquals("sharma@okicici", SyncManager.getUpiId(context))
        assertEquals(ShopVertical.KIRANA, SyncManager.getActiveVertical())
        assertEquals(key, SyncManager.cipherWord10Flow.value)
        assertFalse(SyncManager.hasOwnerPin())
    }

    @Test
    fun detailsAlreadyOnThisPhoneAreKept() {
        SyncManager.saveSellerName(context, "New name")
        SyncManager.applyRestoredShopDetails(context, mapOf("seller_name" to "Old name", "upi_id" to "old@ybl", "owner_pin_hash" to "x"))
        assertEquals("New name", SyncManager.getSellerName(context))
        assertEquals("old@ybl", SyncManager.getUpiId(context))
        assertFalse(SyncManager.hasOwnerPin())
        assertTrue(SyncManager.exportShopDetails(context).containsKey("upi_id"))
    }
}
