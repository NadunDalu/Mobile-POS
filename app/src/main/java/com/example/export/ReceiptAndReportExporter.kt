package com.example.export

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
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
        val extraSpecHeight = billWithItems.items.count { !it.serviceDetails.isNullOrBlank() } * 14
        val estimatedHeight = (360 + billWithItems.items.size * 40 + extraSpecHeight).coerceAtLeast(480)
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
        val extraSpecHeight = billWithItems.items.count { !it.serviceDetails.isNullOrBlank() } * 28
        val height = (720 + billWithItems.items.size * 76 + extraSpecHeight).coerceAtLeast(920)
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
            if (!item.serviceDetails.isNullOrBlank()) {
                canvas.drawText(
                    item.serviceDetails.take(40),
                    pad + 8f,
                    y,
                    Paint(leftPaint).apply { color = Color.rgb(0, 105, 92); textSize = 9.5f }
                )
                y += 13f
            }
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

    const val XLSX_MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    fun writeReportPdfToUri(
        context: Context,
        uri: Uri,
        report: ReportDocument,
        settings: BusinessSettings
    ): Result<Unit> = runCatching {
        val resolver = context.contentResolver
        resolver.openOutputStream(uri)?.use { out ->
            PdfReportGenerator.writeReportPdf(context, report, settings, out)
        } ?: error("Could not open destination file for writing.")
    }

    fun writeReportXlsxToUri(
        context: Context,
        uri: Uri,
        report: ReportDocument,
        settings: BusinessSettings
    ): Result<Unit> = runCatching {
        val resolver = context.contentResolver
        resolver.openOutputStream(uri)?.use { out ->
            XlsxWorkbookGenerator.writeWorkbook(report, settings, out)
        } ?: error("Could not open destination file for writing.")
    }

    fun shareReportPdf(
        context: Context,
        report: ReportDocument,
        settings: BusinessSettings
    ): Result<Unit> = runCatching {
        val file = File(ensureExportDir(context), "${report.fileBaseName}.pdf")
        FileOutputStream(file).use { out ->
            PdfReportGenerator.writeReportPdf(context, report, settings, out)
        }
        shareFile(context, file, "application/pdf", "Share ${report.reportTitle} (PDF)")
    }

    fun shareReportXlsx(
        context: Context,
        report: ReportDocument,
        settings: BusinessSettings
    ): Result<Unit> = runCatching {
        val file = File(ensureExportDir(context), "${report.fileBaseName}.xlsx")
        FileOutputStream(file).use { out ->
            XlsxWorkbookGenerator.writeWorkbook(report, settings, out)
        }
        shareFile(context, file, XLSX_MIME_TYPE, "Share ${report.reportTitle} (Excel)")
    }

    fun printReport(
        context: Context,
        report: ReportDocument,
        settings: BusinessSettings
    ): Result<Unit> = runCatching {
        val activity = context.findActivity()
            ?: error("Printing requires an active screen context.")
        val printManager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
            ?: error("Print service is not available on this device.")

        val maxCols = report.sections.maxOfOrNull { it.columns.size } ?: 4
        val landscape = report.preferLandscape && maxCols >= 7
        val mediaSize = if (landscape) {
            PrintAttributes.MediaSize.ISO_A4.asLandscape()
        } else {
            PrintAttributes.MediaSize.ISO_A4.asPortrait()
        }
        val printAttrs = PrintAttributes.Builder()
            .setMediaSize(mediaSize)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()

        val jobName = "${settings.shopName} - ${report.reportTitle} (${report.dateRangeLabel})"
        printManager.print(
            jobName,
            ReportPrintDocumentAdapter(activity.applicationContext, report, settings),
            printAttrs
        )
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private class ReportPrintDocumentAdapter(
        private val appContext: Context,
        private val report: ReportDocument,
        private val settings: BusinessSettings
    ) : PrintDocumentAdapter() {

        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder("${report.fileBaseName}.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                .build()
            callback.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor?,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback
        ) {
            if (destination == null) {
                callback.onWriteFailed("No print destination available.")
                return
            }
            if (cancellationSignal?.isCanceled == true) {
                callback.onWriteCancelled()
                return
            }
            try {
                FileOutputStream(destination.fileDescriptor).use { out ->
                    PdfReportGenerator.writeReportPdf(appContext, report, settings, out)
                }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message ?: "Failed to generate print document.")
            }
        }
    }
}
