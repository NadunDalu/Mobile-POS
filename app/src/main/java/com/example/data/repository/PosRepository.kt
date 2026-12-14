package com.example.data.repository

import com.example.data.local.BillEntity
import com.example.data.local.BillItemEntity
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.local.PosDao
import com.example.data.local.ProductEntity
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class CartLineDraft(
    val product: ProductEntity,
    val quantity: Int,
    val itemDiscount: Double // Total discount for this line
) {
    val lineGross: Double get() = product.sellingPrice * quantity
    val lineNet: Double get() = (lineGross - itemDiscount).coerceAtLeast(0.0)
    val lineCost: Double get() = product.costPrice * quantity
}

class PosRepository(private val dao: PosDao) {
    val allProducts: Flow<List<ProductEntity>> = dao.observeAllProducts()
    val lowStockProducts: Flow<List<ProductEntity>> = dao.observeLowStockProducts()
    val lowStockCount: Flow<Int> = dao.observeLowStockCount()
    val allBills: Flow<List<BillWithItems>> = dao.observeAllBillsWithItems()

    fun observeTodayBills(): Flow<List<BillWithItems>> {
        val (start, end) = todayBounds()
        return dao.observeBillsInRange(start, end)
    }

    suspend fun saveProduct(product: ProductEntity): Long {
        return if (product.id == 0L) {
            dao.insertProduct(product.copy(updatedAt = System.currentTimeMillis()))
        } else {
            dao.updateProduct(product.copy(updatedAt = System.currentTimeMillis()))
            product.id
        }
    }

    suspend fun deleteProduct(product: ProductEntity) {
        dao.deleteProduct(product)
    }

    suspend fun refillStock(productId: Long, addedQuantity: Int): Boolean {
        if (addedQuantity <= 0) return false
        return dao.adjustStockAtomic(productId, addedQuantity) > 0
    }

    suspend fun loadStarterCatalogIfEmpty(): Int {
        if (dao.getProductCountSync() > 0) return 0
        val starter = listOf(
            ProductEntity(name = "Ceylon Black Tea 200g", sku = "BEV-101", category = "Beverages", costPrice = 240.0, sellingPrice = 320.0, stockQty = 28, lowStockThreshold = 6),
            ProductEntity(name = "Arabica Instant Coffee 100g", sku = "BEV-102", category = "Beverages", costPrice = 580.0, sellingPrice = 750.0, stockQty = 14, lowStockThreshold = 5),
            ProductEntity(name = "Basmati Rice 1kg", sku = "GRO-201", category = "Groceries", costPrice = 310.0, sellingPrice = 420.0, stockQty = 40, lowStockThreshold = 10),
            ProductEntity(name = "White Sugar 1kg", sku = "GRO-202", category = "Groceries", costPrice = 220.0, sellingPrice = 290.0, stockQty = 35, lowStockThreshold = 8),
            ProductEntity(name = "Whole Milk Carton 1L", sku = "DAI-301", category = "Dairy", costPrice = 290.0, sellingPrice = 380.0, stockQty = 4, lowStockThreshold = 6),
            ProductEntity(name = "Salted Butter 200g", sku = "DAI-302", category = "Dairy", costPrice = 450.0, sellingPrice = 590.0, stockQty = 9, lowStockThreshold = 4),
            ProductEntity(name = "Butter Croissant", sku = "BAK-401", category = "Bakery", costPrice = 110.0, sellingPrice = 180.0, stockQty = 18, lowStockThreshold = 5),
            ProductEntity(name = "Potato Chips Classic 80g", sku = "SNK-501", category = "Snacks", costPrice = 130.0, sellingPrice = 195.0, stockQty = 3, lowStockThreshold = 5),
            ProductEntity(name = "Dark Chocolate Bar 90g", sku = "SNK-502", category = "Snacks", costPrice = 260.0, sellingPrice = 360.0, stockQty = 20, lowStockThreshold = 5),
            ProductEntity(name = "Mineral Water 500ml", sku = "BEV-103", category = "Beverages", costPrice = 45.0, sellingPrice = 80.0, stockQty = 60, lowStockThreshold = 12)
        )
        dao.insertProducts(starter)
        return starter.size
    }

    suspend fun completeSale(
        cartItems: List<CartLineDraft>,
        cartLevelDiscount: Double,
        paymentMethod: String,
        amountTendered: Double,
        cashierUsername: String
    ): Result<BillWithItems> {
        if (cartItems.isEmpty()) {
            return Result.failure(IllegalArgumentException("Cannot complete an empty bill."))
        }
        val subtotal = cartItems.sumOf { it.lineGross }
        val itemDiscounts = cartItems.sumOf { it.itemDiscount }
        val maxCartDiscount = (subtotal - itemDiscounts).coerceAtLeast(0.0)
        val safeCartDiscount = cartLevelDiscount.coerceIn(0.0, maxCartDiscount)
        val totalDiscount = itemDiscounts + safeCartDiscount
        val netTotal = (subtotal - totalDiscount).coerceAtLeast(0.0)
        val totalCost = cartItems.sumOf { it.lineCost }

        val finalTendered = if (paymentMethod == "CARD") netTotal else amountTendered
        if (paymentMethod == "CASH" && finalTendered + 0.001 < netTotal) {
            return Result.failure(IllegalArgumentException("Cash received is less than Net Total."))
        }
        val change = (finalTendered - netTotal).coerceAtLeast(0.0)

        return try {
            val now = System.currentTimeMillis()
            val (dayStart, dayEnd) = todayBounds()
            val todayCount = dao.countBillsInRangeSync(dayStart, dayEnd) + 1
            val datePrefix = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))
            val billNumber = "INV-$datePrefix-${todayCount.toString().padStart(4, '0')}"

            val bill = BillEntity(
                billNumber = billNumber,
                timestamp = now,
                subtotal = subtotal,
                discountAmount = totalDiscount,
                netTotal = netTotal,
                totalCost = totalCost,
                paymentMethod = paymentMethod,
                amountTendered = finalTendered,
                changeAmount = change,
                status = BillStatus.COMPLETED,
                cashierUsername = cashierUsername
            )
            val items = cartItems.map { line ->
                BillItemEntity(
                    billId = 0,
                    productId = line.product.id,
                    productName = line.product.name,
                    sku = line.product.sku,
                    quantity = line.quantity,
                    unitCostPrice = line.product.costPrice,
                    unitSellingPrice = line.product.sellingPrice,
                    itemDiscount = line.itemDiscount,
                    lineTotal = line.lineNet
                )
            }
            val newId = dao.completeSaleTransaction(bill, items)
            val created = dao.getBillWithItemsSync(newId)
                ?: return Result.failure(IllegalStateException("Bill saved but failed to reload."))
            Result.success(created)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun voidBill(billId: Long): Result<Unit> {
        return try {
            val ok = dao.voidBillAndRestoreStock(billId)
            if (ok) Result.success(Unit)
            else Result.failure(IllegalStateException("Bill is already voided or not found."))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    companion object {
        fun todayBounds(): Pair<Long, Long> {
            val cal = Calendar.getInstance()
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val start = cal.timeInMillis
            cal.set(Calendar.HOUR_OF_DAY, 23)
            cal.set(Calendar.MINUTE, 59)
            cal.set(Calendar.SECOND, 59)
            cal.set(Calendar.MILLISECOND, 999)
            val end = cal.timeInMillis
            return start to end
        }

        fun monthBounds(): Pair<Long, Long> {
            val cal = Calendar.getInstance()
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val start = cal.timeInMillis
            cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
            cal.set(Calendar.HOUR_OF_DAY, 23)
            cal.set(Calendar.MINUTE, 59)
            cal.set(Calendar.SECOND, 59)
            cal.set(Calendar.MILLISECOND, 999)
            val end = cal.timeInMillis
            return start to end
        }
    }
}
