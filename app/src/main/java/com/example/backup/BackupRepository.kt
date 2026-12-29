package com.example.backup

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.local.BillWithItems
import com.example.data.local.DatabaseSnapshots
import com.example.data.local.PosDatabase
import com.example.license.Licence
import com.example.license.LicenceRepository
import com.example.util.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.backupDataStore: DataStore<Preferences> by preferencesDataStore(name = "swifttill_backup")

data class BackupStatus(
    val hasPassword: Boolean = false,
    val lastBackupAt: Long = 0L,
    val lastError: String? = null
)

/** The file was made with a different password from the one saved on this phone. */
class BackupPasswordRequired : IOException("Enter the password this backup was made with.")

data class ArchivedBills(val createdAt: Long, val bills: List<BillWithItems>)

class BackupRepository private constructor(private val context: Context) {
    private object Keys {
        val WRAPPED_KEY = stringPreferencesKey("wrapped_key")
        val WRAP_IV = stringPreferencesKey("wrap_iv")
        val SALT = stringPreferencesKey("salt")
        val ITERATIONS = intPreferencesKey("iterations")
        val LAST_BACKUP_AT = longPreferencesKey("last_backup_at")
        val LAST_ERROR = stringPreferencesKey("last_error")
    }

    private val store = context.backupDataStore
    private val drive = DriveClient(context)
    private val licences = LicenceRepository.get(context)
    private val backupLock = Mutex()

    val status: Flow<BackupStatus> = store.data.map {
        BackupStatus(
            hasPassword = it[Keys.WRAPPED_KEY] != null,
            lastBackupAt = it[Keys.LAST_BACKUP_AT] ?: 0L,
            lastError = it[Keys.LAST_ERROR]
        )
    }

    suspend fun setPassword(password: String) = withContext(Dispatchers.Default) {
        require(password.length >= MIN_PASSWORD) { "Use at least $MIN_PASSWORD characters." }
        val key = BackupKey.create(password)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrappingKey()) }
        val wrapped = cipher.doFinal(key.bytes)
        store.edit {
            it[Keys.WRAPPED_KEY] = encode(wrapped)
            it[Keys.WRAP_IV] = encode(cipher.iv)
            it[Keys.SALT] = encode(key.salt)
            it[Keys.ITERATIONS] = key.iterations
        }
    }

    private suspend fun savedKey(): BackupKey? = withContext(Dispatchers.Default) {
        val prefs = store.data.first()
        val wrapped = prefs[Keys.WRAPPED_KEY] ?: return@withContext null
        val key = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(128, decode(prefs[Keys.WRAP_IV]!!)))
                doFinal(decode(wrapped))
            }
        } catch (e: GeneralSecurityException) {
            throw IOException("This phone can no longer read the saved backup password. Set the backup password again.", e)
        }
        BackupKey(key, decode(prefs[Keys.SALT]!!), prefs[Keys.ITERATIONS]!!)
    }

    suspend fun connectDrive() = drive.checkConnection(licence().backupEmail)

    suspend fun listDriveBackups(): List<DriveBackup> = licence().let { drive.list(it.backupEmail, it.shopId) }

    suspend fun deleteDriveBackup(backup: DriveBackup) = drive.delete(licence().backupEmail, backup)

    suspend fun backUpToDrive() = backupLock.withLock {
        try {
            val licence = licence()
            // Checked first so that nothing is prepared when Drive is not connected
            drive.checkConnection(licence.backupEmail)
            val createdAt = System.currentTimeMillis()
            withBackupFile(licence, createdAt) { file ->
                drive.upload(licence.backupEmail, file, fileName(licence.shopId, createdAt), licence.shopId, createdAt)
            }
            store.edit {
                it[Keys.LAST_BACKUP_AT] = createdAt
                it.remove(Keys.LAST_ERROR)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            store.edit { it[Keys.LAST_ERROR] = Http.describe(e, "The backup did not finish.") }
            throw e
        }
        // Lets the supplier see that backups work. The backup itself has already succeeded.
        licences.refresh(store.data.first()[Keys.LAST_BACKUP_AT] ?: 0L)
    }

    suspend fun isWeeklyBackupDue(now: Long = System.currentTimeMillis()): Boolean =
        status.first().let { it.hasPassword && BackupSchedule.isDue(it.lastBackupAt, now) }

    suspend fun saveToFile(target: Uri) = backupLock.withLock {
        withBackupFile(licence(), System.currentTimeMillis()) { file ->
            withContext(Dispatchers.IO) {
                val out = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("Could not save to that location.")
                out.use { stream -> file.inputStream().use { it.copyTo(stream) } }
            }
        }
    }

    suspend fun suggestedFileName(): String = fileName(licence().shopId, System.currentTimeMillis())

    /** Copies a backup into the app's private storage, ready for [readBills] or [restore]. */
    suspend fun fetch(backup: DriveBackup): File = importFile { drive.download(licence().backupEmail, backup.id, it) }

    suspend fun fetch(source: Uri): File = importFile { target ->
        withContext(Dispatchers.IO) {
            val input = context.contentResolver.openInputStream(source) ?: throw IOException("Could not open that file.")
            input.use { stream -> target.outputStream().use { stream.copyTo(it) } }
        }
    }

    private suspend fun importFile(copy: suspend (File) -> Unit): File {
        val file = workFile("import.${BackupFile.EXTENSION}")
        copy(file)
        checkBelongsToShop(withContext(Dispatchers.IO) { BackupFile.readHeader(file) }, licence().shopId)
        return file
    }

    suspend fun readBills(file: File, password: String?): ArchivedBills = withDecrypted(file, password) { header, database ->
        ArchivedBills(header.createdAt, DatabaseSnapshots.readBills(context, database))
    }

    /** The app must restart afterwards for the restored records to be used. */
    suspend fun restore(file: File, password: String?) = withDecrypted(file, password) { _, database ->
        DatabaseSnapshots.stageRestore(context, PosDatabase.getInstance(context), database)
    }

    fun canUndoRestore(): Boolean = DatabaseSnapshots.canUndoRestore(context)

    suspend fun undoRestore() = withContext(Dispatchers.IO) {
        DatabaseSnapshots.stageUndo(context, PosDatabase.getInstance(context))
    }

    private suspend fun <T> withDecrypted(file: File, password: String?, block: suspend (BackupHeader, File) -> T): T =
        withContext(Dispatchers.IO) {
            val header = BackupFile.readHeader(file)
            checkBelongsToShop(header, licence().shopId)
            if (header.databaseVersion > PosDatabase.VERSION) {
                throw IOException("This backup was made by a newer version of the app. Update the app first.")
            }
            val key = if (password != null) {
                BackupKey.derive(password, header.salt, header.iterations)
            } else {
                savedKey()?.takeIf { it.salt.contentEquals(header.salt) } ?: throw BackupPasswordRequired()
            }
            val database = workFile("decrypted.db")
            try {
                BackupFile.decrypt(file, database, key)
                block(header, database)
            } finally {
                database.delete()
            }
        }

    private suspend fun withBackupFile(licence: Licence, createdAt: Long, use: suspend (File) -> Unit) {
        val key = savedKey() ?: throw IOException("Set a backup password first.")
        val snapshot = workFile("snapshot.db")
        val encrypted = workFile("backup.${BackupFile.EXTENSION}")
        try {
            withContext(Dispatchers.IO) {
                DatabaseSnapshots.create(context, PosDatabase.getInstance(context), snapshot)
                encrypted.outputStream().buffered().use {
                    BackupFile.encrypt(snapshot, it, key, licence.shopId, licence.shopName, createdAt, PosDatabase.VERSION)
                }
            }
            use(encrypted)
        } finally {
            snapshot.delete()
            encrypted.delete()
        }
    }

    private suspend fun licence(): Licence =
        licences.currentState().currentLicence ?: throw IOException("Activate this phone first.")

    private fun workFile(name: String): File = File(context.cacheDir, "backup").apply { mkdirs() }.resolve(name)

    private fun wrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

    companion object {
        const val MIN_PASSWORD = 8
        private const val KEY_ALIAS = "swifttill_backup"

        @Volatile
        private var instance: BackupRepository? = null

        fun get(context: Context): BackupRepository = instance ?: synchronized(this) {
            instance ?: BackupRepository(context.applicationContext).also { instance = it }
        }

        internal fun checkBelongsToShop(header: BackupHeader, shopId: String) {
            if (header.shopId != shopId) throw IOException("This backup belongs to a different shop and cannot be opened here.")
        }

        private fun fileName(shopId: String, time: Long): String =
            "SwiftTill_${shopId}_${SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date(time))}.${BackupFile.EXTENSION}"

        private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
        private fun decode(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)
    }
}
