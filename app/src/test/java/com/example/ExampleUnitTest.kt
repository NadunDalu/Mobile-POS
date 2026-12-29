package com.example

import com.example.data.local.BillEntity
import com.example.data.local.BillItemEntity
import com.example.data.local.BillStatus
import com.example.data.local.BillWithItems
import com.example.data.local.CategoryEntity
import com.example.data.local.ItemType
import com.example.data.local.PaymentMethod
import com.example.data.local.PosDao
import com.example.data.local.ProductEntity
import com.example.data.local.ServiceCategory
import com.example.data.preferences.BusinessSettings
import com.example.data.repository.CartLineDraft
import com.example.data.repository.PosRepository
import com.example.export.ReportDataBuilder
import com.example.export.XlsxWorkbookGenerator
import com.example.printing.EscPosBuilder
import com.example.util.Formatters
import com.example.util.ProductIdGenerator
import com.example.viewmodel.CartUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class ExampleUnitTest {

    @Test
    fun `product id generator creates expected category prefix and short codes`() {
        assertEquals("STN", ProductIdGenerator.suggestCategoryPrefix("Stationery"))
        assertEquals("ELE", ProductIdGenerator.suggestCategoryPrefix("Electronics"))
        assertEquals("STN2", ProductIdGenerator.suggestCategoryPrefix("Stationery", setOf("STN")))

        assertEquals("ATBP", ProductIdGenerator.generateProductShortCode("Atlas Blue Pen"))
        assertEquals("MOUS", ProductIdGenerator.generateProductShortCode("Mouse"))
        assertEquals("KEYB", ProductIdGenerator.generateProductShortCode("Keyboard"))
        assertEquals("CEBT", ProductIdGenerator.generateProductShortCode("Ceylon Black Tea 200g"))

        val id1 = ProductIdGenerator.generateNextProductId("STN", "Atlas Blue Pen", emptyList())
        assertEquals("STN-ATBP-001", id1)

        val id2 = ProductIdGenerator.generateNextProductId("STN", "Atlas Blue Pen", listOf(id1))
        assertEquals("STN-ATBP-002", id2)

        assertEquals("ELE-MOUS-001", ProductIdGenerator.generateNextProductId("ELE", "Mouse", emptyList()))
        assertEquals("ELE-KEYB-001", ProductIdGenerator.generateNextProductId("ELE", "Keyboard", listOf("ELE-MOUS-001")))
    }

    @Test
    fun `category management enforces unique names prefixes and transactional reassignment on delete`() = runTest {
        val fakeDao = InMemoryPosDao()
        val repo = PosRepository(fakeDao)

        val stn = repo.createCategory("Stationery", "stn").getOrThrow()
        assertEquals("STN", stn.prefix)

        val ele = repo.createCategory("Electronics", "ELE").getOrThrow()

        // Duplicate name & prefix rejected (case-insensitive)
        assertTrue(repo.createCategory("stationery", "STA").isFailure)
        assertTrue(repo.createCategory("Office Supplies", "stn").isFailure)

        val pen = repo.saveNewProductAutoId(
            name = "Atlas Blue Pen",
            category = stn,
            costPrice = 20.0,
            sellingPrice = 40.0,
            stockQty = 50,
            lowStockThreshold = 5,
            barcode = "4792014006017"
        ).getOrThrow()
        assertEquals("STN-ATBP-001", pen.sku)

        // Rename category propagates to product.category while preserving Product ID
        val renamed = repo.updateCategory(stn, "Office Stationery", "STN").getOrThrow()
        val penAfterRename = fakeDao.getProductByIdSync(pen.id)!!
        assertEquals("Office Stationery", penAfterRename.category)
        assertEquals("STN-ATBP-001", penAfterRename.sku)

        // Deleting assigned category without reassignment fails
        assertTrue(repo.deleteCategory(renamed, reassignTo = null).isFailure)
        assertEquals(2, fakeDao.getAllCategoriesSync().size)

        // Deleting with reassignment moves product and deletes source category
        assertTrue(repo.deleteCategory(renamed, reassignTo = ele).isSuccess)
        val penAfterReassign = fakeDao.getProductByIdSync(pen.id)!!
        assertEquals(ele.id, penAfterReassign.categoryId)
        assertEquals("Electronics", penAfterReassign.category)
        assertEquals("STN-ATBP-001", penAfterReassign.sku)
        assertEquals(1, fakeDao.getAllCategoriesSync().size)
    }

    @Test
    fun `barcode registration allows multiple null barcodes and rejects duplicate barcodes`() = runTest {
        val fakeDao = InMemoryPosDao()
        val repo = PosRepository(fakeDao)

        val stn = repo.createCategory("Stationery", "STN").getOrThrow()

        // First product with barcode
        val p1 = repo.saveNewProductAutoId("Atlas Blue Pen", stn, 20.0, 40.0, 10, 2, " 1234567890123 ").getOrThrow()
        assertEquals("1234567890123", p1.barcode)
        assertEquals("STN-ATBP-001", p1.sku)

        // Second product with same barcode is rejected
        val dup = repo.saveNewProductAutoId("Atlas Black Pen", stn, 20.0, 40.0, 10, 2, "1234567890123")
        assertTrue(dup.isFailure)

        // Multiple products without barcode (null / blank) succeed
        val pNoBc1 = repo.saveNewProductAutoId("Loose Eraser", stn, 10.0, 20.0, 25, 5, null).getOrThrow()
        val pNoBc2 = repo.saveNewProductAutoId("Sharpener", stn, 15.0, 30.0, 15, 5, "   ").getOrThrow()
        assertNull(pNoBc1.barcode)
        assertNull(pNoBc2.barcode)

        // Lookup trims whitespace and finds product
        assertEquals(p1.id, repo.findProductByBarcode("  1234567890123  ")?.id)
        assertNull(repo.findProductByBarcode("9999999999999"))

        // Updating another product to a conflicting barcode is rejected
        val badUpdate = repo.updateExistingProduct(pNoBc1.copy(barcode = "1234567890123"))
        assertTrue(badUpdate.isFailure)
    }

    @Test
    fun `cart calculations compute item discount, cart percentage discount, and cash change`() {
        val prod = ProductEntity(
            id = 1L,
            name = "Coffee",
            sku = "BEV-COFF-001",
            category = "Beverages",
            costPrice = 200.0,
            sellingPrice = 300.0,
            stockQty = 10
        )
        val state = CartUiState(
            lines = listOf(CartLineDraft(product = prod, quantity = 2, itemDiscount = 50.0)),
            cartDiscountValue = 10.0,
            isCartDiscountPercent = true,
            paymentMethod = PaymentMethod.CASH,
            cashTenderedText = "600"
        )
        // Gross = 600, item discount = 50 -> 550, cart 10% = 55 -> net = 495, change = 105
        assertEquals(600.0, state.subtotal, 0.001)
        assertEquals(105.0, state.totalDiscount, 0.001)
        assertEquals(495.0, state.netTotal, 0.001)
        assertEquals(105.0, state.changeDue, 0.001)
        assertTrue(state.isCashSufficient)
    }

    @Test
    fun `pos repository deducts stock on sale and restores stock on void`() = runTest {
        val fakeDao = InMemoryPosDao()
        val repo = PosRepository(fakeDao)

        val prodId = repo.saveProduct(
            ProductEntity(
                name = "Basmati Rice",
                sku = "RIC-01",
                category = "Groceries",
                costPrice = 300.0,
                sellingPrice = 400.0,
                stockQty = 12,
                lowStockThreshold = 4
            )
        )
        val saved = fakeDao.getProductByIdSync(prodId)!!
        assertEquals("GRO-BARI-001", saved.sku)

        val saleRes = repo.completeSale(
            cartItems = listOf(CartLineDraft(product = saved, quantity = 5, itemDiscount = 100.0)),
            cartLevelDiscount = 50.0,
            paymentMethod = PaymentMethod.CASH,
            amountTendered = 2000.0,
            cashierUsername = "owner"
        )
        assertTrue(saleRes.isSuccess)
        val bill = saleRes.getOrThrow()
        assertEquals(2000.0, bill.bill.subtotal, 0.001)
        assertEquals(150.0, bill.bill.discountAmount, 0.001)
        assertEquals(1850.0, bill.bill.netTotal, 0.001)
        assertEquals(1500.0, bill.bill.totalCost, 0.001)
        assertEquals(150.0, bill.bill.changeAmount, 0.001)

        // Stock deducted from 12 -> 7
        assertEquals(7, fakeDao.getProductByIdSync(prodId)!!.stockQty)

        // ESC/POS bytes contain shop name & bill number
        val esc58 = EscPosBuilder.buildBillReceipt(bill, BusinessSettings(shopName = "City Mart", printerWidthMm = 58))
        val esc80 = EscPosBuilder.buildBillReceipt(bill, BusinessSettings(shopName = "City Mart", printerWidthMm = 80))
        val text58 = String(esc58, Charsets.US_ASCII)
        val text80 = String(esc80, Charsets.US_ASCII)
        assertTrue(text58.contains("City Mart"))
        assertTrue(text58.contains(bill.bill.billNumber))
        assertTrue(text80.contains("NET TOTAL"))

        // Voiding restores stock 7 -> 12
        val voidRes = repo.voidBill(bill.bill.id)
        assertTrue(voidRes.isSuccess)
        assertEquals(BillStatus.VOIDED, fakeDao.getBillWithItemsSync(bill.bill.id)!!.bill.status)
        assertEquals(12, fakeDao.getProductByIdSync(prodId)!!.stockQty)
    }

    @Test
    fun `pos repository rejects sale exceeding stock`() = runTest {
        val fakeDao = InMemoryPosDao()
        val repo = PosRepository(fakeDao)

        val prodId = repo.saveProduct(
            ProductEntity(
                name = "Milk",
                sku = "MLK-1",
                category = "Dairy",
                costPrice = 200.0,
                sellingPrice = 280.0,
                stockQty = 3
            )
        )
        val saved = fakeDao.getProductByIdSync(prodId)!!
        val res = repo.completeSale(
            cartItems = listOf(CartLineDraft(product = saved, quantity = 4, itemDiscount = 0.0)),
            cartLevelDiscount = 0.0,
            paymentMethod = PaymentMethod.CARD,
            amountTendered = 0.0,
            cashierUsername = "owner"
        )
        assertTrue(res.isFailure)
        assertEquals(3, fakeDao.getProductByIdSync(prodId)!!.stockQty)
    }

    @Test
    fun `formatters escape csv and format currency`() {
        assertEquals("Rs. 1,250.00", Formatters.money(1250.0, "Rs."))
        assertEquals("\"Tea, \"\"Ceylon\"\"\"", Formatters.csvCell("Tea, \"Ceylon\""))
    }

    @Test
    fun `report data builder resolves LKR and produces valid multi-sheet reports excluding voided totals`() {
        assertEquals("LKR", ReportDataBuilder.resolveCurrencyCode("Rs."))
        assertEquals("LKR", ReportDataBuilder.resolveCurrencyCode("lkr"))
        assertEquals("LKR", ReportDataBuilder.resolveCurrencyCode(""))
        assertEquals("USD", ReportDataBuilder.resolveCurrencyCode("USD"))

        val ts = 1_765_000_000_000L
        val prod1 = ProductEntity(
            id = 1L, name = "Tea & Coffee <Mix>", sku = "BEV-TACM-001", category = "Beverages",
            costPrice = 200.0, sellingPrice = 350.0, stockQty = 2, lowStockThreshold = 5, barcode = "4790001"
        )
        val prod2 = ProductEntity(
            id = 2L, name = "Rice \"Premium\" 1kg", sku = "GRO-RICE-001", category = "Groceries",
            costPrice = 300.0, sellingPrice = 420.0, stockQty = 20, lowStockThreshold = 5
        )
        val billOk = BillWithItems(
            bill = BillEntity(
                id = 1L, billNumber = "INV-20261206-0001", timestamp = ts,
                subtotal = 700.0, discountAmount = 50.0, netTotal = 650.0, totalCost = 400.0,
                paymentMethod = PaymentMethod.CASH, amountTendered = 1000.0, changeAmount = 350.0,
                status = BillStatus.COMPLETED, cashierUsername = "owner"
            ),
            items = listOf(
                BillItemEntity(
                    id = 1L, billId = 1L, productId = 1L, productName = prod1.name, sku = prod1.sku,
                    quantity = 2, unitCostPrice = 200.0, unitSellingPrice = 350.0, itemDiscount = 50.0, lineTotal = 650.0
                )
            )
        )
        val billVoid = BillWithItems(
            bill = BillEntity(
                id = 2L, billNumber = "INV-20261206-0002", timestamp = ts + 1000L,
                subtotal = 420.0, discountAmount = 0.0, netTotal = 420.0, totalCost = 300.0,
                paymentMethod = PaymentMethod.CARD, amountTendered = 420.0, changeAmount = 0.0,
                status = BillStatus.VOIDED, cashierUsername = "owner"
            ),
            items = listOf(
                BillItemEntity(
                    id = 2L, billId = 2L, productId = 2L, productName = prod2.name, sku = prod2.sku,
                    quantity = 1, unitCostPrice = 300.0, unitSellingPrice = 420.0, itemDiscount = 0.0, lineTotal = 420.0
                )
            )
        )
        val settings = BusinessSettings(shopName = "Nimal & Sons", address = "Colombo 07", phone = "011-2345678", currencySymbol = "Rs.")

        val salesReport = ReportDataBuilder.buildSalesProfitReport(
            billsInPeriod = listOf(billOk, billVoid),
            periodLabel = "Daily Report (Today)",
            startMs = ts,
            endMs = ts + 86_000_000L,
            settings = settings,
            generatedAtMs = ts
        )
        assertEquals("LKR", salesReport.currencyCode)
        assertEquals(5, salesReport.sections.size)
        assertEquals("Summary", salesReport.sections[0].sheetName)
        assertEquals("Transactions", salesReport.sections[1].sheetName)
        assertEquals("Top Products", salesReport.sections[2].sheetName)
        assertEquals("Daily Sales", salesReport.sections[3].sheetName)
        assertEquals("Revenue Mix", salesReport.sections[4].sheetName)
        assertEquals(2, salesReport.sections[1].rows.size) // Both listed for audit
        assertTrue(salesReport.summaryCards.first().value.contains("650.00")) // Only completed totaled

        val invReport = ReportDataBuilder.buildInventoryStockReport(listOf(prod1, prod2), "All Stock", false, settings, ts)
        assertEquals(2, invReport.sections.size)

        val lowReport = ReportDataBuilder.buildLowStockReport(listOf(prod1, prod2), settings, ts)
        assertEquals(1, lowReport.sections[0].rows.size)

        val txReport = ReportDataBuilder.buildTransactionsReport(listOf(billOk, billVoid), "Filtered", ts, ts, settings, ts)
        assertEquals(2, txReport.sections.size)

        val prodReport = ReportDataBuilder.buildProductSalesReport(listOf(billOk, billVoid), listOf(prod1, prod2), "Daily", ts, ts, settings, ts)
        assertEquals(1, prodReport.sections[0].rows.size)

        // Generate real .xlsx bytes and verify ZIP entries + strict XML parsing + OOXML features
        val out = ByteArrayOutputStream()
        XlsxWorkbookGenerator.writeWorkbook(salesReport, settings, out)
        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entries[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                entry = zis.nextEntry
            }
        }
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("_rels/.rels"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/styles.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet1.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet2.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet3.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet4.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet5.xml"))

        // Parse EVERY xml entry with a strict DOM parser
        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val builder = dbf.newDocumentBuilder()
        entries.forEach { (name, xml) ->
            builder.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
        }

        val stylesXml = entries.getValue("xl/styles.xml")
        assertTrue(stylesXml.contains("LKR "))
        val txSheetXml = entries.getValue("xl/worksheets/sheet2.xml")
        assertTrue(txSheetXml.contains("state=\"frozen\""))
        assertTrue(txSheetXml.contains("<autoFilter ref="))
        assertTrue(txSheetXml.contains("<f>SUMIF("))
        val dailySheetXml = entries.getValue("xl/worksheets/sheet4.xml")
        assertTrue(dailySheetXml.contains("<f>SUM("))
        assertTrue(entries.getValue("xl/worksheets/sheet3.xml").contains("Tea &amp; Coffee &lt;Mix&gt;"))

        // Verify column letter and sheet name deduplication helpers
        assertEquals("A", XlsxWorkbookGenerator.colLetter(0))
        assertEquals("Z", XlsxWorkbookGenerator.colLetter(25))
        assertEquals("AA", XlsxWorkbookGenerator.colLetter(26))
        val deduped = XlsxWorkbookGenerator.deduplicateSheetNames(listOf("Sales: 2026/12", "Sales: 2026/12"))
        assertEquals(2, deduped.toSet().size)
        assertTrue(deduped.all { it.length <= 31 })
    }

    @Test
    fun `mixed physical and service transaction deducts only physical stock and reports separate revenue`() = runTest {
        val fakeDao = InMemoryPosDao()
        val repo = PosRepository(fakeDao)

        val stn = repo.createCategory("Stationery", "STN").getOrThrow()
        val prt = repo.createCategory("Printing", "PRT").getOrThrow()
        val phc = repo.createCategory("Photocopy", "PHC").getOrThrow()
        val svc = repo.createCategory("Services", "SVC").getOrThrow()

        val crBook = repo.saveNewProductAutoId(
            name = "CR Book", category = stn, costPrice = 200.0, sellingPrice = 320.0,
            stockQty = 10, lowStockThreshold = 3, barcode = null
        ).getOrThrow()
        val atlasPen = repo.saveNewProductAutoId(
            name = "Atlas Blue Pen", category = stn, costPrice = 20.0, sellingPrice = 40.0,
            stockQty = 20, lowStockThreshold = 5, barcode = null
        ).getOrThrow()

        val bwCopy = repo.saveNewProductAutoId(
            name = "Black & White Photocopy", category = phc, costPrice = 4.0, sellingPrice = 15.0,
            stockQty = 0, lowStockThreshold = 0, barcode = null,
            itemType = ItemType.SERVICE, serviceCategory = ServiceCategory.PHOTOCOPY,
            unitLabel = "copy", defaultPaperSize = "A4", defaultPrintType = "B&W", defaultSides = "Single-sided"
        ).getOrThrow()
        val colorPrint = repo.saveNewProductAutoId(
            name = "Colour Printing", category = prt, costPrice = 25.0, sellingPrice = 80.0,
            stockQty = 0, lowStockThreshold = 0, barcode = null,
            itemType = ItemType.SERVICE, serviceCategory = ServiceCategory.PRINTING,
            unitLabel = "page", defaultPaperSize = "A4", defaultPrintType = "Colour", defaultSides = "Single-sided"
        ).getOrThrow()
        val binding = repo.saveNewProductAutoId(
            name = "Spiral Binding", category = svc, costPrice = 60.0, sellingPrice = 200.0,
            stockQty = 0, lowStockThreshold = 0, barcode = null,
            itemType = ItemType.SERVICE, serviceCategory = ServiceCategory.OTHER, unitLabel = "book"
        ).getOrThrow()

        // Services with stockQty = 0 must NOT trigger low-stock alerts
        val allProducts = fakeDao.getAllCategoriesSync()
        assertEquals(4, allProducts.size)
        val lowReport = ReportDataBuilder.buildLowStockReport(
            listOf(crBook, atlasPen, bwCopy, colorPrint, binding), BusinessSettings()
        )
        assertEquals(0, lowReport.sections[0].rows.size)

        // Inventory report must exclude services (only 2 physical SKUs)
        val invReport = ReportDataBuilder.buildInventoryStockReport(
            listOf(crBook, atlasPen, bwCopy, colorPrint, binding), "All Stock", false, BusinessSettings()
        )
        assertEquals(2, invReport.sections[0].rows.size)

        // Mixed cart:
        // 2 × CR Book = 640
        // 5 × Atlas Blue Pen = 200
        // 25 × Black & White Photocopy @ 15 = 375
        // 10 × Colour Printing @ custom 70 (A4 • Colour • Double-sided) = 700
        // 1 × Spiral Binding @ 200 = 200
        // Total = 640 + 200 + 375 + 700 + 200 = 2,115.00
        val cartLines = listOf(
            CartLineDraft(lineId = "p_${crBook.id}", product = crBook, quantity = 2, itemDiscount = 0.0),
            CartLineDraft(lineId = "p_${atlasPen.id}", product = atlasPen, quantity = 5, itemDiscount = 0.0),
            CartLineDraft(
                lineId = "s_${bwCopy.id}_1", product = bwCopy, quantity = 25, itemDiscount = 0.0,
                serviceDetails = "A4 • B&W • Single-sided"
            ),
            CartLineDraft(
                lineId = "s_${colorPrint.id}_2", product = colorPrint, quantity = 10, itemDiscount = 0.0,
                unitPriceOverride = 70.0, serviceDetails = "A4 • Colour • Double-sided"
            ),
            CartLineDraft(
                lineId = "s_${binding.id}_3", product = binding, quantity = 1, itemDiscount = 0.0,
                serviceDetails = "A4 • Ring"
            )
        )
        val saleRes = repo.completeSale(
            cartItems = cartLines,
            cartLevelDiscount = 0.0,
            paymentMethod = PaymentMethod.CASH,
            amountTendered = 2500.0,
            cashierUsername = "owner"
        )
        assertTrue(saleRes.isSuccess)
        val bill = saleRes.getOrThrow()
        assertEquals(2115.0, bill.bill.netTotal, 0.001)
        assertEquals(385.0, bill.bill.changeAmount, 0.001)

        // Verify selective stock deduction
        assertEquals(8, fakeDao.getProductByIdSync(crBook.id)!!.stockQty)
        assertEquals(15, fakeDao.getProductByIdSync(atlasPen.id)!!.stockQty)
        assertEquals(0, fakeDao.getProductByIdSync(bwCopy.id)!!.stockQty)
        assertEquals(0, fakeDao.getProductByIdSync(colorPrint.id)!!.stockQty)
        assertEquals(0, fakeDao.getProductByIdSync(binding.id)!!.stockQty)

        // Verify ESC/POS receipt contains sanitized ASCII service details
        val escText = String(EscPosBuilder.buildBillReceipt(bill, BusinessSettings(shopName = "Bookshop", printerWidthMm = 80)), Charsets.US_ASCII)
        assertTrue(escText.contains("A4 | Colour | Double-sided"))

        // Verify revenue breakdown
        val breakdown = ReportDataBuilder.calculateRevenueBreakdown(listOf(bill))
        assertEquals(840.0, breakdown.productSales, 0.001)
        assertEquals(700.0, breakdown.printingRevenue, 0.001)
        assertEquals(375.0, breakdown.photocopyRevenue, 0.001)
        assertEquals(200.0, breakdown.otherServiceRevenue, 0.001)
        assertEquals(1275.0, breakdown.totalServiceRevenue, 0.001)
        assertEquals(2115.0, breakdown.totalRevenue, 0.001)

        // Verify Sales & Profit XLSX includes Revenue Mix worksheet and parses strictly
        val salesReport = ReportDataBuilder.buildSalesProfitReport(
            billsInPeriod = listOf(bill),
            periodLabel = "Daily Report (Today)",
            startMs = bill.bill.timestamp - 1000L,
            endMs = bill.bill.timestamp + 1000L,
            settings = BusinessSettings(shopName = "Bookshop", currencySymbol = "Rs.")
        )
        val mixSheet = salesReport.sections.find { it.sheetName == "Revenue Mix" }!!
        assertEquals(4, mixSheet.rows.size)
        val xlsxOut = ByteArrayOutputStream()
        XlsxWorkbookGenerator.writeWorkbook(salesReport, BusinessSettings(shopName = "Bookshop"), xlsxOut)
        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val parser = dbf.newDocumentBuilder()
        var foundRevenueMixXml = false
        ZipInputStream(ByteArrayInputStream(xlsxOut.toByteArray())).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val xml = zis.readBytes().toString(Charsets.UTF_8)
                parser.parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
                if (entry.name == "xl/worksheets/sheet5.xml" && xml.contains("Photocopy Revenue")) {
                    foundRevenueMixXml = true
                }
                entry = zis.nextEntry
            }
        }
        assertTrue(foundRevenueMixXml)

        // Verify void restores ONLY physical stock
        assertTrue(repo.voidBill(bill.bill.id).isSuccess)
        assertEquals(10, fakeDao.getProductByIdSync(crBook.id)!!.stockQty)
        assertEquals(20, fakeDao.getProductByIdSync(atlasPen.id)!!.stockQty)
        assertEquals(0, fakeDao.getProductByIdSync(bwCopy.id)!!.stockQty)
        assertEquals(0, fakeDao.getProductByIdSync(colorPrint.id)!!.stockQty)
        assertEquals(0, fakeDao.getProductByIdSync(binding.id)!!.stockQty)
    }
}

private class InMemoryPosDao : PosDao {
    private val categoriesFlow = MutableStateFlow<List<CategoryEntity>>(emptyList())
    private val productsFlow = MutableStateFlow<List<ProductEntity>>(emptyList())
    private val billsFlow = MutableStateFlow<List<BillWithItems>>(emptyList())
    private var nextCatId = 1L
    private var nextProdId = 1L
    private var nextBillId = 1L
    private var nextItemId = 1L

    // Categories
    override fun observeAllCategories(): Flow<List<CategoryEntity>> = categoriesFlow
    override suspend fun getAllCategoriesSync(): List<CategoryEntity> = categoriesFlow.value.sortedBy { it.name }
    override suspend fun getCategoryByIdSync(id: Long): CategoryEntity? = categoriesFlow.value.find { it.id == id }
    override suspend fun getCategoryByNameSync(name: String): CategoryEntity? =
        categoriesFlow.value.find { it.name.equals(name, ignoreCase = true) }
    override suspend fun getCategoryByPrefixSync(prefix: String): CategoryEntity? =
        categoriesFlow.value.find { it.prefix.equals(prefix, ignoreCase = true) }

    override suspend fun countProductsInCategorySync(categoryId: Long, categoryName: String): Int =
        productsFlow.value.count { it.categoryId == categoryId || it.category.equals(categoryName, ignoreCase = true) }

    override suspend fun insertCategory(category: CategoryEntity): Long {
        if (getCategoryByNameSync(category.name) != null || getCategoryByPrefixSync(category.prefix) != null) {
            throw IllegalStateException("Duplicate category name or prefix")
        }
        val id = if (category.id == 0L) nextCatId++ else category.id
        categoriesFlow.value = categoriesFlow.value + category.copy(id = id)
        return id
    }

    override suspend fun updateCategory(category: CategoryEntity) {
        categoriesFlow.value = categoriesFlow.value.map { if (it.id == category.id) category else it }
    }

    override suspend fun deleteCategory(category: CategoryEntity) {
        categoriesFlow.value = categoriesFlow.value.filterNot { it.id == category.id }
    }

    override suspend fun syncProductCategoryName(categoryId: Long, oldCategoryName: String, newCategoryName: String) {
        productsFlow.value = productsFlow.value.map {
            if (it.categoryId == categoryId || it.category.equals(oldCategoryName, ignoreCase = true)) {
                it.copy(category = newCategoryName)
            } else it
        }
    }

    override suspend fun reassignProductsCategory(
        sourceCategoryId: Long,
        sourceCategoryName: String,
        targetCategoryId: Long,
        targetCategoryName: String,
        updatedAt: Long
    ) {
        productsFlow.value = productsFlow.value.map {
            if (it.categoryId == sourceCategoryId || it.category.equals(sourceCategoryName, ignoreCase = true)) {
                it.copy(categoryId = targetCategoryId, category = targetCategoryName, updatedAt = updatedAt)
            } else it
        }
    }

    // Products
    override fun observeAllProducts(): Flow<List<ProductEntity>> = productsFlow
    override fun observeLowStockProducts(): Flow<List<ProductEntity>> =
        productsFlow.map { list -> list.filter { it.itemType == ItemType.PHYSICAL && it.stockQty <= it.lowStockThreshold } }
    override fun observeLowStockCount(): Flow<Int> =
        observeLowStockProducts().map { it.size }
    override suspend fun getProductByIdSync(id: Long): ProductEntity? =
        productsFlow.value.find { it.id == id }
    override suspend fun getProductBySkuSync(sku: String): ProductEntity? =
        productsFlow.value.find { it.sku.equals(sku, ignoreCase = true) }
    override suspend fun getProductByBarcodeSync(barcode: String): ProductEntity? =
        productsFlow.value.find { it.barcode == barcode }

    override suspend fun getProductIdsMatchingPrefixSync(pattern: String): List<String> {
        val prefix = pattern.removeSuffix("%").uppercase()
        return productsFlow.value.map { it.sku }.filter { it.uppercase().startsWith(prefix) }
    }

    override suspend fun getProductCountSync(): Int = productsFlow.value.size
    override suspend fun getServiceCountSync(): Int = productsFlow.value.count { it.itemType == ItemType.SERVICE }

    override suspend fun insertProduct(product: ProductEntity): Long {
        if (product.sku.isNotBlank() && getProductBySkuSync(product.sku) != null) {
            throw IllegalStateException("Duplicate SKU: ${product.sku}")
        }
        if (product.barcode != null && getProductByBarcodeSync(product.barcode) != null) {
            throw IllegalStateException("Duplicate barcode: ${product.barcode}")
        }
        val id = if (product.id == 0L) nextProdId++ else product.id
        val saved = product.copy(id = id)
        productsFlow.value = productsFlow.value.filterNot { it.id == id } + saved
        return id
    }

    override suspend fun insertProducts(products: List<ProductEntity>) {
        products.forEach { insertProduct(it) }
    }

    override suspend fun updateProduct(product: ProductEntity) {
        productsFlow.value = productsFlow.value.map { if (it.id == product.id) product else it }
    }

    override suspend fun deleteProduct(product: ProductEntity) {
        productsFlow.value = productsFlow.value.filterNot { it.id == product.id }
    }

    override suspend fun adjustStockAtomic(productId: Long, delta: Int, updatedAt: Long): Int {
        val existing = getProductByIdSync(productId) ?: return 0
        val newQty = existing.stockQty + delta
        if (newQty < 0) return 0
        updateProduct(existing.copy(stockQty = newQty, updatedAt = updatedAt))
        return 1
    }

    // Bills
    override fun observeAllBillsWithItems(): Flow<List<BillWithItems>> = billsFlow
    override fun observeBillsInRange(startMs: Long, endMs: Long): Flow<List<BillWithItems>> =
        billsFlow.map { list -> list.filter { it.bill.timestamp in startMs..endMs } }

    override suspend fun getBillWithItemsSync(billId: Long): BillWithItems? =
        billsFlow.value.find { it.bill.id == billId }

    override suspend fun countBillsInRangeSync(startMs: Long, endMs: Long): Int =
        billsFlow.value.count { it.bill.timestamp in startMs..endMs }

    override suspend fun insertBill(bill: BillEntity): Long {
        val id = nextBillId++
        val saved = bill.copy(id = id)
        billsFlow.value = listOf(BillWithItems(saved, emptyList())) + billsFlow.value
        return id
    }

    override suspend fun insertBillItems(items: List<BillItemEntity>) {
        if (items.isEmpty()) return
        val billId = items.first().billId
        val numbered = items.map { it.copy(id = nextItemId++) }
        billsFlow.value = billsFlow.value.map { entry ->
            if (entry.bill.id == billId) entry.copy(items = entry.items + numbered) else entry
        }
    }

    override suspend fun updateBillStatus(billId: Long, status: String) {
        billsFlow.value = billsFlow.value.map { entry ->
            if (entry.bill.id == billId) entry.copy(bill = entry.bill.copy(status = status)) else entry
        }
    }
}
