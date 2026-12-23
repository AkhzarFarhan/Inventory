package com.shopledger.pos

import android.app.KeyguardManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shopledger.pos.core.backup.OffPhoneBackup
import com.shopledger.pos.core.security.OwnerPinGuard
import com.shopledger.pos.core.update.AppUpdateManager
import com.shopledger.pos.core.update.UpdateStatus
import com.shopledger.pos.core.voice.VoiceSearch
import com.shopledger.pos.data.repository.StarterCatalog
import com.shopledger.pos.ui.screens.help.HelpSheet
import com.shopledger.pos.ui.screens.items.HomeNotice
import com.shopledger.pos.ui.screens.security.OwnerPinDialog
import com.shopledger.pos.ui.screens.settings.BackupSheet
import com.shopledger.pos.ui.screens.settings.CostCodeSheet
import com.shopledger.pos.ui.screens.settings.rememberRestoreActions
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.material3.Surface
import com.shopledger.pos.ui.text.UiText
import com.shopledger.pos.ui.screens.stockin.StockInEntrySheet
import com.shopledger.pos.ui.screens.stockin.StockInEvent
import com.shopledger.pos.ui.screens.stockin.StockInReviewScreen
import com.shopledger.pos.ui.screens.stockin.StockInViewModel
import com.shopledger.pos.ui.theme.ConfirmDialog
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import com.shopledger.pos.core.backup.AppRestarter
import com.shopledger.pos.core.backup.BackupException
import com.shopledger.pos.core.backup.BackupShare
import com.shopledger.pos.core.draft.ItemDraftManager
import com.shopledger.pos.core.error.AppErrorManager
import com.shopledger.pos.core.error.FloatingAppMessageHost
import com.shopledger.pos.core.format.IndianCurrencyFormatter
import com.shopledger.pos.core.share.ReceiptShareManager
import com.shopledger.pos.core.sync.SyncManager
import com.shopledger.pos.data.local.DatabaseHealth
import com.shopledger.pos.data.local.LpsDatabase
import com.shopledger.pos.data.local.PendingRestore
import com.shopledger.pos.ui.MainViewModel
import com.shopledger.pos.ui.displayLabel
import com.shopledger.pos.ui.i18n.AppLanguage
import com.shopledger.pos.ui.i18n.AppLanguageStore
import com.shopledger.pos.ui.navigation.AppScaffold
import com.shopledger.pos.ui.navigation.AppTab
import com.shopledger.pos.ui.screens.inventory.AddEditItemSheet
import com.shopledger.pos.ui.screens.checkout.CheckoutRoute
import com.shopledger.pos.ui.screens.inventory.ItemEditorMode
import com.shopledger.pos.ui.screens.inventory.OrderScanSheet
import com.shopledger.pos.ui.screens.items.AddToCartEvent
import com.shopledger.pos.ui.screens.items.AddToCartSheet
import com.shopledger.pos.ui.screens.items.AddToCartState
import com.shopledger.pos.ui.screens.items.AddToCartVariantRow
import com.shopledger.pos.ui.screens.items.ItemsHomeScreen
import com.shopledger.pos.ui.screens.items.statusOf
import com.shopledger.pos.ui.screens.items.variantStockText
import com.shopledger.pos.ui.text.variantLabel
import com.shopledger.pos.data.local.dao.LastPurchaseInfo
import com.shopledger.pos.data.local.entity.PurchaseBillLineEntity
import com.shopledger.pos.ui.screens.khata.DistributorDetailScreen
import com.shopledger.pos.ui.screens.khata.DistributorDetailState
import com.shopledger.pos.ui.screens.khata.DistributorEvent
import com.shopledger.pos.ui.screens.khata.KhataTab
import com.shopledger.pos.ui.screens.khata.PayDistributorDialog
import com.shopledger.pos.ui.screens.khata.PurchaseBillSheet
import com.shopledger.pos.ui.screens.more.MoreScreen
import com.shopledger.pos.ui.screens.recovery.DatabaseRecoveryScreen
import com.shopledger.pos.ui.screens.setup.SetupEvent
import com.shopledger.pos.ui.screens.setup.SetupWizardHost
import com.shopledger.pos.ui.screens.sales.BillsTab
import com.shopledger.pos.ui.screens.sales.ReceiptShareDialog
import com.shopledger.pos.ui.theme.ShopLedgerTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val app = application as ShopLedgerApp
        MainViewModel.Factory(app.repository)
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguageStore.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            // Android 15+ draws apps under the status and navigation bars. One padding here keeps every screen clear of them
            // and of the keyboard; screens inside then see no insets left to handle.
            ShopLedgerTheme { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
                val health by DatabaseHealth.state.collectAsState()
                when (val current = health) {
                    is DatabaseHealth.State.Failed -> DatabaseRecoveryScreen(
                        reason = current.reason,
                        hasSafetyCopy = current.safetyCopy != null,
                        onShareSafetyCopy = {
                            current.safetyCopy?.let { BackupShare.share(this@MainActivity, it, getString(R.string.share_data_file_chooser)) }
                        },
                        onRetry = { AppRestarter.restart(this@MainActivity) },
                        latestSnapshotTime = remember { (application as ShopLedgerApp).backupManager.latestSnapshot()?.lastModified() },
                        onRestoreSnapshot = {
                            restoreLatestSnapshot(application as ShopLedgerApp)
                        }
                    )
                    DatabaseHealth.State.Ok -> {
                        val setupDone by SyncManager.isSetupCompletedFlow.collectAsState()
                        if (setupDone) LpsHardwareMainApp(viewModel = viewModel) else FirstRunSetup(viewModel)
                    }
                }
            } }
        }
    }
}

/**
 * Stages a restore off the main thread and out of reach of cancellation, then restarts the app from inside that same
 * non-cancellable section: once a backup is staged the restart always follows, whatever happens to the UI (rotation,
 * closing the sheet). Returns null when the restart is under way (the process ends), otherwise a message for the user;
 * staging is undone in every failure case so a staged file can never be applied later without the user's restart.
 */
private suspend fun stageRestore(app: ShopLedgerApp, stage: () -> Int): String? =
    withContext(NonCancellable + Dispatchers.IO) {
        val dbName = LpsDatabase.DB_NAME
        val text = AppLanguageStore.localizedContext(app)
        // Plain message for the shopkeeper; the technical reason only rides along in debug builds.
        fun plain(@androidx.annotation.StringRes id: Int, cause: Throwable?): String =
            text.getString(id) + if (BuildConfig.DEBUG && cause?.message != null) " (${cause.message})" else ""
        var staged = false
        try {
            stage()
            staged = true
            PendingRestore.armStaged(app, dbName)
            if (!AppRestarter.restart(app)) {
                PendingRestore.discardStaged(app, dbName)
                text.getString(R.string.msg_restore_no_restart)
            } else {
                null
            }
        } catch (e: BackupException) {
            runCatching { PendingRestore.discardStaged(app, dbName) }
            plain(e.userMessage, e)
        } catch (e: Throwable) {
            runCatching { PendingRestore.discardStaged(app, dbName) }
            if (e is CancellationException) throw e
            plain(if (staged) R.string.msg_restore_not_started else R.string.msg_backup_unreadable, e)
        }
    }

@Composable
fun LpsHardwareMainApp(viewModel: MainViewModel) {
    val app = LocalContext.current.applicationContext as ShopLedgerApp
    val activity = LocalContext.current as? Activity
    val filteredInventory by viewModel.filteredInventoryState.collectAsState()
    val allInventory by viewModel.allInventoryState.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val isSellerUnlocked by viewModel.isSellerUnlocked.collectAsState()
    val recentSearches by viewModel.recentSearchesState.collectAsState()
    val salesHistory by viewModel.salesHistoryState.collectAsState()
    val carts by viewModel.cartsState.collectAsState()
    val activeCartId by viewModel.activeCartIdState.collectAsState()
    val activeCartSession = remember(carts, activeCartId) {
        carts.firstOrNull { it.cartId == activeCartId } ?: carts.first()
    }
    val activeReceipt by viewModel.activeReceiptForSharing.collectAsState()
    val activeSellerName by SyncManager.sellerNameFlow.collectAsState()
    val savedItemDraft by ItemDraftManager.draftFlow.collectAsState()
    val parties by viewModel.partiesState.collectAsState()
    val invoiceHeaders by viewModel.invoiceHeadersState.collectAsState()
    val partyLedgerEntries by viewModel.partyLedgerEntriesState.collectAsState()
    val purchaseBills by viewModel.purchaseBillsState.collectAsState()
    val context = LocalContext.current
    val activeCartLabel = activeCartSession.displayLabel(context)
    val activeCartQtyByVariant = remember(activeCartSession.items) {
        activeCartSession.items.associate { it.variantId to it.quantity }
    }
    val activeCartPriceByVariant = remember(activeCartSession.items) {
        activeCartSession.items.associate { it.variantId to it.customSellingPricePaise }
    }
    val stockInViewModel: StockInViewModel = viewModel(factory = StockInViewModel.Factory(app.repository))
    val stockInReview by stockInViewModel.state.collectAsState()
    var showStockInSheet by rememberSaveable { mutableStateOf(false) }
    var confirmDiscardStockIn by remember { mutableStateOf(false) }
    val stockInReading by stockInViewModel.reading.collectAsState()
    // Once a review is open the entry sheet has done its job.
    LaunchedEffect(stockInReview != null) { if (stockInReview != null) showStockInSheet = false }
    LaunchedEffect(parties) { stockInViewModel.setSuppliers(parties) }
    LaunchedEffect(allInventory) { stockInViewModel.setInventory(allInventory) }
    LaunchedEffect(stockInReview?.saved) {
        val saved = stockInReview?.saved ?: return@LaunchedEffect
        val count = saved.createdItems + saved.restockedItems
        val added = context.resources.getQuantityString(R.plurals.stock_in_saved, count, count)
        val detail = if (saved.supplierDuePaise > 0L) {
            added + " " + context.getString(R.string.stock_in_saved_due, IndianCurrencyFormatter.formatPaise(saved.supplierDuePaise))
        } else added
        AppErrorManager.reportSuccess(UiText.Res(R.string.stock_in_saved_title), UiText.Raw(detail))
        stockInViewModel.close()
    }

    var currentTab by rememberSaveable { mutableStateOf(AppTab.ITEMS) }
    var activeEditorMode by remember { mutableStateOf<ItemEditorMode?>(null) }
    var addSheetItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var showCheckout by rememberSaveable { mutableStateOf(false) }
    var showSetupAgain by rememberSaveable { mutableStateOf(false) }
    var showOrderScanSheet by remember { mutableStateOf(false) }
    var showBackupSheet by rememberSaveable { mutableStateOf(false) }
    var showCostCodeSheet by rememberSaveable { mutableStateOf(false) }
    var showHelpSheet by rememberSaveable { mutableStateOf(false) }
    var confirmRemoveSamples by rememberSaveable { mutableStateOf(false) }
    var openDistributorId by rememberSaveable { mutableStateOf<String?>(null) }
    var payDistributorId by rememberSaveable { mutableStateOf<String?>(null) }
    var openPurchaseBillId by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(isSellerUnlocked) {
        if (!isSellerUnlocked) {
            openDistributorId = null
            payDistributorId = null
            openPurchaseBillId = null
            showCostCodeSheet = false
            confirmRemoveSamples = false
        }
    }
    val pinGuard = remember { OwnerPinGuard.forApp(context) }
    // What the owner tapped while owner mode was locked; runs as soon as the PIN is right.
    var afterUnlock by remember { mutableStateOf<(() -> Unit)?>(null) }
    val requireOwner: (() -> Unit) -> Unit = { action ->
        when {
            isSellerUnlocked -> action()
            SyncManager.hasOwnerPin() -> afterUnlock = action
            else -> {
                viewModel.setSellerUnlocked(true)
                action()
            }
        }
    }
    val requestToggleSeller = {
        if (isSellerUnlocked) viewModel.setSellerUnlocked(false) else requireOwner {}
    }
    val screenLockCheck = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            SyncManager.saveOwnerPin(context, "")
            pinGuard.reset()
            pinGuard.removedWithScreenLockAt = System.currentTimeMillis()
            viewModel.setSellerUnlocked(true)
            val action = afterUnlock
            afterUnlock = null
            action?.invoke()
            AppErrorManager.reportInfo(UiText.Res(R.string.pin_removed_title), UiText.Res(R.string.pin_removed_detail))
        }
    }
    AutoLockOwnerMode(isUnlocked = isSellerUnlocked, onLock = {
        viewModel.setSellerUnlocked(false)
        // Not closed on every lock: after Android ends the app behind the file picker, the picked backup still has to land here.
        showBackupSheet = false
    })

    val offPhoneBackup by OffPhoneBackup.state.collectAsState()
    val updateStatus by AppUpdateManager.status.collectAsState()
    var updateCardHidden by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { AppUpdateManager.checkOncePerDay(context) }
    val samples = remember(allInventory) { allInventory.map { it.item }.filter(StarterCatalog::isRemovableSample) }
    // A few trial bills of practice items are nothing to back up yet; "remove practice items" is the useful card then.
    val hasShopData = parties.isNotEmpty() || purchaseBills.isNotEmpty() || allInventory.size > samples.size ||
        salesHistory.size >= if (samples.isEmpty()) 1 else 10
    val backupDue = remember(offPhoneBackup, hasShopData, currentTab) {
        OffPhoneBackup.isDue(offPhoneBackup, hasShopData, System.currentTimeMillis())
    }
    val homeNotice = when {
        backupDue -> HomeNotice(
            title = stringResource(if (offPhoneBackup.savedAt == null) R.string.notice_backup_first_title else R.string.notice_backup_title),
            message = stringResource(R.string.notice_backup_body),
            actionText = stringResource(R.string.notice_backup_action),
            onAction = { requireOwner { showBackupSheet = true } },
            laterText = stringResource(R.string.notice_later),
            onLater = { OffPhoneBackup.snooze(context) },
        )
        updateStatus is UpdateStatus.UpdateAvailable && !updateCardHidden -> HomeNotice(
            title = stringResource(R.string.update_available, (updateStatus as UpdateStatus.UpdateAvailable).latestVersion),
            message = stringResource(R.string.notice_update_body),
            actionText = stringResource(R.string.notice_update_action),
            onAction = { currentTab = AppTab.MORE },
            laterText = stringResource(R.string.notice_later),
            onLater = { updateCardHidden = true },
        )
        samples.isNotEmpty() -> HomeNotice(
            title = stringResource(R.string.notice_samples_title),
            message = stringResource(R.string.notice_samples_body),
            actionText = stringResource(R.string.notice_samples_action),
            onAction = { requireOwner { confirmRemoveSamples = true } },
        )
        else -> null
    }

    val duePartyCount = parties.count { it.partyType != "SUPPLIER" && it.currentBalancePaise > 0L }

    Box(modifier = Modifier.fillMaxSize()) {
        AppScaffold(
            selectedTab = currentTab,
            onTabSelected = { currentTab = it },
            badges = mapOf(AppTab.KHATA to duePartyCount),
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                when (currentTab) {
                    AppTab.ITEMS -> ItemsHomeScreen(
                        shopName = activeSellerName.ifBlank { stringResource(R.string.app_name) },
                        items = filteredInventory,
                        searchQuery = searchQuery,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        isSellerUnlocked = isSellerUnlocked,
                        onToggleSeller = requestToggleSeller,
                        carts = carts.map {
                            com.shopledger.pos.ui.screens.cart.CartChip(
                                cartId = it.cartId,
                                label = it.displayLabel(context),
                                lineCount = it.items.size,
                                subtotalPaise = it.items.sumOf { line -> line.lineRevenuePaise },
                            )
                        },
                        activeCartId = activeCartId,
                        onSwitchCart = viewModel::switchActiveCart,
                        onNewCart = {
                            if (viewModel.createNewCart() == null) AppErrorManager.reportInfo(
                                UiText.Res(R.string.cart_limit_title),
                                UiText.Res(R.string.cart_limit_message, listOf(com.shopledger.pos.ui.MAX_OPEN_CARTS)),
                            )
                        },
                        onRenameCart = viewModel::renameCart,
                        onCloseCart = viewModel::closeCart,
                        onSell = { showCheckout = true },
                        onOpenItem = { item, _, _ -> addSheetItemId = item.id },
                        onEditItem = { group, variant ->
                            requireOwner { activeEditorMode = ItemEditorMode.ManageItem(group, variant.id) }
                        },
                        onAddToCart = { item, variant ->
                            viewModel.addOrUpdateCartItem(item, variant, 1.0)
                            AppErrorManager.reportSuccess(
                                UiText.Res(R.string.cart_added_title),
                                UiText.Res(R.string.cart_added_message, listOf(item.displayName, activeCartLabel)),
                            )
                        },
                        activeCartQtyByVariant = activeCartQtyByVariant,
                        activeCartPriceByVariant = activeCartPriceByVariant,
                        onUpdateCartQty = { item, variant, newQty ->
                            val existing = activeCartSession.items.firstOrNull { it.variantId == variant.id }
                            when {
                                newQty <= 0.0 -> viewModel.removeCartLine(variant.id)
                                existing != null -> viewModel.updateCartLineQuantityAndPrice(
                                    variant.id,
                                    newQty,
                                    existing.customSellingPricePaise,
                                )
                                else -> viewModel.addOrUpdateCartItem(item, variant, newQty)
                            }
                        },
                        onCommitSearch = viewModel::commitSearchToHistory,
                        recentSearches = recentSearches,
                        onDeleteRecentSearch = viewModel::deleteSearchHistoryItem,
                        onClearRecentSearches = viewModel::clearAllSearchHistory,
                        draftName = savedItemDraft?.takeIf { it.hasContent }?.itemName,
                        onResumeDraft = {
                            requireOwner { activeEditorMode = ItemEditorMode.AddNewItem }
                        },
                        onDiscardDraft = { ItemDraftManager.clearDraft(context) },
                        onStockIn = { showStockInSheet = true },
                        // A review kept while seller mode is locked must stay findable: tap to unlock and continue.
                        resumeStockInRows = stockInReview?.rows?.size?.takeIf { !isSellerUnlocked },
                        onResumeStockIn = requestToggleSeller,
                        notice = homeNotice,
                        voiceLanguage = remember(allInventory) { VoiceSearch.languageFor(allInventory.map { it.item.displayName }) },
                    )
                    AppTab.BILLS -> BillsTab(
                        sales = salesHistory,
                        isSellerUnlocked = isSellerUnlocked,
                        onToggleSellerUnlocked = requestToggleSeller,
                        onOpenReceiptShare = viewModel::openReceiptForHistoricalSale,
                        onReturnSale = viewModel::returnSaleLine,
                        purchaseBills = purchaseBills,
                        onOpenPurchaseBill = { openPurchaseBillId = it },
                        invoiceHeaders = invoiceHeaders,
                        ledgerEntries = partyLedgerEntries,
                    )
                    AppTab.KHATA -> KhataTab(
                        parties = parties,
                        ledgerEntries = partyLedgerEntries,
                        purchaseBills = purchaseBills,
                        isSellerUnlocked = isSellerUnlocked,
                        onRequestUnlock = requestToggleSeller,
                        onAddParty = viewModel::addOrUpdateParty,
                        onRecordPaymentReceived = viewModel::recordPartyPaymentReceived,
                        onAddDistributor = viewModel::addDistributor,
                        onPayDistributor = viewModel::recordPaymentToDistributor,
                        onOpenDistributor = { openDistributorId = it },
                    )
                    AppTab.MORE -> MoreScreen(
                        isSellerUnlocked = isSellerUnlocked,
                        onToggleSeller = requestToggleSeller,
                        language = remember { AppLanguageStore.get(context) },
                        onLanguageSelected = { lang ->
                            if (lang != AppLanguageStore.get(context)) {
                                AppLanguageStore.set(context, lang)
                                activity?.recreate()
                            }
                        },
                        loadDeviceCode = { withContext(Dispatchers.IO) { app.repository.localDeviceCode() } },
                        onSaveDeviceCode = { code -> withContext(Dispatchers.IO) { app.repository.setDeviceCode(code) } },
                        onOpenBackup = { requireOwner { showBackupSheet = true } },
                        onOpenCostCode = { requireOwner { showCostCodeSheet = true } },
                        onOpenHelp = { showHelpSheet = true },
                        onRunSetupAgain = { showSetupAgain = true },
                        setupIncludesPin = !SyncManager.hasOwnerPin() || isSellerUnlocked,
                    )
                }
            }
        }

        // The Stock In sheet stays composed (its camera/gallery launchers must survive rotation and tab changes).
        StockInEntrySheet(
            visible = showStockInSheet,
            isSellerUnlocked = isSellerUnlocked,
            onRequestUnlock = requireOwner,
            onManualBill = {
                stockInViewModel.openManual()
                showStockInSheet = false
            },
            onAddManually = {
                showStockInSheet = false
                activeEditorMode = ItemEditorMode.AddNewItem
            },
            onDismiss = { showStockInSheet = false },
            reading = stockInReading,
            hasUnsavedReview = stockInReview != null,
            onDiscardReview = { stockInViewModel.close() },
            onPhotos = { uris -> stockInViewModel.readPhotos(context, uris) },
            onBitmap = { bitmap -> stockInViewModel.readBitmap(bitmap) },
        )

        openDistributorId?.takeIf { isSellerUnlocked }?.let { distId ->
            val party = parties.firstOrNull { it.id == distId }
            if (party != null) {
                val distLedger by remember(distId) { viewModel.ledgerForParty(distId) }.collectAsState(initial = emptyList())
                val distBills by remember(distId) { viewModel.billsForSupplier(distId) }.collectAsState(initial = emptyList())
                val distItems by remember(distId) { viewModel.itemsForSupplier(distId) }.collectAsState(initial = emptyList())
                BackHandler { openDistributorId = null }
                Surface(modifier = Modifier.fillMaxSize().zIndex(9f)) {
                    DistributorDetailScreen(
                        state = DistributorDetailState(
                            party = party,
                            ledger = distLedger,
                            bills = distBills,
                            items = distItems,
                        ),
                        onEvent = { event ->
                            when (event) {
                                DistributorEvent.Close -> openDistributorId = null
                                DistributorEvent.Pay -> payDistributorId = party.id
                                is DistributorEvent.OpenBill -> openPurchaseBillId = event.purchaseId
                                DistributorEvent.Call -> {
                                    if (party.phone.isNotBlank()) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${party.phone}")))
                                        }
                                    }
                                }
                                DistributorEvent.WhatsApp -> {
                                    val shopName = activeSellerName.ifBlank { context.getString(R.string.app_name) }
                                    val owed = IndianCurrencyFormatter.formatPaise((-party.currentBalancePaise).coerceAtLeast(0L))
                                    val msg = context.getString(R.string.distributor_whatsapp_text, party.name, shopName, owed)
                                    ReceiptShareManager.shareTextToWhatsApp(context, msg, party.phone)
                                }
                            }
                        },
                    )
                }
            }
        }

        payDistributorId?.takeIf { isSellerUnlocked }?.let { id ->
            parties.firstOrNull { it.id == id }?.let { target ->
                PayDistributorDialog(
                    party = target,
                    onConfirm = { amount, mode, note ->
                        viewModel.recordPaymentToDistributor(target.id, amount, mode, note)
                        payDistributorId = null
                    },
                    onDismiss = { payDistributorId = null },
                )
            }
        }

        openPurchaseBillId?.takeIf { isSellerUnlocked }?.let { billId ->
            purchaseBills.firstOrNull { it.id == billId }?.let { bill ->
                var lines by remember(billId) { mutableStateOf<List<PurchaseBillLineEntity>>(emptyList()) }
                LaunchedEffect(billId) { lines = viewModel.purchaseLines(billId) }
                PurchaseBillSheet(
                    bill = bill,
                    lines = lines,
                    onDismiss = { openPurchaseBillId = null },
                )
            }
        }

        // A locked seller mode hides the review without losing it: unlock again and it is still there.
        stockInReview?.takeIf { isSellerUnlocked }?.let { review ->
            val requestClose = {
                if (!review.saving) {
                    if (review.rows.isEmpty()) stockInViewModel.close() else confirmDiscardStockIn = true
                }
            }
            BackHandler(onBack = requestClose)
            Surface(modifier = Modifier.fillMaxSize().zIndex(10f)) {
                StockInReviewScreen(
                    state = review,
                    onEvent = { event ->
                        when (event) {
                            StockInEvent.Close -> requestClose()
                            StockInEvent.Rescan -> {
                                stockInViewModel.close()
                                showStockInSheet = true
                            }
                            StockInEvent.AddManually -> {
                                stockInViewModel.close()
                                activeEditorMode = ItemEditorMode.AddNewItem
                            }
                            else -> stockInViewModel.onEvent(event)
                        }
                    },
                )
            }
            if (confirmDiscardStockIn) {
                ConfirmDialog(
                    title = stringResource(R.string.review_discard_title),
                    message = stringResource(R.string.review_discard_message),
                    confirmText = stringResource(R.string.review_discard_confirm),
                    destructive = true,
                    onConfirm = {
                        confirmDiscardStockIn = false
                        stockInViewModel.close()
                    },
                    onDismiss = { confirmDiscardStockIn = false },
                )
            }
        }

        // "Run setup again" from More: no sample-data step; the PIN step is offered only when no PIN exists or seller mode
        // is unlocked (the same gate the Security card uses), and skipping it never clears an existing PIN.
        if (showSetupAgain) {
            Surface(modifier = Modifier.fillMaxSize().zIndex(11f)) {
                SetupWizardHost(
                    firstRun = false,
                    initialName = activeSellerName.takeIf { SyncManager.hasStoredSellerName(context) }.orEmpty(),
                    initialVertical = SyncManager.getActiveVertical(),
                    pinAvailable = !SyncManager.hasOwnerPin() || isSellerUnlocked,
                    language = remember { AppLanguageStore.get(context) },
                    onLanguageSelected = { lang -> switchLanguage(context, activity, lang) },
                    onFinish = { done ->
                        saveSetupChoices(context, done)
                        showSetupAgain = false
                    },
                    onCancel = { showSetupAgain = false },
                )
            }
        }

        // One-screen checkout: a full-screen destination above the tabs (Sell button, "open cart", scanned order list).
        if (showCheckout) {
            BackHandler(onBack = { showCheckout = false })
            Surface(modifier = Modifier.fillMaxSize().zIndex(9f)) {
                CheckoutRoute(
                    viewModel = viewModel,
                    onClose = { showCheckout = false },
                    onOpenOrderScanner = { showOrderScanSheet = true },
                )
            }
        }

        FloatingAppMessageHost(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
                .zIndex(20f)
        )
    }

    val allExistingCategories = remember(allInventory) {
        allInventory.map { it.item.category }.filter { it.isNotBlank() }.distinct()
    }

    run {
        // Add / Edit Item & Variant Sheet
        activeEditorMode?.let { mode ->
            val managedVariantId = (mode as? ItemEditorMode.ManageItem)?.let { m ->
                if (m.startInAddVariantMode) null else m.initialVariantId ?: m.itemWithVariants.variants.firstOrNull()?.id
            }
            val lastPurchase by produceState<LastPurchaseInfo?>(initialValue = null, key1 = managedVariantId) {
                value = managedVariantId?.let { viewModel.lastPurchaseForSku(it) }
            }
            AddEditItemSheet(
                mode = mode,
                existingCategories = allExistingCategories,
                isSellerUnlocked = isSellerUnlocked,
                lastPurchase = lastPurchase,
                onCheckDuplicate = viewModel::checkCandidateDuplicate,
                onSaveNewItemWithVariants = viewModel::addNewItemWithVariants,
                onSaveVariantToParent = viewModel::addVariantToExistingItem,
                onUpdateExisting = viewModel::updateExistingItemAndVariant,
                onDeleteItemOrVariant = viewModel::deleteItemOrVariant,
                onSwitchToManageItem = { matchedParent, initialVariantId, isAddingNew, pSize, pMat, pCol ->
                    activeEditorMode = ItemEditorMode.ManageItem(
                        itemWithVariants = matchedParent,
                        initialVariantId = initialVariantId,
                        startInAddVariantMode = isAddingNew,
                        prefillSize = pSize,
                        prefillMaterial = pMat,
                        prefillColor = pCol
                    )
                },
                onDismiss = { activeEditorMode = null }
            )
        }

        addSheetItemId?.let { itemId ->
            val group = allInventory.firstOrNull { it.item.id == itemId }
            if (group == null) {
                addSheetItemId = null
                return@let
            }
            val session = activeCartSession
            val state = AddToCartState(
                itemName = group.item.displayName,
                cartLabel = session.displayLabel(context),
                variants = group.variants.map { v ->
                    val cartLine = session.items.firstOrNull { it.variantId == v.id }
                    AddToCartVariantRow(
                        variantId = v.id,
                        label = v.buildVariantSummary().variantLabel(),
                        pricePaise = cartLine?.customSellingPricePaise ?: v.sellingPricePaise,
                        purchasePricePaise = v.purchasePricePaise,
                        stockText = variantStockText(v),
                        status = statusOf(v),
                        qtyInCart = cartLine?.quantity ?: 0.0,
                        unit = v.unit,
                        defaultPricePaise = v.sellingPricePaise,
                    )
                },
                cartLineCount = session.items.size,
                cartTotalPaise = session.items.sumOf { it.lineRevenuePaise },
                isSellerUnlocked = isSellerUnlocked,
            )
            AddToCartSheet(
                state = state,
                onDismiss = { addSheetItemId = null },
                onEvent = { e ->
                    when (e) {
                        is AddToCartEvent.Add -> group.variants.firstOrNull { it.id == e.variantId }
                            ?.let { viewModel.addOrUpdateCartItem(group.item, it, 1.0) }
                        is AddToCartEvent.SetQty -> {
                            val line = session.items.firstOrNull { it.variantId == e.variantId }
                            when {
                                e.qty <= 0.0 -> viewModel.removeCartLine(e.variantId)
                                line != null -> viewModel.updateCartLineQuantityAndPrice(
                                    e.variantId,
                                    e.qty,
                                    line.customSellingPricePaise,
                                )
                                else -> group.variants.firstOrNull { it.id == e.variantId }
                                    ?.let { viewModel.addOrUpdateCartItem(group.item, it, e.qty) }
                            }
                        }
                        is AddToCartEvent.SetPrice -> {
                            val line = session.items.firstOrNull { it.variantId == e.variantId }
                            if (line != null) {
                                viewModel.updateCartLineQuantityAndPrice(e.variantId, line.quantity, e.pricePaise)
                            } else {
                                group.variants.firstOrNull { it.id == e.variantId }?.let { variant ->
                                    viewModel.addOrUpdateCartItem(group.item, variant, 1.0, customSellingPricePaise = e.pricePaise)
                                }
                            }
                        }
                        AddToCartEvent.GoToCart -> {
                            addSheetItemId = null
                            showCheckout = true
                        }
                        AddToCartEvent.Done -> addSheetItemId = null
                    }
                },
            )
        }

        // Unbundled On-Device Order List / Receipt Scanner Sheet
        if (showOrderScanSheet) {
            OrderScanSheet(
                inventory = allInventory,
                activeCartLabel = activeCartSession.displayLabel(context),
                onAddScannedItemsAndOpenCart = { scannedLines ->
                    viewModel.batchAddItemsToActiveCart(scannedLines)
                    showOrderScanSheet = false
                    showCheckout = true
                },
                onDismiss = { showOrderScanSheet = false }
            )
        }

        // Sale Receipt Image Preview & Direct WhatsApp Buyer Phone Share Dialog
        activeReceipt?.let { receipt ->
            ReceiptShareDialog(
                receipt = receipt,
                onDismiss = viewModel::dismissReceiptDialog
            )
        }

        if (showBackupSheet) {
            BackupSheet(
                onExportBackupFile = {
                    withContext(Dispatchers.IO) {
                        runCatching { app.backupManager.exportShareableBackup() }
                            .onFailure { AppErrorManager.reportError(UiText.Res(R.string.error_backup_export_failed), UiText.Res(R.string.err_backup_export_detail), it) }
                            .getOrNull()
                    }
                },
                onRestoreBackupFile = { uri -> restoreFromFile(app, uri) },
                latestSnapshotTime = { app.backupManager.latestSnapshot()?.lastModified() },
                onRestoreLatestSnapshot = { restoreLatestSnapshot(app) },
                onImportBackupJson = viewModel::importBackupJson,
                onDismiss = { showBackupSheet = false },
            )
        }
        if (showCostCodeSheet) CostCodeSheet(onDismiss = { showCostCodeSheet = false })
        if (showHelpSheet) HelpSheet(onDismiss = { showHelpSheet = false })
        if (confirmRemoveSamples) {
            ConfirmDialog(
                title = stringResource(R.string.samples_confirm_title),
                message = stringResource(R.string.samples_confirm_body, samples.joinToString("\n") { "• " + it.displayName }),
                confirmText = stringResource(R.string.notice_samples_action),
                destructive = true,
                onConfirm = {
                    confirmRemoveSamples = false
                    viewModel.removeSampleItems()
                },
                onDismiss = { confirmRemoveSamples = false },
            )
        }
    }

    afterUnlock?.let { action ->
        OwnerPinDialog(
            guard = pinGuard,
            isCorrect = SyncManager::verifyOwnerPin,
            onUnlocked = {
                afterUnlock = null
                viewModel.setSellerUnlocked(true)
                action()
            },
            onForgotPin = {
                @Suppress("DEPRECATION")
                val ask = (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.createConfirmDeviceCredentialIntent(
                    context.getString(R.string.pin_forgot_title),
                    context.getString(R.string.pin_forgot_detail),
                )
                if (ask == null || runCatching { screenLockCheck.launch(ask) }.isFailure) {
                    afterUnlock = null
                    AppErrorManager.reportWarning(UiText.Res(R.string.pin_forgot_title), UiText.Res(R.string.pin_forgot_no_lock))
                }
            },
            onDismiss = { afterUnlock = null },
        )
    }
}

/**
 * Hides buying prices again when the phone was put away for a while, so the next person who picks it up does not see
 * them. Only when a PIN is set: without one anybody could switch owner mode on again anyway.
 */
@Composable
private fun AutoLockOwnerMode(isUnlocked: Boolean, onLock: () -> Unit) {
    val currentUnlocked by rememberUpdatedState(isUnlocked)
    val currentOnLock by rememberUpdatedState(onLock)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        var leftAt: Long? = null
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> leftAt = SystemClock.elapsedRealtime()
                Lifecycle.Event.ON_START -> {
                    val away = leftAt?.let { SystemClock.elapsedRealtime() - it } ?: 0L
                    leftAt = null
                    if (away >= AUTO_LOCK_AFTER_MS && currentUnlocked && SyncManager.hasOwnerPin()) currentOnLock()
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

private const val AUTO_LOCK_AFTER_MS = 5 * 60 * 1000L

private suspend fun restoreFromFile(app: ShopLedgerApp, uri: Uri): String? = stageRestore(app) {
    val stream = app.contentResolver.openInputStream(uri)
        ?: throw BackupException("That file could not be opened", userMessage = R.string.msg_backup_unreadable)
    stream.use { app.backupManager.stageRestoreFromShareable(it) }
}

private suspend fun restoreLatestSnapshot(app: ShopLedgerApp): String? = stageRestore(app) {
    val latest = app.backupManager.latestSnapshot()
        ?: throw BackupException("There is no automatic backup yet", userMessage = R.string.msg_backup_none)
    app.backupManager.stageRestoreFromSnapshot(latest)
}

/** First launch of a fresh install: the wizard replaces the main UI until it finishes (sample items are decided here). */
@Composable
private fun FirstRunSetup(viewModel: MainViewModel) {
    val context = LocalContext.current
    val activity = context as? Activity
    val saving by viewModel.setupSaving.collectAsState()
    val app = context.applicationContext as ShopLedgerApp
    val restore = rememberRestoreActions(
        onRestoreFile = { uri -> restoreFromFile(app, uri) },
        onRestoreLatest = { restoreLatestSnapshot(app) },
    )
    Box(modifier = Modifier.fillMaxSize()) {
        Surface(modifier = Modifier.fillMaxSize()) {
            SetupWizardHost(
                firstRun = true,
                initialName = "",
                initialVertical = SyncManager.getActiveVertical(),
                pinAvailable = true,
                language = remember { AppLanguageStore.get(context) },
                onLanguageSelected = { lang -> switchLanguage(context, activity, lang) },
                saving = saving,
                onRestoreBackup = restore.chooseFile,
                onFinish = { done ->
                    viewModel.finishSetup(done.sampleData, done.vertical) {
                        saveSetupChoices(context, done)
                        SyncManager.saveSetupCompleted(context, true)
                    }
                },
                onCancel = {},
            )
        }
        // Setup failures (disk full, database error) must be visible; the wizard replaces the main UI that normally hosts this.
        FloatingAppMessageHost(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
                .zIndex(20f)
        )
    }
}

private fun switchLanguage(context: Context, activity: Activity?, lang: AppLanguage) {
    if (lang != AppLanguageStore.get(context)) {
        AppLanguageStore.set(context, lang)
        activity?.recreate()
    }
}

/** Saves through the same SyncManager calls the Settings screens use (the PIN is hashed by saveOwnerPin). */
private fun saveSetupChoices(context: Context, done: SetupEvent.Finish) {
    SyncManager.saveSellerName(context, done.name)
    SyncManager.saveShopVertical(context, done.vertical)
    done.pin?.let { SyncManager.saveOwnerPin(context, it) }
}
