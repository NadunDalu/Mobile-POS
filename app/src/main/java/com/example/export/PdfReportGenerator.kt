package com.example.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.R
import com.example.data.preferences.BusinessSettings
import com.example.util.Formatters
import java.io.OutputStream
import java.text.DecimalFormat
import kotlin.math.max
import kotlin.math.min

/**
 * Generates crisp, multi-page A4 business PDF reports with company logo,
 * branded header, KPI summary cards, alternating-row tables, repeating headers
 * on page breaks, totals rows, LKR currency formatting, and "Page X of Y" footers.
 */
object PdfReportGenerator {

    private val EMERALD = Color.parseColor("#0D5C4B")
    private val EMERALD_LIGHT = Color.parseColor("#ECFDF5")
    private val EMERALD_TOTAL = Color.parseColor("#D2F4EA")
    private val SLATE_DARK = Color.parseColor("#0F172A")
    private val SLATE_MID = Color.parseColor("#475569")
    private val SLATE_LIGHT = Color.parseColor("#64748B")
    private val BORDER = Color.parseColor("#CBD5E1")
    private val BORDER_LIGHT = Color.parseColor("#E2E8F0")
    private val ZEBRA_BG = Color.parseColor("#F8FAFC")
    private val SUCCESS_TEXT = Color.parseColor("#15803D")
    private val SUCCESS_BG = Color.parseColor("#DCFCE7")
    private val WARNING_TEXT = Color.parseColor("#C2410C")
    private val WARNING_BG = Color.parseColor("#FFEDD5")
    private val DANGER_TEXT = Color.parseColor("#DC2626")
    private val DANGER_BG = Color.parseColor("#FEE2E2")

    private val numFmt = DecimalFormat("#,##0.00")
    private val intFmt = DecimalFormat("#,##0")

    fun writeReportPdf(
        context: Context,
        report: ReportDocument,
        settings: BusinessSettings,
        outputStream: OutputStream
    ) {
        val maxCols = report.sections.maxOfOrNull { it.columns.size } ?: 4
        val landscape = report.preferLandscape && maxCols >= 7
        val pageWidth = if (landscape) 842 else 595
        val pageHeight = if (landscape) 595 else 842

        val logo = loadLogoBitmap(context)
        try {
            // Pass 1: fast layout pass to calculate exact total page count for "Page X of Y"
            val totalPages = renderDocument(
                pdf = null,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                totalPages = 1,
                report = report,
                settings = settings,
                logo = logo
            )

            // Pass 2: draw pages sequentially straight to PdfDocument
            val pdf = PdfDocument()
            try {
                renderDocument(
                    pdf = pdf,
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                    totalPages = totalPages,
                    report = report,
                    settings = settings,
                    logo = logo
                )
                pdf.writeTo(outputStream)
            } finally {
                pdf.close()
            }
        } finally {
            logo?.recycle()
        }
    }

    private fun loadLogoBitmap(context: Context): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            val raw = BitmapFactory.decodeResource(context.resources, R.drawable.pos_app_icon_fg_1797242225181, opts)
                ?: return null
            val scaled = Bitmap.createScaledBitmap(raw, 128, 128, true)
            if (scaled != raw) raw.recycle()
            scaled
        } catch (_: Exception) {
            null
        }
    }

    private fun renderDocument(
        pdf: PdfDocument?,
        pageWidth: Int,
        pageHeight: Int,
        totalPages: Int,
        report: ReportDocument,
        settings: BusinessSettings,
        logo: Bitmap?
    ): Int {
        val marginX = 32f
        val contentWidth = pageWidth - marginX * 2f
        val rightX = pageWidth - marginX
        val footerReserved = 36f
        val maxY = pageHeight - footerReserved

        val sansNormal = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val sansBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        val shopNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 16.5f
            typeface = sansBold
        }
        val shopMetaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D1FAE5")
            textSize = 8.8f
            typeface = sansNormal
        }
        val reportTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15f
            typeface = sansBold
            textAlign = Paint.Align.RIGHT
        }
        val reportSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D1FAE5")
            textSize = 8.8f
            typeface = sansNormal
            textAlign = Paint.Align.RIGHT
        }
        val sectionTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = EMERALD
            textSize = 11.5f
            typeface = sansBold
        }
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SLATE_LIGHT
            textSize = 7.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
        }
        val kpiLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SLATE_MID
            textSize = 7.6f
            typeface = sansBold
        }
        val kpiValuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SLATE_DARK
            textSize = 11.5f
            typeface = sansBold
        }
        val kpiSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SLATE_LIGHT
            textSize = 7.0f
            typeface = sansNormal
        }
        val thPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 7.6f
            typeface = sansBold
        }
        val tdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SLATE_DARK
            textSize = 7.4f
            typeface = sansNormal
        }
        val tdBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SLATE_DARK
            textSize = 7.6f
            typeface = sansBold
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SLATE_LIGHT
            textSize = 7.5f
            typeface = sansNormal
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
            color = BORDER
        }

        var pageNum = 0
        var activePage: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f

        fun finishCurrentPage() {
            val c = canvas
            if (c != null) {
                val fy = pageHeight - 20f
                strokePaint.color = BORDER_LIGHT
                strokePaint.strokeWidth = 0.7f
                c.drawLine(marginX, pageHeight - 31f, rightX, pageHeight - 31f, strokePaint)

                footerPaint.textAlign = Paint.Align.LEFT
                c.drawText(
                    truncateToWidth("${settings.shopName}  •  ${report.reportTitle}", footerPaint, contentWidth * 0.45f),
                    marginX,
                    fy,
                    footerPaint
                )
                footerPaint.textAlign = Paint.Align.CENTER
                c.drawText(
                    "Generated ${Formatters.dateTime(report.generatedAtMs)}",
                    pageWidth / 2f,
                    fy,
                    footerPaint
                )
                footerPaint.textAlign = Paint.Align.RIGHT
                footerPaint.color = SLATE_MID
                c.drawText("Page $pageNum of $totalPages", rightX, fy, footerPaint)
                footerPaint.color = SLATE_LIGHT
            }
            if (pdf != null && activePage != null) {
                pdf.finishPage(activePage!!)
                activePage = null
                canvas = null
            }
        }

        fun startNewPage(isFirstPage: Boolean) {
            if (pageNum > 0) finishCurrentPage()
            pageNum++
            if (pdf != null) {
                val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create()
                activePage = pdf.startPage(info)
                canvas = activePage!!.canvas
                canvas!!.drawColor(Color.WHITE)
            }
            val c = canvas
            if (isFirstPage) {
                val bannerHeight = 82f
                if (c != null) {
                    fillPaint.color = EMERALD
                    c.drawRect(0f, 0f, pageWidth.toFloat(), bannerHeight, fillPaint)
                    // Subtle warm amber bottom accent stripe
                    fillPaint.color = Color.parseColor("#D97706")
                    c.drawRect(0f, bannerHeight, pageWidth.toFloat(), bannerHeight + 2.8f, fillPaint)

                    // Logo badge
                    val logoSize = 46f
                    val logoX = marginX
                    val logoY = 18f
                    val logoRect = RectF(logoX, logoY, logoX + logoSize, logoY + logoSize)
                    fillPaint.color = Color.WHITE
                    c.drawRoundRect(logoRect, 9f, 9f, fillPaint)
                    if (logo != null) {
                        val saveCount = c.save()
                        val clip = Path().apply {
                            addRoundRect(logoRect, 9f, 9f, Path.Direction.CW)
                        }
                        c.clipPath(clip)
                        c.drawBitmap(logo, null, logoRect, Paint(Paint.FILTER_BITMAP_FLAG))
                        c.restoreToCount(saveCount)
                    } else {
                        val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            typeface = sansBold
                            color = EMERALD
                            textSize = 18f
                            textAlign = Paint.Align.CENTER
                        }
                        val initial = settings.shopName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "S"
                        c.drawText(initial, logoRect.centerX(), logoRect.centerY() + 6f, mono)
                    }

                    // Shop details (left)
                    val infoX = logoX + logoSize + 12f
                    val maxShopW = contentWidth * 0.48f
                    c.drawText(truncateToWidth(settings.shopName, shopNamePaint, maxShopW), infoX, 34f, shopNamePaint)
                    var metaY = 48f
                    if (settings.address.isNotBlank()) {
                        c.drawText(truncateToWidth(settings.address, shopMetaPaint, maxShopW), infoX, metaY, shopMetaPaint)
                        metaY += 12f
                    }
                    val contactParts = buildList {
                        if (settings.phone.isNotBlank()) add("Tel: ${settings.phone}")
                        add("Currency: ${report.currencyCode}")
                    }.joinToString("  •  ")
                    c.drawText(truncateToWidth(contactParts, shopMetaPaint, maxShopW), infoX, metaY, shopMetaPaint)

                    // Report details (right)
                    c.drawText(report.reportTitle, rightX, 32f, reportTitlePaint)
                    c.drawText(report.subtitle, rightX, 47f, reportSubPaint)
                    c.drawText("Period: ${report.dateRangeLabel}", rightX, 60f, reportSubPaint)
                    c.drawText("Generated: ${Formatters.dateTime(report.generatedAtMs)}", rightX, 72f, reportSubPaint)
                }
                y = bannerHeight + 18f
            } else {
                // Slim repeated running header for continuation pages
                val headerH = 38f
                if (c != null) {
                    fillPaint.color = EMERALD_LIGHT
                    c.drawRect(0f, 0f, pageWidth.toFloat(), headerH, fillPaint)
                    fillPaint.color = EMERALD
                    c.drawRect(0f, headerH, pageWidth.toFloat(), headerH + 1.2f, fillPaint)

                    val leftHead = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sansBold; color = EMERALD; textSize = 9.5f; textAlign = Paint.Align.LEFT }
                    val rightHead = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sansNormal; color = SLATE_MID; textSize = 8.2f; textAlign = Paint.Align.RIGHT }
                    c.drawText("${settings.shopName}  —  ${report.reportTitle}", marginX, 24f, leftHead)
                    c.drawText("${report.subtitle}  |  ${report.dateRangeLabel}", rightX, 24f, rightHead)
                }
                y = headerH + 18f
            }
        }

        // Start Page 1
        startNewPage(isFirstPage = true)

        // Draw KPI Summary Cards grid
        if (report.summaryCards.isNotEmpty()) {
            val colsPerRow = 4
            val gap = 8f
            val cardW = (contentWidth - gap * (colsPerRow - 1)) / colsPerRow
            val cardH = 49f

            val cardRows = report.summaryCards.chunked(colsPerRow)
            for (rowCards in cardRows) {
                if (y + cardH > maxY) startNewPage(isFirstPage = false)
                val c = canvas
                if (c != null) {
                    rowCards.forEachIndexed { idx, card ->
                        val cx = marginX + idx * (cardW + gap)
                        val rect = RectF(cx, y, cx + cardW, y + cardH)
                        fillPaint.color = Color.WHITE
                        c.drawRoundRect(rect, 6f, 6f, fillPaint)
                        strokePaint.color = BORDER_LIGHT
                        strokePaint.strokeWidth = 0.8f
                        c.drawRoundRect(rect, 6f, 6f, strokePaint)

                        // Left accent stripe
                        val accentColor = when (card.tone) {
                            ReportTone.PRIMARY -> EMERALD
                            ReportTone.SUCCESS -> SUCCESS_TEXT
                            ReportTone.WARNING -> WARNING_TEXT
                            ReportTone.DANGER -> DANGER_TEXT
                            ReportTone.NEUTRAL -> Color.parseColor("#94A3B8")
                        }
                        fillPaint.color = accentColor
                        val stripe = RectF(cx, y, cx + 3.2f, y + cardH)
                        c.drawRoundRect(stripe, 2f, 2f, fillPaint)

                        val tx = cx + 9f
                        val maxTextW = cardW - 14f
                        c.drawText(truncateToWidth(card.label.uppercase(), kpiLabelPaint, maxTextW), tx, y + 14f, kpiLabelPaint)
                        kpiValuePaint.color = if (card.tone == ReportTone.DANGER) DANGER_TEXT else if (card.tone == ReportTone.SUCCESS) SUCCESS_TEXT else SLATE_DARK
                        c.drawText(truncateToWidth(card.value, kpiValuePaint, maxTextW), tx, y + 30f, kpiValuePaint)
                        if (card.subtitle.isNotBlank()) {
                            c.drawText(truncateToWidth(card.subtitle, kpiSubPaint, maxTextW), tx, y + 42f, kpiSubPaint)
                        }
                    }
                }
                y += cardH + gap
            }
            y += 6f
        }

        // Draw Table Sections
        for (section in report.sections) {
            val cols = section.columns
            if (cols.isEmpty()) continue
            val totalWeight = cols.sumOf { it.pdfWeight.toDouble() }.toFloat().coerceAtLeast(1f)
            val colWidths = cols.map { (it.pdfWeight / totalWeight) * contentWidth }

            val headerH = 22f
            val rowH = 18.5f
            val footerH = 21f
            val titleBlockH = 20f

            // Ensure section title + header + at least 1 row stay together
            if (y + titleBlockH + headerH + rowH > maxY) {
                startNewPage(isFirstPage = false)
            }

            fun drawSectionTitle() {
                val c = canvas
                if (c != null) {
                    c.drawText(section.title, marginX, y + 12f, sectionTitlePaint)
                    fillPaint.color = EMERALD
                    c.drawRect(marginX, y + 16f, marginX + 36f, y + 17.6f, fillPaint)
                }
                y += titleBlockH + 2f
            }

            fun drawTableHeader() {
                val c = canvas
                if (c != null) {
                    fillPaint.color = EMERALD
                    c.drawRect(marginX, y, rightX, y + headerH, fillPaint)
                    var cx = marginX
                    cols.forEachIndexed { idx, col ->
                        val cw = colWidths[idx]
                        thPaint.textAlign = when (col.align) {
                            ReportAlign.LEFT -> Paint.Align.LEFT
                            ReportAlign.CENTER -> Paint.Align.CENTER
                            ReportAlign.RIGHT -> Paint.Align.RIGHT
                        }
                        val tx = when (col.align) {
                            ReportAlign.LEFT -> cx + 4f
                            ReportAlign.CENTER -> cx + cw / 2f
                            ReportAlign.RIGHT -> cx + cw - 4f
                        }
                        c.drawText(truncateToWidth(col.header, thPaint, cw - 6f), tx, y + 14f, thPaint)
                        cx += cw
                    }
                }
                y += headerH
            }

            drawSectionTitle()
            drawTableHeader()

            if (section.rows.isEmpty()) {
                val c = canvas
                if (c != null) {
                    fillPaint.color = ZEBRA_BG
                    c.drawRect(marginX, y, rightX, y + 26f, fillPaint)
                    strokePaint.color = BORDER_LIGHT
                    c.drawRect(marginX, y, rightX, y + 26f, strokePaint)
                    val emptyP = Paint(tdPaint).apply { color = SLATE_LIGHT; textAlign = Paint.Align.CENTER }
                    c.drawText(section.emptyMessage, pageWidth / 2f, y + 16f, emptyP)
                }
                y += 32f
            } else {
                section.rows.forEachIndexed { rowIdx, row ->
                    if (y + rowH > maxY) {
                        startNewPage(isFirstPage = false)
                        drawTableHeader()
                    }
                    val c = canvas
                    if (c != null) {
                        if (rowIdx % 2 == 1) {
                            fillPaint.color = ZEBRA_BG
                            c.drawRect(marginX, y, rightX, y + rowH, fillPaint)
                        }
                        var cx = marginX
                        cols.forEachIndexed { colIdx, col ->
                            val cw = colWidths[colIdx]
                            val cell = row.getOrNull(colIdx) ?: ReportCellValue.Blank
                            val formatted = formatPdfCell(cell, col.type, report.currencyCode)

                            if (col.type == ReportColumnType.STATUS && formatted.isNotBlank()) {
                                val (bg, fg) = statusColors(formatted)
                                val pillW = min(cw - 6f, tdBoldPaint.measureText(formatted) + 8f).coerceAtLeast(24f)
                                val pillLeft = cx + (cw - pillW) / 2f
                                val pillRect = RectF(pillLeft, y + 3.2f, pillLeft + pillW, y + rowH - 3.2f)
                                fillPaint.color = bg
                                c.drawRoundRect(pillRect, 3f, 3f, fillPaint)
                                val sp = Paint(tdBoldPaint).apply {
                                    color = fg
                                    textSize = 6.2f
                                    textAlign = Paint.Align.CENTER
                                }
                                c.drawText(truncateToWidth(formatted, sp, pillW - 3f), pillRect.centerX(), y + 11.8f, sp)
                            } else {
                                tdPaint.textAlign = when (col.align) {
                                    ReportAlign.LEFT -> Paint.Align.LEFT
                                    ReportAlign.CENTER -> Paint.Align.CENTER
                                    ReportAlign.RIGHT -> Paint.Align.RIGHT
                                }
                                val tx = when (col.align) {
                                    ReportAlign.LEFT -> cx + 4f
                                    ReportAlign.CENTER -> cx + cw / 2f
                                    ReportAlign.RIGHT -> cx + cw - 4f
                                }
                                tdPaint.color = if (col.type == ReportColumnType.CURRENCY && (cell as? ReportCellValue.DoubleVal)?.value?.let { it < 0 } == true) {
                                    DANGER_TEXT
                                } else SLATE_DARK
                                c.drawText(truncateToWidth(formatted, tdPaint, cw - 6f), tx, y + 12.2f, tdPaint)
                            }
                            cx += cw
                        }
                        strokePaint.color = BORDER_LIGHT
                        strokePaint.strokeWidth = 0.5f
                        c.drawLine(marginX, y + rowH, rightX, y + rowH, strokePaint)
                    }
                    y += rowH
                }

                // Footer Totals row
                val hasTotals = section.footerLabel != null && cols.any { it.footerFormula != FooterFormulaType.NONE }
                if (hasTotals) {
                    if (y + footerH > maxY) {
                        startNewPage(isFirstPage = false)
                        drawTableHeader()
                    }
                    val c = canvas
                    if (c != null) {
                        fillPaint.color = EMERALD_TOTAL
                        c.drawRect(marginX, y, rightX, y + footerH, fillPaint)
                        strokePaint.color = EMERALD
                        strokePaint.strokeWidth = 1.2f
                        c.drawLine(marginX, y, rightX, y, strokePaint)
                        c.drawLine(marginX, y + footerH, rightX, y + footerH, strokePaint)

                        var cx = marginX
                        cols.forEachIndexed { colIdx, col ->
                            val cw = colWidths[colIdx]
                            if (colIdx == 0) {
                                tdBoldPaint.textAlign = Paint.Align.LEFT
                                tdBoldPaint.color = EMERALD
                                c.drawText(section.footerLabel ?: "TOTAL", cx + 4f, y + 13.5f, tdBoldPaint)
                            } else if (col.footerFormula != FooterFormulaType.NONE) {
                                val total = computeColumnTotal(section, colIdx, col)
                                val label = when (col.type) {
                                    ReportColumnType.INTEGER -> intFmt.format(total.toLong())
                                    ReportColumnType.CURRENCY -> "${report.currencyCode} ${numFmt.format(total)}"
                                    ReportColumnType.DECIMAL -> numFmt.format(total)
                                    else -> numFmt.format(total)
                                }
                                tdBoldPaint.textAlign = Paint.Align.RIGHT
                                tdBoldPaint.color = SLATE_DARK
                                c.drawText(truncateToWidth(label, tdBoldPaint, cw - 5f), cx + cw - 4f, y + 13.5f, tdBoldPaint)
                            }
                            cx += cw
                        }
                    }
                    y += footerH
                }
            }

            if (!section.notes.isNullOrBlank()) {
                if (y + 14f > maxY) startNewPage(isFirstPage = false)
                canvas?.drawText(truncateToWidth(section.notes, notePaint, contentWidth), marginX, y + 11f, notePaint)
                y += 14f
            }
            y += 16f
        }

        // End document footer on last page
        finishCurrentPage()
        return max(1, pageNum)
    }

    private fun computeColumnTotal(section: ReportTableSection, colIdx: Int, col: ReportColumn): Double {
        return when (col.footerFormula) {
            FooterFormulaType.NONE -> 0.0
            FooterFormulaType.SUM -> section.rows.sumOf { row ->
                numericValue(row.getOrNull(colIdx))
            }
            FooterFormulaType.SUM_IF_STATUS -> {
                val filterIdx = col.statusFilterColumnIndex
                val target = col.statusFilterValue
                section.rows.sumOf { row ->
                    val statusCell = (row.getOrNull(filterIdx) as? ReportCellValue.Text)?.value.orEmpty()
                    if (statusCell.equals(target, ignoreCase = true)) numericValue(row.getOrNull(colIdx)) else 0.0
                }
            }
        }
    }

    private fun numericValue(cell: ReportCellValue?): Double = when (cell) {
        is ReportCellValue.DoubleVal -> cell.value
        is ReportCellValue.IntVal -> cell.value.toDouble()
        else -> 0.0
    }

    private fun formatPdfCell(cell: ReportCellValue, type: ReportColumnType, currencyCode: String): String = when (cell) {
        is ReportCellValue.Blank -> ""
        is ReportCellValue.Text -> cell.value
        is ReportCellValue.IntVal -> intFmt.format(cell.value)
        is ReportCellValue.DoubleVal -> when (type) {
            ReportColumnType.CURRENCY -> "$currencyCode ${numFmt.format(cell.value)}"
            ReportColumnType.PERCENT -> ReportDataBuilder.formatPercent(cell.value)
            ReportColumnType.INTEGER -> intFmt.format(cell.value.toLong())
            else -> numFmt.format(cell.value)
        }
    }

    private fun statusColors(status: String): Pair<Int, Int> {
        return when (status.uppercase()) {
            "COMPLETED", "IN STOCK" -> SUCCESS_BG to SUCCESS_TEXT
            "LOW STOCK" -> WARNING_BG to WARNING_TEXT
            "VOIDED", "OUT OF STOCK" -> DANGER_BG to DANGER_TEXT
            else -> ZEBRA_BG to SLATE_MID
        }
    }

    private fun truncateToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (maxWidth <= 4f || text.isEmpty()) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) {
            end--
        }
        return text.substring(0, max(1, end)) + ellipsis
    }
}
