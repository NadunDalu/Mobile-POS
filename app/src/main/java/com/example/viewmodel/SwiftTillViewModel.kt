package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.local.PaymentMethod
import com.example.data.local.PosDatabase
import com.example.data.local.ProductEntity
import com.example.data.preferences.AppPreferencesRepository
import com.example.data.preferences.AuthState
import com.example.data.preferences.BusinessSettings
import com.example.data.repository.CartLineDraft
import com.example.data.repository.PosRepository
import com.example.printing.BluetoothPrinterManager
import com.example.printing.BtPrinterDevice
import com.example.printing.EscPosBuilder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TodaySummary(
    val totalSales: Double = 0.0,
    val totalBills: Int = 0,
    val lowStockCount: Int = 0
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

    val authState: StateFlow<AuthState> = prefsRepo.authStateFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AuthState(isLoading = true))

    val businessSettings: StateFlow<BusinessSettings> = prefsRepo.businessSettingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BusinessSettings())

    val products: StateFlow<List<ProductEntity>> = repository.allProducts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val lowStockProducts: StateFlow<List<ProductEntity>> = repository.lowStockProducts
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBills: StateFlow<List<BillWithItems>> = repository.allBills
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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

    val categories: StateFlow<List<String>> = products.map { list ->
        list.map { it.category.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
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

    // Cart & POS
    fun addToCart(product: ProductEntity) {
        if (product.stockQty <= 0) {
            emitMessage("${product.name} is out of stock.")
            return
        }
        _cartState.update { state ->
            val existing = state.lines.find { it.product.id == product.id }
            if (existing != null) {
                if (existing.quantity >= product.stockQty) {
                    emitMessage("Only ${product.stockQty} in stock for ${product.name}.")
                    return@update state
                }
                val updatedLines = state.lines.map { line ->
                    if (line.product.id == product.id) {
                        line.copy(product = product, quantity = line.quantity + 1)
                    } else line
                }
                state.copy(lines = updatedLines)
            } else {
                state.copy(
                    lines = state.lines + CartLineDraft(
                        product = product,
                        quantity = 1,
                        itemDiscount = 0.0
                    )
                )
            }
        }
    }

    fun incrementCartItem(productId: Long) {
        val latestProduct = products.value.find { it.id == productId }
        _cartState.update { state ->
            val updated = state.lines.map { line ->
                if (line.product.id == productId) {
                    val liveProd = latestProduct ?: line.product
                    if (line.quantity >= liveProd.stockQty) {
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

    fun decrementCartItem(productId: Long) {
        _cartState.update { state ->
            val updated = state.lines.mapNotNull { line ->
                if (line.product.id == productId) {
                    if (line.quantity <= 1) null
                    else {
                        val newQty = line.quantity - 1
                        val maxDisc = line.product.sellingPrice * newQty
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

    fun removeFromCart(productId: Long) {
        _cartState.update { state ->
            state.copy(lines = state.lines.filterNot { it.product.id == productId })
        }
    }

    fun setItemDiscount(productId: Long, discountAmount: Double) {
        _cartState.update { state ->
            val updated = state.lines.map { line ->
                if (line.product.id == productId) {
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

    // Inventory
    fun saveProduct(product: ProductEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.saveProduct(product)
            emitMessage(if (product.id == 0L) "Product added to stock." else "Product updated.")
            onDone()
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
            val added = repository.loadStarterCatalogIfEmpty()
            if (added > 0) emitMessage("Loaded $added starter retail products.")
            else emitMessage("Inventory already has items.")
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
