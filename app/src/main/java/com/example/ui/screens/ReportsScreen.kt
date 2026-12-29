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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.local.PaymentMethod
import com.example.data.local.ProductEntity
import com.example.data.preferences.BusinessSettings
import com.example.data.repository.PosRepository
import com.example.export.ReportDataBuilder
import com.example.export.ReportSummaryData
import com.example.export.TopSellingItemRow
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.MetricCard
import com.example.ui.components.ReportExportButton
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.util.Formatters
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

private enum class ReportPeriod { DAILY, MONTHLY, CUSTOM }

private enum class ReportType(val label: String, val usesDateRange: Boolean, val tag: String) {
    SALES_PROFIT("Sales & Profit", true, "report_tab_sales"),
    PRODUCTS("Products", true, "report_tab_products"),
    TRANSACTIONS("Transactions", true, "report_tab_transactions"),
    INVENTORY("Inventory", false, "report_tab_inventory"),
    LOW_STOCK("Low Stock", false, "report_tab_low_stock")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    allBills: List<BillWithItems>,
    products: List<ProductEntity> = emptyList(),
    settings: BusinessSettings,
    todayStartMs: Long,
    onNotify: (String) -> Unit = {}
) {
    var reportType by remember { mutableStateOf(ReportType.SALES_PROFIT) }
    var period by remember { mutableStateOf(ReportPeriod.DAILY) }
    var customStartMs by remember { mutableStateOf(PosRepository.todayBounds().first) }
    var customEndMs by remember { mutableStateOf(PosRepository.todayBounds().second) }
    var showRangePicker by remember { mutableStateOf(false) }

    val (startMs, endMs, periodLabel) = remember(period, customStartMs, customEndMs, todayStartMs) {
        when (period) {
            ReportPeriod.DAILY -> {
                val (s, e) = PosRepository.todayBounds(todayStartMs)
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

    val completedInPeriod = remember(billsInPeriod) {
        billsInPeriod.filter { it.bill.status == BillStatus.COMPLETED }
    }

    val reportSummary = remember(billsInPeriod, completedInPeriod, periodLabel, startMs, endMs) {
        val totalRev = completedInPeriod.sumOf { it.bill.netTotal }
        val totalCost = completedInPeriod.sumOf { it.bill.totalCost }
        val cashRev = completedInPeriod.filter { it.bill.paymentMethod == PaymentMethod.CASH }.sumOf { it.bill.netTotal }
        val cardRev = completedInPeriod.filter { it.bill.paymentMethod == PaymentMethod.CARD }.sumOf { it.bill.netTotal }

        val itemMap = linkedMapOf<String, TopSellingItemRow>()
        for (entry in completedInPeriod) {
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
            totalBills = completedInPeriod.size,
            cashRevenue = cashRev,
            cardRevenue = cardRev,
            topItems = topItems
        )
    }

    val revenueBreakdown = remember(completedInPeriod) {
        ReportDataBuilder.calculateRevenueBreakdown(completedInPeriod)
    }

    val physicalProducts = remember(products) {
        products.filter { !it.isService }
    }

    val lowStockItems = remember(physicalProducts) {
        physicalProducts
            .filter { it.stockQty <= it.lowStockThreshold }
            .sortedWith(compareBy<ProductEntity> { it.stockQty }.thenBy { it.name.lowercase(Locale.US) })
    }

    val buildActiveReport = {
        when (reportType) {
            ReportType.SALES_PROFIT -> ReportDataBuilder.buildSalesProfitReport(
                billsInPeriod = billsInPeriod,
                periodLabel = periodLabel,
                startMs = startMs,
                endMs = endMs,
                settings = settings
            )
            ReportType.PRODUCTS -> ReportDataBuilder.buildProductSalesReport(
                billsInPeriod = billsInPeriod,
                products = products,
                periodLabel = periodLabel,
                startMs = startMs,
                endMs = endMs,
                settings = settings
            )
            ReportType.TRANSACTIONS -> ReportDataBuilder.buildTransactionsReport(
                bills = billsInPeriod,
                filterLabel = periodLabel,
                startMs = startMs,
                endMs = endMs,
                settings = settings
            )
            ReportType.INVENTORY -> ReportDataBuilder.buildInventoryStockReport(
                products = products,
                filterLabel = "Full Inventory Snapshot",
                lowStockOnly = false,
                settings = settings
            )
            ReportType.LOW_STOCK -> ReportDataBuilder.buildLowStockReport(
                products = products,
                settings = settings
            )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Report Type Selector
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ReportType.entries) { type ->
                    FilterChip(
                        selected = reportType == type,
                        onClick = { reportType = type },
                        leadingIcon = if (type == ReportType.LOW_STOCK && lowStockItems.isNotEmpty()) {
                            {
                                Icon(
                                    Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = StatusWarning
                                )
                            }
                        } else null,
                        label = {
                            Text(
                                if (type == ReportType.LOW_STOCK && lowStockItems.isNotEmpty()) {
                                    "${type.label} (${lowStockItems.size})"
                                } else type.label
                            )
                        },
                        modifier = Modifier.testTag(type.tag)
                    )
                }
            }
        }

        // Period Filter Row (for date-based reports)
        if (reportType.usesDateRange) {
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
        } else {
            item {
                Text(
                    text = "${reportType.label} Snapshot • As of ${Formatters.shortDate(System.currentTimeMillis())}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Unified Professional Export Button (PDF, Excel XLSX, Print & Share)
        item {
            ReportExportButton(
                reportProvider = buildActiveReport,
                settings = settings,
                label = "Export ${reportType.label}",
                modifier = Modifier.fillMaxWidth(),
                onMessage = onNotify
            )
        }

        when (reportType) {
            ReportType.SALES_PROFIT -> {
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
                            subtitle = String.format(Locale.US, "%.1f%% margin", marginPct),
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

                // Revenue Breakdown Card: Products vs Printing vs Photocopy vs Other Services
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("report_revenue_breakdown_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Revenue Breakdown",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            RevenueMixRow(
                                label = "Product Sales",
                                sub = "${revenueBreakdown.productUnits} physical unit(s)",
                                amount = Formatters.money(revenueBreakdown.productSales, settings.currencySymbol)
                            )
                            RevenueMixRow(
                                label = "Printing Revenue",
                                sub = "${revenueBreakdown.printingUnits} print unit(s)",
                                amount = Formatters.money(revenueBreakdown.printingRevenue, settings.currencySymbol)
                            )
                            RevenueMixRow(
                                label = "Photocopy Revenue",
                                sub = "${revenueBreakdown.photocopyUnits} copy(s)",
                                amount = Formatters.money(revenueBreakdown.photocopyRevenue, settings.currencySymbol)
                            )
                            RevenueMixRow(
                                label = "Other Service Revenue",
                                sub = "${revenueBreakdown.otherServiceUnits} job(s)",
                                amount = Formatters.money(revenueBreakdown.otherServiceRevenue, settings.currencySymbol)
                            )
                            if (revenueBreakdown.billLevelDiscounts > 0.005) {
                                RevenueMixRow(
                                    label = "Bill-Level Discounts",
                                    sub = "Cart discounts",
                                    amount = "-${Formatters.money(revenueBreakdown.billLevelDiscounts, settings.currencySymbol)}"
                                )
                            }
                            HorizontalDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Total Revenue",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = Formatters.money(revenueBreakdown.totalRevenue, settings.currencySymbol),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("report_breakdown_total")
                                )
                            }
                        }
                    }
                }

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
                        TopItemRowCard(rank = idx + 1, row = row, currency = settings.currencySymbol)
                    }
                }
            }

            ReportType.PRODUCTS -> {
                val totalUnits = completedInPeriod.sumOf { e -> e.items.sumOf { it.quantity } }
                val totalRev = completedInPeriod.sumOf { e -> e.items.sumOf { it.lineTotal } }
                val totalCost = completedInPeriod.sumOf { e -> e.items.sumOf { it.unitCostPrice * it.quantity } }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricCard(
                            title = "Products Sold",
                            value = reportSummary.topItems.size.toString(),
                            subtitle = "$totalUnits unit(s)",
                            icon = Icons.Default.ShoppingBag,
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Product Profit",
                            value = Formatters.money(totalRev - totalCost, settings.currencySymbol),
                            subtitle = "Rev: ${Formatters.money(totalRev, settings.currencySymbol)}",
                            icon = Icons.Default.TrendingUp,
                            accentColor = StatusSuccess,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (reportSummary.topItems.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Default.ShoppingBag,
                            title = "No product sales in this period",
                            message = "Switch the date range or complete a sale to populate this report."
                        )
                    }
                } else {
                    itemsIndexed(reportSummary.topItems) { idx, row ->
                        TopItemRowCard(rank = idx + 1, row = row, currency = settings.currencySymbol)
                    }
                }
            }

            ReportType.TRANSACTIONS -> {
                val voidedCount = billsInPeriod.count { it.bill.status == BillStatus.VOIDED }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricCard(
                            title = "Completed",
                            value = completedInPeriod.size.toString(),
                            subtitle = "$voidedCount voided",
                            icon = Icons.Default.ReceiptLong,
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Net Revenue",
                            value = Formatters.money(reportSummary.totalRevenue, settings.currencySymbol),
                            subtitle = "${billsInPeriod.size} total record(s)",
                            icon = Icons.Default.AttachMoney,
                            accentColor = StatusSuccess,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (billsInPeriod.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Default.ReceiptLong,
                            title = "No transactions in this period",
                            message = "Select another date filter to view and export invoices."
                        )
                    }
                } else {
                    items(billsInPeriod.sortedByDescending { it.bill.timestamp }, key = { it.bill.id }) { entry ->
                        val b = entry.bill
                        val isVoided = b.status == BillStatus.VOIDED
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isVoided) StatusDanger.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = b.billNumber,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${Formatters.dateTime(b.timestamp)} • ${if (isVoided) "VOIDED" else b.paymentMethod}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isVoided) StatusDanger else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = Formatters.money(b.netTotal, settings.currencySymbol),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isVoided) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }

            ReportType.INVENTORY -> {
                val totalUnits = physicalProducts.sumOf { it.stockQty }
                val totalCostVal = physicalProducts.sumOf { it.costPrice * it.stockQty }
                val totalRetailVal = physicalProducts.sumOf { it.sellingPrice * it.stockQty }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricCard(
                            title = "Total SKUs",
                            value = physicalProducts.size.toString(),
                            subtitle = "$totalUnits units on hand",
                            icon = Icons.Default.Inventory2,
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Cost Value",
                            value = Formatters.money(totalCostVal, settings.currencySymbol),
                            subtitle = "Retail: ${Formatters.money(totalRetailVal, settings.currencySymbol)}",
                            icon = Icons.Default.AttachMoney,
                            accentColor = StatusSuccess,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (physicalProducts.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Default.Inventory2,
                            title = "No physical inventory records",
                            message = "Add physical products in Stock Management to track inventory value."
                        )
                    }
                } else {
                    items(physicalProducts.sortedBy { it.name.lowercase(Locale.US) }, key = { it.id }) { p ->
                        StockReportRowCard(product = p, currency = settings.currencySymbol)
                    }
                }
            }

            ReportType.LOW_STOCK -> {
                val outCount = lowStockItems.count { it.stockQty <= 0 }
                val estReorderCost = lowStockItems.sumOf { p ->
                    val target = if (p.lowStockThreshold > 0) p.lowStockThreshold * 2 else 5
                    val qty = (target - p.stockQty).coerceAtLeast(if (p.lowStockThreshold > 0) p.lowStockThreshold else 5)
                    qty * p.costPrice
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricCard(
                            title = "Low / Out Alerts",
                            value = lowStockItems.size.toString(),
                            subtitle = "$outCount out of stock",
                            icon = Icons.Default.WarningAmber,
                            accentColor = if (lowStockItems.isNotEmpty()) StatusWarning else StatusSuccess,
                            modifier = Modifier.weight(1f)
                        )
                        MetricCard(
                            title = "Est. Reorder Cost",
                            value = Formatters.money(estReorderCost, settings.currencySymbol),
                            subtitle = "To restock 2x min",
                            icon = Icons.Default.ShoppingBag,
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (lowStockItems.isEmpty()) {
                    item {
                        EmptyStatePanel(
                            icon = Icons.Default.Inventory2,
                            title = "Stock levels look healthy",
                            message = "All products are currently above their low-stock threshold."
                        )
                    }
                } else {
                    items(lowStockItems, key = { it.id }) { p ->
                        StockReportRowCard(product = p, currency = settings.currencySymbol)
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

@Composable
private fun RevenueMixRow(label: String, sub: String, amount: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = amount,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = JetBrainsMono,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun TopItemRowCard(rank: Int, row: TopSellingItemRow, currency: String) {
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
                        text = "#$rank",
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
                        text = "${row.sku} • ${row.qtySold} unit(s) sold",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = Formatters.money(row.revenue, currency),
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun StockReportRowCard(product: ProductEntity, currency: String) {
    val isOut = product.stockQty <= 0
    val isLow = product.stockQty <= product.lowStockThreshold
    val badgeColor = when {
        isOut -> StatusDanger
        isLow -> StatusWarning
        else -> StatusSuccess
    }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (isLow) badgeColor.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = product.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${product.sku} • ${product.category} • Stock: ${product.stockQty} (Min ${product.lowStockThreshold})",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = JetBrainsMono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = when {
                            isOut -> "OUT"
                            isLow -> "LOW"
                            else -> "OK"
                        },
                        color = badgeColor,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = Formatters.money(product.costPrice * product.stockQty, currency),
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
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
