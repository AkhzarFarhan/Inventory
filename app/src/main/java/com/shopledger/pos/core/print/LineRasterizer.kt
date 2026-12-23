package com.shopledger.pos.core.print

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

/** One printed line as black and white dots: [rows] is packed 8 dots per byte, most significant bit on the left. */
class RasterLine(val widthBytes: Int, val height: Int, val rows: ByteArray)

/** Draws a line the printer has no letters for. Cheap receipt printers only know English letters, so Hindi is sent as a picture. */
fun interface LineRasterizer {
    fun rasterize(text: String, bold: Boolean, centered: Boolean, widthDots: Int): RasterLine
}

/** Uses the phone's own fonts, which join Hindi letters correctly. */
object AndroidLineRasterizer : LineRasterizer {
    /** About the height of the printer's built-in 12x24 letters. */
    private const val TEXT_SIZE_DOTS = 26f
    private const val MAX_LINES = 3

    override fun rasterize(text: String, bold: Boolean, centered: Boolean, widthDots: Int): RasterLine {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = TEXT_SIZE_DOTS
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, widthDots)
            .setAlignment(if (centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(MAX_LINES)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        val height = layout.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(widthDots, height, Bitmap.Config.ARGB_8888)
        try {
            Canvas(bitmap).apply { drawColor(Color.WHITE); layout.draw(this) }
            val pixels = IntArray(widthDots * height)
            bitmap.getPixels(pixels, 0, widthDots, 0, 0, widthDots, height)
            return packDots(pixels, widthDots, height)
        } finally {
            bitmap.recycle()
        }
    }

    /** Dark pixels become printed dots. [width] is rounded up to whole bytes. */
    internal fun packDots(pixels: IntArray, width: Int, height: Int): RasterLine {
        val widthBytes = (width + 7) / 8
        val rows = ByteArray(widthBytes * height)
        for (y in 0 until height) for (x in 0 until width) {
            val p = pixels[y * width + x]
            val luminance = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
            if (luminance < 140) {
                val i = y * widthBytes + x / 8
                rows[i] = (rows[i].toInt() or (0x80 shr (x % 8))).toByte()
            }
        }
        return RasterLine(widthBytes, height, rows)
    }
}
