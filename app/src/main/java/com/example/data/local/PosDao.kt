package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.util.ProductIdGenerator
import kotlinx.coroutines.flow.Flow

@Dao
interface PosDao {
    // Categories
    @Query("SELECT * FROM categories ORDER BY name ASC")
    fun observeAllCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY name ASC")
    suspend fun getAllCategoriesSync(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE id = :id LIMIT 1")
    suspend fun getCategoryByIdSync(id: Long): CategoryEntity?

    @Query("SELECT * FROM categories WHERE UPPER(name) = UPPER(:name) LIMIT 1")
    suspend fun getCategoryByNameSync(name: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE UPPER(prefix) = UPPER(:prefix) LIMIT 1")
    suspend fun getCategoryByPrefixSync(prefix: String): CategoryEntity?

    @Query("SELECT COUNT(*) FROM products WHERE categoryId = :categoryId OR UPPER(category) = UPPER(:categoryName)")
    suspend fun countProductsInCategorySync(categoryId: Long, categoryName: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCategory(category: CategoryEntity): Long

    @Update
    suspend fun updateCategory(category: CategoryEntity)

    @Delete
    suspend fun deleteCategory(category: CategoryEntity)

    @Query("UPDATE products SET category = :newCategoryName WHERE categoryId = :categoryId OR UPPER(category) = UPPER(:oldCategoryName)")
    suspend fun syncProductCategoryName(categoryId: Long, oldCategoryName: String, newCategoryName: String)

    @Query("UPDATE products SET categoryId = :targetCategoryId, category = :targetCategoryName, updatedAt = :updatedAt WHERE categoryId = :sourceCategoryId OR UPPER(category) = UPPER(:sourceCategoryName)")
    suspend fun reassignProductsCategory(
        sourceCategoryId: Long,
        sourceCategoryName: String,
        targetCategoryId: Long,
        targetCategoryName: String,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Transaction
    suspend fun updateCategoryAndProducts(category: CategoryEntity): CategoryEntity {
        val existing = getCategoryByIdSync(category.id)
            ?: throw IllegalStateException("Category not found.")
        updateCategory(category)
        if (!existing.name.equals(category.name, ignoreCase = false)) {
            syncProductCategoryName(category.id, existing.name, category.name)
        }
        return category
    }

    @Transaction
    suspend fun deleteCategoryWithOptionalReassign(
        category: CategoryEntity,
        reassignToCategory: CategoryEntity?
    ) {
        val assignedCount = countProductsInCategorySync(category.id, category.name)
        if (assignedCount > 0) {
            val target = reassignToCategory
                ?: throw IllegalStateException(
                    "Cannot delete '${category.name}' because $assignedCount product(s) are assigned to it. Choose a category to reassign them first."
                )
            if (target.id == category.id) {
                throw IllegalArgumentException("Please select a different category for reassignment.")
            }
            reassignProductsCategory(
                sourceCategoryId = category.id,
                sourceCategoryName = category.name,
                targetCategoryId = target.id,
                targetCategoryName = target.name
            )
        }
        deleteCategory(category)
    }

    // Products
    @Query("SELECT * FROM products ORDER BY name ASC")
    fun observeAllProducts(): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE itemType = 'PHYSICAL' AND stockQty <= lowStockThreshold ORDER BY stockQty ASC, name ASC")
    fun observeLowStockProducts(): Flow<List<ProductEntity>>

    @Query("SELECT COUNT(*) FROM products WHERE itemType = 'PHYSICAL' AND stockQty <= lowStockThreshold")
    fun observeLowStockCount(): Flow<Int>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getProductByIdSync(id: Long): ProductEntity?

    @Query("SELECT * FROM products WHERE UPPER(sku) = UPPER(:sku) LIMIT 1")
    suspend fun getProductBySkuSync(sku: String): ProductEntity?

    @Query("SELECT * FROM products WHERE barcode = :barcode LIMIT 1")
    suspend fun getProductByBarcodeSync(barcode: String): ProductEntity?

    @Query("SELECT sku FROM products WHERE UPPER(sku) LIKE UPPER(:pattern)")
    suspend fun getProductIdsMatchingPrefixSync(pattern: String): List<String>

    @Query("SELECT COUNT(*) FROM products")
    suspend fun getProductCountSync(): Int

    @Query("SELECT COUNT(*) FROM products WHERE itemType = 'SERVICE'")
    suspend fun getServiceCountSync(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProduct(product: ProductEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProducts(products: List<ProductEntity>)

    @Update
    suspend fun updateProduct(product: ProductEntity)

    @Delete
    suspend fun deleteProduct(product: ProductEntity)

    @Query("UPDATE products SET stockQty = stockQty + :delta, updatedAt = :updatedAt WHERE id = :productId AND (stockQty + :delta) >= 0")
    suspend fun adjustStockAtomic(productId: Long, delta: Int, updatedAt: Long = System.currentTimeMillis()): Int

    /**
     * Atomically assigns a unique generated Product ID in the format
     * CATEGORY_PREFIX-PRODUCT_SHORT_CODE-SEQUENCE and inserts the new product.
     */
    @Transaction
    suspend fun insertProductWithAutoId(
        product: ProductEntity,
        categoryPrefix: String
    ): ProductEntity {
        val cleanBarcode = ProductIdGenerator.normalizeBarcode(product.barcode)
        if (cleanBarcode != null) {
            val dup = getProductByBarcodeSync(cleanBarcode)
            if (dup != null) {
                throw IllegalStateException("Barcode '$cleanBarcode' is already assigned to ${dup.name} (${dup.sku}).")
            }
        }
        val cleanPrefix = ProductIdGenerator.normalizePrefix(categoryPrefix)
        val shortCode = ProductIdGenerator.generateProductShortCode(product.name)
        val existingIds = getProductIdsMatchingPrefixSync("$cleanPrefix-$shortCode-%")
        val generatedSku = ProductIdGenerator.generateNextProductId(cleanPrefix, product.name, existingIds)
        val ready = product.copy(
            sku = generatedSku,
            barcode = cleanBarcode,
            updatedAt = System.currentTimeMillis()
        )
        val newId = insertProduct(ready)
        return ready.copy(id = newId)
    }

    @Transaction
    suspend fun updateProductSafe(product: ProductEntity): ProductEntity {
        val cleanBarcode = ProductIdGenerator.normalizeBarcode(product.barcode)
        if (cleanBarcode != null) {
            val dup = getProductByBarcodeSync(cleanBarcode)
            if (dup != null && dup.id != product.id) {
                throw IllegalStateException("Barcode '$cleanBarcode' is already assigned to ${dup.name} (${dup.sku}).")
            }
        }
        val updated = product.copy(
            barcode = cleanBarcode,
            updatedAt = System.currentTimeMillis()
        )
        updateProduct(updated)
        return updated
    }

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
            // Services never affect physical inventory stock
            if (item.itemType == ItemType.SERVICE) continue
            val product = getProductByIdSync(item.productId)
                ?: throw IllegalStateException("Product ${item.productName} no longer exists in inventory.")
            if (product.itemType == ItemType.SERVICE) continue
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
            if (item.itemType == ItemType.SERVICE) continue
            val product = getProductByIdSync(item.productId)
            if (product == null || product.itemType == ItemType.SERVICE) continue
            adjustStockAtomic(item.productId, item.quantity, now)
        }
        return true
    }
}
