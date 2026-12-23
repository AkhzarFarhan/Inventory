package com.shopledger.pos.core.print

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.shopledger.pos.R
import com.shopledger.pos.core.format.IndianCurrencyFormatter
import com.shopledger.pos.core.share.SaleReceiptData
import com.shopledger.pos.core.sync.SyncManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** A printing failure with a plain-language message ([userMessage] is a string resource) for the shopkeeper. */
class PrinterProblem(
    @androidx.annotation.StringRes val userMessage: Int,
    message: String,
    val args: List<Any> = emptyList(),
) : Exception(message)

/** A Bluetooth device already paired in the phone's settings. [looksLikePrinter] only decides the order in the list. */
data class PairedPrinter(val address: String, val name: String, val looksLikePrinter: Boolean)

/** Receipt layout (ESC/POS) and Bluetooth connection for the common 58 mm (32 letters) and 80 mm (48 letters) printers. */
object ThermalPrinterManager {

    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    private val ESC_INIT = byteArrayOf(0x1B, 0x40)
    private val ALIGN_LEFT = byteArrayOf(0x1B, 0x61, 0x00)
    private val ALIGN_CENTER = byteArrayOf(0x1B, 0x61, 0x01)
    private val BOLD_ON = byteArrayOf(0x1B, 0x45, 0x01)
    private val BOLD_OFF = byteArrayOf(0x1B, 0x45, 0x00)
    private val FEED_3_LINES = byteArrayOf(0x1B, 0x64, 0x03)
    private val PARTIAL_CUT = byteArrayOf(0x1D, 0x56, 0x42, 0x00)

    private fun asciiRupees(paise: Long): String {
        val raw = IndianCurrencyFormatter.formatPaise(paise, includeSymbol = false)
        return "Rs.$raw"
    }

    private fun formatTwoColumns(left: String, right: String, width: Int): String {
        val l = left.trim()
        val r = right.trim()
        if (l.length + r.length + 1 <= width) {
            return l + " ".repeat(width - l.length - r.length) + r
        }
        val maxLeft = (width - r.length - 1).coerceAtLeast(1)
        return l.take(maxLeft) + " " + r
    }

    /**
     * Generates deterministic ESC/POS byte commands ready for 58mm or 80mm thermal printers.
     */
    fun buildEscPosBytes(
        receipt: SaleReceiptData,
        paperWidthMm: Int = 58,
        /** Draws lines with letters the printer does not have (Hindi). Without it they come out as "?". */
        rasterizer: LineRasterizer? = null
    ): ByteArray {
        val cols = if (paperWidthMm >= 80) 48 else 32
        val divider = "-".repeat(cols)
        val shopName = receipt.sellerName.ifBlank { "ShopLedger POS" }.uppercase(Locale.ENGLISH)
        val dateStr = SimpleDateFormat("dd MMM yy, hh:mm a", Locale.ENGLISH)
            .format(Date(receipt.timestampMillis))

        val out = ByteArrayOutputStream(1024)
        var bold = false
        var centered = false
        fun writeLine(text: String = "") {
            // Printers do not have these either, and drawing a whole line for one dash or bullet would look odd.
            val plain = text.replace('–', '-').replace('—', '-').replace('•', '-').replace('×', 'x').replace("₹", "Rs.")
                .replace('’', '\'').replace('“', '"').replace('”', '"').replace('\u00A0', ' ')
            if (rasterizer == null || plain.all { it.code < 128 }) {
                out.write((plain + "\n").toByteArray(Charsets.US_ASCII))
                return
            }
            val dots = rasterizer.rasterize(plain, bold, centered, if (paperWidthMm >= 80) 576 else 384)
            // GS v 0: print a picture. Width in bytes, then height in dots, both low byte first.
            out.write(byteArrayOf(0x1D, 0x76, 0x30, 0x00))
            out.write(byteArrayOf(dots.widthBytes.toByte(), (dots.widthBytes shr 8).toByte()))
            out.write(byteArrayOf(dots.height.toByte(), (dots.height shr 8).toByte()))
            out.write(dots.rows)
        }
        fun setBold(on: Boolean) { bold = on; out.write(if (on) BOLD_ON else BOLD_OFF) }
        fun setCentered(on: Boolean) { centered = on; out.write(if (on) ALIGN_CENTER else ALIGN_LEFT) }
        // A drawn line wraps by itself, so only lines of plain letters are cut to the paper width.
        fun fit(text: String, max: Int) = if (rasterizer != null && text.any { it.code >= 128 }) text else text.take(max)

        out.write(ESC_INIT)
        setCentered(true)
        setBold(true)
        writeLine(fit(shopName, cols))
        setBold(false)
        writeLine(if (receipt.isEstimate) "ESTIMATE / QUOTATION" else "SALE RECEIPT")
        if (receipt.gstin.isNotBlank()) {
            writeLine("GSTIN: ${receipt.gstin}")
        }
        if (receipt.sellerWhatsAppPhone.isNotBlank()) {
            writeLine("Ph: ${receipt.sellerWhatsAppPhone}")
        }

        setCentered(false)
        writeLine(divider)
        val billTag = "#${receipt.receiptNumber}"
        if (billTag.length + dateStr.length + 1 <= cols) {
            writeLine(formatTwoColumns(billTag, dateStr, cols))
        } else {
            writeLine("Bill: $billTag".take(cols))
            writeLine("Date: $dateStr".take(cols))
        }
        if (receipt.buyerName.isNotBlank() || receipt.buyerPhone.isNotBlank()) {
            val cust = listOf(receipt.buyerName, receipt.buyerPhone).filter { it.isNotBlank() }.joinToString(" ")
            writeLine("Customer: ${fit(cust, cols - 10)}")
        }
        writeLine(divider)

        receipt.items.forEachIndexed { idx, line ->
            writeLine("${idx + 1}. ${fit(line.itemName, cols - 4)}")
            val qtyPart = "${IndianCurrencyFormatter.formatQuantity(line.quantity)} ${line.unit} x ${asciiRupees(line.unitSellingPricePaise)}"
            val amtPart = asciiRupees(line.lineTotalPaise)
            writeLine(formatTwoColumns("   $qtyPart", amtPart, cols))
        }

        writeLine(divider)
        if (receipt.discountPaise > 0L) {
            writeLine(formatTwoColumns("Subtotal", asciiRupees(receipt.subtotalPaise), cols))
            writeLine(formatTwoColumns("Discount", "-${asciiRupees(receipt.discountPaise)}", cols))
        }
        if (receipt.taxPaise > 0L) {
            writeLine(formatTwoColumns("GST Tax", asciiRupees(receipt.taxPaise), cols))
        }

        setBold(true)
        val totalLabel = if (receipt.isEstimate) "ESTIMATE TOTAL" else "GRAND TOTAL"
        writeLine(formatTwoColumns(totalLabel, asciiRupees(receipt.grandTotalPaise), cols))
        setBold(false)

        if (!receipt.isEstimate) {
            writeLine(formatTwoColumns("Mode: ${receipt.paymentMode}", "Paid: ${asciiRupees(receipt.amountPaidPaise)}", cols))
            if (receipt.balanceDuePaise > 0L) {
                setBold(true)
                writeLine(formatTwoColumns("BALANCE DUE (UDHAR)", asciiRupees(receipt.balanceDuePaise), cols))
                setBold(false)
            }
        }

        writeLine(divider)
        setCentered(true)
        writeLine("Thank you! Visit again.")
        out.write(FEED_3_LINES)
        out.write(PARTIAL_CUT)
        return out.toByteArray()
    }

    /** Android 12+ asks the shopkeeper before an app may talk to paired Bluetooth devices. */
    fun needsPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.BLUETOOTH_CONNECT
        ) != PackageManager.PERMISSION_GRANTED

    /** The paired devices, likely printers first. Fails with a [PrinterProblem] when Bluetooth cannot be used right now. */
    @SuppressLint("MissingPermission")
    fun pairedPrinters(context: Context): Result<List<PairedPrinter>> = runCatching {
        if (needsPermission(context)) throw PrinterProblem(R.string.msg_print_permission, "Bluetooth permission missing")
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: throw PrinterProblem(R.string.msg_print_no_bluetooth, "Bluetooth not supported")
        if (!adapter.isEnabled) throw PrinterProblem(R.string.msg_print_bluetooth_off, "Bluetooth is off")
        adapter.bondedDevices.orEmpty()
            .map { device ->
                val name = device.name.orEmpty().ifBlank { device.address }
                val isPrinter = device.bluetoothClass?.deviceClass == PRINTER_DEVICE_CLASS || nameLooksLikePrinter(name)
                PairedPrinter(device.address, name, isPrinter)
            }
            .sortedWith(compareByDescending<PairedPrinter> { it.looksLikePrinter }.thenBy { it.name.lowercase(Locale.ROOT) })
            .ifEmpty { throw PrinterProblem(R.string.msg_print_no_printer, "No paired printer") }
    }

    internal fun nameLooksLikePrinter(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        return PRINTER_NAME_PARTS.any { it in n }
    }

    /** Prints on [printer] and remembers it for the next bill; a printer that cannot be reached stays remembered. */
    @SuppressLint("MissingPermission")
    suspend fun print(context: Context, receipt: SaleReceiptData, printer: PairedPrinter): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (needsPermission(context)) throw PrinterProblem(R.string.msg_print_permission, "Bluetooth permission missing")
            val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                ?: throw PrinterProblem(R.string.msg_print_no_bluetooth, "Bluetooth not supported")
            if (!adapter.isEnabled) throw PrinterProblem(R.string.msg_print_bluetooth_off, "Bluetooth is off")

            val filled = if (receipt.sellerName.isBlank()) receipt.copy(sellerName = SyncManager.getSellerName(context)) else receipt
            val payload = buildEscPosBytes(filled, PrinterStore.paperWidthMm(context), AndroidLineRasterizer)
            val device = adapter.getRemoteDevice(printer.address)
            // No discovery is ever started, so there is none to cancel (that call needs one more permission on Android 12+).
            val socket = try {
                device.createRfcommSocketToServiceRecord(SPP_UUID).also { openOrClose(it) }
            } catch (first: IOException) {
                // Many low-cost printers only accept a connection without the extra security handshake.
                try {
                    device.createInsecureRfcommSocketToServiceRecord(SPP_UUID).also { openOrClose(it) }
                } catch (second: IOException) {
                    throw PrinterProblem(R.string.msg_print_unreachable, second.message.orEmpty(), listOf(printer.name))
                }
            }
            socket.use {
                it.outputStream.write(payload)
                it.outputStream.flush()
                // Closing at once makes some printers drop the end of the bill.
                delay(FLUSH_WAIT_MS)
            }
            PrinterStore.remember(context, printer)
            Result.success(printer.name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun openOrClose(socket: BluetoothSocket) {
        try {
            socket.connect()
        } catch (e: IOException) {
            runCatching { socket.close() }
            throw e
        }
    }

    private const val FLUSH_WAIT_MS = 600L
    /** "Imaging: printer" in the Bluetooth device classes. */
    private const val PRINTER_DEVICE_CLASS = 0x0680
    private val PRINTER_NAME_PARTS = listOf("print", "pos", "mpt", "rpp", "mtp", "bt-", "58", "80mm", "thermal", "receipt")
}

/** Which printer and paper this shop uses. */
object PrinterStore {
    private const val PREFS = "shopledger_printer_prefs"
    private const val KEY_ADDRESS = "address"
    private const val KEY_NAME = "name"
    private const val KEY_PAPER_MM = "paper_mm"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun remembered(context: Context): PairedPrinter? {
        val p = prefs(context)
        val address = p.getString(KEY_ADDRESS, null) ?: return null
        return PairedPrinter(address, p.getString(KEY_NAME, null) ?: address, looksLikePrinter = true)
    }

    fun remember(context: Context, printer: PairedPrinter) {
        prefs(context).edit().putString(KEY_ADDRESS, printer.address).putString(KEY_NAME, printer.name).apply()
    }

    fun forget(context: Context) {
        prefs(context).edit().remove(KEY_ADDRESS).remove(KEY_NAME).apply()
    }

    fun paperWidthMm(context: Context): Int = prefs(context).getInt(KEY_PAPER_MM, 58)

    fun setPaperWidthMm(context: Context, mm: Int) {
        prefs(context).edit().putInt(KEY_PAPER_MM, mm).apply()
    }
}
