package com.shopledger.pos.core

import com.shopledger.pos.core.contacts.PickPhoneContact.Companion.cleanIndianMobile
import com.shopledger.pos.core.sync.ShopDetailsRules
import com.shopledger.pos.core.voice.VoiceSearch
import com.shopledger.pos.data.local.entity.InventoryItemEntity
import com.shopledger.pos.data.local.entity.ItemVariantEntity
import com.shopledger.pos.data.model.InventoryItemWithVariants
import com.shopledger.pos.ui.screens.checkout.findByBarcode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopkeeperInputRulesTest {
    @Test
    fun contactNumbersBecomeTenDigits() {
        listOf("+91 98765-43210", "098765 43210", "9876543210", "0091 98765 43210").forEach { assertEquals(it, "9876543210", cleanIndianMobile(it)) }
        // Not an Indian mobile number: keep it, never cut it to something that looks right.
        assertEquals("+97150123456", cleanIndianMobile("+971 50 123456"))
        assertEquals("01124567890", cleanIndianMobile("011-2456 7890"))
    }

    @Test
    fun wrongShopDetailsAreCaught() {
        listOf("", "sharma@okicici", "9876543210@ybl", "shop.name-1@paytm").forEach { assertTrue(it, ShopDetailsRules.isUpiOk(it)) }
        listOf("sharma", "sharma@", "sharma @ybl", "9876543210", "a@b@c").forEach { assertFalse(it, ShopDetailsRules.isUpiOk(it)) }
        assertTrue(ShopDetailsRules.isWhatsAppOk("+91 98765 43210"))
        assertFalse(ShopDetailsRules.isWhatsAppOk("98765"))
        assertTrue(ShopDetailsRules.isGstinOk("09aabcu9603r1zm"))
        assertFalse(ShopDetailsRules.isGstinOk("09AABCU9603"))
    }

    @Test
    fun voiceListensInTheLanguageOfTheItemNames() {
        assertEquals("en-IN", VoiceSearch.languageFor(emptyList()))
        assertEquals("en-IN", VoiceSearch.languageFor(listOf("Atta", "आटा")))
        assertEquals("hi-IN", VoiceSearch.languageFor(listOf("चीनी", "आटा", "Maggi")))
    }

    @Test
    fun aBarcodeIsOnlyAddedWhenItPointsToOneItem() {
        fun group(id: String, vararg barcodes: String) = InventoryItemWithVariants(
            item = InventoryItemEntity(id = id, displayName = id, sortKey = id, category = ""),
            allVariants = barcodes.mapIndexed { i, code -> ItemVariantEntity(id = "$id-$i", itemId = id, barcode = code, purchasePricePaise = 0L, sellingPricePaise = 1_000L) },
        )
        val shop = listOf(group("salt", "8901030", ""), group("soap", "8901111"), group("copy", "8901111"))
        assertEquals("salt-0", findByBarcode(shop, "8901030")?.second?.id)
        assertNull("two items share it", findByBarcode(shop, "8901111"))
        assertNull(findByBarcode(shop, "890"))
        assertNull("items without a barcode must not match", findByBarcode(shop, ""))
    }
}
