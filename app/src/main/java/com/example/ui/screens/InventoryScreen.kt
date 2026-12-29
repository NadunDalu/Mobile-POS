package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CategoryEntity
import com.example.data.local.ItemType
import com.example.data.local.PrintOptions
import com.example.data.local.ProductEntity
import com.example.data.local.ServiceCategory
import com.example.data.preferences.BusinessSettings
import com.example.export.ReportDataBuilder
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ReportExportChip
import com.example.ui.components.SearchableCategoryDropdown
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDangerContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.util.Formatters
import com.example.util.ProductIdGenerator
import com.example.viewmodel.BarcodeScanFeedback

private enum class InventoryFilter { ALL, PRODUCTS, SERVICES, LOW_STOCK }

@Composable
fun InventoryScreen(
    products: List<ProductEntity>,
    categoryEntities: List<CategoryEntity>,
    settings: BusinessSettings,
    initialLowStockOnly: Boolean,
    previewNextProductId: (CategoryEntity?, String) -> String,
    findProductByBarcode: (String) -> ProductEntity?,
    onRegisterNewProduct: (
        name: String,
        category: CategoryEntity,
        costPrice: Double,
        sellingPrice: Double,
        stockQty: Int,
        lowStockThreshold: Int,
        barcode: String?,
        itemType: String,
        serviceCategory: String?,
        unitLabel: String,
        defaultPaperSize: String?,
        defaultPrintType: String?,
        defaultSides: String?,
        onResult: (Boolean, String) -> Unit
    ) -> Unit,
    onUpdateProduct: (ProductEntity, onResult: (Boolean, String) -> Unit) -> Unit,
    onDeleteProduct: (ProductEntity) -> Unit,
    onRefillStock: (productId: Long, addedQty: Int) -> Unit,
    onLoadStarterCatalog: () -> Unit,
    onLoadStarterServices: () -> Unit,
    onNavigateToCategories: () -> Unit,
    onNotify: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember(initialLowStockOnly) {
        mutableStateOf(if (initialLowStockOnly) InventoryFilter.LOW_STOCK else InventoryFilter.ALL)
    }
    var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var prefillBarcodeForNew by remember { mutableStateOf<String?>(null) }
    var showAddEditDialog by remember { mutableStateOf(false) }
    var refillTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var refillScannedNote by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var showInventoryScanner by remember { mutableStateOf(false) }
    var showFormBarcodeScanner by remember { mutableStateOf(false) }
    var scannedBarcodeForForm by remember { mutableStateOf<String?>(null) }

    val physicalCount = remember(products) { products.count { !it.isService } }
    val serviceCount = remember(products) { products.count { it.isService } }
    val lowCount = remember(products) {
        products.count { !it.isService && it.stockQty <= it.lowStockThreshold }
    }

    val filtered = remember(products, searchQuery, activeFilter) {
        products.filter { prod ->
            val matchesFilter = when (activeFilter) {
                InventoryFilter.ALL -> true
                InventoryFilter.PRODUCTS -> !prod.isService
                InventoryFilter.SERVICES -> prod.isService
                InventoryFilter.LOW_STOCK -> !prod.isService && prod.stockQty <= prod.lowStockThreshold
            }
            val q = searchQuery.trim()
            val matchesSearch = q.isBlank() ||
                prod.name.contains(q, ignoreCase = true) ||
                prod.sku.contains(q, ignoreCase = true) ||
                prod.category.contains(q, ignoreCase = true) ||
                (prod.barcode?.contains(q, ignoreCase = true) == true) ||
                (prod.serviceCategory?.contains(q, ignoreCase = true) == true)
            matchesFilter && matchesSearch
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Search + Scan Barcode Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search name, ID, barcode...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("inventory_search_input")
                )

                Surface(
                    onClick = { showInventoryScanner = true },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(54.dp)
                        .testTag("inventory_scan_barcode_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = "Scan barcode to add product or refill stock",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = activeFilter == InventoryFilter.ALL,
                        onClick = { activeFilter = InventoryFilter.ALL },
                        label = { Text("All (${products.size})") },
                        modifier = Modifier.testTag("filter_all_stock")
                    )
                }
                item {
                    FilterChip(
                        selected = activeFilter == InventoryFilter.PRODUCTS,
                        onClick = { activeFilter = InventoryFilter.PRODUCTS },
                        label = { Text("Products ($physicalCount)") },
                        modifier = Modifier.testTag("filter_products_only")
                    )
                }
                item {
                    FilterChip(
                        selected = activeFilter == InventoryFilter.SERVICES,
                        onClick = { activeFilter = InventoryFilter.SERVICES },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Print,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Services ($serviceCount)") },
                        modifier = Modifier.testTag("filter_services_only")
                    )
                }
                item {
                    FilterChip(
                        selected = activeFilter == InventoryFilter.LOW_STOCK,
                        onClick = { activeFilter = InventoryFilter.LOW_STOCK },
                        leadingIcon = {
                            Icon(
                                Icons.Default.WarningAmber,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (lowCount > 0) StatusWarning else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        label = { Text("Low Stock ($lowCount)") },
                        modifier = Modifier.testTag("filter_low_stock")
                    )
                }
                if (serviceCount == 0) {
                    item {
                        AssistChip(
                            onClick = onLoadStarterServices,
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Print,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("Add Services") },
                            modifier = Modifier.testTag("load_starter_services_chip")
                        )
                    }
                }
                item {
                    AssistChip(
                        onClick = onNavigateToCategories,
                        leadingIcon = {
                            Icon(
                                Icons.Default.Category,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Categories (${categoryEntities.size})") },
                        modifier = Modifier.testTag("inventory_manage_categories_chip")
                    )
                }
                item {
                    ReportExportChip(
                        reportProvider = {
                            val isLow = activeFilter == InventoryFilter.LOW_STOCK
                            val filterDesc = buildString {
                                append(if (isLow) "Low Stock Alert Items" else "Physical Stock Items")
                                if (searchQuery.isNotBlank()) append(" • Search: \"${searchQuery.trim()}\"")
                            }
                            ReportDataBuilder.buildInventoryStockReport(
                                products = filtered.filter { !it.isService },
                                filterLabel = filterDesc,
                                lowStockOnly = isLow,
                                settings = settings
                            )
                        },
                        settings = settings,
                        label = "Export",
                        testTag = "inventory_export_report_chip",
                        onMessage = onNotify
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (products.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Inventory2,
                    title = "No inventory items yet",
                    message = "Create categories first, scan a barcode, or load a starter retail catalog.",
                    action = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    editingProduct = null
                                    prefillBarcodeForNew = null
                                    scannedBarcodeForForm = null
                                    showAddEditDialog = true
                                }
                            ) {
                                Text("Add Product")
                            }
                            OutlinedButton(onClick = onLoadStarterCatalog) {
                                Text("Load Starter")
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (filtered.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Search,
                    title = "No matching stock items",
                    message = "Adjust your search query or low-stock filter.",
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { product ->
                        val isService = product.isService
                        val isOut = !isService && product.stockQty <= 0
                        val isLow = !isService && product.stockQty <= product.lowStockThreshold
                        val borderColor = when {
                            isService -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                            isOut -> StatusDanger.copy(alpha = 0.65f)
                            isLow -> StatusWarning.copy(alpha = 0.65f)
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                        val cardColor = when {
                            isService -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.16f)
                            isOut -> StatusDangerContainer.copy(alpha = 0.28f)
                            isLow -> StatusWarningContainer.copy(alpha = 0.25f)
                            else -> MaterialTheme.colorScheme.surface
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = cardColor,
                            border = BorderStroke(1.dp, borderColor),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("inventory_item_${product.id}")
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = product.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (isService) {
                                                "${product.sku} • ${ServiceCategory.displayLabel(product.serviceCategory)}"
                                            } else {
                                                "${product.sku} • ${product.category}"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMono,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (!isService && !product.barcode.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.height(3.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.QrCode2,
                                                    contentDescription = "Barcode",
                                                    modifier = Modifier.size(14.dp),
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Text(
                                                    text = product.barcode,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMono,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        if (isService) {
                                            val defaultSpecs = listOfNotNull(
                                                product.defaultPaperSize?.takeIf { it.isNotBlank() },
                                                product.defaultPrintType?.takeIf { it.isNotBlank() },
                                                product.defaultSides?.takeIf { it.isNotBlank() }
                                            ).joinToString(" • ")
                                            if (defaultSpecs.isNotBlank()) {
                                                Spacer(modifier = Modifier.height(3.dp))
                                                Text(
                                                    text = "Default: $defaultSpecs",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.tertiary
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = when {
                                            isService -> MaterialTheme.colorScheme.tertiaryContainer
                                            isOut -> StatusDanger.copy(alpha = 0.16f)
                                            isLow -> StatusWarning.copy(alpha = 0.16f)
                                            else -> StatusSuccess.copy(alpha = 0.14f)
                                        }
                                    ) {
                                        Text(
                                            text = when {
                                                isService -> "SERVICE"
                                                isOut -> "OUT (0)"
                                                else -> "Stock: ${product.stockQty}"
                                            },
                                            color = when {
                                                isService -> MaterialTheme.colorScheme.onTertiaryContainer
                                                isOut -> StatusDanger
                                                isLow -> StatusWarning
                                                else -> StatusSuccess
                                            },
                                            style = MaterialTheme.typography.labelMedium,
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = if (isService) {
                                                "Rate: ${Formatters.money(product.sellingPrice, settings.currencySymbol)} / ${product.unitLabel}"
                                            } else {
                                                "Sell: ${Formatters.money(product.sellingPrice, settings.currencySymbol)}"
                                            },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isService) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = if (isService) {
                                                "Cost: ${Formatters.money(product.costPrice, settings.currencySymbol)} • No stock deduction"
                                            } else {
                                                "Cost: ${Formatters.money(product.costPrice, settings.currencySymbol)} • Min: ${product.lowStockThreshold}"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMono,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (!isService) {
                                            OutlinedButton(
                                                onClick = {
                                                    refillScannedNote = null
                                                    refillTarget = product
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                modifier = Modifier.testTag("refill_button_${product.id}")
                                            ) {
                                                Icon(
                                                    Icons.Default.AddBox,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Refill")
                                            }
                                        }
                                        IconButton(
                                            onClick = {
                                                editingProduct = product
                                                prefillBarcodeForNew = null
                                                scannedBarcodeForForm = null
                                                showAddEditDialog = true
                                            }
                                        ) {
                                            Icon(
                                                Icons.Default.Edit,
                                                contentDescription = if (isService) "Edit service" else "Edit product"
                                            )
                                        }
                                        IconButton(onClick = { deleteTarget = product }) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = if (isService) "Delete service" else "Delete product",
                                                tint = StatusDanger
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = {
                editingProduct = null
                prefillBarcodeForNew = null
                scannedBarcodeForForm = null
                showAddEditDialog = true
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_product_fab")
        ) {
            Icon(Icons.Default.Add, contentDescription = "Add Product")
        }
    }

    if (showInventoryScanner) {
        BarcodeScannerDialog(
            title = "Scan Barcode — Stock",
            subtitle = "Matches existing product to refill, or registers a new one",
            continuousMode = false,
            onBarcodeScanned = { scanned ->
                val existing = findProductByBarcode(scanned)
                if (existing != null && !existing.isService) {
                    refillScannedNote = "Barcode matched: ${existing.sku}"
                    refillTarget = existing
                    BarcodeScanFeedback(true, "Found ${existing.name}", scanned)
                } else if (existing != null && existing.isService) {
                    onNotify("'${existing.name}' is a service and does not track stock.")
                    BarcodeScanFeedback(false, "Service item has no stock", scanned)
                } else {
                    editingProduct = null
                    prefillBarcodeForNew = scanned
                    scannedBarcodeForForm = null
                    showAddEditDialog = true
                    onNotify("New barcode '$scanned' — enter product details to register.")
                    BarcodeScanFeedback(true, "New barcode ready to register", scanned)
                }
            },
            onDismiss = { showInventoryScanner = false }
        )
    }

    if (showAddEditDialog) {
        ProductFormDialog(
            initial = editingProduct,
            prefillBarcode = prefillBarcodeForNew,
            latestScannedBarcode = scannedBarcodeForForm,
            onConsumeScannedBarcode = { scannedBarcodeForForm = null },
            onRequestScanBarcode = { showFormBarcodeScanner = true },
            categories = categoryEntities,
            currencySymbol = settings.currencySymbol,
            previewNextProductId = previewNextProductId,
            findProductByBarcode = findProductByBarcode,
            onManageCategories = {
                showAddEditDialog = false
                onNavigateToCategories()
            },
            onRegisterNew = { name, cat, cost, sell, qty, threshold, barcode, itemType, serviceCategory, unitLabel, paperSize, printType, sides, onError ->
                onRegisterNewProduct(
                    name, cat, cost, sell, qty, threshold, barcode,
                    itemType, serviceCategory, unitLabel, paperSize, printType, sides
                ) { ok, msg ->
                    if (ok) {
                        showAddEditDialog = false
                        prefillBarcodeForNew = null
                    } else {
                        onError(msg)
                    }
                }
            },
            onUpdateExisting = { updated, onError ->
                onUpdateProduct(updated) { ok, msg ->
                    if (ok) showAddEditDialog = false else onError(msg)
                }
            },
            onDismiss = {
                showAddEditDialog = false
                prefillBarcodeForNew = null
                scannedBarcodeForForm = null
            }
        )
    }

    if (showFormBarcodeScanner) {
        BarcodeScannerDialog(
            title = "Scan Product Barcode",
            subtitle = "Capture barcode for this product",
            continuousMode = false,
            onBarcodeScanned = { scanned ->
                scannedBarcodeForForm = scanned
                BarcodeScanFeedback(true, "Captured $scanned", scanned)
            },
            onDismiss = { showFormBarcodeScanner = false }
        )
    }

    refillTarget?.let { prod ->
        QuickRefillDialog(
            product = prod,
            matchedNote = refillScannedNote,
            onConfirm = { qty ->
                onRefillStock(prod.id, qty)
                refillTarget = null
                refillScannedNote = null
            },
            onDismiss = {
                refillTarget = null
                refillScannedNote = null
            }
        )
    }

    deleteTarget?.let { prod ->
        val kind = if (prod.isService) "service" else "product"
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${prod.name}?") },
            text = { Text("This removes the $kind from your catalog. Past bills containing it remain intact.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProduct(prod)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusDanger)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun QuickRefillDialog(
    product: ProductEntity,
    matchedNote: String?,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var addQtyText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Refill Stock: ${product.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!matchedNote.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = StatusSuccess.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = matchedNote,
                            color = StatusSuccess,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Text(
                    text = "Current stock: ${product.stockQty} units",
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 25, 50).forEach { preset ->
                        OutlinedButton(
                            onClick = {
                                val current = addQtyText.toIntOrNull() ?: 0
                                addQtyText = (current + preset).toString()
                                error = null
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("+$preset")
                        }
                    }
                }
                OutlinedTextField(
                    value = addQtyText,
                    onValueChange = {
                        addQtyText = it.filter { ch -> ch.isDigit() }
                        error = null
                    },
                    label = { Text("Quantity to Add") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = error != null,
                    supportingText = error?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("refill_quantity_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val qty = addQtyText.toIntOrNull()
                    if (qty == null || qty <= 0) {
                        error = "Enter a quantity greater than 0."
                    } else {
                        onConfirm(qty)
                    }
                },
                modifier = Modifier.testTag("confirm_refill_button")
            ) {
                Text("Add Stock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProductFormDialog(
    initial: ProductEntity?,
    prefillBarcode: String?,
    latestScannedBarcode: String?,
    onConsumeScannedBarcode: () -> Unit,
    onRequestScanBarcode: () -> Unit,
    categories: List<CategoryEntity>,
    currencySymbol: String,
    previewNextProductId: (CategoryEntity?, String) -> String,
    findProductByBarcode: (String) -> ProductEntity?,
    onManageCategories: () -> Unit,
    onRegisterNew: (
        name: String,
        category: CategoryEntity,
        costPrice: Double,
        sellingPrice: Double,
        stockQty: Int,
        lowStockThreshold: Int,
        barcode: String?,
        itemType: String,
        serviceCategory: String?,
        unitLabel: String,
        defaultPaperSize: String?,
        defaultPrintType: String?,
        defaultSides: String?,
        onError: (String) -> Unit
    ) -> Unit,
    onUpdateExisting: (ProductEntity, onError: (String) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val initialCat = remember(initial, categories) {
        if (initial != null) {
            categories.find { it.id == initial.categoryId }
                ?: categories.find { it.name.equals(initial.category, ignoreCase = true) }
        } else {
            categories.firstOrNull()
        }
    }

    var itemType by remember { mutableStateOf(initial?.itemType ?: if (prefillBarcode != null) ItemType.PHYSICAL else ItemType.PHYSICAL) }
    val isService = itemType == ItemType.SERVICE

    var serviceCategory by remember { mutableStateOf(initial?.serviceCategory ?: ServiceCategory.PRINTING) }
    var unitLabel by remember { mutableStateOf(initial?.unitLabel?.ifBlank { "unit" } ?: "page") }
    var defaultPaperSize by remember { mutableStateOf(initial?.defaultPaperSize ?: "A4") }
    var defaultPrintType by remember { mutableStateOf(initial?.defaultPrintType ?: "B&W") }
    var defaultSides by remember { mutableStateOf(initial?.defaultSides ?: "Single-sided") }

    var name by remember { mutableStateOf(initial?.name ?: "") }
    var selectedCategory by remember(initialCat) { mutableStateOf(initialCat) }
    var barcode by remember { mutableStateOf(initial?.barcode ?: prefillBarcode ?: "") }
    var costPrice by remember { mutableStateOf(initial?.costPrice?.toString() ?: "") }
    var sellingPrice by remember { mutableStateOf(initial?.sellingPrice?.toString() ?: "") }
    var stockQty by remember { mutableStateOf(initial?.stockQty?.toString() ?: "0") }
    var lowThreshold by remember { mutableStateOf(initial?.lowStockThreshold?.toString() ?: "5") }
    var error by remember { mutableStateOf<String?>(null) }

    // Apply barcode scanned inside the dialog's inline scanner button
    LaunchedEffect(latestScannedBarcode) {
        if (latestScannedBarcode != null) {
            barcode = latestScannedBarcode
            error = null
            onConsumeScannedBarcode()
        }
    }

    val cleanBarcode = if (isService) null else ProductIdGenerator.normalizeBarcode(barcode)
    val barcodeConflict = remember(cleanBarcode, initial, isService) {
        if (isService || cleanBarcode == null) null
        else findProductByBarcode(cleanBarcode)?.takeIf { it.id != initial?.id }
    }

    val displayedProductId = if (initial != null) {
        initial.sku
    } else {
        previewNextProductId(selectedCategory, name)
    }

    val showPrintDefaults = isService && (serviceCategory == ServiceCategory.PRINTING || serviceCategory == ServiceCategory.PHOTOCOPY)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    initial != null && isService -> "Edit Service"
                    initial != null -> "Edit Product"
                    isService -> "Register New Service"
                    else -> "Register New Product"
                }
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Item Type Toggle (locked when editing existing item)
                if (initial == null) {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = !isService,
                            onClick = {
                                itemType = ItemType.PHYSICAL
                                error = null
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            modifier = Modifier.testTag("type_physical_segment")
                        ) {
                            Text("Product")
                        }
                        SegmentedButton(
                            selected = isService,
                            onClick = {
                                itemType = ItemType.SERVICE
                                if (costPrice.isBlank()) costPrice = "0"
                                if (unitLabel == "unit") unitLabel = "page"
                                error = null
                            },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            modifier = Modifier.testTag("type_service_segment")
                        ) {
                            Text("Service")
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isService) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isService) "Item Type: Service (No inventory tracking)" else "Item Type: Physical Product (Stock tracked)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isService) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                // Live Auto-Generated Product ID Preview Banner
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (initial == null) "Auto Item ID (Preview)" else "Item ID (Locked)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = displayedProductId,
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("auto_product_id_preview")
                            )
                        }
                    }
                }

                // Searchable Category Dropdown
                SearchableCategoryDropdown(
                    categories = categories,
                    selectedCategory = selectedCategory,
                    label = "Category *",
                    onCategorySelected = {
                        selectedCategory = it
                        error = null
                    },
                    onManageCategories = onManageCategories
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text(if (isService) "Service Name *" else "Product Name *") },
                    placeholder = { Text(if (isService) "e.g. Black & White Photocopy" else "e.g. Atlas Blue Pen") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("product_name_input")
                )

                if (isService) {
                    Text(
                        text = "Service Revenue Group",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(
                            listOf(
                                ServiceCategory.PRINTING to "Printing",
                                ServiceCategory.PHOTOCOPY to "Photocopy",
                                ServiceCategory.OTHER to "Other"
                            )
                        ) { (code, label) ->
                            FilterChip(
                                selected = serviceCategory == code,
                                onClick = { serviceCategory = code },
                                label = { Text(label) },
                                modifier = Modifier.testTag("service_cat_$code")
                            )
                        }
                    }

                    Text(
                        text = "Billing Unit",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(PrintOptions.UNIT_LABELS) { unit ->
                            FilterChip(
                                selected = unitLabel.equals(unit, ignoreCase = true),
                                onClick = { unitLabel = unit },
                                label = { Text(unit) }
                            )
                        }
                    }

                    if (showPrintDefaults) {
                        Text(
                            text = "Default Paper Size",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(PrintOptions.PAPER_SIZES.filterNot { it == "Custom" }) { size ->
                                FilterChip(
                                    selected = defaultPaperSize == size,
                                    onClick = { defaultPaperSize = size },
                                    label = { Text(size) }
                                )
                            }
                        }

                        Text(
                            text = "Default Print Type",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrintOptions.PRINT_TYPES.forEach { pt ->
                                FilterChip(
                                    selected = defaultPrintType == pt,
                                    onClick = { defaultPrintType = pt },
                                    label = { Text(pt) }
                                )
                            }
                        }

                        Text(
                            text = "Default Sides",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrintOptions.SIDES.forEach { s ->
                                FilterChip(
                                    selected = defaultSides == s,
                                    onClick = { defaultSides = s },
                                    label = { Text(s) }
                                )
                            }
                        }
                    }
                } else {
                    // Optional Barcode input + Scan button for physical products
                    OutlinedTextField(
                        value = barcode,
                        onValueChange = { barcode = it; error = null },
                        label = { Text("Barcode (Optional)") },
                        placeholder = { Text("Scan or type barcode") },
                        trailingIcon = {
                            IconButton(
                                onClick = onRequestScanBarcode,
                                modifier = Modifier.testTag("form_scan_barcode_button")
                            ) {
                                Icon(
                                    Icons.Default.QrCodeScanner,
                                    contentDescription = "Scan barcode",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        },
                        isError = barcodeConflict != null,
                        supportingText = if (barcodeConflict != null) {
                            { Text("Already used by ${barcodeConflict.name} (${barcodeConflict.sku})") }
                        } else null,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("product_barcode_input")
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = costPrice,
                        onValueChange = { costPrice = it; error = null },
                        label = { Text(if (isService) "Cost / $unitLabel" else "Cost ($currencySymbol) *") },
                        placeholder = if (isService) { { Text("0.00") } } else null,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_cost_input")
                    )
                    OutlinedTextField(
                        value = sellingPrice,
                        onValueChange = { sellingPrice = it; error = null },
                        label = { Text(if (isService) "Rate / $unitLabel *" else "Sell ($currencySymbol) *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_sell_input")
                    )
                }

                if (!isService) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = stockQty,
                            onValueChange = { stockQty = it.filter { ch -> ch.isDigit() }; error = null },
                            label = { Text("Stock Qty *") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("product_stock_input")
                        )
                        OutlinedTextField(
                            value = lowThreshold,
                            onValueChange = { lowThreshold = it.filter { ch -> ch.isDigit() } },
                            label = { Text("Low Alert") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("product_threshold_input")
                        )
                    }
                }

                if (error != null) {
                    Text(
                        text = error!!,
                        color = StatusDanger,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim()
                    val cat = selectedCategory
                    val cost = if (isService && costPrice.isBlank()) 0.0 else costPrice.toDoubleOrNull()
                    val sell = sellingPrice.toDoubleOrNull()
                    val qty = if (isService) 0 else stockQty.toIntOrNull()
                    val threshold = if (isService) 0 else (lowThreshold.toIntOrNull() ?: 5).coerceAtLeast(0)

                    when {
                        cat == null -> error = "Please select or create a category first."
                        cleanName.isBlank() -> error = if (isService) "Service name is required." else "Product name is required."
                        !isService && barcodeConflict != null -> error = "Barcode is already assigned to ${barcodeConflict.name}."
                        cost == null || cost < 0.0 -> error = "Enter a valid non-negative cost."
                        sell == null || sell < 0.0 -> error = "Enter a valid non-negative selling price."
                        qty == null || qty < 0 -> error = "Stock quantity cannot be negative."
                        initial == null -> {
                            onRegisterNew(
                                cleanName,
                                cat,
                                cost,
                                sell,
                                qty,
                                threshold,
                                if (isService) null else cleanBarcode,
                                itemType,
                                if (isService) serviceCategory else null,
                                if (isService) unitLabel.ifBlank { "unit" } else "unit",
                                if (showPrintDefaults) defaultPaperSize else null,
                                if (showPrintDefaults) defaultPrintType else null,
                                if (showPrintDefaults) defaultSides else null
                            ) { msg -> error = msg }
                        }
                        else -> {
                            onUpdateExisting(
                                initial.copy(
                                    name = cleanName,
                                    category = cat.name,
                                    categoryId = cat.id,
                                    costPrice = cost,
                                    sellingPrice = sell,
                                    stockQty = qty,
                                    lowStockThreshold = threshold,
                                    barcode = if (isService) null else cleanBarcode,
                                    serviceCategory = if (isService) serviceCategory else null,
                                    unitLabel = if (isService) unitLabel.ifBlank { "unit" } else "unit",
                                    defaultPaperSize = if (showPrintDefaults) defaultPaperSize else null,
                                    defaultPrintType = if (showPrintDefaults) defaultPrintType else null,
                                    defaultSides = if (showPrintDefaults) defaultSides else null
                                )
                            ) { msg -> error = msg }
                        }
                    }
                },
                modifier = Modifier.testTag("save_product_button")
            ) {
                Text(
                    when {
                        initial != null -> "Save Changes"
                        isService -> "Register Service"
                        else -> "Register Product"
                    }
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
