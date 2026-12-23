package com.shopledger.pos.core.print

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shopledger.pos.core.share.ReceiptLineItem
import com.shopledger.pos.core.share.SaleReceiptData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HindiReceiptTest {
    private fun receipt(shop: String, item: String) = SaleReceiptData(
        receiptNumber = "D1-20261223-0001",
        timestampMillis = 1_800_000_000_000L,
        sellerName = shop,
        items = listOf(
            ReceiptLineItem(itemName = item, variantSummary = "1 kg", quantity = 2.0, unit = "pkt", unitSellingPricePaise = 5_000L, lineTotalPaise = 10_000L),
        ),
        grandTotalPaise = 10_000L,
        paymentMode = "CASH",
        subtotalPaise = 10_000L,
        amountPaidPaise = 10_000L,
    )

    @Test
    fun hindiLinesAreDrawnAndEnglishLinesStayText() {
        val drawn = mutableListOf<Triple<String, Boolean, Boolean>>()
        val fake = LineRasterizer { text, bold, centered, widthDots ->
            drawn += Triple(text, bold, centered)
            assertEquals(384, widthDots)
            RasterLine(48, 2, ByteArray(96) { 0x55 })
        }
        val bytes = ThermalPrinterManager.buildEscPosBytes(receipt("शर्मा किराना", "आटा"), 58, fake)

        assertEquals(listOf(Triple("शर्मा किराना", true, true), Triple("1. आटा", false, false)), drawn)
        val text = String(bytes, Charsets.ISO_8859_1)
        // GS v 0, 48 bytes wide, 2 dots high.
        assertTrue(text.contains("\u001Dv0\u0000\u0030\u0000\u0002\u0000" + "U".repeat(96)))
        assertTrue(text.contains("GRAND TOTAL"))
        assertFalse(text.contains("?"))
    }

    @Test
    fun anEnglishReceiptIsTheSameWithAndWithoutTheRasterizer() {
        val r = receipt("Sharma Kirana", "Atta")
        val never = LineRasterizer { _, _, _, _ -> throw AssertionError("nothing to draw") }
        assertArrayEquals(ThermalPrinterManager.buildEscPosBytes(r, 58), ThermalPrinterManager.buildEscPosBytes(r, 58, never))
    }

    @Test
    fun theRealRasterizerPutsInkOnThePaper() {
        val line = AndroidLineRasterizer.rasterize("शर्मा किराना स्टोर", bold = true, centered = true, widthDots = 384)
        assertEquals(48, line.widthBytes)
        assertEquals(line.widthBytes * line.height, line.rows.size)
        val dots = line.rows.sumOf { Integer.bitCount(it.toInt() and 0xFF) }
        assertTrue("only $dots dots", dots > 200)
        // Centred: the outer edge stays white.
        assertTrue((0 until line.height).all { line.rows[it * line.widthBytes].toInt() == 0 })
    }

    @Test
    fun packingPutsTheLeftmostDotInTheHighestBit() {
        val black = 0xFF000000.toInt(); val white = -1
        val line = AndroidLineRasterizer.packDots(intArrayOf(black, white, white, white, white, white, white, white, white, black), 10, 1)
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0x40), line.rows)
    }

    @Test
    fun printerNamesAreRecognised() {
        listOf("MPT-II", "BlueTooth Printer", "RPP02N", "POS-5802DD", "MTP-3").forEach { assertTrue(it, ThermalPrinterManager.nameLooksLikePrinter(it)) }
        listOf("boAt Rockerz 255", "Redmi Buds", "Maruti Suzuki").forEach { assertFalse(it, ThermalPrinterManager.nameLooksLikePrinter(it)) }
    }
}
