package com.example

import com.example.data.local.BillEntity
import com.example.data.local.BillItemEntity
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.local.PaymentMethod
import com.example.data.local.PosDao
import com.example.data.local.ProductEntity
import com.example.data.preferences.BusinessSettings
import com.example.data.repository.CartLineDraft
import com.example.data.repository.PosRepository
import com.example.printing.EscPosBuilder
import com.example.util.Formatters
import com.example.viewmodel.CartUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `cart calculations compute item discount, cart percentage discount, and cash change`() {
        val prod = ProductEntity(
            id = 1L,
            name = "Coffee",
            sku = "COF-1",
            category = "Beverages",
            costPrice = 200.0,
            sellingPrice = 300.0,
            stockQty = 10
        )
        val state = CartUiState(
            lines = listOf(CartLineDraft(product = prod, quantity = 2, itemDiscount = 50.0)),
            cartDiscountValue = 10.0,
            isCartDiscountPercent = true,
            paymentMethod = PaymentMethod.CASH,
            cashTenderedText = "600"
        )
        // Gross = 600, item discount = 50 -> 550, cart 10% = 55 -> net = 495, change = 105
        assertEquals(600.0, state.subtotal, 0.001)
        assertEquals(105.0, state.totalDiscount, 0.001)
        assertEquals(495.0, state.netTotal, 0.001)
        assertEquals(105.0, state.changeDue, 0.001)
        assertTrue(state.isCashSufficient)
    }

    @Test
    fun `pos repository deducts stock on sale and restores stock on void`() = runTest {
        val fakeDao = InMemoryPosDao()
        val repo = PosRepository(fakeDao)

        val prodId = repo.saveProduct(
            ProductEntity(
                name = "Basmati Rice",
                sku = "RIC-01",
                category = "Groceries",
                costPrice = 300.0,
                sellingPrice = 400.0,
                stockQty = 12,
                lowStockThreshold = 4
            )
        )
        val saved = fakeDao.getProductByIdSync(prodId)!!

        val saleRes = repo.completeSale(
            cartItems = listOf(CartLineDraft(product = saved, quantity = 5, itemDiscount = 100.0)),
            cartLevelDiscount = 50.0,
            paymentMethod = PaymentMethod.CASH,
            amountTendered = 2000.0,
            cashierUsername = "owner"
        )
        assertTrue(saleRes.isSuccess)
        val bill = saleRes.getOrThrow()
        assertEquals(2000.0, bill.bill.subtotal, 0.001)
        assertEquals(150.0, bill.bill.discountAmount, 0.001)
        assertEquals(1850.0, bill.bill.netTotal, 0.001)
        assertEquals(1500.0, bill.bill.totalCost, 0.001)
        assertEquals(150.0, bill.bill.changeAmount, 0.001)

        // Stock deducted from 12 -> 7
        assertEquals(7, fakeDao.getProductByIdSync(prodId)!!.stockQty)

        // ESC/POS bytes contain shop name & bill number
        val esc58 = EscPosBuilder.buildBillReceipt(bill, BusinessSettings(shopName = "City Mart", printerWidthMm = 58))
        val esc80 = EscPosBuilder.buildBillReceipt(bill, BusinessSettings(shopName = "City Mart", printerWidthMm = 80))
        val text58 = String(esc58, Charsets.US_ASCII)
        val text80 = String(esc80, Charsets.US_ASCII)
        assertTrue(text58.contains("City Mart"))
        assertTrue(text58.contains(bill.bill.billNumber))
        assertTrue(text80.contains("NET TOTAL"))

        // Voiding restores stock 7 -> 12
        val voidRes = repo.voidBill(bill.bill.id)
        assertTrue(voidRes.isSuccess)
        assertEquals(BillStatus.VOIDED, fakeDao.getBillWithItemsSync(bill.bill.id)!!.bill.status)
        assertEquals(12, fakeDao.getProductByIdSync(prodId)!!.stockQty)
    }

    @Test
    fun `pos repository rejects sale exceeding stock`() = runTest {
        val fakeDao = InMemoryPosDao()
        val repo = PosRepository(fakeDao)

        val prodId = repo.saveProduct(
            ProductEntity(
                name = "Milk",
                sku = "MLK-1",
                category = "Dairy",
                costPrice = 200.0,
                sellingPrice = 280.0,
                stockQty = 3
            )
        )
        val saved = fakeDao.getProductByIdSync(prodId)!!
        val res = repo.completeSale(
            cartItems = listOf(CartLineDraft(product = saved, quantity = 4, itemDiscount = 0.0)),
            cartLevelDiscount = 0.0,
            paymentMethod = PaymentMethod.CARD,
            amountTendered = 0.0,
            cashierUsername = "owner"
        )
        assertTrue(res.isFailure)
        assertEquals(3, fakeDao.getProductByIdSync(prodId)!!.stockQty)
    }

    @Test
    fun `formatters escape csv and format currency`() {
        assertEquals("Rs. 1,250.00", Formatters.money(1250.0, "Rs."))
        assertEquals("\"Tea, \"\"Ceylon\"\"\"", Formatters.csvCell("Tea, \"Ceylon\""))
    }
}

private class InMemoryPosDao : PosDao {
    private val productsFlow = MutableStateFlow<List<ProductEntity>>(emptyList())
    private val billsFlow = MutableStateFlow<List<BillWithItems>>(emptyList())
    private var nextProdId = 1L
    private var nextBillId = 1L
    private var nextItemId = 1L

    override fun observeAllProducts(): Flow<List<ProductEntity>> = productsFlow
    override fun observeLowStockProducts(): Flow<List<ProductEntity>> =
        productsFlow.map { list -> list.filter { it.stockQty <= it.lowStockThreshold } }
    override fun observeLowStockCount(): Flow<Int> =
        observeLowStockProducts().map { it.size }
    override suspend fun getProductByIdSync(id: Long): ProductEntity? =
        productsFlow.value.find { it.id == id }
    override suspend fun getProductCountSync(): Int = productsFlow.value.size

    override suspend fun insertProduct(product: ProductEntity): Long {
        val id = if (product.id == 0L) nextProdId++ else product.id
        val saved = product.copy(id = id)
        productsFlow.value = productsFlow.value.filterNot { it.id == id } + saved
        return id
    }

    override suspend fun insertProducts(products: List<ProductEntity>) {
        products.forEach { insertProduct(it) }
    }

    override suspend fun updateProduct(product: ProductEntity) {
        productsFlow.value = productsFlow.value.map { if (it.id == product.id) product else it }
    }

    override suspend fun deleteProduct(product: ProductEntity) {
        productsFlow.value = productsFlow.value.filterNot { it.id == product.id }
    }

    override suspend fun adjustStockAtomic(productId: Long, delta: Int, updatedAt: Long): Int {
        val existing = getProductByIdSync(productId) ?: return 0
        val newQty = existing.stockQty + delta
        if (newQty < 0) return 0
        updateProduct(existing.copy(stockQty = newQty, updatedAt = updatedAt))
        return 1
    }

    override fun observeAllBillsWithItems(): Flow<List<BillWithItems>> = billsFlow
    override fun observeBillsInRange(startMs: Long, endMs: Long): Flow<List<BillWithItems>> =
        billsFlow.map { list -> list.filter { it.bill.timestamp in startMs..endMs } }

    override suspend fun getBillWithItemsSync(billId: Long): BillWithItems? =
        billsFlow.value.find { it.bill.id == billId }

    override suspend fun countBillsInRangeSync(startMs: Long, endMs: Long): Int =
        billsFlow.value.count { it.bill.timestamp in startMs..endMs }

    override suspend fun insertBill(bill: BillEntity): Long {
        val id = nextBillId++
        val saved = bill.copy(id = id)
        billsFlow.value = listOf(BillWithItems(saved, emptyList())) + billsFlow.value
        return id
    }

    override suspend fun insertBillItems(items: List<BillItemEntity>) {
        if (items.isEmpty()) return
        val billId = items.first().billId
        val numbered = items.map { it.copy(id = nextItemId++) }
        billsFlow.value = billsFlow.value.map { entry ->
            if (entry.bill.id == billId) entry.copy(items = entry.items + numbered) else entry
        }
    }

    override suspend fun updateBillStatus(billId: Long, status: String) {
        billsFlow.value = billsFlow.value.map { entry ->
            if (entry.bill.id == billId) entry.copy(bill = entry.bill.copy(status = status)) else entry
        }
    }
}
