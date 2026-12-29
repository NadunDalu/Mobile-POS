package com.example

import com.example.data.local.ItemType
import com.example.data.local.ProductEntity
import com.example.data.preferences.PasswordHasher
import com.example.data.repository.CartLineDraft
import com.example.data.repository.PosRepository
import com.example.data.repository.withServiceAdded
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class CartAndDayRolloverTest {

    private val photocopy = ProductEntity(
        id = 7L,
        name = "Photocopy",
        sku = "PHC-PHOT-001",
        category = "Photocopy",
        costPrice = 3.0,
        sellingPrice = 10.0,
        stockQty = 0,
        itemType = ItemType.SERVICE
    )

    @Test
    fun `identical service jobs merge into one line`() {
        val lines = emptyList<CartLineDraft>()
            .withServiceAdded(photocopy, 1, 10.0, "A4")
            .withServiceAdded(photocopy, 4, 10.0, " A4 ")
        assertEquals(1, lines.size)
        assertEquals(5, lines.single().quantity)
    }

    @Test
    fun `adding default service after editing a line price keeps separate prices`() {
        val edited = emptyList<CartLineDraft>()
            .withServiceAdded(photocopy, 1, 10.0, "A4")
            .map { it.copy(unitPriceOverride = 8.0) }
        val lines = edited.withServiceAdded(photocopy, 1, 10.0, "A4")

        assertEquals(listOf(8.0, 10.0), lines.map { it.effectiveUnitPrice })
        assertEquals(2, lines.map { it.lineId }.toSet().size)

        // Further default jobs join the default-priced line only
        assertEquals(listOf(1, 3), lines.withServiceAdded(photocopy, 2, 10.0, "A4").map { it.quantity })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `day start is emitted again after midnight`() = runTest {
        val (dayStart, dayEnd) = PosRepository.todayBounds()
        val tenMinutesToMidnight = dayEnd - 600_000L

        val starts = PosRepository.observeDayStart { tenMinutesToMidnight + currentTime }.take(2).toList()

        assertEquals(listOf(dayStart, dayEnd + 1), starts)
    }

    @Test
    fun `password hashing fallback matches platform PBKDF2`() {
        val salt = ByteArray(16) { it.toByte() }
        for (password in listOf("1234", "correct horse battery staple", "p".repeat(80))) {
            val spec = PBEKeySpec(password.toCharArray(), salt, 1_000, 256)
            val expected = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            assertArrayEquals(expected, PasswordHasher.pbkdf2Fallback(password.toCharArray(), salt, 1_000))
        }
    }
}
