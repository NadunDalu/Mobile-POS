package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.backup.BackupFile
import com.example.backup.BackupKey
import com.example.backup.BackupPasswordException
import com.example.backup.BackupRepository
import com.example.backup.BackupSchedule
import com.example.backup.DriveClient
import com.example.data.local.DatabaseSnapshots
import com.example.data.local.ItemType
import com.example.data.local.PosDatabase
import com.example.data.repository.CartLineDraft
import com.example.data.repository.PosRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class BackupTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val key = BackupKey.derive("correct password", ByteArray(16) { 1 }, 1_000)
    private val opened = mutableListOf<PosDatabase>()

    @After
    fun closeDatabases() = opened.forEach { it.close() }

    private fun encrypt(content: ByteArray, name: String = "backup"): File {
        val source = folder.newFile().apply { writeBytes(content) }
        return File(folder.root, name).apply {
            outputStream().use { BackupFile.encrypt(source, it, key, "SHOP-1", "City Mart", 123L, 3) }
        }
    }

    private fun decrypt(file: File, with: BackupKey = key): ByteArray =
        File(folder.root, "out").also { BackupFile.decrypt(file, it, with) }.readBytes()

    @Test
    fun `backups of any size open with the right password`() {
        for (size in listOf(0, 1, 1024 * 1024 - 1, 1024 * 1024, 1024 * 1024 + 1, 3 * 1024 * 1024)) {
            val content = Random(size).nextBytes(size)
            assertArrayEquals("size $size", content, decrypt(encrypt(content)))
        }
    }

    @Test
    fun `header names the shop and other shops are refused`() {
        val file = encrypt(byteArrayOf(1))
        val header = BackupFile.readHeader(file)
        assertEquals("SHOP-1", header.shopId)
        assertEquals(123L, header.createdAt)
        BackupRepository.checkBelongsToShop(header, "SHOP-1")
        assertThrows(IOException::class.java) { BackupRepository.checkBelongsToShop(header, "SHOP-2") }
    }

    @Test
    fun `wrong password, edits, cuts and additions are all detected`() {
        val content = Random(1).nextBytes(2 * 1024 * 1024 + 100)
        val good = encrypt(content).readBytes()
        fun refused(label: String, bytes: ByteArray, with: BackupKey = key) {
            val file = File(folder.root, "bad").apply { writeBytes(bytes) }
            assertThrows(label, BackupPasswordException::class.java) { decrypt(file, with) }
            assertFalse("$label leaves nothing behind", File(folder.root, "out").exists())
        }
        refused("password", good, BackupKey.derive("wrong password", key.salt, 1_000))
        refused("content", good.clone().also { it[good.size - 50] = (it[good.size - 50] + 1).toByte() })
        refused("added data", good + 0)
        refused("cut short", good.copyOf(good.size - 10))

        val headerEnd = 16 + 4 + java.nio.ByteBuffer.wrap(good, 16, 4).int
        val part = 1 + 4 + 1024 * 1024 + 16
        refused("missing last part", good.copyOf(headerEnd + 2 * part))
        val first = good.copyOfRange(headerEnd, headerEnd + part)
        val second = good.copyOfRange(headerEnd + part, headerEnd + 2 * part)
        refused("swapped parts", good.copyOf(headerEnd) + second + first + good.copyOfRange(headerEnd + 2 * part, good.size))

        // Relabelling another shop's file as SHOP-2 passes the name check but cannot be opened
        val relabelled = String(good, Charsets.ISO_8859_1).replaceFirst("SHOP-1", "SHOP-2").toByteArray(Charsets.ISO_8859_1)
        refused("changed shop", relabelled)
    }

    @Test
    fun `other files are not mistaken for backups`() {
        val file = folder.newFile().apply { writeText("not a backup") }
        assertEquals("This is not a SwiftTill backup file.", assertThrows(IOException::class.java) { BackupFile.readHeader(file) }.message)
    }

    private fun openLive(): PosDatabase {
        DatabaseSnapshots.applyPendingRestore(context)
        return PosDatabase.builder(context, PosDatabase.NAME).build().also { opened += it }
    }

    private suspend fun sell(db: PosDatabase, times: Int) {
        val repository = PosRepository(db.posDao())
        repository.loadStarterCatalogIfEmpty()
        val product = db.posDao().observeAllProducts().first().first { it.itemType == ItemType.PHYSICAL && it.stockQty > 10 }
        repeat(times) {
            repository.completeSale(listOf(CartLineDraft(product, 1, 0.0)), 0.0, "CARD", 0.0, "Owner").getOrThrow()
        }
    }

    private suspend fun billCount(db: PosDatabase) = db.posDao().observeAllBillsWithItems().first().size

    @Test
    fun `backup, view, restore and undo keep the right bills`() = runBlocking {
        var live = openLive()
        sell(live, 3)
        val backup = File(folder.root, "snapshot.db")
        // Taken while the database is open, with bills still in its write-ahead log
        DatabaseSnapshots.create(context, live, backup)
        assertFalse(File(backup.path + "-wal").exists())
        sell(live, 2)

        val archived = DatabaseSnapshots.readBills(context, backup)
        assertEquals(3, archived.size)
        assertTrue(archived.all { it.items.size == 1 })
        assertEquals("viewing changes nothing", 5, billCount(live))

        DatabaseSnapshots.stageRestore(context, live, backup)
        assertEquals("nothing changes until restart", 5, billCount(live))
        live.close()
        live = openLive()
        assertEquals(3, billCount(live))
        sell(live, 1)

        assertTrue(DatabaseSnapshots.canUndoRestore(context))
        DatabaseSnapshots.stageUndo(context, live)
        live.close()
        live = openLive()
        assertEquals(5, billCount(live))

        DatabaseSnapshots.stageUndo(context, live)
        live.close()
        assertEquals("undo can itself be undone", 4, billCount(openLive()))
    }

    @Test
    fun `a damaged database is refused and the live one is untouched`() = runBlocking {
        val live = openLive()
        sell(live, 2)
        val damaged = folder.newFile().apply { writeBytes(Random(2).nextBytes(9000)) }
        assertTrue(runCatching { DatabaseSnapshots.stageRestore(context, live, damaged) }.isFailure)
        live.close()
        assertEquals(2, billCount(openLive()))
    }

    @Test
    fun `weekly backup is due from Sunday evening until one succeeds`() {
        val zone = TimeZone.getTimeZone("Asia/Colombo")
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = zone }
        fun at(text: String) = format.parse(text)!!.time
        // 27 December 2026 is a Sunday
        assertEquals(at("2026-12-20 20:00"), BackupSchedule.latestWeekEnd(at("2026-12-27 19:59"), zone))
        assertEquals(at("2026-12-27 20:00"), BackupSchedule.latestWeekEnd(at("2026-12-27 20:00"), zone))
        val previous = at("2026-12-20 21:00")
        assertFalse(BackupSchedule.isDue(previous, at("2026-12-27 19:00"), zone))
        assertTrue(BackupSchedule.isDue(previous, at("2026-12-27 20:05"), zone))
        assertTrue("catches up on Wednesday", BackupSchedule.isDue(previous, at("2026-12-30 09:00"), zone))
        assertFalse(BackupSchedule.isDue(at("2026-12-30 09:01"), at("2026-12-31 09:00"), zone))
        assertTrue("first backup", BackupSchedule.isDue(0L, at("2026-12-30 09:00"), zone))
    }

    @Test
    fun `Drive account must match the registered address`() {
        assertTrue(DriveClient.sameAccount("City.Mart@gmail.com", "citymart@googlemail.com"))
        assertFalse(DriveClient.sameAccount("citymart2@gmail.com", "citymart@gmail.com"))
        assertFalse(DriveClient.sameAccount("city.mart@shop.lk", "citymart@shop.lk"))
    }
}
