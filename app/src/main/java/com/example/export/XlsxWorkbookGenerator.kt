package com.example.export

import com.example.data.preferences.BusinessSettings
import com.example.util.Formatters
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Dependency-free, streaming OpenXML (.xlsx) workbook generator compatible with
 * Microsoft Excel, Google Sheets, and LibreOffice on Android API 24+.
 *
 * Features:
 * - Multiple worksheets for multi-section reports
 * - Styled Emerald banner headers, bold column headers, alternating zebra rows
 * - Status-colored cells (Completed, Voided, In Stock, Low Stock, Out of Stock)
 * - LKR currency formatting, percentages, integers, and dates
 * - AutoFilter on header rows & frozen header panes
 * - Explicit column widths & A4 landscape print page setup
 * - Live Excel SUM / SUMIF formulas with cached calculated values
 */
object XlsxWorkbookGenerator {

    // Style indices defined in styles.xml (cellXfs)
    private const val STYLE_DEFAULT = 0
    private const val STYLE_BANNER_TITLE = 1
    private const val STYLE_BANNER_META = 2
    private const val STYLE_SECTION_SUB = 3
    private const val STYLE_HEADER_LEFT = 4
    private const val STYLE_HEADER_CENTER = 5
    private const val STYLE_HEADER_RIGHT = 6
    private const val STYLE_TEXT_WHITE = 7
    private const val STYLE_TEXT_ZEBRA = 8
    private const val STYLE_INT_WHITE = 9
    private const val STYLE_INT_ZEBRA = 10
    private const val STYLE_CUR_WHITE = 11
    private const val STYLE_CUR_ZEBRA = 12
    private const val STYLE_PCT_WHITE = 13
    private const val STYLE_PCT_ZEBRA = 14
    private const val STYLE_DEC_WHITE = 15
    private const val STYLE_DEC_ZEBRA = 16
    private const val STYLE_CENTER_WHITE = 17
    private const val STYLE_CENTER_ZEBRA = 18
    private const val STYLE_STATUS_OK = 19
    private const val STYLE_STATUS_WARN = 20
    private const val STYLE_STATUS_ERR = 21
    private const val STYLE_TOTAL_LABEL = 22
    private const val STYLE_TOTAL_INT = 23
    private const val STYLE_TOTAL_CUR = 24
    private const val STYLE_TOTAL_DEC = 25
    private const val STYLE_NOTE = 26

    fun writeWorkbook(
        report: ReportDocument,
        settings: BusinessSettings,
        outputStream: OutputStream
    ) {
        val sheets = if (report.sections.isNotEmpty()) {
            deduplicateSheetNames(report.sections.map { it.sheetName })
        } else {
            listOf("Report")
        }

        val buffered = BufferedOutputStream(outputStream, 16 * 1024)
        val zip = ZipOutputStream(buffered)
        try {
            // 1. [Content_Types].xml
            writeEntry(zip, "[Content_Types].xml", buildContentTypesXml(sheets.size))

            // 2. _rels/.rels
            writeEntry(zip, "_rels/.rels", buildRootRelsXml())

            // 3. docProps/core.xml
            writeEntry(zip, "docProps/core.xml", buildCorePropsXml(report, settings))

            // 4. xl/workbook.xml
            writeEntry(zip, "xl/workbook.xml", buildWorkbookXml(sheets))

            // 5. xl/_rels/workbook.xml.rels
            writeEntry(zip, "xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(sheets.size))

            // 6. xl/styles.xml (custom currency format using report.currencyCode)
            writeEntry(zip, "xl/styles.xml", buildStylesXml(report.currencyCode))

            // 7. xl/worksheets/sheet{i}.xml
            if (report.sections.isEmpty()) {
                writeEntry(
                    zip,
                    "xl/worksheets/sheet1.xml",
                    buildEmptySheetXml(report, settings)
                )
            } else {
                report.sections.forEachIndexed { idx, section ->
                    val entry = ZipEntry("xl/worksheets/sheet${idx + 1}.xml")
                    zip.putNextEntry(entry)
                    val writer = zip.bufferedWriter(Charsets.UTF_8)
                    streamWorksheetXml(writer, report, settings, section)
                    writer.flush()
                    zip.closeEntry()
                }
            }
        } finally {
            zip.finish()
            zip.flush()
            buffered.flush()
        }
    }

    private fun writeEntry(zip: ZipOutputStream, path: String, content: String) {
        zip.putNextEntry(ZipEntry(path))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun buildContentTypesXml(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>""")
        append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        for (i in 1..sheetCount) {
            append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        append("""</Types>""")
    }

    private fun buildRootRelsXml(): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
            """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>""" +
            """</Relationships>"""

    private fun buildCorePropsXml(report: ReportDocument, settings: BusinessSettings): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(report.generatedAtMs))
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" """ +
            """xmlns:dc="http://purl.org/dc/elements/1.1/" """ +
            """xmlns:dcterms="http://purl.org/dc/terms/" """ +
            """xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">""" +
            """<dc:title>${escXml(report.reportTitle)}</dc:title>""" +
            """<dc:creator>${escXml(settings.shopName)}</dc:creator>""" +
            """<dc:description>${escXml("${report.subtitle} | ${report.dateRangeLabel}")}</dc:description>""" +
            """<dcterms:created xsi:type="dcterms:W3CDTF">$iso</dcterms:created>""" +
            """<dcterms:modified xsi:type="dcterms:W3CDTF">$iso</dcterms:modified>""" +
            """</cp:coreProperties>"""
    }

    private fun buildWorkbookXml(sheetNames: List<String>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """)
        append("""xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        append("""<sheets>""")
        sheetNames.forEachIndexed { idx, name ->
            append("""<sheet name="${escXml(name)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
        }
        append("""</sheets>""")
        append("""<calcPr calcId="191029" fullCalcOnLoad="1"/>""")
        append("""</workbook>""")
    }

    private fun buildWorkbookRelsXml(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (i in 1..sheetCount) {
            append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""")
        }
        append("""<Relationship Id="rId${sheetCount + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        append("""</Relationships>""")
    }

    private fun buildStylesXml(currencyCode: String): String {
        val safeCurrency = currencyCode.replace("\"", "").replace(Regex("[<>;&]"), "").ifBlank { "LKR" }
        // numFmtId >= 164 are custom formats
        val curFmtCode = escXml("\"$safeCurrency \"#,##0.00;\"$safeCurrency \"-#,##0.00;\"$safeCurrency \"0.00")
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <numFmts count="4">
    <numFmt numFmtId="164" formatCode="$curFmtCode"/>
    <numFmt numFmtId="165" formatCode="#,##0"/>
    <numFmt numFmtId="166" formatCode="#,##0.00"/>
    <numFmt numFmtId="167" formatCode="0.0%"/>
  </numFmts>
  <fonts count="8">
    <font><sz val="10"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><b/><sz val="14"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><sz val="9.5"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="10"/><color rgb="FF0F172A"/><name val="Calibri"/></font>
    <font><b/><sz val="9.5"/><color rgb="FF15803D"/><name val="Calibri"/></font>
    <font><b/><sz val="9.5"/><color rgb="FFC2410C"/><name val="Calibri"/></font>
    <font><b/><sz val="9.5"/><color rgb="FFDC2626"/><name val="Calibri"/></font>
  </fonts>
  <fills count="9">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF0D5C4B"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFECFDF5"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFF4F7F9"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFD2F4EA"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFDCFCE7"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFFEDD5"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFFEE2E2"/></patternFill></fill>
  </fills>
  <borders count="4">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FFE2E8F0"/></left>
      <right style="thin"><color rgb="FFE2E8F0"/></right>
      <top style="thin"><color rgb="FFE2E8F0"/></top>
      <bottom style="thin"><color rgb="FFE2E8F0"/></bottom>
      <diagonal/>
    </border>
    <border>
      <left style="thin"><color rgb="FF0D5C4B"/></left>
      <right style="thin"><color rgb="FF0D5C4B"/></right>
      <top style="thin"><color rgb="FF0D5C4B"/></top>
      <bottom style="medium"><color rgb="FF0D5C4B"/></bottom>
      <diagonal/>
    </border>
    <border>
      <left style="thin"><color rgb="FF94A3B8"/></left>
      <right style="thin"><color rgb="FF94A3B8"/></right>
      <top style="thin"><color rgb="FF0D5C4B"/></top>
      <bottom style="double"><color rgb="FF0D5C4B"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="27">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment horizontal="left" vertical="center" indent="1"/></xf>
    <xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" indent="1" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="4" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="0" fontId="3" fillId="2" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="3" fillId="2" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="3" fillId="2" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="165" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="165" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="164" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="167" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="167" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="166" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="166" fontId="0" fillId="4" borderId="1" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="5" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="6" fillId="7" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="7" fillId="8" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center"/></xf>
    <xf numFmtId="0" fontId="4" fillId="5" borderId="3" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center"/></xf>
    <xf numFmtId="165" fontId="4" fillId="5" borderId="3" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="164" fontId="4" fillId="5" borderId="3" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="166" fontId="4" fillId="5" borderId="3" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" vertical="center"/></xf>
    <xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>
  </cellXfs>
</styleSheet>"""
    }

    private fun streamWorksheetXml(
        writer: java.io.BufferedWriter,
        report: ReportDocument,
        settings: BusinessSettings,
        section: ReportTableSection
    ) {
        val cols = section.columns
        val colCount = cols.size.coerceAtLeast(1)
        val lastColRef = colLetter(colCount - 1)
        val headerRowNum = 6
        val firstDataRowNum = headerRowNum + 1
        val lastDataRowNum = headerRowNum + section.rows.size

        writer.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        writer.write("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")

        // Freeze header row
        writer.write("""<sheetViews><sheetView workbookViewId="0" showGridLines="1">""")
        writer.write("""<pane ySplit="$headerRowNum" topLeftCell="A$firstDataRowNum" activePane="bottomLeft" state="frozen"/>""")
        writer.write("""</sheetView></sheetViews>""")

        writer.write("""<sheetFormatPr defaultRowHeight="19"/>""")

        // Column widths
        writer.write("""<cols>""")
        cols.forEachIndexed { idx, col ->
            val colIdx = idx + 1
            val w = String.format(Locale.US, "%.1f", col.excelWidth.coerceIn(7.0, 50.0))
            writer.write("""<col min="$colIdx" max="$colIdx" width="$w" customWidth="1"/>""")
        }
        writer.write("""</cols>""")

        writer.write("""<sheetData>""")

        // Row 1: Shop Name & Report Title Banner
        writer.write("""<row r="1" ht="30" customHeight="1">""")
        for (c in 0 until colCount) {
            val text = if (c == 0) "${settings.shopName}  —  ${report.reportTitle}" else ""
            writeInlineStringCell(writer, "${colLetter(c)}1", STYLE_BANNER_TITLE, text)
        }
        writer.write("""</row>""")

        // Row 2: Contact Details & Period Metadata
        val contact = buildList {
            if (settings.address.isNotBlank()) add(settings.address)
            if (settings.phone.isNotBlank()) add("Tel: ${settings.phone}")
            add("Currency: ${report.currencyCode}")
        }.joinToString("  |  ")
        writer.write("""<row r="2" ht="20" customHeight="1">""")
        for (c in 0 until colCount) {
            val text = if (c == 0) contact else ""
            writeInlineStringCell(writer, "${colLetter(c)}2", STYLE_BANNER_META, text)
        }
        writer.write("""</row>""")

        // Row 3: Report subtitle / Date Range / Generated timestamp
        val rangeLine = "${report.subtitle}  |  Period: ${report.dateRangeLabel}  |  Generated: ${Formatters.dateTime(report.generatedAtMs)}"
        writer.write("""<row r="3" ht="20" customHeight="1">""")
        for (c in 0 until colCount) {
            val text = if (c == 0) rangeLine else ""
            writeInlineStringCell(writer, "${colLetter(c)}3", STYLE_BANNER_META, text)
        }
        writer.write("""</row>""")

        // Row 4: Section title
        writer.write("""<row r="4" ht="22" customHeight="1">""")
        writeInlineStringCell(writer, "A4", STYLE_SECTION_SUB, section.title)
        writer.write("""</row>""")

        // Row 5: Blank spacer
        writer.write("""<row r="5" ht="8" customHeight="1"/>""")

        // Row 6: Table Column Headers
        writer.write("""<row r="$headerRowNum" ht="25" customHeight="1">""")
        cols.forEachIndexed { idx, col ->
            val style = when (col.align) {
                ReportAlign.LEFT -> STYLE_HEADER_LEFT
                ReportAlign.CENTER -> STYLE_HEADER_CENTER
                ReportAlign.RIGHT -> STYLE_HEADER_RIGHT
            }
            writeInlineStringCell(writer, "${colLetter(idx)}$headerRowNum", style, col.header)
        }
        writer.write("""</row>""")

        // Data Rows
        section.rows.forEachIndexed { rowIdx, row ->
            val rNum = firstDataRowNum + rowIdx
            val zebra = rowIdx % 2 == 1
            writer.write("""<row r="$rNum" ht="19" customHeight="1">""")
            cols.forEachIndexed { colIdx, col ->
                val ref = "${colLetter(colIdx)}$rNum"
                val cell = row.getOrNull(colIdx) ?: ReportCellValue.Blank
                when (cell) {
                    is ReportCellValue.Blank -> {
                        writer.write("""<c r="$ref" s="${if (zebra) STYLE_TEXT_ZEBRA else STYLE_TEXT_WHITE}"/>""")
                    }
                    is ReportCellValue.IntVal -> {
                        val s = if (zebra) STYLE_INT_ZEBRA else STYLE_INT_WHITE
                        writer.write("""<c r="$ref" s="$s" t="n"><v>${cell.value}</v></c>""")
                    }
                    is ReportCellValue.DoubleVal -> {
                        val s = when (col.type) {
                            ReportColumnType.CURRENCY -> if (zebra) STYLE_CUR_ZEBRA else STYLE_CUR_WHITE
                            ReportColumnType.PERCENT -> if (zebra) STYLE_PCT_ZEBRA else STYLE_PCT_WHITE
                            ReportColumnType.INTEGER -> if (zebra) STYLE_INT_ZEBRA else STYLE_INT_WHITE
                            else -> if (zebra) STYLE_DEC_ZEBRA else STYLE_DEC_WHITE
                        }
                        val safeNum = if (cell.value.isFinite()) cell.value else 0.0
                        writer.write("""<c r="$ref" s="$s" t="n"><v>$safeNum</v></c>""")
                    }
                    is ReportCellValue.Text -> {
                        val style = when {
                            col.type == ReportColumnType.STATUS -> statusStyle(cell.value)
                            col.align == ReportAlign.CENTER -> if (zebra) STYLE_CENTER_ZEBRA else STYLE_CENTER_WHITE
                            else -> if (zebra) STYLE_TEXT_ZEBRA else STYLE_TEXT_WHITE
                        }
                        writeInlineStringCell(writer, ref, style, cell.value)
                    }
                }
            }
            writer.write("""</row>""")
        }

        // Totals Row with Excel formulas (SUM / SUMIF) + cached values
        val hasTotals = section.footerLabel != null && section.rows.isNotEmpty() && cols.any { it.footerFormula != FooterFormulaType.NONE }
        var nextRow = lastDataRowNum + 1
        if (hasTotals) {
            writer.write("""<row r="$nextRow" ht="23" customHeight="1">""")
            cols.forEachIndexed { colIdx, col ->
                val ref = "${colLetter(colIdx)}$nextRow"
                if (colIdx == 0) {
                    writeInlineStringCell(writer, ref, STYLE_TOTAL_LABEL, section.footerLabel ?: "TOTAL")
                } else if (col.footerFormula != FooterFormulaType.NONE) {
                    val colL = colLetter(colIdx)
                    val formula = when (col.footerFormula) {
                        FooterFormulaType.SUM -> "SUM($colL$firstDataRowNum:$colL$lastDataRowNum)"
                        FooterFormulaType.SUM_IF_STATUS -> {
                            val statusColL = colLetter(col.statusFilterColumnIndex)
                            val target = col.statusFilterValue.replace("\"", "\"\"")
                            "SUMIF($statusColL$firstDataRowNum:$statusColL$lastDataRowNum,\"$target\",$colL$firstDataRowNum:$colL$lastDataRowNum)"
                        }
                        FooterFormulaType.NONE -> ""
                    }
                    val cached = computeColumnTotal(section, colIdx, col)
                    val style = when (col.type) {
                        ReportColumnType.INTEGER -> STYLE_TOTAL_INT
                        ReportColumnType.CURRENCY -> STYLE_TOTAL_CUR
                        else -> STYLE_TOTAL_DEC
                    }
                    writer.write("""<c r="$ref" s="$style" t="n"><f>${escXml(formula)}</f><v>$cached</v></c>""")
                } else {
                    writer.write("""<c r="$ref" s="$STYLE_TOTAL_LABEL"/>""")
                }
            }
            writer.write("""</row>""")
            nextRow++
        }

        // Notes Row
        if (!section.notes.isNullOrBlank()) {
            nextRow++
            writer.write("""<row r="$nextRow" ht="18" customHeight="1">""")
            writeInlineStringCell(writer, "A$nextRow", STYLE_NOTE, section.notes)
            writer.write("""</row>""")
        }

        writer.write("""</sheetData>""")

        // AutoFilter on header + data rows
        val filterEndRow = if (section.rows.isNotEmpty()) lastDataRowNum else headerRowNum
        writer.write("""<autoFilter ref="A$headerRowNum:$lastColRef$filterEndRow"/>""")

        // Merged banner rows
        if (colCount > 1) {
            writer.write("""<mergeCells count="4">""")
            writer.write("""<mergeCell ref="A1:${lastColRef}1"/>""")
            writer.write("""<mergeCell ref="A2:${lastColRef}2"/>""")
            writer.write("""<mergeCell ref="A3:${lastColRef}3"/>""")
            writer.write("""<mergeCell ref="A4:${lastColRef}4"/>""")
            writer.write("""</mergeCells>""")
        }

        // Page margins & A4 landscape print setup
        writer.write("""<pageMargins left="0.4" right="0.4" top="0.5" bottom="0.5" header="0.2" footer="0.2"/>""")
        writer.write("""<pageSetup paperSize="9" orientation="landscape" fitToWidth="1" fitToHeight="0"/>""")
        writer.write("""</worksheet>""")
    }

    private fun buildEmptySheetXml(report: ReportDocument, settings: BusinessSettings): String =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""" +
            """<row r="1"><c r="A1" s="$STYLE_BANNER_TITLE" t="inlineStr"><is><t>${escXml("${settings.shopName} - ${report.reportTitle}")}</t></is></c></row>""" +
            """<row r="2"><c r="A2" s="$STYLE_NOTE" t="inlineStr"><is><t>No records available.</t></is></c></row>""" +
            """</sheetData></worksheet>"""

    private fun writeInlineStringCell(writer: java.io.BufferedWriter, ref: String, style: Int, value: String) {
        writer.write("""<c r="$ref" s="$style" t="inlineStr"><is><t xml:space="preserve">${escXml(value)}</t></is></c>""")
    }

    private fun statusStyle(status: String): Int = when (status.uppercase(Locale.US)) {
        "COMPLETED", "IN STOCK" -> STYLE_STATUS_OK
        "LOW STOCK" -> STYLE_STATUS_WARN
        "VOIDED", "OUT OF STOCK" -> STYLE_STATUS_ERR
        else -> STYLE_CENTER_WHITE
    }

    private fun computeColumnTotal(section: ReportTableSection, colIdx: Int, col: ReportColumn): Double {
        return when (col.footerFormula) {
            FooterFormulaType.NONE -> 0.0
            FooterFormulaType.SUM -> section.rows.sumOf { row -> numericValue(row.getOrNull(colIdx)) }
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
        is ReportCellValue.DoubleVal -> if (cell.value.isFinite()) cell.value else 0.0
        is ReportCellValue.IntVal -> cell.value.toDouble()
        else -> 0.0
    }

    internal fun colLetter(zeroBasedIndex: Int): String {
        var n = zeroBasedIndex + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A' + rem))
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    internal fun deduplicateSheetNames(names: List<String>): List<String> {
        val used = mutableSetOf<String>()
        return names.map { raw ->
            val clean = raw
                .replace(Regex("[\\[\\]:*?/\\\\]"), " ")
                .trim()
                .ifBlank { "Sheet" }
                .take(31)
            var candidate = clean
            var counter = 2
            while (candidate.lowercase(Locale.US) in used) {
                val suffix = " $counter"
                candidate = clean.take(31 - suffix.length) + suffix
                counter++
            }
            used.add(candidate.lowercase(Locale.US))
            candidate
        }
    }

    internal fun escXml(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                '\t', '\n', '\r' -> sb.append(ch)
                else -> {
                    // Strip invalid XML 1.0 control characters
                    if (ch.code >= 0x20) sb.append(ch)
                }
            }
        }
        return sb.toString()
    }
}
