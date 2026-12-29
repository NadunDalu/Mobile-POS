package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "categories",
    indices = [
        Index(value = ["name"], unique = true),
        Index(value = ["prefix"], unique = true)
    ]
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val prefix: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "products",
    indices = [
        Index(value = ["sku"], unique = true),
        Index(value = ["barcode"], unique = true),
        Index(value = ["category"]),
        Index(value = ["categoryId"]),
        Index(value = ["itemType"])
    ]
)
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sku: String,
    val category: String,
    val costPrice: Double,
    val sellingPrice: Double,
    val stockQty: Int,
    val lowStockThreshold: Int = 5,
    val updatedAt: Long = System.currentTimeMillis(),
    val barcode: String? = null,
    val categoryId: Long? = null,
    val itemType: String = ItemType.PHYSICAL,
    val serviceCategory: String? = null, // PRINTING, PHOTOCOPY, or OTHER
    val unitLabel: String = "unit",      // e.g., page, copy, sheet, book, unit
    val defaultPaperSize: String? = null, // e.g., A4, A3
    val defaultPrintType: String? = null, // B&W or Colour
    val defaultSides: String? = null      // Single-sided or Double-sided
) {
    val isService: Boolean get() = itemType == ItemType.SERVICE
}

@Entity(
    tableName = "bills",
    indices = [Index(value = ["billNumber"], unique = true), Index(value = ["timestamp"])]
)
data class BillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val billNumber: String,
    val timestamp: Long = System.currentTimeMillis(),
    val subtotal: Double,
    val discountAmount: Double,
    val netTotal: Double,
    val totalCost: Double,
    val paymentMethod: String, // "CASH" or "CARD"
    val amountTendered: Double,
    val changeAmount: Double,
    val status: String = BillStatus.COMPLETED, // "COMPLETED" or "VOIDED"
    val cashierUsername: String
)

@Entity(
    tableName = "bill_items",
    foreignKeys = [
        ForeignKey(
            entity = BillEntity::class,
            parentColumns = ["id"],
            childColumns = ["billId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["billId"]), Index(value = ["productId"])]
)
data class BillItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val billId: Long,
    val productId: Long,
    val productName: String,
    val sku: String,
    val quantity: Int,
    val unitCostPrice: Double,
    val unitSellingPrice: Double,
    val itemDiscount: Double,
    val lineTotal: Double,
    val itemType: String = ItemType.PHYSICAL,
    val serviceCategory: String? = null,
    val serviceDetails: String? = null
)

data class BillWithItems(
    @Embedded val bill: BillEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "billId"
    )
    val items: List<BillItemEntity>
)

object BillStatus {
    const val COMPLETED = "COMPLETED"
    const val VOIDED = "VOIDED"
}

object PaymentMethod {
    const val CASH = "CASH"
    const val CARD = "CARD"
}

object ItemType {
    const val PHYSICAL = "PHYSICAL"
    const val SERVICE = "SERVICE"
}

object ServiceCategory {
    const val PRINTING = "PRINTING"
    const val PHOTOCOPY = "PHOTOCOPY"
    const val OTHER = "OTHER"

    fun displayLabel(code: String?): String = when (code?.uppercase()) {
        PRINTING -> "Printing"
        PHOTOCOPY -> "Photocopy"
        OTHER -> "Other Service"
        else -> "Service"
    }
}

object PrintOptions {
    val PAPER_SIZES = listOf("A4", "A3", "A5", "Legal", "Letter", "Custom")
    val PRINT_TYPES = listOf("B&W", "Colour")
    val SIDES = listOf("Single-sided", "Double-sided")
    val UNIT_LABELS = listOf("page", "copy", "sheet", "doc", "book", "job", "unit")

    fun formatServiceDetails(
        paperSize: String? = null,
        printType: String? = null,
        sides: String? = null,
        note: String? = null
    ): String? {
        val parts = listOfNotNull(
            paperSize?.trim()?.takeIf { it.isNotBlank() },
            printType?.trim()?.takeIf { it.isNotBlank() },
            sides?.trim()?.takeIf { it.isNotBlank() },
            note?.trim()?.takeIf { it.isNotBlank() }
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
    }
}
