package com.example.data.repository

import com.example.data.local.BillEntity
import com.example.data.local.BillItemEntity
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.local.CategoryEntity
import com.example.data.local.ItemType
import com.example.data.local.PosDao
import com.example.data.local.ProductEntity
import com.example.data.local.ServiceCategory
import com.example.util.ProductIdGenerator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class CartLineDraft(
    val product: ProductEntity,
    val quantity: Int,
    val itemDiscount: Double, // Total discount for this line
    val lineId: String = "p_${product.id}",
    val unitPriceOverride: Double? = null,
    val serviceDetails: String? = null
) {
    val isService: Boolean get() = product.isService
    val effectiveUnitPrice: Double get() = (unitPriceOverride ?: product.sellingPrice).coerceAtLeast(0.0)
    val lineGross: Double get() = effectiveUnitPrice * quantity
    val lineNet: Double get() = (lineGross - itemDiscount).coerceAtLeast(0.0)
    val lineCost: Double get() = product.costPrice * quantity
}

/**
 * Adds a service job, merging only into a line with the same service, details and current price.
 * Lines keep their id when edited, so the id alone cannot be used to find a match.
 */
fun List<CartLineDraft>.withServiceAdded(
    service: ProductEntity,
    quantity: Int,
    unitPrice: Double,
    serviceDetails: String?
): List<CartLineDraft> {
    val safeQty = quantity.coerceAtLeast(1)
    val safePrice = unitPrice.coerceAtLeast(0.0)
    val cleanDetails = serviceDetails?.trim()?.takeIf { it.isNotBlank() }
    val customPrice = safePrice.takeIf { kotlin.math.abs(it - service.sellingPrice) > 0.0001 }

    val existing = find {
        it.isService &&
            it.product.id == service.id &&
            it.serviceDetails == cleanDetails &&
            kotlin.math.abs(it.effectiveUnitPrice - safePrice) <= 0.0001
    }
    if (existing != null) {
        return map { line ->
            if (line.lineId == existing.lineId) {
                line.copy(product = service, quantity = line.quantity + safeQty, unitPriceOverride = customPrice)
            } else line
        }
    }

    val baseId = "s_${service.id}_${cleanDetails.orEmpty()}_$safePrice"
    val usedIds = map { it.lineId }.toSet()
    val lineId = if (baseId !in usedIds) baseId
    else generateSequence(2) { it + 1 }.map { "${baseId}_$it" }.first { it !in usedIds }
    return this + CartLineDraft(
        product = service,
        quantity = safeQty,
        itemDiscount = 0.0,
        lineId = lineId,
        unitPriceOverride = customPrice,
        serviceDetails = cleanDetails
    )
}

class PosRepository(private val dao: PosDao) {
    val allCategories: Flow<List<CategoryEntity>> = dao.observeAllCategories()
    val allProducts: Flow<List<ProductEntity>> = dao.observeAllProducts()
    val lowStockProducts: Flow<List<ProductEntity>> = dao.observeLowStockProducts()
    val lowStockCount: Flow<Int> = dao.observeLowStockCount()
    val allBills: Flow<List<BillWithItems>> = dao.observeAllBillsWithItems()

    /** Bills for the current day, switching to the new day at midnight. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeTodayBills(now: () -> Long = System::currentTimeMillis): Flow<List<BillWithItems>> =
        observeDayStart(now).flatMapLatest { dayStart ->
            val (start, end) = todayBounds(dayStart)
            dao.observeBillsInRange(start, end)
        }

    // Categories CRUD with uniqueness validation
    suspend fun createCategory(name: String, prefix: String): Result<CategoryEntity> {
        val cleanName = name.trim()
        val cleanPrefix = ProductIdGenerator.normalizePrefix(prefix)
        if (cleanName.isBlank()) {
            return Result.failure(IllegalArgumentException("Category name is required."))
        }
        if (cleanPrefix.length < 2) {
            return Result.failure(IllegalArgumentException("Category prefix must be at least 2 characters."))
        }
        if (dao.getCategoryByNameSync(cleanName) != null) {
            return Result.failure(IllegalArgumentException("Category '$cleanName' already exists."))
        }
        if (dao.getCategoryByPrefixSync(cleanPrefix) != null) {
            return Result.failure(IllegalArgumentException("Prefix '$cleanPrefix' is already used by another category."))
        }
        return try {
            val entity = CategoryEntity(name = cleanName, prefix = cleanPrefix)
            val id = dao.insertCategory(entity)
            Result.success(entity.copy(id = id))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateCategory(category: CategoryEntity, newName: String, newPrefix: String): Result<CategoryEntity> {
        val cleanName = newName.trim()
        val cleanPrefix = ProductIdGenerator.normalizePrefix(newPrefix)
        if (cleanName.isBlank()) {
            return Result.failure(IllegalArgumentException("Category name is required."))
        }
        if (cleanPrefix.length < 2) {
            return Result.failure(IllegalArgumentException("Category prefix must be at least 2 characters."))
        }
        val dupName = dao.getCategoryByNameSync(cleanName)
        if (dupName != null && dupName.id != category.id) {
            return Result.failure(IllegalArgumentException("Category '$cleanName' already exists."))
        }
        val dupPrefix = dao.getCategoryByPrefixSync(cleanPrefix)
        if (dupPrefix != null && dupPrefix.id != category.id) {
            return Result.failure(IllegalArgumentException("Prefix '$cleanPrefix' is already used by another category."))
        }
        return try {
            val updated = dao.updateCategoryAndProducts(
                category.copy(name = cleanName, prefix = cleanPrefix)
            )
            Result.success(updated)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteCategory(category: CategoryEntity, reassignTo: CategoryEntity?): Result<Unit> {
        return try {
            dao.deleteCategoryWithOptionalReassign(category, reassignTo)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Barcode lookup
    suspend fun findProductByBarcode(rawBarcode: String): ProductEntity? {
        val normalized = ProductIdGenerator.normalizeBarcode(rawBarcode) ?: return null
        return dao.getProductByBarcodeSync(normalized)
    }

    // Product CRUD with Auto Product ID Generation & duplicate barcode protection
    suspend fun saveNewProductAutoId(
        name: String,
        category: CategoryEntity,
        costPrice: Double,
        sellingPrice: Double,
        stockQty: Int,
        lowStockThreshold: Int,
        barcode: String?,
        itemType: String = ItemType.PHYSICAL,
        serviceCategory: String? = null,
        unitLabel: String = if (itemType == ItemType.SERVICE) "page" else "unit",
        defaultPaperSize: String? = null,
        defaultPrintType: String? = null,
        defaultSides: String? = null
    ): Result<ProductEntity> {
        if (name.isBlank()) return Result.failure(IllegalArgumentException("Name is required."))
        if (costPrice < 0.0) return Result.failure(IllegalArgumentException("Cost price cannot be negative."))
        if (sellingPrice < 0.0) return Result.failure(IllegalArgumentException("Selling price cannot be negative."))
        val isService = itemType == ItemType.SERVICE
        if (!isService && stockQty < 0) {
            return Result.failure(IllegalArgumentException("Stock quantity cannot be negative."))
        }

        val draft = ProductEntity(
            name = name.trim(),
            sku = "", // Assigned atomically in DAO transaction
            category = category.name,
            categoryId = category.id,
            costPrice = costPrice,
            sellingPrice = sellingPrice,
            stockQty = if (isService) 0 else stockQty,
            lowStockThreshold = if (isService) 0 else lowStockThreshold.coerceAtLeast(0),
            barcode = if (isService) null else ProductIdGenerator.normalizeBarcode(barcode),
            itemType = itemType,
            serviceCategory = if (isService) (serviceCategory ?: ServiceCategory.OTHER) else null,
            unitLabel = unitLabel.trim().ifBlank { if (isService) "page" else "unit" },
            defaultPaperSize = if (isService) defaultPaperSize?.trim()?.takeIf { it.isNotBlank() } else null,
            defaultPrintType = if (isService) defaultPrintType?.trim()?.takeIf { it.isNotBlank() } else null,
            defaultSides = if (isService) defaultSides?.trim()?.takeIf { it.isNotBlank() } else null
        )
        return try {
            val saved = dao.insertProductWithAutoId(draft, category.prefix)
            Result.success(saved)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveProduct(product: ProductEntity): Long {
        return if (product.id == 0L) {
            val prefix = product.categoryId?.let { dao.getCategoryByIdSync(it)?.prefix }
                ?: dao.getCategoryByNameSync(product.category)?.prefix
                ?: ProductIdGenerator.suggestCategoryPrefix(product.category)
            val saved = dao.insertProductWithAutoId(product, prefix)
            saved.id
        } else {
            dao.updateProductSafe(product).id
        }
    }

    suspend fun updateExistingProduct(product: ProductEntity): Result<ProductEntity> {
        return try {
            Result.success(dao.updateProductSafe(product))
        } catch (e: Exception) {
            Result.failure(e)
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

        val starterCategories = listOf(
            "Stationery" to "STN",
            "Books" to "BOK",
            "Electronics" to "ELE",
            "Accessories" to "ACC",
            "Printing" to "PRT",
            "Photocopy" to "PHC",
            "Services" to "SVC"
        )
        val catMap = ensureCategories(starterCategories)

        data class SeedProduct(
            val name: String,
            val category: String,
            val cost: Double,
            val sell: Double,
            val qty: Int,
            val low: Int,
            val barcode: String?,
            val unit: String = "unit"
        )

        val productSeeds = listOf(
            SeedProduct("CR Book 120 Pages", "Books", 160.0, 240.0, 45, 10, "4792014001017", "book"),
            SeedProduct("Exercise Book 80 Pages", "Books", 85.0, 130.0, 60, 12, "4792014001024", "book"),
            SeedProduct("Atlas Blue Pen", "Stationery", 25.0, 45.0, 120, 20, "4792014006012", "pc"),
            SeedProduct("HB Pencil Pack (12)", "Stationery", 180.0, 260.0, 18, 5, null, "pack"),
            SeedProduct("A4 Copier Paper Ream", "Stationery", 1450.0, 1850.0, 10, 4, "4792014006050", "ream"),
            SeedProduct("Highlighters Set (4)", "Stationery", 310.0, 450.0, 4, 6, null, "set"),
            SeedProduct("Wireless Mouse", "Electronics", 1450.0, 2100.0, 8, 3, "4792014007019", "unit"),
            SeedProduct("Clear File Folder", "Accessories", 40.0, 80.0, 3, 8, null, "pc")
        )

        var added = 0
        for (item in productSeeds) {
            val cat = catMap[item.category] ?: continue
            dao.insertProductWithAutoId(
                ProductEntity(
                    name = item.name,
                    sku = "",
                    category = cat.name,
                    categoryId = cat.id,
                    costPrice = item.cost,
                    sellingPrice = item.sell,
                    stockQty = item.qty,
                    lowStockThreshold = item.low,
                    barcode = item.barcode,
                    itemType = ItemType.PHYSICAL,
                    unitLabel = item.unit
                ),
                cat.prefix
            )
            added++
        }
        added += seedStandardServicesInternal()
        return added
    }

    suspend fun loadStarterServicesIfMissing(): Int {
        if (dao.getServiceCountSync() > 0) return 0
        return seedStandardServicesInternal()
    }

    private suspend fun ensureCategories(pairs: List<Pair<String, String>>): Map<String, CategoryEntity> {
        val catMap = mutableMapOf<String, CategoryEntity>()
        for ((name, prefix) in pairs) {
            val existing = dao.getCategoryByNameSync(name) ?: dao.getCategoryByPrefixSync(prefix)
            val saved = existing ?: run {
                val entity = CategoryEntity(name = name, prefix = prefix)
                entity.copy(id = dao.insertCategory(entity))
            }
            catMap[name] = saved
        }
        return catMap
    }

    private suspend fun seedStandardServicesInternal(): Int {
        val serviceCats = ensureCategories(
            listOf(
                "Printing" to "PRT",
                "Photocopy" to "PHC",
                "Services" to "SVC"
            )
        )
        data class SeedService(
            val name: String,
            val categoryName: String,
            val serviceCategory: String,
            val cost: Double,
            val price: Double,
            val unitLabel: String,
            val paperSize: String? = null,
            val printType: String? = null,
            val sides: String? = null
        )
        val services = listOf(
            SeedService("Black & White Photocopy", "Photocopy", ServiceCategory.PHOTOCOPY, 3.0, 10.0, "copy", "A4", "B&W", "Single-sided"),
            SeedService("Colour Photocopy", "Photocopy", ServiceCategory.PHOTOCOPY, 25.0, 60.0, "copy", "A4", "Colour", "Single-sided"),
            SeedService("Black & White Printing", "Printing", ServiceCategory.PRINTING, 5.0, 15.0, "page", "A4", "B&W", "Single-sided"),
            SeedService("Colour Printing", "Printing", ServiceCategory.PRINTING, 30.0, 80.0, "page", "A4", "Colour", "Single-sided"),
            SeedService("A3 Printing", "Printing", ServiceCategory.PRINTING, 45.0, 120.0, "page", "A3", "Colour", "Single-sided"),
            SeedService("Document Scanning", "Services", ServiceCategory.OTHER, 5.0, 30.0, "page"),
            SeedService("Spiral Binding", "Services", ServiceCategory.OTHER, 60.0, 150.0, "book"),
            SeedService("Laminating", "Services", ServiceCategory.OTHER, 35.0, 100.0, "sheet", "A4")
        )
        var added = 0
        for (svc in services) {
            val cat = serviceCats[svc.categoryName] ?: continue
            dao.insertProductWithAutoId(
                ProductEntity(
                    name = svc.name,
                    sku = "",
                    category = cat.name,
                    categoryId = cat.id,
                    costPrice = svc.cost,
                    sellingPrice = svc.price,
                    stockQty = 0,
                    lowStockThreshold = 0,
                    barcode = null,
                    itemType = ItemType.SERVICE,
                    serviceCategory = svc.serviceCategory,
                    unitLabel = svc.unitLabel,
                    defaultPaperSize = svc.paperSize,
                    defaultPrintType = svc.printType,
                    defaultSides = svc.sides
                ),
                cat.prefix
            )
            added++
        }
        return added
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
                    unitSellingPrice = line.effectiveUnitPrice,
                    itemDiscount = line.itemDiscount,
                    lineTotal = line.lineNet,
                    itemType = line.product.itemType,
                    serviceCategory = line.product.serviceCategory,
                    serviceDetails = line.serviceDetails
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
        private const val DAY_CHECK_INTERVAL_MS = 30_000L

        /**
         * Emits the start of the current day, then again whenever the date changes. Polls the wall
         * clock because a single long delay would drift during device sleep or clock changes.
         */
        fun observeDayStart(now: () -> Long = System::currentTimeMillis): Flow<Long> = flow {
            while (true) {
                emit(todayBounds(now()).first)
                delay(DAY_CHECK_INTERVAL_MS)
            }
        }.distinctUntilChanged()

        fun todayBounds(nowMs: Long = System.currentTimeMillis()): Pair<Long, Long> {
            val cal = Calendar.getInstance()
            cal.timeInMillis = nowMs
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
