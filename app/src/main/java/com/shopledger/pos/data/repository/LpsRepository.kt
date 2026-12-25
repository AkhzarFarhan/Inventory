package com.shopledger.pos.data.repository

import com.shopledger.pos.R
import android.content.Context
import com.shopledger.pos.core.format.IndianCurrencyFormatter
import com.shopledger.pos.core.nlp.ShopVertical
import com.shopledger.pos.core.nlp.SmartItemMatcher
import com.shopledger.pos.core.share.ReceiptLineItem
import com.shopledger.pos.core.share.SaleReceiptData
import com.shopledger.pos.core.sync.SyncManager
import com.shopledger.pos.data.command.AppCommandEnvironment
import com.shopledger.pos.data.command.CatalogCommands
import com.shopledger.pos.data.command.DeviceCommands
import com.shopledger.pos.data.command.CheckoutLine
import com.shopledger.pos.data.command.CheckoutRequest
import com.shopledger.pos.data.command.CommandEnvironment
import com.shopledger.pos.data.command.CommandException
import com.shopledger.pos.data.command.InvoiceResult
import com.shopledger.pos.data.command.KhataCommands
import com.shopledger.pos.data.command.LegacyJsonImporter
import com.shopledger.pos.data.command.PaymentDirection
import com.shopledger.pos.data.command.ReturnLine
import com.shopledger.pos.data.command.SalesCommands
import com.shopledger.pos.data.command.StockInCommands
import com.shopledger.pos.data.command.StockInRequest
import com.shopledger.pos.data.command.StockInResult
import com.shopledger.pos.data.command.VariantEdit
import com.shopledger.pos.data.command.VariantSpec
import com.shopledger.pos.data.local.LpsDatabase
import com.shopledger.pos.data.local.dao.LastPurchaseInfo
import com.shopledger.pos.data.local.dao.SupplierItemSummary
import com.shopledger.pos.data.local.entity.InventoryItemEntity
import com.shopledger.pos.data.local.entity.InvoiceHeaderEntity
import com.shopledger.pos.data.local.entity.ItemVariantEntity
import com.shopledger.pos.data.local.entity.PartyEntity
import com.shopledger.pos.data.local.entity.PartyTransactionEntity
import com.shopledger.pos.data.local.entity.PurchaseBillEntity
import com.shopledger.pos.data.local.entity.PurchaseBillLineEntity
import com.shopledger.pos.data.local.entity.SaleRecordEntity
import com.shopledger.pos.data.local.entity.SearchHistoryEntity
import com.shopledger.pos.data.model.CartLineItem
import com.shopledger.pos.data.model.InventoryItemWithVariants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

typealias ShopRepository = LpsRepository

class LpsRepository(
    private val context: Context,
    private val database: LpsDatabase,
    private val env: CommandEnvironment = AppCommandEnvironment(context)
) {
    val appContext: Context get() = context
    private val inventoryDao = database.inventoryDao()
    private val saleDao = database.saleDao()
    private val searchHistoryDao = database.searchHistoryDao()
    private val shopDao = database.shopPartyAndLedgerDao()
    private val purchaseDao = database.purchaseDao()
    private val catalog = CatalogCommands(database, env)
    private val khata = KhataCommands(database, env)
    private val sales = SalesCommands(database, env)
    private val stockIn = StockInCommands(database, env)
    private val deviceCommands = DeviceCommands(database, env)


    val activeInventoryFlow: Flow<List<InventoryItemWithVariants>> =
        inventoryDao.observeAllActiveItemsAlphabetically()

    val salesHistoryFlow: Flow<List<SaleRecordEntity>> =
        saleDao.observeAllSalesChronological()

    val recentSearchesFlow: Flow<List<SearchHistoryEntity>> =
        searchHistoryDao.observeRecentSearches()

    val frequentSearchesFlow: Flow<List<SearchHistoryEntity>> =
        searchHistoryDao.observeFrequentSearches()

    val partiesFlow: Flow<List<PartyEntity>> =
        shopDao.observeAllParties()

    val invoiceHeadersFlow: Flow<List<InvoiceHeaderEntity>> =
        shopDao.observeAllInvoiceHeaders()

    val allLedgerEntriesFlow: Flow<List<PartyTransactionEntity>> =
        shopDao.observeAllLedgerEntries()

    val purchaseBillsFlow: Flow<List<PurchaseBillEntity>> =
        purchaseDao.observeAllBills()

    fun billsForSupplier(partyId: String): Flow<List<PurchaseBillEntity>> =
        purchaseDao.observeBillsForSupplier(partyId)

    fun itemsForSupplier(partyId: String): Flow<List<SupplierItemSummary>> =
        purchaseDao.observeItemsForSupplier(partyId)

    fun ledgerForParty(partyId: String): Flow<List<PartyTransactionEntity>> =
        shopDao.observePartyLedger(partyId)

    suspend fun purchaseLines(purchaseId: String): List<PurchaseBillLineEntity> =
        withContext(Dispatchers.IO) { purchaseDao.getLines(purchaseId) }

    suspend fun lastPurchaseForSku(skuId: String): LastPurchaseInfo? =
        withContext(Dispatchers.IO) { purchaseDao.lastPurchaseForSku(skuId) }

    val totalPendingSyncCountFlow: Flow<Int> = database.syncOutboxDao().observePendingCount()

    data class CheckoutOutcome(
        val receipt: SaleReceiptData,
        val oversoldItemNames: List<String>,
        val replayed: Boolean
    )

    data class NewVariantSpec(
        val sizeLabel: String = "",
        val materialLabel: String = "",
        val colorFinishLabel: String = "",
        val unit: String = "pcs",
        val purchasePricePaise: Long,
        val sellingPricePaise: Long,
        val stockQuantity: Double = 10.0,
        val lowStockThreshold: Double = 5.0,
        val barcode: String = "",
        val skuCode: String = "",
        val gstRateBps: Int = 0
    ) {
        fun toVariantSpec() = VariantSpec(
            sizeLabel = sizeLabel,
            materialLabel = materialLabel,
            colorFinishLabel = colorFinishLabel,
            unit = unit,
            purchasePricePaise = purchasePricePaise,
            sellingPricePaise = sellingPricePaise,
            openingStockMilli = IndianCurrencyFormatter.doubleToMilliUnits(stockQuantity),
            lowStockMilli = IndianCurrencyFormatter.doubleToMilliUnits(lowStockThreshold),
            barcode = barcode,
            skuCode = skuCode,
            gstRateBps = gstRateBps
        )
    }

    private fun newActionId(): String = UUID.randomUUID().toString()

    suspend fun localDeviceCode(): String = deviceCommands.localDeviceCode()

    /** Saves a whole scanned stock list (items, costs, movements, supplier bill) atomically. */
    suspend fun receiveScannedStock(request: StockInRequest): StockInResult = stockIn.receiveScannedStock(request)

    /** Role of whoever is using this device right now (OWNER until staff accounts exist). */
    fun currentRole(): com.shopledger.pos.data.command.Role = env.actor().role

    suspend fun setDeviceCode(code: String): String = deviceCommands.setDeviceCode(newActionId(), code)

    /**
     * Adds a brand-new parent product along with multiple variants/SKUs (each with its own distinct pricing).
     */
    suspend fun addNewItemWithVariants(
        displayName: String,
        category: String,
        variants: List<NewVariantSpec>
    ): String = catalog.createItem(newActionId(), displayName, category, variants.map { it.toVariantSpec() })

    suspend fun addNewItemWithVariant(
        displayName: String,
        category: String,
        sizeLabel: String,
        materialLabel: String,
        colorFinishLabel: String,
        unit: String,
        purchasePricePaise: Long,
        sellingPricePaise: Long,
        stockQuantity: Double,
        lowStockThreshold: Double,
        barcode: String = "",
        skuCode: String = "",
        gstRateBps: Int = 0
    ): String = addNewItemWithVariants(
        displayName, category,
        listOf(NewVariantSpec(sizeLabel, materialLabel, colorFinishLabel, unit, purchasePricePaise, sellingPricePaise, stockQuantity, lowStockThreshold, barcode, skuCode, gstRateBps))
    )

    suspend fun addVariantToExistingItem(
        itemId: String,
        newDisplayName: String? = null,
        newCategory: String? = null,
        sizeLabel: String,
        materialLabel: String,
        colorFinishLabel: String,
        unit: String,
        purchasePricePaise: Long,
        sellingPricePaise: Long,
        stockQuantity: Double,
        lowStockThreshold: Double,
        barcode: String = "",
        skuCode: String = "",
        gstRateBps: Int = 0
    ): String = catalog.addVariant(
        newActionId(), itemId,
        NewVariantSpec(sizeLabel, materialLabel, colorFinishLabel, unit, purchasePricePaise, sellingPricePaise, stockQuantity, lowStockThreshold, barcode, skuCode, gstRateBps).toVariantSpec(),
        renameTo = newDisplayName,
        recategorizeTo = newCategory
    )

    suspend fun updateItemAndVariant(
        item: InventoryItemEntity,
        newDisplayName: String,
        newCategory: String,
        variant: ItemVariantEntity,
        newSizeLabel: String,
        newMaterialLabel: String,
        newColorFinishLabel: String,
        newUnit: String,
        newPurchasePricePaise: Long,
        newSellingPricePaise: Long,
        newStockQuantity: Double,
        newLowStockThreshold: Double,
        newBarcode: String = variant.barcode,
        newSkuCode: String = variant.skuCode,
        newGstRateBps: Int = variant.gstRateBps
    ) {
        val newStockMilli = IndianCurrencyFormatter.doubleToMilliUnits(newStockQuantity)
        catalog.editItem(
            actionId = newActionId(),
            itemId = item.id,
            expectedItemUpdatedAt = item.updatedAt,
            newDisplayName = newDisplayName,
            newCategory = newCategory,
            variantId = variant.id,
            expectedVariantUpdatedAt = variant.updatedAt,
            edit = VariantEdit(
                sizeLabel = newSizeLabel,
                materialLabel = newMaterialLabel,
                colorFinishLabel = newColorFinishLabel,
                unit = newUnit,
                purchasePricePaise = newPurchasePricePaise,
                sellingPricePaise = newSellingPricePaise,
                lowStockMilli = IndianCurrencyFormatter.doubleToMilliUnits(newLowStockThreshold),
                barcode = newBarcode,
                skuCode = newSkuCode,
                gstRateBps = newGstRateBps,
                // Only when the user actually changed the count in the form; otherwise leave stock alone.
                targetStockMilli = newStockMilli.takeIf { it != variant.stockMilliUnits }
            )
        )
    }

    /**
     * Deletes an entire parent item or a single variant.
     */
    suspend fun deleteItemOrVariant(itemId: String, variantId: String?, totalVariantsCount: Int) =
        catalog.deleteItem(newActionId(), itemId, variantId.takeIf { totalVariantsCount > 1 })

    suspend fun executeCheckoutAndDeductStock(
        actionId: String,
        cartItems: List<CartLineItem>,
        buyerName: String = "",
        buyerPhone: String = "",
        paymentMode: String = "CASH",
        discountPaise: Long = 0L,
        amountPaidPaise: Long? = null,
        gstRateBps: Int = 0
    ): CheckoutOutcome = withContext(Dispatchers.IO) {
        val result = sales.checkout(
            CheckoutRequest(
                actionId = actionId,
                lines = cartItems.map {
                    CheckoutLine(it.variantId, IndianCurrencyFormatter.doubleToMilliUnits(it.quantity), it.customSellingPricePaise)
                },
                buyerName = buyerName,
                buyerPhone = buyerPhone,
                paymentMode = paymentMode,
                discountPaise = discountPaise,
                amountPaidPaise = amountPaidPaise,
                gstRateBps = gstRateBps
            )
        )
        val oversoldNames = result.lines.filter { it.skuId in result.oversoldVariantIds }.map { it.itemNameSnapshot }
        CheckoutOutcome(result.toReceipt(), oversoldNames, result.replayed)
    }

    private fun InvoiceResult.toReceipt(): SaleReceiptData = SaleReceiptData(
        receiptNumber = header.invoiceNumber,
        timestampMillis = header.issuedAt,
        buyerName = header.buyerName,
        buyerPhone = header.buyerPhone,
        sellerName = SyncManager.getSellerName(context),
        sellerWhatsAppPhone = SyncManager.getSellerWhatsAppNumber(context),
        isEstimate = false,
        items = lines.map {
            ReceiptLineItem(
                itemName = it.itemNameSnapshot,
                variantSummary = it.variantSummarySnapshot,
                quantity = it.qtyMilliUnits / 1000.0,
                unit = it.unitSnapshot,
                unitSellingPricePaise = it.unitSellPaise,
                lineTotalPaise = it.lineTotalPaise
            )
        },
        grandTotalPaise = header.grandTotalPaise,
        paymentMode = header.paymentMode,
        subtotalPaise = header.subtotalPaise,
        discountPaise = header.discountPaise,
        taxPaise = header.cgstPaise + header.sgstPaise + header.igstPaise,
        amountPaidPaise = header.amountPaidPaise,
        balanceDuePaise = header.balanceDuePaise,
        upiId = SyncManager.getUpiId(context),
        gstin = SyncManager.getGstin(context)
    )

    /**
     * Prepares an Estimate (Quotation / Kaccha Parcha) photo receipt without deducting stock.
     */
    suspend fun prepareEstimateReceiptData(
        cartItems: List<CartLineItem>,
        buyerName: String = "",
        buyerPhone: String = ""
    ): SaleReceiptData = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val receiptNo = "EST-" + java.text.SimpleDateFormat("yyMMdd-HHmmss", Locale.US).format(java.util.Date(now))
        val receiptLineItems = cartItems.map { line ->
            ReceiptLineItem(
                itemName = line.itemName,
                variantSummary = line.variantSummary,
                quantity = line.quantity,
                unit = line.unit,
                unitSellingPricePaise = line.customSellingPricePaise,
                lineTotalPaise = line.lineRevenuePaise
            )
        }
        val grandTotal = receiptLineItems.sumOf { it.lineTotalPaise }

        SaleReceiptData(
            receiptNumber = receiptNo,
            timestampMillis = now,
            buyerName = buyerName.trim(),
            buyerPhone = buyerPhone.trim(),
            sellerName = SyncManager.getSellerName(context),
            sellerWhatsAppPhone = SyncManager.getSellerWhatsAppNumber(context),
            isEstimate = true,
            items = receiptLineItems,
            grandTotalPaise = grandTotal,
            subtotalPaise = grandTotal,
            upiId = SyncManager.getUpiId(context),
            gstin = SyncManager.getGstin(context)
        )
    }

    suspend fun returnSaleLine(actionId: String, sale: SaleRecordEntity, qtyMilli: Long) {
        sales.returnItems(actionId, sale.invoiceId, listOf(ReturnLine(sale.id, qtyMilli)))
    }

    // -------------------------------------------------------------------------
    // Udhar Khata (Customer & Supplier Ledger)
    // -------------------------------------------------------------------------
    suspend fun addOrUpdateParty(
        id: String? = null,
        name: String,
        phone: String,
        partyType: String = "CUSTOMER",
        gstin: String = "",
        openingBalancePaise: Long = 0L
    ): String {
        if (id.isNullOrBlank()) {
            return khata.createParty(newActionId(), name, phone, partyType, gstin, openingBalancePaise)
        }
        val current = shopDao.getPartyById(id) ?: throw CommandException.NotFound(R.string.msg_not_found_party)
        khata.updateParty(newActionId(), id, current.updatedAt, name, phone, partyType, gstin)
        return id
    }

    /**
     * Records a *Jama* (payment received from customer or paid to supplier), updating balance atomically.
     */
    suspend fun recordPartyPaymentReceived(
        partyId: String,
        amountPaise: Long,
        paymentMode: String = "CASH",
        note: String = ""
    ) {
        khata.recordPayment(newActionId(), partyId, amountPaise, paymentMode, PaymentDirection.IN, note)
    }

    /** Money paid to a distributor (balance goes up toward 0). */
    suspend fun recordPaymentToDistributor(
        partyId: String,
        amountPaise: Long,
        paymentMode: String = "CASH",
        note: String = ""
    ) {
        khata.recordPayment(newActionId(), partyId, amountPaise, paymentMode, PaymentDirection.OUT, note)
    }

    /**
     * Records a search query in Search History (incrementing frequency if already searched before).
     */
    suspend fun recordSearchQuery(rawQuery: String, resultCount: Int) = withContext(Dispatchers.IO) {
        val trimmed = rawQuery.trim()
        if (trimmed.length < 2) return@withContext
        val normalized = trimmed.lowercase()
        val existing = searchHistoryDao.findByNormalizedQuery(normalized)
        val now = System.currentTimeMillis()
        if (existing != null) {
            searchHistoryDao.upsertSearchEntry(
                existing.copy(
                    rawQuery = trimmed,
                    resultCount = resultCount,
                    searchFrequency = existing.searchFrequency + 1,
                    lastSearchedAt = now
                )
            )
        } else {
            searchHistoryDao.upsertSearchEntry(
                SearchHistoryEntity(
                    shopId = env.shopId(),
                    rawQuery = trimmed,
                    normalizedQuery = normalized,
                    resultCount = resultCount,
                    searchFrequency = 1,
                    lastSearchedAt = now
                )
            )
        }
    }

    suspend fun deleteSearchHistoryItem(id: Long) = withContext(Dispatchers.IO) {
        searchHistoryDao.deleteSearchById(id)
    }

    suspend fun clearAllSearchHistory() = withContext(Dispatchers.IO) {
        searchHistoryDao.clearAllSearchHistory()
    }

    /**
     * Restores items, variants, sales, and parties from either a v1 LPS Hardware or v2 ShopLedger JSON backup.
     */
    suspend fun importBackupJson(jsonString: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { LegacyJsonImporter(database, env).import(jsonString) }
            .onFailure { it.printStackTrace() }
            .isSuccess
    }

    /** "Start empty": records the starter-catalog decision so sample items are never seeded later. */
    suspend fun markStarterCatalogDone() = withContext(Dispatchers.IO) { markStarterCatalogDecided(context) }

    /** Adds the practice items for [vertical] once, and only to a shop that has no items yet. */
    suspend fun seedStarterCatalogIfEmpty(vertical: ShopVertical = SyncManager.getActiveVertical()) = withContext(Dispatchers.IO) {
        if (seedPrefs(context).getBoolean(SEED_DONE_KEY, false)) return@withContext
        if (inventoryDao.countItems() == 0) {
            StarterCatalog.itemsFor(vertical).forEach { sample ->
                catalog.createItem(sample.actionId, sample.name, sample.category, sample.variants, isDemo = true)
            }
        }
        markStarterCatalogDecided(context)
    }

    /** Removes the practice items (see [StarterCatalog.isRemovableSample]). Bills made with them stay. Returns how many. */
    suspend fun removeSampleItems(): Int = withContext(Dispatchers.IO) { catalog.removeSampleItems(newActionId()) }

    companion object {
        private const val SEED_PREFS = "lps_seed_prefs"
        private const val SEED_DONE_KEY = "catalog_seeded_v1"

        private fun seedPrefs(context: Context) = context.getSharedPreferences(SEED_PREFS, Context.MODE_PRIVATE)

        fun markStarterCatalogDecided(context: Context) {
            seedPrefs(context).edit().putBoolean(SEED_DONE_KEY, true).commit()
        }
    }
}
