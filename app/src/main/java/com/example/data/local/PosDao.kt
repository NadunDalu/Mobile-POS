package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PosDao {
    // Products
    @Query("SELECT * FROM products ORDER BY name ASC")
    fun observeAllProducts(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE stockQty <= lowStockThreshold ORDER BY stockQty ASC, name ASC")
    fun observeLowStockProducts(): Flow<List<ProductEntity>>

    @Query("SELECT COUNT(*) FROM products WHERE stockQty <= lowStockThreshold")
    fun observeLowStockCount(): Flow<Int>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getProductByIdSync(id: Long): ProductEntity?

    @Query("SELECT COUNT(*) FROM products")
    suspend fun getProductCountSync(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProduct(product: ProductEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProducts(products: List<ProductEntity>)

    @Update
    suspend fun updateProduct(product: ProductEntity)

    @Delete
    suspend fun deleteProduct(product: ProductEntity)

    @Query("UPDATE products SET stockQty = stockQty + :delta, updatedAt = :updatedAt WHERE id = :productId AND (stockQty + :delta) >= 0")
    suspend fun adjustStockAtomic(productId: Long, delta: Int, updatedAt: Long = System.currentTimeMillis()): Int

    // Bills
    @Transaction
    @Query("SELECT * FROM bills ORDER BY timestamp DESC")
    fun observeAllBillsWithItems(): Flow<List<BillWithItems>>

    @Transaction
    @Query("SELECT * FROM bills WHERE timestamp >= :startMs AND timestamp <= :endMs ORDER BY timestamp DESC")
    fun observeBillsInRange(startMs: Long, endMs: Long): Flow<List<BillWithItems>>

    @Transaction
    @Query("SELECT * FROM bills WHERE id = :billId LIMIT 1")
    suspend fun getBillWithItemsSync(billId: Long): BillWithItems?

    @Query("SELECT COUNT(*) FROM bills WHERE timestamp >= :startMs AND timestamp <= :endMs")
    suspend fun countBillsInRangeSync(startMs: Long, endMs: Long): Int

    @Insert
    suspend fun insertBill(bill: BillEntity): Long

    @Insert
    suspend fun insertBillItems(items: List<BillItemEntity>)

    @Query("UPDATE bills SET status = :status WHERE id = :billId")
    suspend fun updateBillStatus(billId: Long, status: String)

    @Transaction
    suspend fun completeSaleTransaction(
        bill: BillEntity,
        items: List<BillItemEntity>
    ): Long {
        val now = System.currentTimeMillis()
        for (item in items) {
            val product = getProductByIdSync(item.productId)
                ?: throw IllegalStateException("Product ${item.productName} no longer exists in inventory.")
            if (product.stockQty < item.quantity) {
                throw IllegalStateException("Insufficient stock for ${product.name}. Available: ${product.stockQty}")
            }
            val updated = adjustStockAtomic(item.productId, -item.quantity, now)
            if (updated == 0) {
                throw IllegalStateException("Could not deduct stock for ${product.name}.")
            }
        }
        val billId = insertBill(bill)
        val linkedItems = items.map { it.copy(billId = billId) }
        insertBillItems(linkedItems)
        return billId
    }

    @Transaction
    suspend fun voidBillAndRestoreStock(billId: Long): Boolean {
        val billWithItems = getBillWithItemsSync(billId) ?: return false
        if (billWithItems.bill.status == BillStatus.VOIDED) return false
        val now = System.currentTimeMillis()
        updateBillStatus(billId, BillStatus.VOIDED)
        for (item in billWithItems.items) {
            adjustStockAtomic(item.productId, item.quantity, now)
        }
        return true
    }
}
