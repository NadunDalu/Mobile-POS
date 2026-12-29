package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.local.CategoryEntity
import com.example.data.local.ItemType
import com.example.data.local.PaymentMethod
import com.example.data.local.PosDatabase
import com.example.data.local.ProductEntity
import com.example.data.local.PrintOptions
import com.example.data.preferences.AppPreferencesRepository
import com.example.data.preferences.AuthState
import com.example.data.preferences.BusinessSettings
import com.example.data.repository.CartLineDraft
import com.example.data.repository.PosRepository
import com.example.data.repository.withServiceAdded
import com.example.license.LicenceRepository
import com.example.license.LicenceState
import com.example.printing.BluetoothPrinterManager
import com.example.printing.BtPrinterDevice
import com.example.printing.EscPosBuilder
import com.example.ui.components.licenceWarning
import com.example.util.ProductIdGenerator
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class LicenceRequest(val isBusy: Boolean = false, val error: String? = null)

data class TodaySummary(
    val totalSales: Double = 0.0,
    val totalBills: Int = 0,
    val lowStockCount: Int = 0
)

data class BarcodeScanFeedback(
    val isSuccess: Boolean,
    val message: String,
    val barcode: String
)

data class CartUiState(
    val lines: List<CartLineDraft> = emptyList(),
    val cartDiscountValue: Double = 0.0,
    val isCartDiscountPercent: Boolean = false,
    val paymentMethod: String = PaymentMethod.CASH,
    val cashTenderedText: String = "",
    val isProcessing: Boolean = false
) {
    val itemCount: Int get() = lines.sumOf { it.quantity }
    val subtotal: Double get() = lines.sumOf { it.lineGross }
    val itemDiscountsTotal: Double get() = lines.sumOf { it.itemDiscount }
    val afterItemDiscounts: Double get() = (subtotal - itemDiscountsTotal).coerceAtLeast(0.0)
    val computedCartDiscount: Double
        get() = if (isCartDiscountPercent) {
            (afterItemDiscounts * (cartDiscountValue.coerceIn(0.0, 100.0) / 100.0))
        } else {
            cartDiscountValue.coerceIn(0.0, afterItemDiscounts)
        }
    val totalDiscount: Double get() = itemDiscountsTotal + computedCartDiscount
    val netTotal: Double get() = (subtotal - totalDiscount).coerceAtLeast(0.0)
    val cashTendered: Double get() = cashTenderedText.toDoubleOrNull() ?: 0.0
    val changeDue: Double
        get() = if (paymentMethod == PaymentMethod.CASH) {
            (cashTendered - netTotal).coerceAtLeast(0.0)
        } else {
            0.0
        }
    val isCashSufficient: Boolean
        get() = paymentMethod == PaymentMethod.CARD || (cashTendered + 0.001 >= netTotal)
}

class SwiftTillViewModel(application: Application) : AndroidViewModel(application) {

    private val database = PosDatabase.getInstance(application)
    private val repository = PosRepository(database.posDao())
    private val prefsRepo = AppPreferencesRepository(application)
    val printerManager = BluetoothPrinterManager(application)
    private val productSaveMutex = Mutex()
    private val licences = LicenceRepository.get(application)

    val authState: StateFlow<AuthState> = prefsRepo.authStateFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AuthState(isLoading = true))

    val licenceState: StateFlow<LicenceState> = licences.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LicenceState.Loading)

    private val _licenceRequest = MutableStateFlow(LicenceRequest())
    val licenceRequest: StateFlow<LicenceRequest> = _licenceRequest.asStateFlow()

    val businessSettings: StateFlow<BusinessSettings> = prefsRepo.businessSettingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BusinessSettings())

    val categoryEntities: StateFlow<List<CategoryEntity>> = repository.allCategories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val products: StateFlow<List<ProductEntity>> = repository.allProducts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lowStockProducts: StateFlow<List<ProductEntity>> = repository.lowStockProducts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBills: StateFlow<List<BillWithItems>> = repository.allBills
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Start of the current day; updates when the date changes while the app is open. */
    val todayStartMs: StateFlow<Long> = PosRepository.observeDayStart()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PosRepository.todayBounds().first)

    val todaySummary: StateFlow<TodaySummary> = combine(
        repository.observeTodayBills(),
        repository.lowStockCount
    ) { todayBills, lowCount ->
        val completed = todayBills.filter { it.bill.status == BillStatus.COMPLETED }
        TodaySummary(
            totalSales = completed.sumOf { it.bill.netTotal },
            totalBills = completed.size,
            lowStockCount = lowCount
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TodaySummary())

    val categories: StateFlow<List<String>> = combine(categoryEntities, products) { entities, prodList ->
        val fromEntities = entities.map { it.name.trim() }.filter { it.isNotBlank() }
        val fromProducts = prodList.map { it.category.trim() }.filter { it.isNotBlank() }
        (fromEntities + fromProducts).distinctBy { it.lowercase() }.sorted()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _cartState = MutableStateFlow(CartUiState())
    val cartState: StateFlow<CartUiState> = _cartState.asStateFlow()

    private val _completedBillModal = MutableStateFlow<BillWithItems?>(null)
    val completedBillModal: StateFlow<BillWithItems?> = _completedBillModal.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    val discoveredPrinters: StateFlow<List<BtPrinterDevice>> = printerManager.discoveredDevices
    val isScanningPrinters: StateFlow<Boolean> = printerManager.isScanning

    init {
        viewModelScope.launch { licences.refreshIfDue() }
    }

    // Licence
    fun activateLicence(shopId: String, code: String, onActivated: () -> Unit = {}) {
        if (_licenceRequest.value.isBusy) return
        _licenceRequest.value = LicenceRequest(isBusy = true)
        viewModelScope.launch {
            val result = licences.activate(shopId, code)
            _licenceRequest.value = LicenceRequest(error = result.exceptionOrNull()?.message)
            if (result.isSuccess) onActivated()
        }
    }

    fun checkLicence() {
        if (_licenceRequest.value.isBusy) return
        _licenceRequest.value = LicenceRequest(isBusy = true)
        viewModelScope.launch {
            val result = licences.refresh()
            _licenceRequest.value = LicenceRequest()
            emitMessage(result.exceptionOrNull()?.message ?: licenceWarning(licences.currentState()) ?: "Your licence is active.")
        }
    }

    // Auth
    fun clearAuthError() {
        _authError.value = null
    }

    fun createOwnerAccount(username: String, password: String, confirmPassword: String, shopName: String) {
        if (password != confirmPassword) {
            _authError.value = "Passwords do not match."
            return
        }
        viewModelScope.launch {
            val res = prefsRepo.createOwnerAccount(username, password, shopName)
            res.onFailure { _authError.value = it.message ?: "Failed to create account." }
            res.onSuccess { _authError.value = null }
        }
    }

    fun login(username: String, password: String) {
        viewModelScope.launch {
            val res = prefsRepo.login(username, password)
            res.onFailure { _authError.value = it.message ?: "Invalid credentials." }
            res.onSuccess { _authError.value = null }
        }
    }

    fun logout() {
        viewModelScope.launch {
            prefsRepo.logout()
            clearCart()
        }
    }

    fun changePassword(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
        onResult: (Boolean, String) -> Unit
    ) {
        if (newPassword != confirmPassword) {
            onResult(false, "New passwords do not match.")
            return
        }
        viewModelScope.launch {
            val res = prefsRepo.changePassword(currentPassword, newPassword)
            res.onSuccess { onResult(true, "Password updated successfully.") }
            res.onFailure { onResult(false, it.message ?: "Could not update password.") }
        }
    }

    // Category Management
    fun createCategory(
        name: String,
        prefix: String,
        onResult: (Boolean, String, CategoryEntity?) -> Unit = { _, _, _ -> }
    ) {
        viewModelScope.launch {
            val res = repository.createCategory(name, prefix)
            res.onSuccess { cat ->
                emitMessage("Category '${cat.name}' (${cat.prefix}) created.")
                onResult(true, "Category created.", cat)
            }.onFailure { err ->
                val msg = err.message ?: "Could not create category."
                onResult(false, msg, null)
            }
        }
    }

    fun updateCategory(
        category: CategoryEntity,
        newName: String,
        newPrefix: String,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val res = repository.updateCategory(category, newName, newPrefix)
            res.onSuccess { updated ->
                emitMessage("Category '${updated.name}' updated.")
                onResult(true, "Category updated.")
            }.onFailure { err ->
                onResult(false, err.message ?: "Could not update category.")
            }
        }
    }

    fun deleteCategory(
        category: CategoryEntity,
        reassignTo: CategoryEntity?,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val res = repository.deleteCategory(category, reassignTo)
            res.onSuccess {
                val msg = if (reassignTo != null) {
                    "Deleted '${category.name}' and reassigned products to '${reassignTo.name}'."
                } else {
                    "Deleted category '${category.name}'."
                }
                emitMessage(msg)
                onResult(true, msg)
            }.onFailure { err ->
                onResult(false, err.message ?: "Unable to delete category.")
            }
        }
    }

    // Product ID Preview & Barcode Lookup
    fun previewNextProductId(category: CategoryEntity?, productName: String): String {
        val prefix = category?.prefix ?: return "SELECT-CAT-001"
        if (productName.trim().isBlank()) return "${ProductIdGenerator.normalizePrefix(prefix)}-ITEM-001"
        val existingIds = products.value.map { it.sku }
        return ProductIdGenerator.generateNextProductId(prefix, productName, existingIds)
    }

    fun findProductByBarcode(rawBarcode: String): ProductEntity? {
        val clean = ProductIdGenerator.normalizeBarcode(rawBarcode) ?: return null
        return products.value.find { it.barcode?.equals(clean, ignoreCase = false) == true }
    }

    fun findProductByBarcodeOrId(rawCode: String): ProductEntity? {
        val clean = ProductIdGenerator.normalizeBarcode(rawCode) ?: return null
        return products.value.find { it.barcode == clean }
            ?: products.value.find { it.sku.equals(clean, ignoreCase = true) }
    }

    // Cart & POS
    fun addToCart(product: ProductEntity): Boolean {
        if (product.isService) {
            val defaultDetails = PrintOptions.formatServiceDetails(
                paperSize = product.defaultPaperSize,
                printType = product.defaultPrintType,
                sides = product.defaultSides
            )
            addServiceToCart(
                service = product,
                quantity = 1,
                unitPrice = product.sellingPrice,
                serviceDetails = defaultDetails
            )
            return true
        }
        if (product.stockQty <= 0) {
            emitMessage("${product.name} is out of stock.")
            return false
        }
        var added = false
        _cartState.update { state ->
            val existing = state.lines.find { !it.isService && it.product.id == product.id }
            if (existing != null) {
                if (existing.quantity >= product.stockQty) {
                    emitMessage("Only ${product.stockQty} in stock for ${product.name}.")
                    return@update state
                }
                added = true
                val updatedLines = state.lines.map { line ->
                    if (line.lineId == existing.lineId) {
                        line.copy(product = product, quantity = line.quantity + 1)
                    } else line
                }
                state.copy(lines = updatedLines)
            } else {
                added = true
                state.copy(
                    lines = state.lines + CartLineDraft(
                        product = product,
                        quantity = 1,
                        itemDiscount = 0.0,
                        lineId = "p_${product.id}"
                    )
                )
            }
        }
        return added
    }

    fun addServiceToCart(
        service: ProductEntity,
        quantity: Int,
        unitPrice: Double,
        serviceDetails: String?
    ) {
        _cartState.update { state ->
            state.copy(lines = state.lines.withServiceAdded(service, quantity, unitPrice, serviceDetails))
        }
    }

    fun updateCartLine(
        lineId: String,
        newQuantity: Int,
        newUnitPrice: Double?,
        newServiceDetails: String?
    ) {
        val safeQty = newQuantity.coerceAtLeast(1)
        _cartState.update { state ->
            val updated = state.lines.map { line ->
                if (line.lineId != lineId) return@map line
                val liveProd = products.value.find { it.id == line.product.id } ?: line.product
                val boundedQty = if (!liveProd.isService && safeQty > liveProd.stockQty) {
                    emitMessage("Only ${liveProd.stockQty} in stock for ${liveProd.name}.")
                    liveProd.stockQty.coerceAtLeast(1)
                } else safeQty
                val priceOverride = newUnitPrice?.takeIf { it >= 0.0 && kotlin.math.abs(it - liveProd.sellingPrice) > 0.0001 }
                val newGross = (priceOverride ?: liveProd.sellingPrice) * boundedQty
                line.copy(
                    product = liveProd,
                    quantity = boundedQty,
                    unitPriceOverride = if (newUnitPrice != null) priceOverride else line.unitPriceOverride,
                    serviceDetails = if (liveProd.isService) newServiceDetails?.trim()?.takeIf { it.isNotBlank() } else line.serviceDetails,
                    itemDiscount = line.itemDiscount.coerceAtMost(newGross)
                )
            }
            state.copy(lines = updated)
        }
    }

    fun handlePosBarcodeScan(rawBarcode: String): BarcodeScanFeedback {
        val clean = ProductIdGenerator.normalizeBarcode(rawBarcode)
            ?: return BarcodeScanFeedback(false, "Empty barcode scanned.", rawBarcode)

        val product = findProductByBarcode(clean)
            ?: return BarcodeScanFeedback(
                isSuccess = false,
                message = "Barcode '$clean' is not registered in inventory.",
                barcode = clean
            )

        if (!product.isService && product.stockQty <= 0) {
            return BarcodeScanFeedback(
                isSuccess = false,
                message = "${product.name} is out of stock.",
                barcode = clean
            )
        }

        val currentQty = _cartState.value.lines.filter { it.product.id == product.id }.sumOf { it.quantity }
        if (!product.isService && currentQty >= product.stockQty) {
            return BarcodeScanFeedback(
                isSuccess = false,
                message = "Max stock (${product.stockQty}) already in cart for ${product.name}.",
                barcode = clean
            )
        }

        val added = addToCart(product)
        return if (added) {
            val newQty = currentQty + 1
            BarcodeScanFeedback(
                isSuccess = true,
                message = "Added ${product.name} (x$newQty)",
                barcode = clean
            )
        } else {
            BarcodeScanFeedback(
                isSuccess = false,
                message = "Could not add ${product.name}.",
                barcode = clean
            )
        }
    }

    fun incrementCartItem(lineId: String) {
        _cartState.update { state ->
            val updated = state.lines.map { line ->
                if (line.lineId == lineId) {
                    val liveProd = products.value.find { it.id == line.product.id } ?: line.product
                    if (!liveProd.isService && line.quantity >= liveProd.stockQty) {
                        emitMessage("Maximum available stock (${liveProd.stockQty}) reached.")
                        line
                    } else {
                        line.copy(product = liveProd, quantity = line.quantity + 1)
                    }
                } else line
            }
            state.copy(lines = updated)
        }
    }

    fun decrementCartItem(lineId: String) {
        _cartState.update { state ->
            val updated = state.lines.mapNotNull { line ->
                if (line.lineId == lineId) {
                    if (line.quantity <= 1) null
                    else {
                        val newQty = line.quantity - 1
                        val maxDisc = line.effectiveUnitPrice * newQty
                        line.copy(
                            quantity = newQty,
                            itemDiscount = line.itemDiscount.coerceAtMost(maxDisc)
                        )
                    }
                } else line
            }
            state.copy(lines = updated)
        }
    }

    fun removeFromCart(lineId: String) {
        _cartState.update { state ->
            state.copy(lines = state.lines.filterNot { it.lineId == lineId })
        }
    }

    fun setItemDiscount(lineId: String, discountAmount: Double) {
        _cartState.update { state ->
            val updated = state.lines.map { line ->
                if (line.lineId == lineId) {
                    val safe = discountAmount.coerceIn(0.0, line.lineGross)
                    line.copy(itemDiscount = safe)
                } else line
            }
            state.copy(lines = updated)
        }
    }

    fun setCartDiscount(value: Double, isPercent: Boolean) {
        _cartState.update {
            it.copy(
                cartDiscountValue = value.coerceAtLeast(0.0),
                isCartDiscountPercent = isPercent
            )
        }
    }

    fun setPaymentMethod(method: String) {
        _cartState.update { it.copy(paymentMethod = method) }
    }

    fun setCashTenderedText(text: String) {
        _cartState.update { it.copy(cashTenderedText = text) }
    }

    fun clearCart() {
        _cartState.value = CartUiState()
    }

    fun completeCheckout(onBillCreated: (BillWithItems) -> Unit = {}) {
        val current = _cartState.value
        if (current.lines.isEmpty()) {
            emitMessage("Add items to the cart first.")
            return
        }
        if (!current.isCashSufficient) {
            emitMessage("Cash received must be at least the Net Total.")
            return
        }
        _cartState.update { it.copy(isProcessing = true) }
        viewModelScope.launch {
            val licence = licences.currentState()
            if (licence !is LicenceState.Active) {
                _cartState.update { it.copy(isProcessing = false) }
                emitMessage(licenceWarning(licence) ?: "Activate this phone to make bills.")
                return@launch
            }
            val res = repository.completeSale(
                cartItems = current.lines,
                cartLevelDiscount = current.computedCartDiscount,
                paymentMethod = current.paymentMethod,
                amountTendered = current.cashTendered,
                cashierUsername = authState.value.username.ifBlank { "Owner" }
            )
            res.onSuccess { createdBill ->
                _cartState.value = CartUiState()
                _completedBillModal.value = createdBill
                emitMessage("Bill ${createdBill.bill.billNumber} completed.")
                if (businessSettings.value.printerAddress.isNotBlank()) {
                    printReceipt(createdBill)
                }
                onBillCreated(createdBill)
            }.onFailure { err ->
                _cartState.update { it.copy(isProcessing = false) }
                emitMessage(err.message ?: "Failed to complete sale.")
            }
        }
    }

    fun dismissCompletedBillModal() {
        _completedBillModal.value = null
    }

    // Inventory & Services
    fun registerNewProduct(
        name: String,
        category: CategoryEntity,
        costPrice: Double,
        sellingPrice: Double,
        stockQty: Int,
        lowStockThreshold: Int,
        barcode: String?,
        itemType: String = ItemType.PHYSICAL,
        serviceCategory: String? = null,
        unitLabel: String = "unit",
        defaultPaperSize: String? = null,
        defaultPrintType: String? = null,
        defaultSides: String? = null,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            productSaveMutex.withLock {
                val res = repository.saveNewProductAutoId(
                    name = name,
                    category = category,
                    costPrice = costPrice,
                    sellingPrice = sellingPrice,
                    stockQty = stockQty,
                    lowStockThreshold = lowStockThreshold,
                    barcode = barcode,
                    itemType = itemType,
                    serviceCategory = serviceCategory,
                    unitLabel = unitLabel,
                    defaultPaperSize = defaultPaperSize,
                    defaultPrintType = defaultPrintType,
                    defaultSides = defaultSides
                )
                res.onSuccess { saved ->
                    val label = if (saved.isService) "service" else "product"
                    emitMessage("Registered $label ${saved.name} (${saved.sku}).")
                    onResult(true, "Saved as ${saved.sku}")
                }.onFailure { err ->
                    onResult(false, err.message ?: "Failed to register item.")
                }
            }
        }
    }

    fun updateProduct(
        product: ProductEntity,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            productSaveMutex.withLock {
                val res = repository.updateExistingProduct(product)
                res.onSuccess { saved ->
                    emitMessage("Updated ${saved.name} (${saved.sku}).")
                    onResult(true, "Product updated.")
                }.onFailure { err ->
                    onResult(false, err.message ?: "Failed to update product.")
                }
            }
        }
    }

    fun deleteProduct(product: ProductEntity) {
        viewModelScope.launch {
            repository.deleteProduct(product)
            emitMessage("${product.name} deleted.")
        }
    }

    fun refillStock(productId: Long, addedQty: Int) {
        if (addedQty <= 0) {
            emitMessage("Enter a positive quantity to refill.")
            return
        }
        viewModelScope.launch {
            val ok = repository.refillStock(productId, addedQty)
            if (ok) emitMessage("Stock updated (+$addedQty).")
            else emitMessage("Could not update stock.")
        }
    }

    fun loadStarterCatalog() {
        viewModelScope.launch {
            productSaveMutex.withLock {
                val added = repository.loadStarterCatalogIfEmpty()
                if (added > 0) emitMessage("Loaded $added starter products and printing services.")
                else emitMessage("Catalog already has items.")
            }
        }
    }

    fun loadStarterServices() {
        viewModelScope.launch {
            productSaveMutex.withLock {
                val added = repository.loadStarterServicesIfMissing()
                if (added > 0) emitMessage("Added $added printing & photocopy services.")
                else emitMessage("Services are already configured.")
            }
        }
    }

    // History
    fun voidBill(billId: Long, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val res = repository.voidBill(billId)
            res.onSuccess {
                emitMessage("Bill voided and stock restored.")
                onDone()
            }.onFailure { err ->
                emitMessage(err.message ?: "Unable to void bill.")
            }
        }
    }

    // Business Settings & Thermal Printing
    fun saveBusinessSettings(settings: BusinessSettings) {
        viewModelScope.launch {
            prefsRepo.updateBusinessSettings(settings)
            emitMessage("Business settings saved.")
        }
    }

    fun selectPrinter(device: BtPrinterDevice, widthMm: Int) {
        viewModelScope.launch {
            prefsRepo.savePrinterSelection(device.name, device.address, widthMm)
            emitMessage("Selected printer: ${device.name} (${widthMm}mm)")
        }
    }

    fun updatePrinterWidth(widthMm: Int) {
        val current = businessSettings.value
        viewModelScope.launch {
            prefsRepo.savePrinterSelection(current.printerName, current.printerAddress, widthMm)
        }
    }

    fun printReceipt(billWithItems: BillWithItems) {
        val settings = businessSettings.value
        if (settings.printerAddress.isBlank()) {
            emitMessage("No Bluetooth printer selected. Set one up in Settings -> Printer Setup.")
            return
        }
        viewModelScope.launch {
            val bytes = EscPosBuilder.buildBillReceipt(billWithItems, settings)
            val res = printerManager.printBytes(settings.printerAddress, bytes)
            res.onSuccess { emitMessage("Receipt sent to ${settings.printerName}.") }
            res.onFailure { emitMessage(it.message ?: "Failed to print receipt.") }
        }
    }

    fun testPrint() {
        val settings = businessSettings.value
        if (settings.printerAddress.isBlank()) {
            emitMessage("Select a Bluetooth printer first.")
            return
        }
        viewModelScope.launch {
            val bytes = EscPosBuilder.buildTestPrint(settings)
            val res = printerManager.printBytes(settings.printerAddress, bytes)
            res.onSuccess { emitMessage("Test receipt printed!") }
            res.onFailure { emitMessage(it.message ?: "Test print failed.") }
        }
    }

    fun loadPairedPrinters() {
        printerManager.loadPairedDevices()
    }

    fun startPrinterScan() {
        val res = printerManager.startDiscovery()
        res.onFailure { emitMessage(it.message ?: "Scan failed.") }
    }

    fun stopPrinterScan() {
        printerManager.stopDiscovery()
    }

    fun emitMessage(msg: String) {
        _uiMessages.tryEmit(msg)
    }

    override fun onCleared() {
        super.onCleared()
        printerManager.stopDiscovery()
    }
}
