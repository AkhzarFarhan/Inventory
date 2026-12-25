package com.shopledger.pos.data.repository

import com.shopledger.pos.core.nlp.ShopVertical
import com.shopledger.pos.data.command.VariantSpec
import com.shopledger.pos.data.local.entity.InventoryItemEntity

/** A practice item. [actionId] is fixed, so adding the samples twice (or after a crash half-way) changes nothing. */
data class StarterItem(
    val actionId: String,
    val name: String,
    val category: String,
    val variants: List<VariantSpec>,
)

/** A few well-known items per kind of shop, so a new owner can practise a sale on things they recognise. */
object StarterCatalog {

    fun itemsFor(vertical: ShopVertical): List<StarterItem> = when (vertical) {
        ShopVertical.HARDWARE -> hardware
        ShopVertical.KIRANA -> kirana
        ShopVertical.PHARMA -> pharma
        ShopVertical.ELECTRONICS -> electronics
        ShopVertical.GENERAL -> general
    }

    private val sampleNames: Set<String> by lazy {
        ShopVertical.entries.flatMap(::itemsFor).map { it.name }.toSet()
    }

    /** A sample the owner has not renamed. A renamed sample has become a real item and must never be bulk-removed. */
    fun isRemovableSample(item: InventoryItemEntity): Boolean =
        item.isDemo && !item.isDeleted && item.displayName in sampleNames

    /** Prices are in rupees, stock in whole units; both are only examples. */
    private fun variant(
        size: String, unit: String, cost: Int, sell: Int, stock: Int, low: Int, material: String = "", color: String = "",
    ) = VariantSpec(
        sizeLabel = size, materialLabel = material, colorFinishLabel = color, unit = unit,
        purchasePricePaise = cost * 100L, sellingPricePaise = sell * 100L,
        openingStockMilli = stock * 1000L, lowStockMilli = low * 1000L,
    )

    private val hardware = listOf(
        StarterItem("seed-v1-hinge", "Butt Hinge (Kabza)", "Door & Window Fittings", listOf(
            variant("4 inch (100mm)", "pcs", 48, 75, 40, 10, material = "SS 304", color = "Silver / Chrome"),
            variant("4 inch (100mm)", "pcs", 65, 95, 18, 6, material = "SS 304", color = "Matt Black"),
            variant("6 inch (150mm)", "pcs", 145, 210, 12, 4, material = "Brass", color = "Antique Brass"),
        )),
        StarterItem("seed-v1-screw", "Drywall Screw (Black)", "Fasteners & Screws", listOf(
            variant("1.5 inch (38mm)", "box", 135, 190, 15, 5, material = "MS (Iron)", color = "Black"),
            variant("2 inch (50mm)", "box", 160, 225, 4, 5, material = "MS (Iron)", color = "Black"),
        )),
        StarterItem("seed-v1-bolt", "Tower Bolt (Chatkani)", "Door & Window Fittings", listOf(
            variant("6 inch (150mm)", "pcs", 82, 125, 24, 6, material = "SS", color = "Silver / Chrome"),
            variant("8 inch (200mm)", "pcs", 110, 165, 3, 5, material = "Aluminium", color = "Rose Gold"),
        )),
        StarterItem("seed-v1-adhesive", "Wood Adhesive (Fevicol SH)", "Paints & Adhesives", listOf(
            variant("1 kg", "pkt", 230, 290, 10, 3, color = "White"),
        )),
    )

    private val kirana = listOf(
        StarterItem("seed-v1-kirana-atta", "Wheat Flour (Atta)", "Staples & Grains", listOf(
            variant("5 kg", "pkt", 205, 235, 12, 4),
            variant("10 kg", "pkt", 400, 450, 6, 2),
        )),
        StarterItem("seed-v1-kirana-sugar", "Sugar (Cheeni)", "Staples & Grains", listOf(
            variant("Loose", "kg", 41, 46, 50, 10),
        )),
        StarterItem("seed-v1-kirana-oil", "Mustard Oil (Sarson Tel)", "Oils & Ghee", listOf(
            variant("1 ltr", "pcs", 148, 165, 20, 6),
        )),
        StarterItem("seed-v1-kirana-salt", "Iodised Salt (Namak)", "Spices & Masala", listOf(
            variant("1 kg", "pkt", 22, 28, 30, 10),
        )),
        StarterItem("seed-v1-kirana-biscuit", "Glucose Biscuit", "Snacks & Biscuits", listOf(
            variant("₹10 pack", "pcs", 8, 10, 3, 12),
        )),
        StarterItem("seed-v1-kirana-soap", "Bathing Soap (Sabun)", "Soaps & Household", listOf(
            variant("100 g", "pcs", 30, 36, 24, 6),
        )),
    )

    private val pharma = listOf(
        StarterItem("seed-v1-pharma-paracetamol", "Paracetamol Tablet", "Tablets & Capsules", listOf(
            variant("500 mg", "strip", 9, 15, 40, 10),
        )),
        StarterItem("seed-v1-pharma-ors", "ORS Powder", "OTC & Wellness", listOf(
            variant("21 g", "pkt", 16, 22, 30, 10),
        )),
        StarterItem("seed-v1-pharma-antiseptic", "Antiseptic Liquid", "OTC & Wellness", listOf(
            variant("100 ml", "bottle", 52, 68, 12, 4),
        )),
        StarterItem("seed-v1-pharma-bandage", "Cotton Bandage", "Surgical & Dressing", listOf(
            variant("4 inch", "pcs", 12, 20, 3, 10),
        )),
    )

    private val electronics = listOf(
        StarterItem("seed-v1-electronics-cable", "Type-C Data Cable", "Data Cables", listOf(
            variant("1 m", "pcs", 60, 120, 25, 8),
        )),
        StarterItem("seed-v1-electronics-charger", "Mobile Charger", "Chargers & Adapters", listOf(
            variant("20 W", "pcs", 220, 350, 10, 4),
        )),
        StarterItem("seed-v1-electronics-earphone", "Wired Earphone", "Audio & Earphones", listOf(
            variant("3.5 mm", "pcs", 75, 150, 15, 5),
        )),
        StarterItem("seed-v1-electronics-glass", "Tempered Glass", "Covers & Tempered Glass", listOf(
            variant("6.5 inch", "pcs", 20, 100, 4, 10),
        )),
    )

    private val general = listOf(
        StarterItem("seed-v1-general-notebook", "Notebook", "General Merchandise", listOf(
            variant("172 pages", "pcs", 32, 45, 40, 10),
        )),
        StarterItem("seed-v1-general-pen", "Ball Pen", "Fast Moving Items", listOf(
            variant("", "pcs", 6, 10, 60, 20, color = "Blue"),
        )),
        StarterItem("seed-v1-general-battery", "Pencil Cell (AA)", "Fast Moving Items", listOf(
            variant("", "pcs", 9, 15, 5, 12),
        )),
        StarterItem("seed-v1-general-bucket", "Plastic Bucket", "General Merchandise", listOf(
            variant("16 ltr", "pcs", 110, 160, 8, 3),
        )),
    )
}
