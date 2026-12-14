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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.example.data.local.ProductEntity
import com.example.data.preferences.BusinessSettings
import com.example.ui.components.EmptyStatePanel
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusDangerContainer
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.StatusWarningContainer
import com.example.util.Formatters

@Composable
fun InventoryScreen(
    products: List<ProductEntity>,
    settings: BusinessSettings,
    initialLowStockOnly: Boolean,
    onSaveProduct: (ProductEntity) -> Unit,
    onDeleteProduct: (ProductEntity) -> Unit,
    onRefillStock: (productId: Long, addedQty: Int) -> Unit,
    onLoadStarterCatalog: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var lowStockOnly by remember(initialLowStockOnly) { mutableStateOf(initialLowStockOnly) }
    var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var showAddEditDialog by remember { mutableStateOf(false) }
    var refillTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<ProductEntity?>(null) }

    val lowCount = remember(products) {
        products.count { it.stockQty <= it.lowStockThreshold }
    }

    val filtered = remember(products, searchQuery, lowStockOnly) {
        products.filter { prod ->
            val matchesLow = !lowStockOnly || prod.stockQty <= prod.lowStockThreshold
            val q = searchQuery.trim()
            val matchesSearch = q.isBlank() ||
                prod.name.contains(q, ignoreCase = true) ||
                prod.sku.contains(q, ignoreCase = true) ||
                prod.category.contains(q, ignoreCase = true)
            matchesLow && matchesSearch
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search name, SKU, or category...") },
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
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .testTag("inventory_search_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = !lowStockOnly,
                    onClick = { lowStockOnly = false },
                    label = { Text("All (${products.size})") },
                    modifier = Modifier.testTag("filter_all_stock")
                )
                FilterChip(
                    selected = lowStockOnly,
                    onClick = { lowStockOnly = true },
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

            Spacer(modifier = Modifier.height(6.dp))

            if (products.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Inventory2,
                    title = "No inventory items yet",
                    message = "Tap + Add Product or load a starter catalog to begin.",
                    action = {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    editingProduct = null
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
                        val isOut = product.stockQty <= 0
                        val isLow = product.stockQty <= product.lowStockThreshold
                        val borderColor = when {
                            isOut -> StatusDanger.copy(alpha = 0.65f)
                            isLow -> StatusWarning.copy(alpha = 0.65f)
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                        val cardColor = when {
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
                                            text = "${product.sku} • ${product.category}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = when {
                                            isOut -> StatusDanger.copy(alpha = 0.16f)
                                            isLow -> StatusWarning.copy(alpha = 0.16f)
                                            else -> StatusSuccess.copy(alpha = 0.14f)
                                        }
                                    ) {
                                        Text(
                                            text = if (isOut) "OUT (0)" else "Stock: ${product.stockQty}",
                                            color = when {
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
                                            text = "Sell: ${Formatters.money(product.sellingPrice, settings.currencySymbol)}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "Cost: ${Formatters.money(product.costPrice, settings.currencySymbol)} • Min: ${product.lowStockThreshold}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMono,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedButton(
                                            onClick = { refillTarget = product },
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
                                        IconButton(
                                            onClick = {
                                                editingProduct = product
                                                showAddEditDialog = true
                                            }
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit product")
                                        }
                                        IconButton(onClick = { deleteTarget = product }) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = "Delete product",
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

    if (showAddEditDialog) {
        ProductFormDialog(
            initial = editingProduct,
            currencySymbol = settings.currencySymbol,
            onSave = { product ->
                onSaveProduct(product)
                showAddEditDialog = false
            },
            onDismiss = { showAddEditDialog = false }
        )
    }

    refillTarget?.let { prod ->
        QuickRefillDialog(
            product = prod,
            onConfirm = { qty ->
                onRefillStock(prod.id, qty)
                refillTarget = null
            },
            onDismiss = { refillTarget = null }
        )
    }

    deleteTarget?.let { prod ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${prod.name}?") },
            text = { Text("This removes the product from inventory. Past bills containing it remain intact.") },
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

@Composable
private fun ProductFormDialog(
    initial: ProductEntity?,
    currencySymbol: String,
    onSave: (ProductEntity) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var sku by remember { mutableStateOf(initial?.sku ?: "") }
    var category by remember { mutableStateOf(initial?.category ?: "General") }
    var costPrice by remember { mutableStateOf(initial?.costPrice?.toString() ?: "") }
    var sellingPrice by remember { mutableStateOf(initial?.sellingPrice?.toString() ?: "") }
    var stockQty by remember { mutableStateOf(initial?.stockQty?.toString() ?: "0") }
    var lowThreshold by remember { mutableStateOf(initial?.lowStockThreshold?.toString() ?: "5") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add New Product" else "Edit Product") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Product Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("product_name_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sku,
                        onValueChange = { sku = it; error = null },
                        label = { Text("Item Code / SKU *") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_sku_input")
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_category_input")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = costPrice,
                        onValueChange = { costPrice = it; error = null },
                        label = { Text("Cost ($currencySymbol) *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_cost_input")
                    )
                    OutlinedTextField(
                        value = sellingPrice,
                        onValueChange = { sellingPrice = it; error = null },
                        label = { Text("Sell ($currencySymbol) *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("product_sell_input")
                    )
                }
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
                    val cleanSku = sku.trim().ifBlank {
                        cleanName.take(3).uppercase() + "-" + (100..999).random()
                    }
                    val cost = costPrice.toDoubleOrNull()
                    val sell = sellingPrice.toDoubleOrNull()
                    val qty = stockQty.toIntOrNull()
                    val threshold = lowThreshold.toIntOrNull() ?: 5

                    when {
                        cleanName.isBlank() -> error = "Product name is required."
                        cost == null || cost < 0.0 -> error = "Enter a valid non-negative cost price."
                        sell == null || sell < 0.0 -> error = "Enter a valid non-negative selling price."
                        qty == null || qty < 0 -> error = "Stock quantity cannot be negative."
                        else -> {
                            onSave(
                                ProductEntity(
                                    id = initial?.id ?: 0L,
                                    name = cleanName,
                                    sku = cleanSku,
                                    category = category.trim().ifBlank { "General" },
                                    costPrice = cost,
                                    sellingPrice = sell,
                                    stockQty = qty,
                                    lowStockThreshold = threshold.coerceAtLeast(0)
                                )
                            )
                        }
                    }
                },
                modifier = Modifier.testTag("save_product_button")
            ) {
                Text("Save Product")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
