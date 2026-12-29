package com.example.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.util.ProductIdGenerator

@Database(
    entities = [
        CategoryEntity::class,
        ProductEntity::class,
        BillEntity::class,
        BillItemEntity::class
    ],
    version = PosDatabase.VERSION,
    exportSchema = false
)
abstract class PosDatabase : RoomDatabase() {
    abstract fun posDao(): PosDao

    companion object {
        const val VERSION = 3
        const val NAME = "swifttill_pos.db"

        @Volatile
        private var INSTANCE: PosDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Create categories table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `categories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL COLLATE NOCASE,
                        `prefix` TEXT NOT NULL COLLATE NOCASE,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_name` ON `categories` (`name`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_prefix` ON `categories` (`prefix`)")

                // 2. Add barcode & categoryId to products preserving all existing rows
                db.execSQL("ALTER TABLE `products` ADD COLUMN `barcode` TEXT")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `categoryId` INTEGER")

                // 3. Migrate distinct product categories into categories table & link categoryId
                val existingCategoryNames = mutableListOf<String>()
                db.query("SELECT DISTINCT `category` FROM `products` WHERE TRIM(`category`) != '' ORDER BY `category` ASC")
                    .use { cursor ->
                        while (cursor.moveToNext()) {
                            val name = cursor.getString(0)?.trim().orEmpty()
                            if (name.isNotBlank()) existingCategoryNames.add(name)
                        }
                    }

                val usedPrefixes = mutableSetOf<String>()
                val now = System.currentTimeMillis()
                for (catName in existingCategoryNames) {
                    val prefix = ProductIdGenerator.suggestCategoryPrefix(catName, usedPrefixes)
                    usedPrefixes.add(prefix)
                    val values = ContentValues().apply {
                        put("name", catName)
                        put("prefix", prefix)
                        put("createdAt", now)
                    }
                    val catId = db.insert("categories", SQLiteDatabase.CONFLICT_IGNORE, values)
                    if (catId > 0L) {
                        db.execSQL(
                            "UPDATE `products` SET `categoryId` = ? WHERE UPPER(`category`) = UPPER(?)",
                            arrayOf<Any>(catId, catName)
                        )
                    }
                }

                // 4. Deduplicate any legacy duplicate SKUs before creating unique index
                val seenSkus = mutableSetOf<String>()
                val skuFixes = mutableListOf<Pair<Long, String>>()
                db.query("SELECT `id`, `sku` FROM `products` ORDER BY `id` ASC").use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(0)
                        val sku = cursor.getString(1)?.trim().orEmpty().ifBlank { "GEN-ITEM-${id.toString().padStart(3, '0')}" }
                        val key = sku.uppercase()
                        if (key in seenSkus) {
                            var suffix = 2
                            var candidate = "$sku-$suffix"
                            while (candidate.uppercase() in seenSkus) {
                                suffix++
                                candidate = "$sku-$suffix"
                            }
                            seenSkus.add(candidate.uppercase())
                            skuFixes.add(id to candidate)
                        } else {
                            seenSkus.add(key)
                        }
                    }
                }
                for ((id, newSku) in skuFixes) {
                    db.execSQL(
                        "UPDATE `products` SET `sku` = ? WHERE `id` = ?",
                        arrayOf<Any>(newSku, id)
                    )
                }

                // 5. Recreate sku index as unique and add barcode (unique) and categoryId indices
                db.execSQL("DROP INDEX IF EXISTS `index_products_sku`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_products_sku` ON `products` (`sku`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_products_barcode` ON `products` (`barcode`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_products_categoryId` ON `products` (`categoryId`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `products` ADD COLUMN `itemType` TEXT NOT NULL DEFAULT 'PHYSICAL'")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `serviceCategory` TEXT")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `unitLabel` TEXT NOT NULL DEFAULT 'unit'")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `defaultPaperSize` TEXT")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `defaultPrintType` TEXT")
                db.execSQL("ALTER TABLE `products` ADD COLUMN `defaultSides` TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_products_itemType` ON `products` (`itemType`)")

                db.execSQL("ALTER TABLE `bill_items` ADD COLUMN `itemType` TEXT NOT NULL DEFAULT 'PHYSICAL'")
                db.execSQL("ALTER TABLE `bill_items` ADD COLUMN `serviceCategory` TEXT")
                db.execSQL("ALTER TABLE `bill_items` ADD COLUMN `serviceDetails` TEXT")
            }
        }

        fun getInstance(context: Context): PosDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    // Must happen before the database is opened
                    DatabaseSnapshots.applyPendingRestore(context.applicationContext)
                    builder(context, NAME).build().also { INSTANCE = it }
                }
            }
        }

        /** Also used to open a backup copy, so older backups get the same upgrades. */
        internal fun builder(context: Context, name: String): RoomDatabase.Builder<PosDatabase> =
            Room.databaseBuilder(context.applicationContext, PosDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
    }
}
