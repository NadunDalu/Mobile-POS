package com.example.printing

import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.preferences.BusinessSettings
import com.example.util.Formatters
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

object EscPosBuilder {
    private val ESC_INIT = byteArrayOf(0x1B, 0x40)
    private val ALIGN_LEFT = byteArrayOf(0x1B, 0x61, 0x00)
    private val ALIGN_CENTER = byteArrayOf(0x1B, 0x61, 0x01)
    private val BOLD_ON = byteArrayOf(0x1B, 0x45, 0x01)
    private val BOLD_OFF = byteArrayOf(0x1B, 0x45, 0x00)
    private val SIZE_NORMAL = byteArrayOf(0x1D, 0x21, 0x00)
    private val SIZE_DOUBLE_HEIGHT = byteArrayOf(0x1D, 0x21, 0x01)
    private val FEED_3 = byteArrayOf(0x1B, 0x64, 0x03)
    private val CUT_PAPER = byteArrayOf(0x1D, 0x56, 0x41, 0x10)

    fun buildBillReceipt(billWithItems: BillWithItems, settings: BusinessSettings): ByteArray {
        val cols = if (settings.printerWidthMm == 80) 48 else 32
        val divider = "-".repeat(cols)
        val doubleDivider = "=".repeat(cols)
        val bill = billWithItems.bill
        val out = ByteArrayOutputStream()

        fun writeLine(text: String = "") {
            out.write(text.toByteArray(StandardCharsets.US_ASCII))
            out.write('\n'.code)
        }

        out.write(ESC_INIT)
        out.write(ALIGN_CENTER)
        out.write(BOLD_ON)
        out.write(SIZE_DOUBLE_HEIGHT)
        writeLine(settings.shopName.take(cols))
        out.write(SIZE_NORMAL)
        out.write(BOLD_OFF)

        if (settings.address.isNotBlank()) writeLine(settings.address.take(cols))
        if (settings.phone.isNotBlank()) writeLine("Tel: ${settings.phone}".take(cols))
        if (bill.status == BillStatus.VOIDED) {
            out.write(BOLD_ON)
            writeLine("*** VOIDED BILL ***")
            out.write(BOLD_OFF)
        }

        out.write(ALIGN_LEFT)
        writeLine(divider)
        writeLine("Bill: ${bill.billNumber}")
        writeLine("Date: ${Formatters.dateTime(bill.timestamp)}")
        writeLine(twoCol("Cashier: ${bill.cashierUsername}", bill.paymentMethod, cols))
        writeLine(divider)

        val itemColWidth = cols - 14
        writeLine(
            "Item".padEnd(itemColWidth) +
                "Qty".padStart(4) +
                "Total".padStart(10)
        )
        writeLine(divider)

        for (item in billWithItems.items) {
            val name = item.productName.take(itemColWidth)
            val qtyStr = item.quantity.toString().padStart(4)
            val totalStr = Formatters.decimal(item.lineTotal).padStart(10)
            writeLine(name.padEnd(itemColWidth) + qtyStr + totalStr)
            if (!item.serviceDetails.isNullOrBlank()) {
                val cleanDetails = item.serviceDetails
                    .replace("•", "|")
                    .replace("–", "-")
                    .replace("—", "-")
                    .take(cols - 2)
                writeLine("  $cleanDetails")
            }
            val unitText = "  @ ${Formatters.decimal(item.unitSellingPrice)}" +
                if (item.itemDiscount > 0.0) " (-${Formatters.decimal(item.itemDiscount)})" else ""
            writeLine(unitText.take(cols))
        }

        writeLine(divider)
        writeLine(twoCol("Subtotal", Formatters.money(bill.subtotal, settings.currencySymbol), cols))
        if (bill.discountAmount > 0.0) {
            writeLine(twoCol("Discount", "-${Formatters.money(bill.discountAmount, settings.currencySymbol)}", cols))
        }
        writeLine(doubleDivider)
        out.write(BOLD_ON)
        writeLine(twoCol("NET TOTAL", Formatters.money(bill.netTotal, settings.currencySymbol), cols))
        out.write(BOLD_OFF)
        writeLine(doubleDivider)

        writeLine(twoCol("Paid (${bill.paymentMethod})", Formatters.money(bill.amountTendered, settings.currencySymbol), cols))
        if (bill.paymentMethod == "CASH") {
            writeLine(twoCol("Change", Formatters.money(bill.changeAmount, settings.currencySymbol), cols))
        }

        writeLine("")
        out.write(ALIGN_CENTER)
        writeLine(settings.receiptFooter.take(cols))
        writeLine(Formatters.dateTime(bill.timestamp))
        out.write(FEED_3)
        out.write(CUT_PAPER)
        return out.toByteArray()
    }

    fun buildTestPrint(settings: BusinessSettings): ByteArray {
        val cols = if (settings.printerWidthMm == 80) 48 else 32
        val divider = "-".repeat(cols)
        val out = ByteArrayOutputStream()

        fun writeLine(text: String = "") {
            out.write(text.toByteArray(StandardCharsets.US_ASCII))
            out.write('\n'.code)
        }

        out.write(ESC_INIT)
        out.write(ALIGN_CENTER)
        out.write(BOLD_ON)
        out.write(SIZE_DOUBLE_HEIGHT)
        writeLine(settings.shopName.take(cols))
        out.write(SIZE_NORMAL)
        out.write(BOLD_OFF)
        writeLine("PRINTER TEST (${settings.printerWidthMm}mm)")
        out.write(ALIGN_LEFT)
        writeLine(divider)
        writeLine(twoCol("Sample Item A x2", Formatters.money(640.0, settings.currencySymbol), cols))
        writeLine(twoCol("Sample Item B x1", Formatters.money(180.0, settings.currencySymbol), cols))
        writeLine(divider)
        out.write(BOLD_ON)
        writeLine(twoCol("TOTAL", Formatters.money(820.0, settings.currencySymbol), cols))
        out.write(BOLD_OFF)
        writeLine(divider)
        out.write(ALIGN_CENTER)
        writeLine(settings.receiptFooter.take(cols))
        writeLine("Connection Verified!")
        out.write(FEED_3)
        out.write(CUT_PAPER)
        return out.toByteArray()
    }

    private fun twoCol(left: String, right: String, width: Int): String {
        val maxLeft = (width - right.length - 1).coerceAtLeast(1)
        val trimmedLeft = left.take(maxLeft)
        val spaces = (width - trimmedLeft.length - right.length).coerceAtLeast(1)
        return trimmedLeft + " ".repeat(spaces) + right
    }
}
