package com.example.util

import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val moneyFormat = DecimalFormat("#,##0.00")
    private val dateTimeFormat = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
    private val shortDateFormat = SimpleDateFormat("dd MMM yyyy", Locale.US)
    private val fileTimestampFormat = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)

    fun money(amount: Double, currency: String): String {
        val cleanCurrency = currency.trim().ifBlank { "Rs." }
        return "$cleanCurrency ${moneyFormat.format(amount)}"
    }

    fun decimal(amount: Double): String = moneyFormat.format(amount)

    fun dateTime(timestampMs: Long): String = dateTimeFormat.format(Date(timestampMs))

    fun shortDate(timestampMs: Long): String = shortDateFormat.format(Date(timestampMs))

    fun fileStamp(timestampMs: Long = System.currentTimeMillis()): String =
        fileTimestampFormat.format(Date(timestampMs))

    fun csvCell(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
