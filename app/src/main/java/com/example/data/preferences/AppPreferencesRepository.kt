package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.posDataStore: DataStore<Preferences> by preferencesDataStore(name = "swifttill_prefs")

data class BusinessSettings(
    val shopName: String = "My Retail Store",
    val address: String = "",
    val phone: String = "",
    val currencySymbol: String = "Rs.",
    val receiptFooter: String = "Thank you, come again!",
    val printerName: String = "",
    val printerAddress: String = "",
    val printerWidthMm: Int = 58
)

data class AuthState(
    val isLoading: Boolean = true,
    val hasAccount: Boolean = false,
    val isLoggedIn: Boolean = false,
    val username: String = ""
)

class AppPreferencesRepository(private val context: Context) {

    private object Keys {
        val OWNER_USERNAME = stringPreferencesKey("owner_username")
        val PASSWORD_SALT = stringPreferencesKey("password_salt")
        val PASSWORD_HASH = stringPreferencesKey("password_hash")
        val IS_LOGGED_IN = booleanPreferencesKey("is_logged_in")

        val SHOP_NAME = stringPreferencesKey("shop_name")
        val SHOP_ADDRESS = stringPreferencesKey("shop_address")
        val SHOP_PHONE = stringPreferencesKey("shop_phone")
        val CURRENCY_SYMBOL = stringPreferencesKey("currency_symbol")
        val RECEIPT_FOOTER = stringPreferencesKey("receipt_footer")
        val PRINTER_NAME = stringPreferencesKey("printer_name")
        val PRINTER_ADDRESS = stringPreferencesKey("printer_address")
        val PRINTER_WIDTH_MM = intPreferencesKey("printer_width_mm")
    }

    val authStateFlow: Flow<AuthState> = context.posDataStore.data.map { prefs ->
        val username = prefs[Keys.OWNER_USERNAME].orEmpty()
        val hash = prefs[Keys.PASSWORD_HASH].orEmpty()
        val hasAccount = username.isNotBlank() && hash.isNotBlank()
        val isLoggedIn = hasAccount && (prefs[Keys.IS_LOGGED_IN] ?: false)
        AuthState(
            isLoading = false,
            hasAccount = hasAccount,
            isLoggedIn = isLoggedIn,
            username = username
        )
    }

    val businessSettingsFlow: Flow<BusinessSettings> = context.posDataStore.data.map { prefs ->
        BusinessSettings(
            shopName = prefs[Keys.SHOP_NAME] ?: "My Retail Store",
            address = prefs[Keys.SHOP_ADDRESS] ?: "",
            phone = prefs[Keys.SHOP_PHONE] ?: "",
            currencySymbol = prefs[Keys.CURRENCY_SYMBOL] ?: "Rs.",
            receiptFooter = prefs[Keys.RECEIPT_FOOTER] ?: "Thank you, come again!",
            printerName = prefs[Keys.PRINTER_NAME] ?: "",
            printerAddress = prefs[Keys.PRINTER_ADDRESS] ?: "",
            printerWidthMm = prefs[Keys.PRINTER_WIDTH_MM] ?: 58
        )
    }

    suspend fun createOwnerAccount(username: String, password: String, shopName: String): Result<Unit> {
        val cleanUser = username.trim()
        if (cleanUser.length < 3) {
            return Result.failure(IllegalArgumentException("Username must be at least 3 characters."))
        }
        if (password.length < 4) {
            return Result.failure(IllegalArgumentException("Password must be at least 4 characters."))
        }
        val hashed = withContext(Dispatchers.Default) { PasswordHasher.hashPassword(password) }
        context.posDataStore.edit { prefs ->
            prefs[Keys.OWNER_USERNAME] = cleanUser
            prefs[Keys.PASSWORD_SALT] = hashed.saltBase64
            prefs[Keys.PASSWORD_HASH] = hashed.hashBase64
            prefs[Keys.IS_LOGGED_IN] = true
            if (shopName.isNotBlank()) {
                prefs[Keys.SHOP_NAME] = shopName.trim()
            }
        }
        return Result.success(Unit)
    }

    suspend fun login(username: String, password: String): Result<Unit> {
        val prefs = context.posDataStore.data.first()
        val storedUser = prefs[Keys.OWNER_USERNAME].orEmpty()
        val salt = prefs[Keys.PASSWORD_SALT].orEmpty()
        val hash = prefs[Keys.PASSWORD_HASH].orEmpty()
        if (storedUser.isBlank() || hash.isBlank()) {
            return Result.failure(IllegalStateException("No account configured yet."))
        }
        val userMatches = storedUser.equals(username.trim(), ignoreCase = true)
        val passMatches = withContext(Dispatchers.Default) {
            PasswordHasher.verifyPassword(password, salt, hash)
        }
        return if (userMatches && passMatches) {
            context.posDataStore.edit { it[Keys.IS_LOGGED_IN] = true }
            Result.success(Unit)
        } else {
            Result.failure(IllegalArgumentException("Invalid username or password."))
        }
    }

    suspend fun logout() {
        context.posDataStore.edit { it[Keys.IS_LOGGED_IN] = false }
    }

    suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> {
        if (newPassword.length < 4) {
            return Result.failure(IllegalArgumentException("New password must be at least 4 characters."))
        }
        val prefs = context.posDataStore.data.first()
        val salt = prefs[Keys.PASSWORD_SALT].orEmpty()
        val hash = prefs[Keys.PASSWORD_HASH].orEmpty()
        val currentMatches = withContext(Dispatchers.Default) {
            PasswordHasher.verifyPassword(currentPassword, salt, hash)
        }
        if (!currentMatches) {
            return Result.failure(IllegalArgumentException("Current password is incorrect."))
        }
        val newHashed = withContext(Dispatchers.Default) { PasswordHasher.hashPassword(newPassword) }
        context.posDataStore.edit {
            it[Keys.PASSWORD_SALT] = newHashed.saltBase64
            it[Keys.PASSWORD_HASH] = newHashed.hashBase64
        }
        return Result.success(Unit)
    }

    suspend fun updateBusinessSettings(settings: BusinessSettings) {
        context.posDataStore.edit { prefs ->
            prefs[Keys.SHOP_NAME] = settings.shopName.trim().ifBlank { "My Retail Store" }
            prefs[Keys.SHOP_ADDRESS] = settings.address.trim()
            prefs[Keys.SHOP_PHONE] = settings.phone.trim()
            prefs[Keys.CURRENCY_SYMBOL] = settings.currencySymbol.trim().ifBlank { "Rs." }
            prefs[Keys.RECEIPT_FOOTER] = settings.receiptFooter.trim().ifBlank { "Thank you, come again!" }
            prefs[Keys.PRINTER_NAME] = settings.printerName.trim()
            prefs[Keys.PRINTER_ADDRESS] = settings.printerAddress.trim()
            prefs[Keys.PRINTER_WIDTH_MM] = if (settings.printerWidthMm == 80) 80 else 58
        }
    }

    suspend fun savePrinterSelection(name: String, address: String, widthMm: Int) {
        context.posDataStore.edit { prefs ->
            prefs[Keys.PRINTER_NAME] = name
            prefs[Keys.PRINTER_ADDRESS] = address
            prefs[Keys.PRINTER_WIDTH_MM] = if (widthMm == 80) 80 else 58
        }
    }
}
