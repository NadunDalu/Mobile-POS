package com.example.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.IOException

/** Copies, checks and swaps whole database files for backup and restore. */
object DatabaseSnapshots {
    private const val PENDING = "restore_pending.db"
    private const val BEFORE_RESTORE = "before_restore.db"
    private const val ARCHIVE = "archive_view.db"

    /** Writes a complete, consistent copy of the open database to [target]. */
    fun create(context: Context, database: PosDatabase, target: File) {
        deleteWithSidecars(target)
        target.parentFile?.mkdirs()
        val source = context.getDatabasePath(database.openHelper.databaseName!!)
        val db = database.openHelper.writableDatabase
        // The write lock keeps the main file and its write-ahead log in step while both are copied
        db.beginTransactionNonExclusive()
        try {
            source.copyTo(target, overwrite = true)
            sidecar(source, "-wal").takeIf { it.exists() }?.copyTo(sidecar(target, "-wal"), overwrite = true)
        } finally {
            db.endTransaction()
        }
        // Folds the copied log into the copy, leaving one self-contained file
        SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE).use { copy ->
            copy.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            copy.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
            checkIntegrity(copy)
        }
        deleteSidecars(target)
    }

    /** Reads every bill from a backup copy without touching the live database. */
    suspend fun readBills(context: Context, backup: File): List<BillWithItems> {
        val file = context.getDatabasePath(ARCHIVE)
        try {
            return openCopy(context, backup, file).useDatabase { it.posDao().observeAllBillsWithItems().first() }
        } finally {
            deleteWithSidecars(file)
        }
    }

    /**
     * Checks a backup and queues it to replace the live database at the next app start. The current
     * database is kept, so the restore can be undone.
     */
    suspend fun stageRestore(context: Context, current: PosDatabase, backup: File) {
        val checked = context.getDatabasePath("$PENDING.checking")
        try {
            openCopy(context, backup, checked).useDatabase { it.openHelper.writableDatabase.version }
            create(context, current, context.getDatabasePath(BEFORE_RESTORE))
            deleteSidecars(checked)
            moveOrThrow(checked, context.getDatabasePath(PENDING))
        } finally {
            deleteWithSidecars(checked)
        }
    }

    fun canUndoRestore(context: Context): Boolean = context.getDatabasePath(BEFORE_RESTORE).exists()

    /** Queues the database from before the last restore. Undoing twice returns to the restored one. */
    suspend fun stageUndo(context: Context, current: PosDatabase) {
        val copy = File(context.cacheDir, BEFORE_RESTORE)
        try {
            context.getDatabasePath(BEFORE_RESTORE).copyTo(copy, overwrite = true)
            stageRestore(context, current, copy)
        } finally {
            copy.delete()
        }
    }

    /** Safe to repeat if the app is stopped part-way: the queued file is only moved at the very end. */
    fun applyPendingRestore(context: Context) {
        val pending = context.getDatabasePath(PENDING)
        if (!pending.exists()) return
        val live = context.getDatabasePath(PosDatabase.NAME)
        deleteWithSidecars(live)
        moveOrThrow(pending, live)
    }

    private fun openCopy(context: Context, backup: File, target: File): PosDatabase {
        deleteWithSidecars(target)
        target.parentFile?.mkdirs()
        backup.copyTo(target)
        SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READWRITE).use(::checkIntegrity)
        return PosDatabase.builder(context, target.name)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
            .build()
    }

    private inline fun <T> PosDatabase.useDatabase(block: (PosDatabase) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }

    private fun checkIntegrity(db: SQLiteDatabase) {
        val result = db.rawQuery("PRAGMA integrity_check", null).use { if (it.moveToFirst()) it.getString(0) else null }
        if (result != "ok") throw IOException("The database copy is damaged.")
    }

    private fun moveOrThrow(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("Could not replace the database file.")
    }

    private fun sidecar(file: File, suffix: String) = File(file.path + suffix)

    private fun deleteSidecars(file: File) {
        for (suffix in listOf("-wal", "-shm", "-journal")) sidecar(file, suffix).delete()
    }

    private fun deleteWithSidecars(file: File) {
        deleteSidecars(file)
        file.delete()
    }
}
