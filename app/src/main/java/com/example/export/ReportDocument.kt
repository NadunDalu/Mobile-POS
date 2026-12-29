package com.example.export

import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.local.ItemType
import com.example.data.local.PaymentMethod
import com.example.data.local.ProductEntity
import com.example.data.local.ServiceCategory
import com.example.data.preferences.BusinessSettings
import com.example.util.Formatters
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ReportTone {
    NEUTRAL,
    PRIMARY,
    SUCCESS,
    WARNING,
    DANGER
}

enum class ReportColumnType {
    TEXT,
    INTEGER,
    DECIMAL,
    CURRENCY,
    PERCENT,
    DATE,
    STATUS
}

enum class ReportAlign {
    LEFT,
    CENTER,
    RIGHT
}

enum class FooterFormulaType {
    NONE,
    SUM,
    /** Sums rows where the specified 0-based column index equals a target status string (e.g. "COMPLETED"). */
    SUM_IF_STATUS
}

sealed interface ReportCellValue {
    data class Text(val value: String) : ReportCellValue
    data class IntVal(val value: Long) : ReportCellValue
    data class DoubleVal(val value: Double) : ReportCellValue
    data object Blank : ReportCellValue
}

data class ReportColumn(
    val header: String,
    val type: ReportColumnType,
    val pdfWeight: Float = 1f,
    val excelWidth: Double = 14.0,
    val align: ReportAlign = when (type) {
        ReportColumnType.INTEGER, ReportColumnType.DECIMAL, ReportColumnType.CURRENCY, ReportColumnType.PERCENT -> ReportAlign.RIGHT
        ReportColumnType.STATUS -> ReportAlign.CENTER
        else -> ReportAlign.LEFT
    },
    val footerFormula: FooterFormulaType = FooterFormulaType.NONE,
    val statusFilterColumnIndex: Int = -1,
    val statusFilterValue: String = ""
)

data class ReportSummaryCard(
    val label: String,
    val value: String,
    val subtitle: String = "",
    val tone: ReportTone = ReportTone.NEUTRAL
)

data class ReportTableSection(
    val sheetName: String,
    val title: String,
    val columns: List<ReportColumn>,
    val rows: List<List<ReportCellValue>>,
    val footerLabel: String? = null,
    val notes: String? = null,
    val emptyMessage: String = "No records found for the selected filter."
)

data class ReportDocument(
    val fileBaseName: String,
    val reportTitle: String,
    val subtitle: String,
    val dateRangeLabel: String,
    val currencyCode: String,
    val generatedAtMs: Long,
    val summaryCards: List<ReportSummaryCard>,
    val sections: List<ReportTableSection>,
    val preferLandscape: Boolean = false
)

data class RevenueBreakdown(
    val productSales: Double,
    val printingRevenue: Double,
    val photocopyRevenue: Double,
    val otherServiceRevenue: Double,
    val billLevelDiscounts: Double,
    val totalRevenue: Double,
    val productUnits: Long,
    val printingUnits: Long,
    val photocopyUnits: Long,
    val otherServiceUnits: Long
) {
    val totalServiceRevenue: Double
        get() = printingRevenue + photocopyRevenue + otherServiceRevenue
}

object ReportDataBuilder {

    fun calculateRevenueBreakdown(completedBills: List<BillWithItems>): RevenueBreakdown {
        var productSales = 0.0
        var printingRevenue = 0.0
        var photocopyRevenue = 0.0
        var otherServiceRevenue = 0.0
        var productUnits = 0L
        var printingUnits = 0L
        var photocopyUnits = 0L
        var otherServiceUnits = 0L
        var billLevelDiscounts = 0.0
        var totalRevenue = 0.0

        for (entry in completedBills) {
            var itemNetSum = 0.0
            for (item in entry.items) {
                itemNetSum += item.lineTotal
                if (item.itemType == ItemType.SERVICE) {
                    when (item.serviceCategory) {
                        ServiceCategory.PRINTING -> {
                            printingRevenue += item.lineTotal
                            printingUnits += item.quantity.toLong()
                        }
                        ServiceCategory.PHOTOCOPY -> {
                            photocopyRevenue += item.lineTotal
                            photocopyUnits += item.quantity.toLong()
                        }
                        else -> {
                            otherServiceRevenue += item.lineTotal
                            otherServiceUnits += item.quantity.toLong()
                        }
                    }
                } else {
                    productSales += item.lineTotal
                    productUnits += item.quantity.toLong()
                }
            }
            val cartDisc = (itemNetSum - entry.bill.netTotal).coerceAtLeast(0.0)
            billLevelDiscounts += cartDisc
            totalRevenue += entry.bill.netTotal
        }

        return RevenueBreakdown(
            productSales = productSales,
            printingRevenue = printingRevenue,
            photocopyRevenue = photocopyRevenue,
            otherServiceRevenue = otherServiceRevenue,
            billLevelDiscounts = billLevelDiscounts,
            totalRevenue = totalRevenue,
            productUnits = productUnits,
            printingUnits = printingUnits,
            photocopyUnits = photocopyUnits,
            otherServiceUnits = otherServiceUnits
        )
    }

    private fun itemTypeLabel(itemType: String, serviceCategory: String?): String {
        if (itemType != ItemType.SERVICE) return "Product"
        return when (serviceCategory) {
            ServiceCategory.PRINTING -> "Printing"
            ServiceCategory.PHOTOCOPY -> "Photocopy"
            else -> "Service"
        }
    }

    private val moneyFmt = DecimalFormat("#,##0.00")
    private val intFmt = DecimalFormat("#,##0")
    private val fileDateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val dayKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    private val dayLabelFmt = SimpleDateFormat("dd MMM yyyy", Locale.US)

    /**
     * Resolves the ISO currency label used in formal PDF/XLSX/Print business reports.
     * Maps Sri Lankan Rupee variants ("Rs.", "Rs", blank) to "LKR".
     */
    fun resolveCurrencyCode(configuredSymbol: String): String {
        val raw = configuredSymbol.trim()
        return when {
            raw.isBlank() -> "LKR"
            raw.equals("Rs.", ignoreCase = true) || raw.equals("Rs", ignoreCase = true) -> "LKR"
            raw.equals("LKR", ignoreCase = true) -> "LKR"
            else -> raw.replace("\"", "").replace(Regex("[^A-Za-z0-9$.€£¥\\- ]"), "").ifBlank { "LKR" }
        }
    }

    fun formatMoney(amount: Double, currencyCode: String): String =
        "$currencyCode ${moneyFmt.format(amount)}"

    fun formatPercent(ratio: Double): String =
        String.format(Locale.US, "%.1f%%", ratio * 100.0)

    fun formatInt(value: Long): String = intFmt.format(value)

    fun sanitizeFileSlug(text: String): String {
        return text.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(48)
            .ifBlank { "report" }
    }

    fun buildRangeSlug(startMs: Long, endMs: Long): String {
        val s = fileDateFmt.format(Date(startMs))
        val e = fileDateFmt.format(Date(endMs))
        return if (s == e) s else "${s}_to_$e"
    }

    fun buildSalesProfitReport(
        billsInPeriod: List<BillWithItems>,
        periodLabel: String,
        startMs: Long,
        endMs: Long,
        settings: BusinessSettings,
        generatedAtMs: Long = System.currentTimeMillis()
    ): ReportDocument {
        val currency = resolveCurrencyCode(settings.currencySymbol)
        val completed = billsInPeriod.filter { it.bill.status == BillStatus.COMPLETED }
        val voidedCount = billsInPeriod.count { it.bill.status == BillStatus.VOIDED }

        val totalSubtotal = completed.sumOf { it.bill.subtotal }
        val totalDiscount = completed.sumOf { it.bill.discountAmount }
        val totalRevenue = completed.sumOf { it.bill.netTotal }
        val totalCost = completed.sumOf { it.bill.totalCost }
        val netProfit = totalRevenue - totalCost
        val marginRatio = if (totalRevenue > 0.0) netProfit / totalRevenue else 0.0
        val cashRev = completed.filter { it.bill.paymentMethod == PaymentMethod.CASH }.sumOf { it.bill.netTotal }
        val cardRev = completed.filter { it.bill.paymentMethod == PaymentMethod.CARD }.sumOf { it.bill.netTotal }
        val avgBill = if (completed.isNotEmpty()) totalRevenue / completed.size else 0.0
        val breakdown = calculateRevenueBreakdown(completed)

        val dateRangeLabel = formatDateRangeLabel(startMs, endMs)
        val slug = sanitizeFileSlug(
            when {
                periodLabel.contains("Daily", ignoreCase = true) -> "daily_sales_profit"
                periodLabel.contains("Monthly", ignoreCase = true) -> "monthly_sales_profit"
                else -> "sales_profit_report"
            }
        )

        val summaryCards = listOf(
            ReportSummaryCard("Total Revenue", formatMoney(totalRevenue, currency), "${completed.size} completed bills", ReportTone.PRIMARY),
            ReportSummaryCard("Product Sales", formatMoney(breakdown.productSales, currency), "${formatInt(breakdown.productUnits)} physical unit(s)", ReportTone.NEUTRAL),
            ReportSummaryCard("Service Revenue", formatMoney(breakdown.totalServiceRevenue, currency), "Print/Copy/Other", ReportTone.PRIMARY),
            ReportSummaryCard("Net Profit", formatMoney(netProfit, currency), "${formatPercent(marginRatio)} margin", if (netProfit >= 0) ReportTone.SUCCESS else ReportTone.DANGER),
            ReportSummaryCard("Total Cost", formatMoney(totalCost, currency), "Cost of goods & jobs", ReportTone.WARNING),
            ReportSummaryCard("Cash Sales", formatMoney(cashRev, currency), if (totalRevenue > 0) "${formatPercent(cashRev / totalRevenue)} share" else "0.0% share", ReportTone.NEUTRAL),
            ReportSummaryCard("Card Sales", formatMoney(cardRev, currency), if (totalRevenue > 0) "${formatPercent(cardRev / totalRevenue)} share" else "0.0% share", ReportTone.NEUTRAL),
            ReportSummaryCard("Discounts Given", formatMoney(totalDiscount, currency), "Avg bill: ${formatMoney(avgBill, currency)}", ReportTone.NEUTRAL)
        )

        // Sheet 1: Financial Summary
        val summaryRows = mutableListOf(
            listOf(ReportCellValue.Text("Gross Sales (Subtotal)"), ReportCellValue.DoubleVal(totalSubtotal), ReportCellValue.Text("Before discounts")),
            listOf(ReportCellValue.Text("Total Discounts"), ReportCellValue.DoubleVal(totalDiscount), ReportCellValue.Text("Item & bill-level discounts")),
            listOf(ReportCellValue.Text("Product Sales"), ReportCellValue.DoubleVal(breakdown.productSales), ReportCellValue.Text("Physical items (${formatInt(breakdown.productUnits)} units)")),
            listOf(ReportCellValue.Text("Printing Revenue"), ReportCellValue.DoubleVal(breakdown.printingRevenue), ReportCellValue.Text("Printing jobs (${formatInt(breakdown.printingUnits)} units)")),
            listOf(ReportCellValue.Text("Photocopy Revenue"), ReportCellValue.DoubleVal(breakdown.photocopyRevenue), ReportCellValue.Text("Photocopy jobs (${formatInt(breakdown.photocopyUnits)} copies)")),
            listOf(ReportCellValue.Text("Other Service Revenue"), ReportCellValue.DoubleVal(breakdown.otherServiceRevenue), ReportCellValue.Text("Binding, laminating, scanning (${formatInt(breakdown.otherServiceUnits)})")),
            listOf(ReportCellValue.Text("Net Revenue"), ReportCellValue.DoubleVal(totalRevenue), ReportCellValue.Text("${completed.size} completed invoice(s)")),
            listOf(ReportCellValue.Text("Total Cost of Goods"), ReportCellValue.DoubleVal(totalCost), ReportCellValue.Text("Based on unit cost at sale")),
            listOf(ReportCellValue.Text("Net Profit"), ReportCellValue.DoubleVal(netProfit), ReportCellValue.Text("Margin: ${formatPercent(marginRatio)}")),
            listOf(ReportCellValue.Text("Cash Sales"), ReportCellValue.DoubleVal(cashRev), ReportCellValue.Text("Paid via cash")),
            listOf(ReportCellValue.Text("Card Sales"), ReportCellValue.DoubleVal(cardRev), ReportCellValue.Text("Paid via card")),
            listOf(ReportCellValue.Text("Average Bill Value"), ReportCellValue.DoubleVal(avgBill), ReportCellValue.Text("Completed bills only"))
        )
        val summarySection = ReportTableSection(
            sheetName = "Summary",
            title = "Financial & Profit Summary",
            columns = listOf(
                ReportColumn("Metric", ReportColumnType.TEXT, pdfWeight = 2.4f, excelWidth = 30.0),
                ReportColumn("Value", ReportColumnType.CURRENCY, pdfWeight = 1.6f, excelWidth = 20.0),
                ReportColumn("Notes", ReportColumnType.TEXT, pdfWeight = 2.2f, excelWidth = 36.0)
            ),
            rows = summaryRows,
            notes = if (voidedCount > 0) "Note: $voidedCount voided bill(s) are excluded from revenue, cost, and profit totals." else null
        )

        // Sheet 2: Transactions (Status col index = 3)
        val statusColIdx = 3
        val transactionsSection = ReportTableSection(
            sheetName = "Transactions",
            title = "Invoices & Transactions",
            columns = listOf(
                ReportColumn("Bill #", ReportColumnType.TEXT, pdfWeight = 1.5f, excelWidth = 20.0),
                ReportColumn("Date & Time", ReportColumnType.DATE, pdfWeight = 1.5f, excelWidth = 22.0),
                ReportColumn("Cashier", ReportColumnType.TEXT, pdfWeight = 0.9f, excelWidth = 14.0),
                ReportColumn("Status", ReportColumnType.STATUS, pdfWeight = 0.9f, excelWidth = 13.0),
                ReportColumn("Pay", ReportColumnType.TEXT, pdfWeight = 0.7f, excelWidth = 10.0, align = ReportAlign.CENTER),
                ReportColumn("Subtotal", ReportColumnType.CURRENCY, pdfWeight = 1.0f, excelWidth = 15.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Discount", ReportColumnType.CURRENCY, pdfWeight = 0.9f, excelWidth = 14.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Net Total", ReportColumnType.CURRENCY, pdfWeight = 1.1f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Cost", ReportColumnType.CURRENCY, pdfWeight = 1.0f, excelWidth = 15.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Profit", ReportColumnType.CURRENCY, pdfWeight = 1.0f, excelWidth = 15.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED)
            ),
            rows = billsInPeriod.sortedByDescending { it.bill.timestamp }.map { entry ->
                val b = entry.bill
                val profit = if (b.status == BillStatus.COMPLETED) b.netTotal - b.totalCost else 0.0
                listOf(
                    ReportCellValue.Text(b.billNumber),
                    ReportCellValue.Text(Formatters.dateTime(b.timestamp)),
                    ReportCellValue.Text(b.cashierUsername.ifBlank { "owner" }),
                    ReportCellValue.Text(b.status),
                    ReportCellValue.Text(b.paymentMethod),
                    ReportCellValue.DoubleVal(b.subtotal),
                    ReportCellValue.DoubleVal(b.discountAmount),
                    ReportCellValue.DoubleVal(b.netTotal),
                    ReportCellValue.DoubleVal(b.totalCost),
                    ReportCellValue.DoubleVal(profit)
                )
            },
            footerLabel = "TOTAL (COMPLETED)",
            notes = if (voidedCount > 0) "Voided bills remain listed for audit traceability and are excluded from totals." else null,
            emptyMessage = "No transactions recorded during this period."
        )

        // Sheet 3: Top-Selling Products
        val topProductsSection = buildProductPerformanceSection(completed, products = emptyList(), sheetName = "Top Products", title = "Top-Selling Items", includeStock = false)

        // Sheet 4: Daily Trend Breakdown
        data class DayBucket(
            val label: String,
            var bills: Long = 0L,
            var cash: Double = 0.0,
            var card: Double = 0.0,
            var discount: Double = 0.0,
            var revenue: Double = 0.0,
            var cost: Double = 0.0
        )
        val dayBuckets = linkedMapOf<String, DayBucket>()
        for (entry in completed.sortedBy { it.bill.timestamp }) {
            val date = Date(entry.bill.timestamp)
            val key = dayKeyFmt.format(date)
            val bucket = dayBuckets.getOrPut(key) { DayBucket(dayLabelFmt.format(date)) }
            bucket.bills += 1L
            if (entry.bill.paymentMethod == PaymentMethod.CASH) bucket.cash += entry.bill.netTotal
            if (entry.bill.paymentMethod == PaymentMethod.CARD) bucket.card += entry.bill.netTotal
            bucket.discount += entry.bill.discountAmount
            bucket.revenue += entry.bill.netTotal
            bucket.cost += entry.bill.totalCost
        }

        val dailySection = ReportTableSection(
            sheetName = "Daily Sales",
            title = "Daily Sales Breakdown",
            columns = listOf(
                ReportColumn("Date", ReportColumnType.DATE, pdfWeight = 1.3f, excelWidth = 16.0),
                ReportColumn("Bills", ReportColumnType.INTEGER, pdfWeight = 0.7f, excelWidth = 10.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Cash Sales", ReportColumnType.CURRENCY, pdfWeight = 1.1f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Card Sales", ReportColumnType.CURRENCY, pdfWeight = 1.1f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Discounts", ReportColumnType.CURRENCY, pdfWeight = 1.0f, excelWidth = 14.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Revenue", ReportColumnType.CURRENCY, pdfWeight = 1.1f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Cost", ReportColumnType.CURRENCY, pdfWeight = 1.0f, excelWidth = 15.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Profit", ReportColumnType.CURRENCY, pdfWeight = 1.1f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM)
            ),
            rows = dayBuckets.values.map { d ->
                listOf(
                    ReportCellValue.Text(d.label),
                    ReportCellValue.IntVal(d.bills),
                    ReportCellValue.DoubleVal(d.cash),
                    ReportCellValue.DoubleVal(d.card),
                    ReportCellValue.DoubleVal(d.discount),
                    ReportCellValue.DoubleVal(d.revenue),
                    ReportCellValue.DoubleVal(d.cost),
                    ReportCellValue.DoubleVal(d.revenue - d.cost)
                )
            },
            footerLabel = "TOTAL",
            emptyMessage = "No completed daily sales in this period."
        )

        // Sheet 5: Revenue Mix (Products vs Printing vs Photocopy vs Other Services)
        val mixRows = mutableListOf(
            listOf(
                ReportCellValue.Text("Product Sales"),
                ReportCellValue.IntVal(breakdown.productUnits),
                ReportCellValue.DoubleVal(breakdown.productSales),
                ReportCellValue.DoubleVal(if (totalRevenue > 0.0) breakdown.productSales / totalRevenue else 0.0)
            ),
            listOf(
                ReportCellValue.Text("Printing Revenue"),
                ReportCellValue.IntVal(breakdown.printingUnits),
                ReportCellValue.DoubleVal(breakdown.printingRevenue),
                ReportCellValue.DoubleVal(if (totalRevenue > 0.0) breakdown.printingRevenue / totalRevenue else 0.0)
            ),
            listOf(
                ReportCellValue.Text("Photocopy Revenue"),
                ReportCellValue.IntVal(breakdown.photocopyUnits),
                ReportCellValue.DoubleVal(breakdown.photocopyRevenue),
                ReportCellValue.DoubleVal(if (totalRevenue > 0.0) breakdown.photocopyRevenue / totalRevenue else 0.0)
            ),
            listOf(
                ReportCellValue.Text("Other Service Revenue"),
                ReportCellValue.IntVal(breakdown.otherServiceUnits),
                ReportCellValue.DoubleVal(breakdown.otherServiceRevenue),
                ReportCellValue.DoubleVal(if (totalRevenue > 0.0) breakdown.otherServiceRevenue / totalRevenue else 0.0)
            )
        )
        if (breakdown.billLevelDiscounts > 0.005) {
            mixRows.add(
                listOf(
                    ReportCellValue.Text("Bill-Level Discounts"),
                    ReportCellValue.Blank,
                    ReportCellValue.DoubleVal(-breakdown.billLevelDiscounts),
                    ReportCellValue.DoubleVal(if (totalRevenue > 0.0) -breakdown.billLevelDiscounts / totalRevenue else 0.0)
                )
            )
        }
        val revenueMixSection = ReportTableSection(
            sheetName = "Revenue Mix",
            title = "Product & Service Revenue Breakdown",
            columns = listOf(
                ReportColumn("Revenue Stream", ReportColumnType.TEXT, pdfWeight = 2.2f, excelWidth = 26.0),
                ReportColumn("Qty / Units", ReportColumnType.INTEGER, pdfWeight = 1.0f, excelWidth = 14.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Revenue", ReportColumnType.CURRENCY, pdfWeight = 1.5f, excelWidth = 18.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Share %", ReportColumnType.PERCENT, pdfWeight = 1.0f, excelWidth = 12.0)
            ),
            rows = mixRows,
            footerLabel = "TOTAL REVENUE",
            notes = "Physical product sales are separated from printing, photocopy, and other service revenue. Services never reduce inventory."
        )

        return ReportDocument(
            fileBaseName = "${slug}_${buildRangeSlug(startMs, endMs)}",
            reportTitle = "Sales & Profit Report",
            subtitle = periodLabel,
            dateRangeLabel = dateRangeLabel,
            currencyCode = currency,
            generatedAtMs = generatedAtMs,
            summaryCards = summaryCards,
            sections = listOf(summarySection, transactionsSection, topProductsSection, dailySection, revenueMixSection),
            preferLandscape = true
        )
    }

    fun buildProductSalesReport(
        billsInPeriod: List<BillWithItems>,
        products: List<ProductEntity>,
        periodLabel: String,
        startMs: Long,
        endMs: Long,
        settings: BusinessSettings,
        generatedAtMs: Long = System.currentTimeMillis()
    ): ReportDocument {
        val currency = resolveCurrencyCode(settings.currencySymbol)
        val completed = billsInPeriod.filter { it.bill.status == BillStatus.COMPLETED }
        val productSection = buildProductPerformanceSection(completed, products, sheetName = "Product Sales", title = "Product Sales & Profit Performance", includeStock = true)

        val totalUnits = completed.sumOf { e -> e.items.sumOf { it.quantity.toLong() } }
        val totalRev = completed.sumOf { e -> e.items.sumOf { it.lineTotal } }
        val totalCost = completed.sumOf { e -> e.items.sumOf { it.unitCostPrice * it.quantity } }
        val totalProfit = totalRev - totalCost
        val margin = if (totalRev > 0.0) totalProfit / totalRev else 0.0
        val distinctProducts = productSection.rows.size
        val topProductName = (productSection.rows.firstOrNull()?.getOrNull(2) as? ReportCellValue.Text)?.value ?: "—"

        return ReportDocument(
            fileBaseName = "product_report_${buildRangeSlug(startMs, endMs)}",
            reportTitle = "Product Sales Report",
            subtitle = periodLabel,
            dateRangeLabel = formatDateRangeLabel(startMs, endMs),
            currencyCode = currency,
            generatedAtMs = generatedAtMs,
            summaryCards = listOf(
                ReportSummaryCard("Products Sold", formatInt(distinctProducts.toLong()), "Unique SKUs", ReportTone.PRIMARY),
                ReportSummaryCard("Units Sold", formatInt(totalUnits), "Across ${completed.size} bill(s)", ReportTone.NEUTRAL),
                ReportSummaryCard("Product Revenue", formatMoney(totalRev, currency), "Top: ${topProductName.take(20)}", ReportTone.PRIMARY),
                ReportSummaryCard("Product Profit", formatMoney(totalProfit, currency), "${formatPercent(margin)} margin", if (totalProfit >= 0) ReportTone.SUCCESS else ReportTone.DANGER)
            ),
            sections = listOf(productSection),
            preferLandscape = true
        )
    }

    private fun buildProductPerformanceSection(
        completedBills: List<BillWithItems>,
        products: List<ProductEntity>,
        sheetName: String,
        title: String,
        includeStock: Boolean
    ): ReportTableSection {
        val productById = products.associateBy { it.id }
        data class ProdAgg(
            val productId: Long,
            val name: String,
            val sku: String,
            val typeLabel: String,
            val isService: Boolean,
            val category: String,
            var qty: Long = 0L,
            var revenue: Double = 0.0,
            var cost: Double = 0.0
        )

        val aggMap = linkedMapOf<String, ProdAgg>()
        for (entry in completedBills) {
            for (item in entry.items) {
                val key = "${item.itemType}_${item.productId}_${item.productName}"
                val existing = aggMap[key]
                val itemCost = item.unitCostPrice * item.quantity
                if (existing == null) {
                    val cat = productById[item.productId]?.category ?: "—"
                    aggMap[key] = ProdAgg(
                        productId = item.productId,
                        name = item.productName,
                        sku = item.sku,
                        typeLabel = itemTypeLabel(item.itemType, item.serviceCategory),
                        isService = item.itemType == ItemType.SERVICE,
                        category = cat,
                        qty = item.quantity.toLong(),
                        revenue = item.lineTotal,
                        cost = itemCost
                    )
                } else {
                    existing.qty += item.quantity.toLong()
                    existing.revenue += item.lineTotal
                    existing.cost += itemCost
                }
            }
        }

        val sorted = aggMap.values.sortedWith(
            compareByDescending<ProdAgg> { it.qty }.thenByDescending { it.revenue }
        )

        val cols = mutableListOf(
            ReportColumn("#", ReportColumnType.INTEGER, pdfWeight = 0.45f, excelWidth = 7.0, align = ReportAlign.CENTER),
            ReportColumn("Item ID", ReportColumnType.TEXT, pdfWeight = 1.25f, excelWidth = 17.0),
            ReportColumn("Item Name", ReportColumnType.TEXT, pdfWeight = 2.0f, excelWidth = 28.0),
            ReportColumn("Type", ReportColumnType.TEXT, pdfWeight = 0.9f, excelWidth = 13.0)
        )
        if (includeStock) {
            cols.add(ReportColumn("Category", ReportColumnType.TEXT, pdfWeight = 1.0f, excelWidth = 16.0))
        }
        cols.addAll(
            listOf(
                ReportColumn("Qty Sold", ReportColumnType.INTEGER, pdfWeight = 0.75f, excelWidth = 11.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Revenue", ReportColumnType.CURRENCY, pdfWeight = 1.15f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Cost", ReportColumnType.CURRENCY, pdfWeight = 1.05f, excelWidth = 15.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Profit", ReportColumnType.CURRENCY, pdfWeight = 1.05f, excelWidth = 15.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Margin %", ReportColumnType.PERCENT, pdfWeight = 0.8f, excelWidth = 12.0)
            )
        )
        if (includeStock) {
            cols.add(ReportColumn("Stock", ReportColumnType.INTEGER, pdfWeight = 0.65f, excelWidth = 10.0))
        }

        val rows = sorted.mapIndexed { idx, p ->
            val profit = p.revenue - p.cost
            val margin = if (p.revenue > 0.0) profit / p.revenue else 0.0
            val r = mutableListOf<ReportCellValue>(
                ReportCellValue.IntVal((idx + 1).toLong()),
                ReportCellValue.Text(p.sku),
                ReportCellValue.Text(p.name),
                ReportCellValue.Text(p.typeLabel)
            )
            if (includeStock) r.add(ReportCellValue.Text(p.category))
            r.addAll(
                listOf(
                    ReportCellValue.IntVal(p.qty),
                    ReportCellValue.DoubleVal(p.revenue),
                    ReportCellValue.DoubleVal(p.cost),
                    ReportCellValue.DoubleVal(profit),
                    ReportCellValue.DoubleVal(margin)
                )
            )
            if (includeStock) {
                val stock = if (p.isService) null else productById[p.productId]?.stockQty?.toLong()
                r.add(if (stock != null) ReportCellValue.IntVal(stock) else ReportCellValue.Blank)
            }
            r
        }

        return ReportTableSection(
            sheetName = sheetName,
            title = title,
            columns = cols,
            rows = rows,
            footerLabel = "TOTAL",
            emptyMessage = "No product or service sales recorded during this period."
        )
    }

    fun buildInventoryStockReport(
        products: List<ProductEntity>,
        filterLabel: String,
        lowStockOnly: Boolean,
        settings: BusinessSettings,
        generatedAtMs: Long = System.currentTimeMillis()
    ): ReportDocument {
        if (lowStockOnly) {
            return buildLowStockReport(products, settings, generatedAtMs)
        }
        val currency = resolveCurrencyCode(settings.currencySymbol)
        val sorted = products.filter { !it.isService }.sortedBy { it.name.lowercase(Locale.US) }

        val totalUnits = sorted.sumOf { it.stockQty.toLong() }
        val totalCostValue = sorted.sumOf { it.costPrice * it.stockQty }
        val totalRetailValue = sorted.sumOf { it.sellingPrice * it.stockQty }
        val lowCount = sorted.count { it.stockQty <= it.lowStockThreshold && it.stockQty > 0 }
        val outCount = sorted.count { it.stockQty <= 0 }

        val stockSection = ReportTableSection(
            sheetName = "Inventory",
            title = "Inventory & Stock Valuation",
            columns = listOf(
                ReportColumn("Product ID", ReportColumnType.TEXT, pdfWeight = 1.2f, excelWidth = 17.0),
                ReportColumn("Product Name", ReportColumnType.TEXT, pdfWeight = 1.9f, excelWidth = 26.0),
                ReportColumn("Category", ReportColumnType.TEXT, pdfWeight = 1.0f, excelWidth = 15.0),
                ReportColumn("Barcode", ReportColumnType.TEXT, pdfWeight = 1.15f, excelWidth = 16.0),
                ReportColumn("Qty", ReportColumnType.INTEGER, pdfWeight = 0.6f, excelWidth = 9.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Min", ReportColumnType.INTEGER, pdfWeight = 0.5f, excelWidth = 8.0),
                ReportColumn("Status", ReportColumnType.STATUS, pdfWeight = 0.9f, excelWidth = 14.0),
                ReportColumn("Unit Cost", ReportColumnType.CURRENCY, pdfWeight = 0.95f, excelWidth = 14.0),
                ReportColumn("Unit Price", ReportColumnType.CURRENCY, pdfWeight = 0.95f, excelWidth = 14.0),
                ReportColumn("Cost Value", ReportColumnType.CURRENCY, pdfWeight = 1.1f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Retail Value", ReportColumnType.CURRENCY, pdfWeight = 1.1f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM)
            ),
            rows = sorted.map { p ->
                val status = when {
                    p.stockQty <= 0 -> "OUT OF STOCK"
                    p.stockQty <= p.lowStockThreshold -> "LOW STOCK"
                    else -> "IN STOCK"
                }
                listOf(
                    ReportCellValue.Text(p.sku),
                    ReportCellValue.Text(p.name),
                    ReportCellValue.Text(p.category),
                    ReportCellValue.Text(p.barcode ?: "—"),
                    ReportCellValue.IntVal(p.stockQty.toLong()),
                    ReportCellValue.IntVal(p.lowStockThreshold.toLong()),
                    ReportCellValue.Text(status),
                    ReportCellValue.DoubleVal(p.costPrice),
                    ReportCellValue.DoubleVal(p.sellingPrice),
                    ReportCellValue.DoubleVal(p.costPrice * p.stockQty),
                    ReportCellValue.DoubleVal(p.sellingPrice * p.stockQty)
                )
            },
            footerLabel = "TOTAL",
            emptyMessage = "No inventory items match the current filter."
        )

        // Sheet 2: By Category
        data class CatAgg(
            val category: String,
            var skus: Long = 0L,
            var units: Long = 0L,
            var lowSkus: Long = 0L,
            var costVal: Double = 0.0,
            var retailVal: Double = 0.0
        )
        val catMap = linkedMapOf<String, CatAgg>()
        for (p in sorted) {
            val cat = catMap.getOrPut(p.category) { CatAgg(p.category) }
            cat.skus += 1L
            cat.units += p.stockQty.toLong()
            if (p.stockQty <= p.lowStockThreshold) cat.lowSkus += 1L
            cat.costVal += p.costPrice * p.stockQty
            cat.retailVal += p.sellingPrice * p.stockQty
        }

        val catSection = ReportTableSection(
            sheetName = "By Category",
            title = "Stock Valuation by Category",
            columns = listOf(
                ReportColumn("Category", ReportColumnType.TEXT, pdfWeight = 2.0f, excelWidth = 24.0),
                ReportColumn("SKUs", ReportColumnType.INTEGER, pdfWeight = 0.7f, excelWidth = 10.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Total Units", ReportColumnType.INTEGER, pdfWeight = 0.9f, excelWidth = 12.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Low Stock SKUs", ReportColumnType.INTEGER, pdfWeight = 0.95f, excelWidth = 14.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Cost Value", ReportColumnType.CURRENCY, pdfWeight = 1.2f, excelWidth = 17.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Retail Value", ReportColumnType.CURRENCY, pdfWeight = 1.2f, excelWidth = 17.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Potential Profit", ReportColumnType.CURRENCY, pdfWeight = 1.2f, excelWidth = 17.0, footerFormula = FooterFormulaType.SUM)
            ),
            rows = catMap.values.sortedByDescending { it.retailVal }.map { c ->
                listOf(
                    ReportCellValue.Text(c.category),
                    ReportCellValue.IntVal(c.skus),
                    ReportCellValue.IntVal(c.units),
                    ReportCellValue.IntVal(c.lowSkus),
                    ReportCellValue.DoubleVal(c.costVal),
                    ReportCellValue.DoubleVal(c.retailVal),
                    ReportCellValue.DoubleVal(c.retailVal - c.costVal)
                )
            },
            footerLabel = "TOTAL",
            emptyMessage = "No categories to summarize."
        )

        val dateSlug = fileDateFmt.format(Date(generatedAtMs))
        return ReportDocument(
            fileBaseName = "inventory_stock_report_$dateSlug",
            reportTitle = "Inventory & Stock Report",
            subtitle = filterLabel,
            dateRangeLabel = "As of ${Formatters.shortDate(generatedAtMs)}",
            currencyCode = currency,
            generatedAtMs = generatedAtMs,
            summaryCards = listOf(
                ReportSummaryCard("Total SKUs", formatInt(sorted.size.toLong()), "${catMap.size} categories", ReportTone.PRIMARY),
                ReportSummaryCard("Total Units", formatInt(totalUnits), "On-hand stock", ReportTone.NEUTRAL),
                ReportSummaryCard("Cost Value", formatMoney(totalCostValue, currency), "Retail: ${formatMoney(totalRetailValue, currency)}", ReportTone.PRIMARY),
                ReportSummaryCard("Alerts", "${lowCount + outCount} item(s)", "$outCount out • $lowCount low", if (lowCount + outCount > 0) ReportTone.WARNING else ReportTone.SUCCESS)
            ),
            sections = listOf(stockSection, catSection),
            preferLandscape = true
        )
    }

    fun buildLowStockReport(
        products: List<ProductEntity>,
        settings: BusinessSettings,
        generatedAtMs: Long = System.currentTimeMillis()
    ): ReportDocument {
        val currency = resolveCurrencyCode(settings.currencySymbol)
        val lowItems = products
            .filter { !it.isService && it.stockQty <= it.lowStockThreshold }
            .sortedWith(compareBy<ProductEntity> { it.stockQty }.thenBy { it.name.lowercase(Locale.US) })

        val outCount = lowItems.count { it.stockQty <= 0 }
        val totalReorderUnits = lowItems.sumOf { suggestedReorderQty(it) }
        val totalReorderCost = lowItems.sumOf { suggestedReorderQty(it) * it.costPrice }

        val section = ReportTableSection(
            sheetName = "Low Stock Alerts",
            title = "Low Stock & Reorder Recommendations",
            columns = listOf(
                ReportColumn("Product ID", ReportColumnType.TEXT, pdfWeight = 1.2f, excelWidth = 17.0),
                ReportColumn("Product Name", ReportColumnType.TEXT, pdfWeight = 1.9f, excelWidth = 26.0),
                ReportColumn("Category", ReportColumnType.TEXT, pdfWeight = 1.0f, excelWidth = 15.0),
                ReportColumn("Barcode", ReportColumnType.TEXT, pdfWeight = 1.15f, excelWidth = 16.0),
                ReportColumn("On Hand", ReportColumnType.INTEGER, pdfWeight = 0.7f, excelWidth = 10.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Min", ReportColumnType.INTEGER, pdfWeight = 0.6f, excelWidth = 8.0),
                ReportColumn("Status", ReportColumnType.STATUS, pdfWeight = 0.95f, excelWidth = 14.0),
                ReportColumn("Reorder Qty", ReportColumnType.INTEGER, pdfWeight = 0.85f, excelWidth = 12.0, footerFormula = FooterFormulaType.SUM),
                ReportColumn("Unit Cost", ReportColumnType.CURRENCY, pdfWeight = 1.0f, excelWidth = 14.0),
                ReportColumn("Est. Cost", ReportColumnType.CURRENCY, pdfWeight = 1.15f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM)
            ),
            rows = lowItems.map { p ->
                val reorder = suggestedReorderQty(p)
                val status = if (p.stockQty <= 0) "OUT OF STOCK" else "LOW STOCK"
                listOf(
                    ReportCellValue.Text(p.sku),
                    ReportCellValue.Text(p.name),
                    ReportCellValue.Text(p.category),
                    ReportCellValue.Text(p.barcode ?: "—"),
                    ReportCellValue.IntVal(p.stockQty.toLong()),
                    ReportCellValue.IntVal(p.lowStockThreshold.toLong()),
                    ReportCellValue.Text(status),
                    ReportCellValue.IntVal(reorder),
                    ReportCellValue.DoubleVal(p.costPrice),
                    ReportCellValue.DoubleVal(reorder * p.costPrice)
                )
            },
            footerLabel = "TOTAL",
            notes = "Suggested Reorder Qty replenishes stock to 2x the minimum threshold (minimum 5 units if threshold is 0).",
            emptyMessage = "All products are comfortably above their low-stock thresholds."
        )

        val dateSlug = fileDateFmt.format(Date(generatedAtMs))
        return ReportDocument(
            fileBaseName = "low_stock_report_$dateSlug",
            reportTitle = "Low Stock Report",
            subtitle = "Items at or below minimum stock threshold",
            dateRangeLabel = "As of ${Formatters.shortDate(generatedAtMs)}",
            currencyCode = currency,
            generatedAtMs = generatedAtMs,
            summaryCards = listOf(
                ReportSummaryCard("Low Stock Items", formatInt(lowItems.size.toLong()), "Needs attention", if (lowItems.isNotEmpty()) ReportTone.WARNING else ReportTone.SUCCESS),
                ReportSummaryCard("Out of Stock", formatInt(outCount.toLong()), "Zero on hand", if (outCount > 0) ReportTone.DANGER else ReportTone.SUCCESS),
                ReportSummaryCard("Suggested Reorder", formatInt(totalReorderUnits), "Total units", ReportTone.PRIMARY),
                ReportSummaryCard("Est. Reorder Cost", formatMoney(totalReorderCost, currency), "At current unit cost", ReportTone.NEUTRAL)
            ),
            sections = listOf(section),
            preferLandscape = true
        )
    }

    fun buildTransactionsReport(
        bills: List<BillWithItems>,
        filterLabel: String,
        startMs: Long?,
        endMs: Long?,
        settings: BusinessSettings,
        generatedAtMs: Long = System.currentTimeMillis()
    ): ReportDocument {
        val currency = resolveCurrencyCode(settings.currencySymbol)
        val sorted = bills.sortedByDescending { it.bill.timestamp }
        val completed = sorted.filter { it.bill.status == BillStatus.COMPLETED }
        val voided = sorted.count { it.bill.status == BillStatus.VOIDED }

        val netTotal = completed.sumOf { it.bill.netTotal }
        val discounts = completed.sumOf { it.bill.discountAmount }
        val profit = completed.sumOf { it.bill.netTotal - it.bill.totalCost }
        val totalItemsSold = completed.sumOf { e -> e.items.sumOf { it.quantity.toLong() } }

        val dateRangeLabel = when {
            startMs != null && endMs != null -> formatDateRangeLabel(startMs, endMs)
            sorted.isNotEmpty() -> formatDateRangeLabel(sorted.minOf { it.bill.timestamp }, sorted.maxOf { it.bill.timestamp })
            else -> "As of ${Formatters.shortDate(generatedAtMs)}"
        }
        val rangeSlug = when {
            startMs != null && endMs != null -> buildRangeSlug(startMs, endMs)
            else -> fileDateFmt.format(Date(generatedAtMs))
        }

        val statusColIdx = 5
        val billsSection = ReportTableSection(
            sheetName = "Transactions",
            title = "Transaction Summary",
            columns = listOf(
                ReportColumn("Bill #", ReportColumnType.TEXT, pdfWeight = 1.45f, excelWidth = 20.0),
                ReportColumn("Date & Time", ReportColumnType.DATE, pdfWeight = 1.45f, excelWidth = 22.0),
                ReportColumn("Cashier", ReportColumnType.TEXT, pdfWeight = 0.85f, excelWidth = 14.0),
                ReportColumn("Items", ReportColumnType.INTEGER, pdfWeight = 0.55f, excelWidth = 8.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Payment", ReportColumnType.TEXT, pdfWeight = 0.75f, excelWidth = 11.0, align = ReportAlign.CENTER),
                ReportColumn("Status", ReportColumnType.STATUS, pdfWeight = 0.9f, excelWidth = 13.0),
                ReportColumn("Subtotal", ReportColumnType.CURRENCY, pdfWeight = 1.0f, excelWidth = 15.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Discount", ReportColumnType.CURRENCY, pdfWeight = 0.9f, excelWidth = 14.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Net Total", ReportColumnType.CURRENCY, pdfWeight = 1.05f, excelWidth = 16.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Profit", ReportColumnType.CURRENCY, pdfWeight = 1.0f, excelWidth = 15.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = statusColIdx, statusFilterValue = BillStatus.COMPLETED)
            ),
            rows = sorted.map { entry ->
                val b = entry.bill
                val itemCount = entry.items.sumOf { it.quantity.toLong() }
                val billProfit = if (b.status == BillStatus.COMPLETED) b.netTotal - b.totalCost else 0.0
                listOf(
                    ReportCellValue.Text(b.billNumber),
                    ReportCellValue.Text(Formatters.dateTime(b.timestamp)),
                    ReportCellValue.Text(b.cashierUsername.ifBlank { "owner" }),
                    ReportCellValue.IntVal(itemCount),
                    ReportCellValue.Text(b.paymentMethod),
                    ReportCellValue.Text(b.status),
                    ReportCellValue.DoubleVal(b.subtotal),
                    ReportCellValue.DoubleVal(b.discountAmount),
                    ReportCellValue.DoubleVal(b.netTotal),
                    ReportCellValue.DoubleVal(billProfit)
                )
            },
            footerLabel = "TOTAL (COMPLETED)",
            notes = if (voided > 0) "$voided voided bill(s) are included in the list for audit purposes and excluded from totals." else null,
            emptyMessage = "No transactions match the current filter."
        )

        val lineRows = mutableListOf<List<ReportCellValue>>()
        for (entry in sorted) {
            val b = entry.bill
            val dateStr = Formatters.shortDate(b.timestamp)
            for (item in entry.items) {
                val lineCost = item.unitCostPrice * item.quantity
                val lineProfit = if (b.status == BillStatus.COMPLETED) item.lineTotal - lineCost else 0.0
                lineRows.add(
                    listOf(
                        ReportCellValue.Text(b.billNumber),
                        ReportCellValue.Text(dateStr),
                        ReportCellValue.Text(b.status),
                        ReportCellValue.Text(itemTypeLabel(item.itemType, item.serviceCategory)),
                        ReportCellValue.Text(item.productName),
                        ReportCellValue.Text(item.serviceDetails?.ifBlank { "—" } ?: "—"),
                        ReportCellValue.IntVal(item.quantity.toLong()),
                        ReportCellValue.DoubleVal(item.unitSellingPrice),
                        ReportCellValue.DoubleVal(item.itemDiscount),
                        ReportCellValue.DoubleVal(item.lineTotal),
                        ReportCellValue.DoubleVal(lineProfit)
                    )
                )
            }
        }

        val itemLinesSection = ReportTableSection(
            sheetName = "Itemized Lines",
            title = "Itemized Transaction Lines",
            columns = listOf(
                ReportColumn("Bill #", ReportColumnType.TEXT, pdfWeight = 1.35f, excelWidth = 19.0),
                ReportColumn("Date", ReportColumnType.DATE, pdfWeight = 0.95f, excelWidth = 13.0),
                ReportColumn("Status", ReportColumnType.STATUS, pdfWeight = 0.8f, excelWidth = 12.0),
                ReportColumn("Type", ReportColumnType.TEXT, pdfWeight = 0.8f, excelWidth = 12.0),
                ReportColumn("Item", ReportColumnType.TEXT, pdfWeight = 1.55f, excelWidth = 23.0),
                ReportColumn("Specs", ReportColumnType.TEXT, pdfWeight = 1.25f, excelWidth = 22.0),
                ReportColumn("Qty", ReportColumnType.INTEGER, pdfWeight = 0.55f, excelWidth = 8.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = 2, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Unit Price", ReportColumnType.CURRENCY, pdfWeight = 0.9f, excelWidth = 14.0),
                ReportColumn("Discount", ReportColumnType.CURRENCY, pdfWeight = 0.8f, excelWidth = 13.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = 2, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Line Total", ReportColumnType.CURRENCY, pdfWeight = 0.95f, excelWidth = 15.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = 2, statusFilterValue = BillStatus.COMPLETED),
                ReportColumn("Profit", ReportColumnType.CURRENCY, pdfWeight = 0.9f, excelWidth = 14.0, footerFormula = FooterFormulaType.SUM_IF_STATUS, statusFilterColumnIndex = 2, statusFilterValue = BillStatus.COMPLETED)
            ),
            rows = lineRows,
            footerLabel = "TOTAL (COMPLETED)",
            emptyMessage = "No itemized lines found."
        )

        return ReportDocument(
            fileBaseName = "transactions_report_$rangeSlug",
            reportTitle = "Transaction Report",
            subtitle = filterLabel,
            dateRangeLabel = dateRangeLabel,
            currencyCode = currency,
            generatedAtMs = generatedAtMs,
            summaryCards = listOf(
                ReportSummaryCard("Completed Bills", formatInt(completed.size.toLong()), "$voided voided", ReportTone.PRIMARY),
                ReportSummaryCard("Items Sold", formatInt(totalItemsSold), "Completed bills", ReportTone.NEUTRAL),
                ReportSummaryCard("Net Revenue", formatMoney(netTotal, currency), "Discounts: ${formatMoney(discounts, currency)}", ReportTone.PRIMARY),
                ReportSummaryCard("Net Profit", formatMoney(profit, currency), "Completed bills", if (profit >= 0) ReportTone.SUCCESS else ReportTone.DANGER)
            ),
            sections = listOf(billsSection, itemLinesSection),
            preferLandscape = true
        )
    }

    private fun suggestedReorderQty(product: ProductEntity): Long {
        val target = if (product.lowStockThreshold > 0) product.lowStockThreshold * 2 else 5
        return (target - product.stockQty).coerceAtLeast(if (product.lowStockThreshold > 0) product.lowStockThreshold else 5).toLong()
    }

    private fun formatDateRangeLabel(startMs: Long, endMs: Long): String {
        val s = Formatters.shortDate(startMs)
        val e = Formatters.shortDate(endMs)
        return if (s == e) s else "$s – $e"
    }
}
