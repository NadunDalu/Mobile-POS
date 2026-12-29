package com.example.backup

import com.example.data.preferences.PasswordHasher
import org.json.JSONObject
import android.util.Base64
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class BackupPasswordException : IOException("The backup password is incorrect, or the file is damaged.")

/** Key made from the shop's backup password. [salt] is stored in every backup made with it. */
class BackupKey(val bytes: ByteArray, val salt: ByteArray, val iterations: Int) {
    companion object {
        private const val ITERATIONS = 300_000
        private const val MAX_ITERATIONS = 2_000_000

        fun create(password: String): BackupKey =
            derive(password, ByteArray(16).also { SecureRandom().nextBytes(it) }, ITERATIONS)

        fun derive(password: String, salt: ByteArray, iterations: Int): BackupKey {
            if (iterations !in 1..MAX_ITERATIONS) throw IOException("This backup file is damaged.")
            return BackupKey(PasswordHasher.pbkdf2(password.toCharArray(), salt, iterations), salt, iterations)
        }
    }
}

data class BackupHeader(
    val shopId: String,
    val shopName: String,
    val createdAt: Long,
    val databaseVersion: Int,
    val salt: ByteArray,
    val iterations: Int,
    val fileSalt: ByteArray
)

/**
 * Encrypted backup file. The header is readable, so the app can tell whose backup it is, but any
 * change to it is detected. Content is AES-256-GCM in 1 MB parts, so nothing is used unchecked and
 * large databases do not have to fit in memory. Each part's nonce holds its position and whether it
 * is the last, so parts cannot be reordered or cut off.
 */
object BackupFile {
    const val EXTENSION = "stbackup"
    private val MAGIC = "SWIFTTILLBACKUP1".toByteArray(Charsets.US_ASCII)
    private const val PART_SIZE = 1024 * 1024
    private const val TAG_SIZE = 16
    private const val MAX_HEADER = 8 * 1024

    fun encrypt(source: File, output: OutputStream, key: BackupKey, shopId: String, shopName: String, createdAt: Long, databaseVersion: Int) {
        val fileSalt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val header = JSONObject()
            .put("shopId", shopId)
            .put("shopName", shopName)
            .put("createdAt", createdAt)
            .put("databaseVersion", databaseVersion)
            .put("salt", encode(key.salt))
            .put("iterations", key.iterations)
            .put("fileSalt", encode(fileSalt))
            .toString().toByteArray()
        val out = DataOutputStream(output)
        out.write(MAGIC)
        out.writeInt(header.size)
        out.write(header)

        val fileKey = fileKey(key, fileSalt)
        source.inputStream().use { input ->
            var part = input.readPart()
            var index = 0
            do {
                val next = if (part.size == PART_SIZE) input.readPart() else ByteArray(0)
                val last = next.isEmpty()
                val sealed = cipher(Cipher.ENCRYPT_MODE, fileKey, index, last, header).doFinal(part)
                out.writeBoolean(last)
                out.writeInt(sealed.size)
                out.write(sealed)
                part = next
                index++
            } while (!last)
        }
        out.flush()
    }

    fun readHeader(file: File): BackupHeader = file.inputStream().buffered().use { parse(readRawHeader(DataInputStream(it))) }

    fun decrypt(file: File, target: File, key: BackupKey) {
        try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val rawHeader = readRawHeader(input)
                val fileKey = fileKey(key, parse(rawHeader).fileSalt)
                target.outputStream().use { out ->
                    var index = 0
                    do {
                        val last = input.readBoolean()
                        val size = input.readInt()
                        if (size !in TAG_SIZE..PART_SIZE + TAG_SIZE) throw BackupPasswordException()
                        val sealed = ByteArray(size).also(input::readFully)
                        out.write(cipher(Cipher.DECRYPT_MODE, fileKey, index, last, rawHeader).doFinal(sealed))
                        index++
                    } while (!last)
                }
                if (input.read() != -1) throw BackupPasswordException()
            }
        } catch (e: Exception) {
            target.delete()
            throw if (e is GeneralSecurityException || e is EOFException) BackupPasswordException() else e
        }
    }

    private fun readRawHeader(input: DataInputStream): ByteArray {
        try {
            val magic = ByteArray(MAGIC.size).also(input::readFully)
            val size = if (magic.contentEquals(MAGIC)) input.readInt() else -1
            if (size in 1..MAX_HEADER) return ByteArray(size).also(input::readFully)
        } catch (_: EOFException) {
            // Reported below
        }
        throw IOException("This is not a SwiftTill backup file.")
    }

    private fun parse(raw: ByteArray): BackupHeader = try {
        val json = JSONObject(raw.toString(Charsets.UTF_8))
        BackupHeader(
            shopId = json.getString("shopId"),
            shopName = json.getString("shopName"),
            createdAt = json.getLong("createdAt"),
            databaseVersion = json.getInt("databaseVersion"),
            salt = decode(json.getString("salt")),
            iterations = json.getInt("iterations"),
            fileSalt = decode(json.getString("fileSalt"))
        )
    } catch (e: Exception) {
        throw IOException("This backup file is damaged.", e)
    }

    /** A separate key per file means nonces never repeat under one key. */
    private fun fileKey(key: BackupKey, fileSalt: ByteArray): SecretKeySpec {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key.bytes, "HmacSHA256")) }
        return SecretKeySpec(mac.doFinal(fileSalt), "AES")
    }

    private fun cipher(mode: Int, key: SecretKeySpec, index: Int, last: Boolean, header: ByteArray): Cipher {
        val nonce = ByteBuffer.allocate(12).putInt(index).put(if (last) 1 else 0).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_SIZE * 8, nonce))
            updateAAD(header)
        }
    }

    private fun InputStream.readPart(): ByteArray {
        val buffer = ByteArray(PART_SIZE)
        var filled = 0
        while (filled < buffer.size) {
            val count = read(buffer, filled, buffer.size - filled)
            if (count < 0) break
            filled += count
        }
        return if (filled == buffer.size) buffer else buffer.copyOf(filled)
    }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String): ByteArray = Base64.decode(text, Base64.NO_WRAP)
}
