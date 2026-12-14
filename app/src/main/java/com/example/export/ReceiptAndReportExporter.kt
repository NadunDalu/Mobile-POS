package com.example.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.preferences.BusinessSettings
import com.example.util.Formatters
import java.io.File
import java.io.FileOutputStream

data class ReportSummaryData(
    val periodLabel: String,
    val startMs: Long,
    val endMs: Long,
    val totalRevenue: Double,
    val totalCost: Double,
    val netProfit: Double,
    val totalBills: Int,
    val cashRevenue: Double,
    val cardRevenue: Double,
    val topItems: List<TopSellingItemRow>
)

data class TopSellingItemRow(
    val productName: String,
    val sku: String,
    val qtySold: Int,
    val revenue: Double
)

object ReceiptAndReportExporter {

    private fun ensureExportDir(context: Context): File {
        val dir = File(context.cacheDir, "exports")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun shareFile(context: Context, file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun shareReceiptAsPdf(context: Context, billWithItems: BillWithItems, settings: BusinessSettings) {
        val bill = billWithItems.bill
        val pageWidth = 380
        val estimatedHeight = (360 + billWithItems.items.size * 40).coerceAtLeast(480)
        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, estimatedHeight, 1).create()
        val page = pdf.startPage(pageInfo)
        val canvas = page.canvas
        drawReceiptOnCanvas(canvas, pageWidth.toFloat(), billWithItems, settings)
        pdf.finishPage(page)

        val file = File(ensureExportDir(context), "receipt_${bill.billNumber}.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Share Receipt PDF")
    }

    fun shareReceiptAsImage(context: Context, billWithItems: BillWithItems, settings: BusinessSettings) {
        val bill = billWithItems.bill
        val width = 760
        val height = (720 + billWithItems.items.size * 76).coerceAtLeast(920)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.save()
        canvas.scale(2f, 2f)
        drawReceiptOnCanvas(canvas, width / 2f, billWithItems, settings)
        canvas.restore()

        val file = File(ensureExportDir(context), "receipt_${bill.billNumber}.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        shareFile(context, file, "image/png", "Share Receipt Image")
    }

    private fun drawReceiptOnCanvas(
        canvas: Canvas,
        width: Float,
        billWithItems: BillWithItems,
        settings: BusinessSettings
    ) {
        val bill = billWithItems.bill
        val monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val monoNormal = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 18f
            typeface = monoBold
            textAlign = Paint.Align.CENTER
        }
        val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 11f
            typeface = monoNormal
            textAlign = Paint.Align.CENTER
        }
        val leftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11f
            typeface = monoNormal
            textAlign = Paint.Align.LEFT
        }
        val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11f
            typeface = monoNormal
            textAlign = Paint.Align.RIGHT
        }
        val boldLeft = Paint(leftPaint).apply { typeface = monoBold; textSize = 13f }
        val boldRight = Paint(rightPaint).apply { typeface = monoBold; textSize = 13f }
        val linePaint = Paint().apply {
            color = Color.LTGRAY
            strokeWidth = 1f
        }

        val pad = 20f
        var y = 32f
        canvas.drawColor(Color.WHITE)
        canvas.drawText(settings.shopName, width / 2f, y, titlePaint)
        y += 18f
        if (settings.address.isNotBlank()) {
            canvas.drawText(settings.address, width / 2f, y, centerPaint)
            y += 15f
        }
        if (settings.phone.isNotBlank()) {
            canvas.drawText("Tel: ${settings.phone}", width / 2f, y, centerPaint)
            y += 15f
        }
        if (bill.status == BillStatus.VOIDED) {
            val voidPaint = Paint(titlePaint).apply { color = Color.RED; textSize = 14f }
            canvas.drawText("*** VOIDED BILL ***", width / 2f, y, voidPaint)
            y += 18f
        }

        y += 6f
        canvas.drawLine(pad, y, width - pad, y, linePaint)
        y += 18f

        canvas.drawText("Bill: ${bill.billNumber}", pad, y, leftPaint)
        canvas.drawText(Formatters.shortDate(bill.timestamp), width - pad, y, rightPaint)
        y += 16f
        canvas.drawText("Cashier: ${bill.cashierUsername}", pad, y, leftPaint)
        canvas.drawText("Pay: ${bill.paymentMethod}", width - pad, y, rightPaint)
        y += 12f
        canvas.drawLine(pad, y, width - pad, y, linePaint)
        y += 18f

        for (item in billWithItems.items) {
            canvas.drawText(item.productName.take(26), pad, y, leftPaint)
            canvas.drawText(Formatters.money(item.lineTotal, settings.currencySymbol), width - pad, y, rightPaint)
            y += 14f
            val detail = "${item.quantity} x ${Formatters.decimal(item.unitSellingPrice)}" +
                if (item.itemDiscount > 0.0) " (Disc -${Formatters.decimal(item.itemDiscount)})" else ""
            canvas.drawText(detail, pad + 8f, y, Paint(leftPaint).apply { color = Color.DKGRAY; textSize = 10f })
            y += 18f
        }

        canvas.drawLine(pad, y, width - pad, y, linePaint)
        y += 18f
        canvas.drawText("Subtotal", pad, y, leftPaint)
        canvas.drawText(Formatters.money(bill.subtotal, settings.currencySymbol), width - pad, y, rightPaint)
        y += 16f
        if (bill.discountAmount > 0.0) {
            canvas.drawText("Discount", pad, y, leftPaint)
            canvas.drawText("-${Formatters.money(bill.discountAmount, settings.currencySymbol)}", width - pad, y, rightPaint)
            y += 16f
        }
        canvas.drawLine(pad, y, width - pad, y, linePaint)
        y += 20f
        canvas.drawText("NET TOTAL", pad, y, boldLeft)
        canvas.drawText(Formatters.money(bill.netTotal, settings.currencySymbol), width - pad, y, boldRight)
        y += 20f

        canvas.drawText("Paid (${bill.paymentMethod})", pad, y, leftPaint)
        canvas.drawText(Formatters.money(bill.amountTendered, settings.currencySymbol), width - pad, y, rightPaint)
        y += 16f
        if (bill.paymentMethod == "CASH") {
            canvas.drawText("Change", pad, y, leftPaint)
            canvas.drawText(Formatters.money(bill.changeAmount, settings.currencySymbol), width - pad, y, rightPaint)
            y += 18f
        }

        y += 14f
        canvas.drawText(settings.receiptFooter, width / 2f, y, centerPaint)
        y += 16f
        canvas.drawText(Formatters.dateTime(bill.timestamp), width / 2f, y, centerPaint)
    }

    fun exportSalesReportCsv(
        context: Context,
        summary: ReportSummaryData,
        bills: List<BillWithItems>,
        settings: BusinessSettings
    ) {
        val sb = StringBuilder()
        sb.appendLine("Shop,${Formatters.csvCell(settings.shopName)}")
        sb.appendLine("Report Period,${Formatters.csvCell(summary.periodLabel)}")
        sb.appendLine("Range,${Formatters.csvCell("${Formatters.shortDate(summary.startMs)} - ${Formatters.shortDate(summary.endMs)}")}")
        sb.appendLine("Total Bills,${summary.totalBills}")
        sb.appendLine("Total Revenue (${settings.currencySymbol}),${Formatters.decimal(summary.totalRevenue)}")
        sb.appendLine("Total Cost (${settings.currencySymbol}),${Formatters.decimal(summary.totalCost)}")
        sb.appendLine("Net Profit (${settings.currencySymbol}),${Formatters.decimal(summary.netProfit)}")
        sb.appendLine()
        sb.appendLine("Bill Number,Date,Status,Payment,Subtotal,Discount,Net Total,Cost,Profit")
        for (entry in bills) {
            val b = entry.bill
            val profit = if (b.status == BillStatus.COMPLETED) b.netTotal - b.totalCost else 0.0
            sb.appendLine(
                listOf(
                    Formatters.csvCell(b.billNumber),
                    Formatters.csvCell(Formatters.dateTime(b.timestamp)),
                    Formatters.csvCell(b.status),
                    Formatters.csvCell(b.paymentMethod),
                    Formatters.decimal(b.subtotal),
                    Formatters.decimal(b.discountAmount),
                    Formatters.decimal(b.netTotal),
                    Formatters.decimal(b.totalCost),
                    Formatters.decimal(profit)
                ).joinToString(",")
            )
        }
        sb.appendLine()
        sb.appendLine("Top Selling Items")
        sb.appendLine("Product Name,SKU,Qty Sold,Revenue")
        for (item in summary.topItems) {
            sb.appendLine(
                listOf(
                    Formatters.csvCell(item.productName),
                    Formatters.csvCell(item.sku),
                    item.qtySold.toString(),
                    Formatters.decimal(item.revenue)
                ).joinToString(",")
            )
        }

        val file = File(ensureExportDir(context), "sales_report_${Formatters.fileStamp()}.csv")
        file.writeText(sb.toString())
        shareFile(context, file, "text/csv", "Export Sales Report (CSV)")
    }

    fun exportSalesReportPdf(
        context: Context,
        summary: ReportSummaryData,
        settings: BusinessSettings
    ) {
        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
        val page = pdf.startPage(pageInfo)
        val canvas = page.canvas

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0D5C4B")
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 12f
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 15f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 12f
        }
        val rightBodyPaint = Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val linePaint = Paint().apply {
            color = Color.LTGRAY
            strokeWidth = 1f
        }

        val left = 40f
        val right = pageWidth - 40f
        var y = 54f

        canvas.drawText("${settings.shopName} — Sales & Profit Report", left, y, titlePaint)
        y += 22f
        canvas.drawText(
            "${summary.periodLabel} (${Formatters.shortDate(summary.startMs)} - ${Formatters.shortDate(summary.endMs)})",
            left,
            y,
            subPaint
        )
        y += 16f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 28f

        canvas.drawText("Financial Summary", left, y, sectionPaint)
        y += 22f
        val rows = listOf(
            "Total Completed Bills" to summary.totalBills.toString(),
            "Total Revenue" to Formatters.money(summary.totalRevenue, settings.currencySymbol),
            "Total Cost of Goods" to Formatters.money(summary.totalCost, settings.currencySymbol),
            "Net Profit" to Formatters.money(summary.netProfit, settings.currencySymbol),
            "Cash Sales" to Formatters.money(summary.cashRevenue, settings.currencySymbol),
            "Card Sales" to Formatters.money(summary.cardRevenue, settings.currencySymbol)
        )
        for ((label, value) in rows) {
            canvas.drawText(label, left, y, bodyPaint)
            canvas.drawText(value, right, y, rightBodyPaint)
            y += 20f
        }

        y += 16f
        canvas.drawLine(left, y, right, y, linePaint)
        y += 26f
        canvas.drawText("Top-Selling Items", left, y, sectionPaint)
        y += 22f

        for ((idx, item) in summary.topItems.take(15).withIndex()) {
            canvas.drawText("${idx + 1}. ${item.productName} (${item.qtySold} sold)", left, y, bodyPaint)
            canvas.drawText(Formatters.money(item.revenue, settings.currencySymbol), right, y, rightBodyPaint)
            y += 20f
            if (y > pageHeight - 60f) break
        }

        pdf.finishPage(page)
        val file = File(ensureExportDir(context), "sales_report_${Formatters.fileStamp()}.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Export Sales Report (PDF)")
    }
}
