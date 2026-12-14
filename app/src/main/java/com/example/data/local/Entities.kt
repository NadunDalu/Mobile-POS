package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "products",
    indices = [Index(value = ["sku"]), Index(value = ["category"])]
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
    val updatedAt: Long = System.currentTimeMillis()
)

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
    val lineTotal: Double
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
