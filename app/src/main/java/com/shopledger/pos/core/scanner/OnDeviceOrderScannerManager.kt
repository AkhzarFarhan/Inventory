package com.shopledger.pos.core.scanner

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.shopledger.pos.core.nlp.ShopVertical
import com.shopledger.pos.core.nlp.SmartItemMatcher
import com.shopledger.pos.core.sync.SyncManager
import com.shopledger.pos.data.local.entity.ItemVariantEntity
import com.shopledger.pos.data.model.CartLineItem
import com.shopledger.pos.data.model.InventoryItemWithVariants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

data class ParsedOrderLine(
    val itemQuery: String,
    val quantity: Double,
    val rawLine: String
)

data class OrderScanResult(
    val rawOcrText: String,
    val matchedCartLines: List<CartLineItem>,
    val unmatchedLines: List<String>
)

/**
 * On-device receipt and order-list scanner:
 * 1. Google Play Services ML Kit text recognition (downloaded by Play Services, not part of the APK).
 * 2. A deterministic parser plus SmartItemMatcher, so a list fills the cart offline.
 */
object OnDeviceOrderScannerManager {

    internal val KNOWN_UNITS = setOf(
        "pc", "pcs", "piece", "pieces",
        "pkt", "pkts", "packet", "packets", "pack",
        "kg", "kgs", "kilo", "g", "gm", "gms", "gram", "grams",
        "l", "ltr", "ltrs", "litre", "litres", "liter", "liters", "ml",
        "box", "boxes", "set", "sets", "pair", "pairs",
        "dzn", "dozen", "mtr", "m", "meter", "meters", "ft", "feet", "inch",
        "roll", "rolls", "bag", "bags", "bottle", "bottles",
        "strip", "strips", "tube", "tubes", "vial", "vials", "can", "cans"
    )

    private val NOISE_LINE_KEYWORDS = listOf(
        "grand total", "sub total", "subtotal", "total amount", "net payable",
        "tax invoice", "sale receipt", "estimate", "quotation", "thank you",
        "visit again", "gstin", "cgst", "sgst", "igst", "balance due",
        "amount paid", "payment mode", "bill no", "invoice no", "cash", "upi"
    )

    suspend fun extractTextFromBitmap(bitmap: Bitmap): Result<String> = withContext(Dispatchers.Default) {
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val visionText = Tasks.await(recognizer.process(image))
            recognizer.close()
            Result.success(reconstructSpatialOrderLines(visionText))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun extractTextFromUri(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        try {
            val image = InputImage.fromFilePath(context, uri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val visionText = Tasks.await(recognizer.process(image))
            recognizer.close()
            Result.success(reconstructSpatialOrderLines(visionText))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Reconstructs tabular rows from ML Kit bounding boxes by grouping [Text.Line] elements
     * sharing the same horizontal band and ordering them left-to-right.
     */
    private fun reconstructSpatialOrderLines(visionText: Text): String {
        val allLines = visionText.textBlocks.flatMap { it.lines }
        if (allLines.isEmpty()) return visionText.text

        val sortedByY = allLines.sortedBy { it.boundingBox?.centerY() ?: 0 }
        val rows = ArrayList<MutableList<Text.Line>>()

        for (line in sortedByY) {
            val box = line.boundingBox
            if (box == null) {
                rows.add(mutableListOf(line))
                continue
            }
            val centerY = box.centerY().toFloat()
            val height = (box.height().coerceAtLeast(16)).toFloat()
            val matchingRow = rows.lastOrNull { row ->
                val rowBoxes = row.mapNotNull { it.boundingBox }
                if (rowBoxes.isEmpty()) false
                else {
                    val avgY = rowBoxes.map { it.centerY() }.average().toFloat()
                    val avgH = rowBoxes.map { it.height().coerceAtLeast(16) }.average().toFloat()
                    abs(centerY - avgY) <= maxOf(height, avgH) * 0.65f
                }
            }
            if (matchingRow != null) {
                matchingRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }

        return rows.joinToString("\n") { row ->
            row.sortedBy { it.boundingBox?.left ?: 0 }
                .joinToString(" ") { it.text.trim() }
                .trim()
        }.trim()
    }

    /**
     * Parses a scanned receipt or order list text into cart-ready [CartLineItem] entries, matching every
     * extracted item against [inventory] via [SmartItemMatcher].
     */
    suspend fun parseOrderListToCart(
        rawText: String,
        inventory: List<InventoryItemWithVariants>,
        vertical: ShopVertical = SyncManager.getActiveVertical()
    ): OrderScanResult = withContext(Dispatchers.Default) {
        val parsedLines = extractOrderLines(rawText)
        val mergedByVariant = LinkedHashMap<String, CartLineItem>()
        val unmatched = ArrayList<String>()

        for (parsed in parsedLines) {
            val match = matchLineToInventory(parsed, inventory, vertical)
            if (match == null) {
                unmatched.add(parsed.rawLine)
            } else {
                val (parent, variant) = match
                val existing = mergedByVariant[variant.id]
                if (existing != null) {
                    mergedByVariant[variant.id] = existing.copy(
                        quantity = existing.quantity + parsed.quantity
                    )
                } else {
                    mergedByVariant[variant.id] = CartLineItem(
                        itemId = parent.item.id,
                        variantId = variant.id,
                        itemName = parent.item.displayName,
                        variantSummary = variant.buildVariantSummary(),
                        unit = variant.unit,
                        availableStock = variant.stockQuantity,
                        unitPurchasePricePaise = variant.purchasePricePaise,
                        defaultSellingPricePaise = variant.sellingPricePaise,
                        customSellingPricePaise = variant.sellingPricePaise,
                        skuCode = variant.skuCode,
                        barcode = variant.barcode,
                        gstRateBps = variant.gstRateBps,
                        quantity = parsed.quantity
                    )
                }
            }
        }

        OrderScanResult(
            rawOcrText = rawText,
            matchedCartLines = mergedByVariant.values.toList(),
            unmatchedLines = unmatched
        )
    }

    internal fun extractOrderLines(rawText: String): List<ParsedOrderLine> {
        val rawRows = rawText
            .split('\n', ';')
            .map { it.trim() }
            .filter { it.length >= 2 }

        val results = ArrayList<ParsedOrderLine>()
        for (rawLine in rawRows) {
            // 1. Pipe-delimited lists: ITEM | VARIANT | QTY | UNIT
            if (rawLine.contains('|')) {
                val parts = rawLine.split('|').map { it.trim() }
                if (parts.size >= 3) {
                    val qty = parts[2].replace(",", "").toDoubleOrNull()
                    if (qty != null && qty > 0.0) {
                        val query = listOf(parts[0], parts.getOrNull(1).orEmpty(), parts.getOrNull(3).orEmpty())
                            .filter { it.isNotBlank() && !it.equals("none", true) && !it.equals("n/a", true) }
                            .joinToString(" ")
                        if (query.isNotBlank()) {
                            results.add(ParsedOrderLine(query, qty, rawLine))
                            continue
                        }
                    }
                }
            }

            // Strip leading bullets / serial numbering ("1.", "2)", "(3)", "-", "•")
            var cleaned = rawLine
                .replace(Regex("""^\s*(?:\(?\d{1,3}\s*[.)\]:-]+|[-•*☑✓➤]+)\s*"""), "")
                .trim()
            if (cleaned.length < 2) continue

            val lower = cleaned.lowercase(Locale.ENGLISH)
            if (NOISE_LINE_KEYWORDS.any { lower == it || lower.startsWith("$it ") || lower.startsWith("$it:") }) {
                continue
            }
            // Skip pure currency / price totals like "Rs. 1,250.00"
            if (Regex("""^(?:rs\.?|inr|₹)?\s*\d[\d,]*(?:\.\d+)?\s*$""", RegexOption.IGNORE_CASE).matches(cleaned)) {
                continue
            }

            // Strip trailing currency price annotations if accompanied by quantity earlier (e.g. "x 5 = ₹250")
            cleaned = cleaned.replace(Regex("""\s*[=@]?\s*(?:rs\.?|inr|₹)\s*\d[\d,]*(?:\.\d+)?\s*$""", RegexOption.IGNORE_CASE), "").trim()

            var extractedQty: Double? = null
            var queryPart = cleaned

            // Pattern A: explicit multiplier at end: "4 inch SS Kabza x 12", "White Cement * 3 pkt"
            val multMatch = Regex("""^(.*?)\s*[x×*]\s*(\d+(?:\.\d+)?)(?:\s+([a-zA-Z]+))?\s*$""", RegexOption.IGNORE_CASE)
                .find(cleaned)
            if (multMatch != null) {
                val candidateQuery = multMatch.groupValues[1].trim()
                val qtyVal = multMatch.groupValues[2].toDoubleOrNull()
                if (candidateQuery.isNotBlank() && qtyVal != null && qtyVal > 0.0) {
                    extractedQty = qtyVal
                    queryPart = candidateQuery
                }
            }

            // Pattern B: trailing "- 5 pkt" / ": 2.5 kg" / "Qty: 4" / "5 pkt"
            if (extractedQty == null) {
                val trailUnitMatch = Regex("""^(.*?)(?:\s*[-:,]?\s*(?:qty|qnty|quantity)?\s*[:=-]?\s*)(\d+(?:\.\d+)?)\s*([a-zA-Z]+)\s*$""", RegexOption.IGNORE_CASE)
                    .find(cleaned)
                if (trailUnitMatch != null) {
                    val left = trailUnitMatch.groupValues[1].trim()
                    val qtyVal = trailUnitMatch.groupValues[2].toDoubleOrNull()
                    val unitWord = trailUnitMatch.groupValues[3].lowercase(Locale.ENGLISH)
                    if (left.isNotBlank() && qtyVal != null && qtyVal > 0.0 && unitWord in KNOWN_UNITS && unitWord != "inch") {
                        extractedQty = qtyVal
                        queryPart = left.trimEnd('-', ':', ',', ' ')
                    }
                }
            }

            // Pattern C: leading "5 pkt White Cement" or "2.5 kg Sugar"
            if (extractedQty == null) {
                val leadUnitMatch = Regex("""^(\d+(?:\.\d+)?)\s*([a-zA-Z]+)?\s+(.+)$""").find(cleaned)
                if (leadUnitMatch != null) {
                    val qtyVal = leadUnitMatch.groupValues[1].toDoubleOrNull()
                    val maybeUnit = leadUnitMatch.groupValues[2].lowercase(Locale.ENGLISH)
                    val rest = leadUnitMatch.groupValues[3].trim()
                    if (qtyVal != null && qtyVal > 0.0 && rest.length >= 2) {
                        if (maybeUnit in KNOWN_UNITS && maybeUnit != "inch") {
                            extractedQty = qtyVal
                            queryPart = rest
                        } else if (maybeUnit.isEmpty()) {
                            extractedQty = qtyVal
                            queryPart = rest
                        }
                    }
                }
            }

            // Pattern D: trailing standalone qty "Fevicol SH 2" or "White Cement - 5"
            if (extractedQty == null) {
                val trailNumMatch = Regex("""^(.*?)(?:\s*[-:,]\s*|\s+)(\d+(?:\.\d+)?)\s*$""").find(cleaned)
                if (trailNumMatch != null) {
                    val left = trailNumMatch.groupValues[1].trim()
                    val qtyVal = trailNumMatch.groupValues[2].toDoubleOrNull()
                    if (left.length >= 2 && qtyVal != null && qtyVal > 0.0 && qtyVal <= 1000.0) {
                        extractedQty = qtyVal
                        queryPart = left.trimEnd('-', ':', ',', ' ')
                    }
                }
            }

            // Clean trailing stray unit tokens if any remained
            val normalizedQuery = queryPart
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (normalizedQuery.isNotBlank()) {
                results.add(
                    ParsedOrderLine(
                        itemQuery = normalizedQuery,
                        quantity = extractedQty ?: 1.0,
                        rawLine = rawLine
                    )
                )
            }
        }
        return results
    }

    private fun matchLineToInventory(
        parsed: ParsedOrderLine,
        inventory: List<InventoryItemWithVariants>,
        vertical: ShopVertical
    ): Pair<InventoryItemWithVariants, ItemVariantEntity>? {
        val candidateQueries = LinkedHashSet<String>()
        candidateQueries.add(parsed.itemQuery)

        // Fallback query with unit suffixes stripped
        val tokens = parsed.itemQuery.split(' ').filter { token ->
            token.isNotBlank() && token.lowercase(Locale.ENGLISH) !in KNOWN_UNITS
        }
        if (tokens.isNotEmpty()) {
            candidateQueries.add(tokens.joinToString(" "))
        }

        var bestItem: InventoryItemWithVariants? = null
        var bestScore = 0.0

        for (query in candidateQueries) {
            for (item in inventory) {
                if (item.variants.isEmpty()) continue
                val score = SmartItemMatcher.calculateSearchRelevanceScore(query, item, vertical)
                if (score > bestScore) {
                    bestScore = score
                    bestItem = item
                }
            }
            if (bestScore >= 1200.0) break
        }

        // If full phrase failed due to extra adjectives in an order line, try bigrams / core tokens
        if (bestItem == null && tokens.size >= 2) {
            for (item in inventory) {
                if (item.variants.isEmpty()) continue
                val matchedTokens = countTokenMatches(tokens, item, vertical)
                if (matchedTokens > 0) {
                    val tokenScore = matchedTokens * 600.0
                    if (tokenScore > bestScore) {
                        bestScore = tokenScore
                        bestItem = item
                    }
                }
            }
        }

        val resolvedItem = bestItem ?: return null
        val bestVariant = pickBestVariant(resolvedItem, parsed.itemQuery) ?: return null

        return resolvedItem to bestVariant
    }

    /** Number of [tokens] (length >= 3) that each score >= 500 against [item]; shared with the stock-in matcher. */
    internal fun countTokenMatches(
        tokens: List<String>,
        item: InventoryItemWithVariants,
        vertical: ShopVertical
    ): Int = tokens.count { tok ->
        tok.length >= 3 && SmartItemMatcher.calculateSearchRelevanceScore(tok, item, vertical) >= 500.0
    }

    /**
     * Picks the variant of [resolvedItem] that best fits the free-text [itemQuery] (barcode / SKU /
     * size / material / finish words). Shared by the order scanner and the stock-in matcher.
     */
    internal fun pickBestVariant(
        resolvedItem: InventoryItemWithVariants,
        itemQuery: String
    ): ItemVariantEntity? {
        val lowerQuery = itemQuery.lowercase(Locale.ENGLISH)
        return resolvedItem.variants.maxByOrNull { v ->
            var vScore = 0
            if (v.barcode.isNotBlank() && lowerQuery.contains(v.barcode.lowercase(Locale.ENGLISH))) vScore += 100
            if (v.skuCode.isNotBlank() && lowerQuery.contains(v.skuCode.lowercase(Locale.ENGLISH))) vScore += 90
            if (v.sizeLabel.isNotBlank()) {
                v.sizeLabel.lowercase(Locale.ENGLISH).split(' ').filter { it.length >= 2 }.forEach { part ->
                    if (lowerQuery.contains(part)) vScore += 20
                }
            }
            if (v.materialLabel.isNotBlank()) {
                v.materialLabel.lowercase(Locale.ENGLISH).split(' ').filter { it.length >= 2 }.forEach { part ->
                    if (lowerQuery.contains(part)) vScore += 15
                }
            }
            if (v.colorFinishLabel.isNotBlank()) {
                v.colorFinishLabel.lowercase(Locale.ENGLISH).split(' ').filter { it.length >= 2 }.forEach { part ->
                    if (lowerQuery.contains(part)) vScore += 10
                }
            }
            vScore
        } ?: resolvedItem.variants.firstOrNull()
    }
}
