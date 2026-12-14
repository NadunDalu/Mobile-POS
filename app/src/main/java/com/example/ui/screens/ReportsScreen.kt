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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.local.PaymentMethod
import com.example.data.preferences.BusinessSettings
import com.example.data.repository.PosRepository
import com.example.export.ReceiptAndReportExporter
import com.example.export.ReportSummaryData
import com.example.export.TopSellingItemRow
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MetricCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.util.Formatters
import java.util.Calendar
import java.util.TimeZone

private enum class ReportPeriod { DAILY, MONTHLY, CUSTOM }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    allBills: List<BillWithItems>,
    settings: BusinessSettings
) {
    val context = LocalContext.current
    var period by remember { mutableStateOf(ReportPeriod.DAILY) }
    var customStartMs by remember { mutableStateOf(PosRepository.todayBounds().first) }
    var customEndMs by remember { mutableStateOf(PosRepository.todayBounds().second) }
    var showRangePicker by remember { mutableStateOf(false) }

    val (startMs, endMs, periodLabel) = remember(period, customStartMs, customEndMs) {
        when (period) {
            ReportPeriod.DAILY -> {
                val (s, e) = PosRepository.todayBounds()
                Triple(s, e, "Daily Report (Today)")
            }
            ReportPeriod.MONTHLY -> {
                val (s, e) = PosRepository.monthBounds()
                Triple(s, e, "Monthly Report (This Month)")
            }
            ReportPeriod.CUSTOM -> {
                Triple(customStartMs, customEndMs, "Custom Range Report")
            }
        }
    }

    val billsInPeriod = remember(allBills, startMs, endMs) {
        allBills.filter { it.bill.timestamp in startMs..endMs }
    }

    val reportSummary = remember(billsInPeriod, periodLabel, startMs, endMs) {
        val completed = billsInPeriod.filter { it.bill.status == BillStatus.COMPLETED }
        val totalRev = completed.sumOf { it.bill.netTotal }
        val totalCost = completed.sumOf { it.bill.totalCost }
        val cashRev = completed.filter { it.bill.paymentMethod == PaymentMethod.CASH }.sumOf { it.bill.netTotal }
        val cardRev = completed.filter { it.bill.paymentMethod == PaymentMethod.CARD }.sumOf { it.bill.netTotal }

        val itemMap = linkedMapOf<String, TopSellingItemRow>()
        for (entry in completed) {
            for (item in entry.items) {
                val key = "${item.productId}_${item.productName}"
                val prev = itemMap[key]
                itemMap[key] = if (prev == null) {
                    TopSellingItemRow(
                        productName = item.productName,
                        sku = item.sku,
                        qtySold = item.quantity,
                        revenue = item.lineTotal
                    )
                } else {
                    prev.copy(
                        qtySold = prev.qtySold + item.quantity,
                        revenue = prev.revenue + item.lineTotal
                    )
                }
            }
        }
        val topItems = itemMap.values.sortedWith(
            compareByDescending<TopSellingItemRow> { it.qtySold }.thenByDescending { it.revenue }
        )

        ReportSummaryData(
            periodLabel = periodLabel,
            startMs = startMs,
            endMs = endMs,
            totalRevenue = totalRev,
            totalCost = totalCost,
            netProfit = totalRev - totalCost,
            totalBills = completed.size,
            cashRevenue = cashRev,
            cardRevenue = cardRev,
            topItems = topItems
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = period == ReportPeriod.DAILY,
                    onClick = { period = ReportPeriod.DAILY },
                    label = { Text("Daily") },
                    modifier = Modifier.testTag("report_filter_daily")
                )
                FilterChip(
                    selected = period == ReportPeriod.MONTHLY,
                    onClick = { period = ReportPeriod.MONTHLY },
                    label = { Text("Monthly") },
                    modifier = Modifier.testTag("report_filter_monthly")
                )
                FilterChip(
                    selected = period == ReportPeriod.CUSTOM,
                    onClick = { showRangePicker = true },
                    leadingIcon = { Icon(Icons.Default.DateRange, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Custom") },
                    modifier = Modifier.testTag("report_filter_custom")
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "$periodLabel • ${Formatters.shortDate(startMs)} – ${Formatters.shortDate(endMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Key Profit & Revenue Metrics
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    title = "Total Revenue",
                    value = Formatters.money(reportSummary.totalRevenue, settings.currencySymbol),
                    subtitle = "${reportSummary.totalBills} bills",
                    icon = Icons.Default.AttachMoney,
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("report_total_revenue")
                )
                MetricCard(
                    title = "Total Cost",
                    value = Formatters.money(reportSummary.totalCost, settings.currencySymbol),
                    subtitle = "Cost of goods",
                    icon = Icons.Default.ShoppingBag,
                    accentColor = StatusWarning,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("report_total_cost")
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val marginPct = if (reportSummary.totalRevenue > 0.0) {
                    (reportSummary.netProfit / reportSummary.totalRevenue) * 100.0
                } else 0.0
                MetricCard(
                    title = "Net Profit",
                    value = Formatters.money(reportSummary.netProfit, settings.currencySymbol),
                    subtitle = String.format(java.util.Locale.US, "%.1f%% margin", marginPct),
                    icon = Icons.Default.TrendingUp,
                    accentColor = StatusSuccess,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("report_net_profit")
                )
                MetricCard(
                    title = "Bills Count",
                    value = reportSummary.totalBills.toString(),
                    subtitle = "Completed",
                    icon = Icons.Default.ReceiptLong,
                    accentColor = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("report_bills_count")
                )
            }
        }

        // Payment Split
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Cash Sales", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            Formatters.money(reportSummary.cashRevenue, settings.currencySymbol),
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Card Sales", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            Formatters.money(reportSummary.cardRevenue, settings.currencySymbol),
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Export Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        ReceiptAndReportExporter.exportSalesReportPdf(context, reportSummary, settings)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_report_pdf_button")
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export PDF")
                }
                OutlinedButton(
                    onClick = {
                        ReceiptAndReportExporter.exportSalesReportCsv(context, reportSummary, billsInPeriod, settings)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_report_csv_button")
                ) {
                    Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export CSV")
                }
            }
        }

        // Top-Selling Items
        item {
            Text(
                text = "Top-Selling Items",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (reportSummary.topItems.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Default.Assessment,
                    title = "No completed sales in this period",
                    message = "Complete sales in POS or switch date filters to view top-selling items."
                )
            }
        } else {
            itemsIndexed(reportSummary.topItems.take(20)) { idx, row ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = row.productName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${row.qtySold} unit(s) sold",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = Formatters.money(row.revenue, settings.currencySymbol),
                            style = MaterialTheme.typography.titleSmall,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }

    if (showRangePicker) {
        val rangeState = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { showRangePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val s = rangeState.selectedStartDateMillis
                        val e = rangeState.selectedEndDateMillis ?: s
                        if (s != null && e != null) {
                            customStartMs = utcMillisToLocalBounds(s, startOfDay = true)
                            customEndMs = utcMillisToLocalBounds(e, startOfDay = false)
                            period = ReportPeriod.CUSTOM
                        }
                        showRangePicker = false
                    }
                ) {
                    Text("Apply Range")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRangePicker = false }) { Text("Cancel") }
            }
        ) {
            DateRangePicker(
                state = rangeState,
                modifier = Modifier.height(440.dp)
            )
        }
    }
}

private fun utcMillisToLocalBounds(utcMillis: Long, startOfDay: Boolean): Long {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = utcMillis
    }
    val localCal = Calendar.getInstance().apply {
        set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
        set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
        if (startOfDay) {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        } else {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }
    }
    return localCal.timeInMillis
}
