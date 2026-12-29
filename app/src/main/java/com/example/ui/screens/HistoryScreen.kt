package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.preferences.BusinessSettings
import com.example.data.repository.PosRepository
import com.example.export.ReportDataBuilder
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ReceiptModalDialog
import com.example.ui.components.ReportExportChip
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.util.Formatters
import java.util.Calendar
import java.util.TimeZone

private enum class HistoryDateFilter { ALL, TODAY, SPECIFIC_DATE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    allBills: List<BillWithItems>,
    settings: BusinessSettings,
    todayStartMs: Long,
    onPrintReceipt: (BillWithItems) -> Unit,
    onVoidBill: ((Long) -> Unit)?
) {
    var query by remember { mutableStateOf("") }
    var dateFilter by remember { mutableStateOf(HistoryDateFilter.ALL) }
    var selectedDateStartMs by remember { mutableStateOf<Long?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var selectedBill by remember { mutableStateOf<BillWithItems?>(null) }

    val filteredBills = remember(allBills, query, dateFilter, selectedDateStartMs, todayStartMs) {
        val (todayStart, todayEnd) = PosRepository.todayBounds(todayStartMs)
        allBills.filter { entry ->
            val bill = entry.bill
            val q = query.trim()
            val matchesQuery = q.isBlank() ||
                bill.billNumber.contains(q, ignoreCase = true) ||
                Formatters.shortDate(bill.timestamp).contains(q, ignoreCase = true)

            val matchesDate = when (dateFilter) {
                HistoryDateFilter.ALL -> true
                HistoryDateFilter.TODAY -> bill.timestamp in todayStart..todayEnd
                HistoryDateFilter.SPECIFIC_DATE -> {
                    val start = selectedDateStartMs
                    if (start == null) true
                    else bill.timestamp in start..(start + 86_399_999L)
                }
            }
            matchesQuery && matchesDate
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search by Bill # or date (e.g. 14 Dec)...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("history_search_input")
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = dateFilter == HistoryDateFilter.ALL,
                    onClick = { dateFilter = HistoryDateFilter.ALL },
                    label = { Text("All Bills (${allBills.size})") }
                )
            }
            item {
                FilterChip(
                    selected = dateFilter == HistoryDateFilter.TODAY,
                    onClick = { dateFilter = HistoryDateFilter.TODAY },
                    label = { Text("Today") }
                )
            }
            item {
                FilterChip(
                    selected = dateFilter == HistoryDateFilter.SPECIFIC_DATE,
                    onClick = { showDatePicker = true },
                    leadingIcon = { Icon(Icons.Default.CalendarToday, contentDescription = null) },
                    label = {
                        Text(
                            if (dateFilter == HistoryDateFilter.SPECIFIC_DATE && selectedDateStartMs != null) {
                                Formatters.shortDate(selectedDateStartMs!!)
                            } else {
                                "Pick Date"
                            }
                        )
                    }
                )
            }
            item {
                ReportExportChip(
                    reportProvider = {
                        val (todayStart, todayEnd) = PosRepository.todayBounds(todayStartMs)
                        val (startMs, endMs, label) = when (dateFilter) {
                            HistoryDateFilter.ALL -> Triple(null, null, "All Transactions")
                            HistoryDateFilter.TODAY -> Triple(todayStart, todayEnd, "Today's Transactions")
                            HistoryDateFilter.SPECIFIC_DATE -> {
                                val s = selectedDateStartMs
                                if (s != null) Triple(s, s + 86_399_999L, "Transactions on ${Formatters.shortDate(s)}")
                                else Triple(null, null, "Filtered Transactions")
                            }
                        }
                        val fullLabel = if (query.isNotBlank()) "$label • Search: \"${query.trim()}\"" else label
                        ReportDataBuilder.buildTransactionsReport(
                            bills = filteredBills,
                            filterLabel = fullLabel,
                            startMs = startMs,
                            endMs = endMs,
                            settings = settings
                        )
                    },
                    settings = settings,
                    label = "Export",
                    testTag = "history_export_report_chip"
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (filteredBills.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Default.ReceiptLong,
                title = "No bills found",
                message = if (allBills.isEmpty()) {
                    "Completed bills from your POS counter will appear here."
                } else {
                    "No invoices match your search or date filter."
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredBills, key = { it.bill.id }) { entry ->
                    val bill = entry.bill
                    val isVoided = bill.status == BillStatus.VOIDED
                    Surface(
                        onClick = { selectedBill = entry },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (isVoided) StatusDanger.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("history_bill_${bill.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = bill.billNumber,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (isVoided) StatusDanger.copy(alpha = 0.14f)
                                        else StatusSuccess.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = if (isVoided) "VOIDED" else bill.paymentMethod,
                                            color = if (isVoided) StatusDanger else StatusSuccess,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "${Formatters.dateTime(bill.timestamp)} • ${entry.items.sumOf { it.quantity }} item(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = Formatters.money(bill.netTotal, settings.currencySymbol),
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = if (isVoided) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }

    selectedBill?.let { entry ->
        val latest = allBills.find { it.bill.id == entry.bill.id } ?: entry
        ReceiptModalDialog(
            billWithItems = latest,
            settings = settings,
            allowVoid = onVoidBill != null,
            onPrintThermal = { onPrintReceipt(latest) },
            onVoidBill = {
                onVoidBill?.invoke(latest.bill.id)
                selectedBill = null
            },
            onDismiss = { selectedBill = null }
        )
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { utcMillis ->
                            selectedDateStartMs = utcDateMillisToLocalDayStart(utcMillis)
                            dateFilter = HistoryDateFilter.SPECIFIC_DATE
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

private fun utcDateMillisToLocalDayStart(utcMillis: Long): Long {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = utcMillis
    }
    val localCal = Calendar.getInstance().apply {
        set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
        set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return localCal.timeInMillis
}
