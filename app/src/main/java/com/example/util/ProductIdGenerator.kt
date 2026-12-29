package com.example.util

import java.util.Locale

object ProductIdGenerator {

    private val NON_ALNUM = Regex("[^A-Za-z0-9]+")
    private val DIGITS_ONLY = Regex("^[0-9]+$")

    /**
     * Generates a 2–5 character uppercase prefix suggestion from a category name.
     * Examples: "Stationery" -> "STN", "Electronics" -> "ELE", "Food & Drinks" -> "FOOD"
     */
    fun suggestCategoryPrefix(categoryName: String, existingPrefixes: Set<String> = emptySet()): String {
        val cleanWords = categoryName
            .trim()
            .split(NON_ALNUM)
            .filter { it.isNotBlank() && !DIGITS_ONLY.matches(it) }

        val rawBase = when {
            cleanWords.isEmpty() -> "CAT"
            cleanWords.size == 1 -> {
                val word = cleanWords[0].uppercase(Locale.US)
                // Prefer consonant-friendly 3-char abbreviation for longer single words if common,
                // otherwise take first 3-4 chars.
                when {
                    word.startsWith("STAT") -> "STN"
                    word.length >= 3 -> word.take(3)
                    else -> word
                }
            }
            cleanWords.size == 2 -> {
                val w1 = cleanWords[0].uppercase(Locale.US)
                val w2 = cleanWords[1].uppercase(Locale.US)
                (w1.take(2) + w2.take(2)).take(4)
            }
            else -> {
                cleanWords.take(4).joinToString("") { it.first().uppercaseChar().toString() }
            }
        }.filter { it.isLetterOrDigit() }.ifBlank { "CAT" }

        val upperExisting = existingPrefixes.map { it.trim().uppercase(Locale.US) }.toSet()
        if (rawBase !in upperExisting) return rawBase

        val stem = rawBase.take(3)
        var counter = 2
        while ("$stem$counter" in upperExisting) {
            counter++
        }
        return "$stem$counter"
    }

    /**
     * Generates a short uppercase product code from the product name:
     * - 1 word: first 4 chars (e.g., "Mouse" -> "MOUS", "Keyboard" -> "KEYB")
     * - 2 words: first 2 chars of each (e.g., "Blue Pen" -> "BLPE")
     * - 3 words: first 2 chars of word 1 + first 1 of word 2 + first 1 of word 3
     *   (e.g., "Atlas Blue Pen" -> "ATBP")
     * - 4+ words: first char of first 4 words (e.g., "Ceylon Black Tea Box" -> "CBTB")
     */
    fun generateProductShortCode(productName: String): String {
        val allTokens = productName
            .trim()
            .split(NON_ALNUM)
            .filter { it.isNotBlank() }

        val letterWords = allTokens.filter { token -> token.any { it.isLetter() } && !isUnitToken(token) }
        val words = (if (letterWords.isNotEmpty()) letterWords else allTokens)
            .map { it.uppercase(Locale.US) }

        val code = when {
            words.isEmpty() -> "ITEM"
            words.size == 1 -> words[0].take(4)
            words.size == 2 -> words[0].take(2) + words[1].take(2)
            words.size == 3 -> words[0].take(2) + words[1].take(1) + words[2].take(1)
            else -> words.take(4).joinToString("") { it.take(1) }
        }
        return code.filter { it.isLetterOrDigit() }.ifBlank { "ITEM" }.take(4)
    }

    /**
     * Builds the next unique Product ID in the format:
     * CATEGORY_PREFIX-PRODUCT_SHORT_CODE-SEQUENCE (zero-padded to at least 3 digits).
     */
    fun generateNextProductId(
        categoryPrefix: String,
        productName: String,
        existingProductIds: Collection<String>
    ): String {
        val cleanPrefix = normalizePrefix(categoryPrefix)
        val shortCode = generateProductShortCode(productName)
        val head = "$cleanPrefix-$shortCode-"
        val regex = Regex("^${Regex.escape(head)}(\\d+)$", RegexOption.IGNORE_CASE)

        var maxSeq = 0
        for (existing in existingProductIds) {
            val match = regex.matchEntire(existing.trim()) ?: continue
            val seq = match.groupValues[1].toIntOrNull() ?: continue
            if (seq > maxSeq) maxSeq = seq
        }
        val nextSeq = maxSeq + 1
        return "$head${nextSeq.toString().padStart(3, '0')}"
    }

    fun normalizePrefix(prefix: String): String {
        return prefix.trim()
            .uppercase(Locale.US)
            .replace(Regex("[^A-Z0-9]"), "")
            .ifBlank { "GEN" }
            .take(6)
    }

    fun normalizeBarcode(barcode: String?): String? {
        val trimmed = barcode?.trim().orEmpty()
        return trimmed.ifBlank { null }
    }

    private fun isUnitToken(token: String): Boolean {
        return Regex("^\\d+(g|kg|ml|l|mg|pcs|pc|pack|oz|lb|cm|mm|m)$", RegexOption.IGNORE_CASE)
            .matches(token)
    }
}
