package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Discount
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.data.local.PaymentMethod
import com.example.data.local.PrintOptions
import com.example.data.local.ProductEntity
import com.example.data.local.ServiceCategory
import com.example.data.preferences.BusinessSettings
import com.example.data.repository.CartLineDraft
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.EditCartLineDialog
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.ServiceJobDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.util.Formatters
import com.example.viewmodel.BarcodeScanFeedback
import com.example.viewmodel.CartUiState

private enum class PosTypeFilter(val label: String) {
    ALL("All"),
    PRODUCTS("Products"),
    SERVICES("Services")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosScreen(
    products: List<ProductEntity>,
    categories: List<String>,
    cartState: CartUiState,
    settings: BusinessSettings,
    onAddProduct: (ProductEntity) -> Unit,
    onAddServiceJob: (service: ProductEntity, quantity: Int, unitPrice: Double, serviceDetails: String?) -> Unit,
    onUpdateCartLine: (lineId: String, newQty: Int, newUnitPrice: Double?, newServiceDetails: String?) -> Unit,
    onBarcodeScanned: (String) -> BarcodeScanFeedback,
    onIncrementItem: (String) -> Unit,
    onDecrementItem: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onSetItemDiscount: (String, Double) -> Unit,
    onSetCartDiscount: (Double, Boolean) -> Unit,
    onSetPaymentMethod: (String) -> Unit,
    onSetCashTenderedText: (String) -> Unit,
    onClearCart: () -> Unit,
    onCompleteCheckout: () -> Unit,
    onNavigateToInventory: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf(PosTypeFilter.ALL) }
    var selectedCategory by remember { mutableStateOf("All") }
    var showCartSheet by remember { mutableStateOf(false) }
    var showBarcodeScanner by remember { mutableStateOf(false) }
    var serviceTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var editCartLine by remember { mutableStateOf<CartLineDraft?>(null) }
    var discountTargetLine by remember { mutableStateOf<CartLineDraft?>(null) }

    val serviceCount = remember(products) { products.count { it.isService } }
    val physicalCount = remember(products) { products.count { !it.isService } }

    val filteredProducts = remember(products, searchQuery, typeFilter, selectedCategory) {
        val q = searchQuery.trim()
        products
            .filter { prod ->
                val matchesType = when (typeFilter) {
                    PosTypeFilter.ALL -> true
                    PosTypeFilter.PRODUCTS -> !prod.isService
                    PosTypeFilter.SERVICES -> prod.isService
                }
                val matchesCat = selectedCategory == "All" || prod.category.equals(selectedCategory, ignoreCase = true)
                val matchesSearch = q.isBlank() ||
                    prod.name.contains(q, ignoreCase = true) ||
                    prod.sku.contains(q, ignoreCase = true) ||
                    (prod.barcode?.contains(q, ignoreCase = true) == true) ||
                    (prod.serviceCategory?.contains(q, ignoreCase = true) == true)
                matchesType && matchesCat && matchesSearch
            }
            .sortedBy { prod ->
                if (q.isBlank()) 0
                else when {
                    prod.barcode?.equals(q, ignoreCase = false) == true -> 0
                    prod.sku.equals(q, ignoreCase = true) -> 1
                    prod.name.startsWith(q, ignoreCase = true) -> 2
                    else -> 3
                }
            }
    }

    val cartQtyByProductId = remember(cartState.lines) {
        cartState.lines.groupBy { it.product.id }.mapValues { (_, lines) -> lines.sumOf { it.quantity } }
    }

    fun onCatalogCardTap(item: ProductEntity) {
        if (item.isService) {
            serviceTarget = item
        } else {
            onAddProduct(item)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 720.dp

        if (isWideLayout) {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(1.35f)
                        .fillMaxHeight()
                ) {
                    PosCatalogPane(
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        typeFilter = typeFilter,
                        onTypeFilterChange = { typeFilter = it },
                        physicalCount = physicalCount,
                        serviceCount = serviceCount,
                        categories = categories,
                        selectedCategory = selectedCategory,
                        onCategorySelect = { selectedCategory = it },
                        products = filteredProducts,
                        allProductsCount = products.size,
                        cartQtyByProductId = cartQtyByProductId,
                        settings = settings,
                        onTapItem = ::onCatalogCardTap,
                        onOpenScanner = { showBarcodeScanner = true },
                        onNavigateToInventory = onNavigateToInventory
                    )
                }
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    tonalElevation = 2.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    CartCheckoutContent(
                        cartState = cartState,
                        settings = settings,
                        onIncrementItem = onIncrementItem,
                        onDecrementItem = onDecrementItem,
                        onEditCartLine = { editCartLine = it },
                        onRemoveItem = onRemoveItem,
                        onEditItemDiscount = { discountTargetLine = it },
                        onSetCartDiscount = onSetCartDiscount,
                        onSetPaymentMethod = onSetPaymentMethod,
                        onSetCashTenderedText = onSetCashTenderedText,
                        onClearCart = onClearCart,
                        onCompleteCheckout = onCompleteCheckout
                    )
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f)) {
                    PosCatalogPane(
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        typeFilter = typeFilter,
                        onTypeFilterChange = { typeFilter = it },
                        physicalCount = physicalCount,
                        serviceCount = serviceCount,
                        categories = categories,
                        selectedCategory = selectedCategory,
                        onCategorySelect = { selectedCategory = it },
                        products = filteredProducts,
                        allProductsCount = products.size,
                        cartQtyByProductId = cartQtyByProductId,
                        settings = settings,
                        onTapItem = ::onCatalogCardTap,
                        onOpenScanner = { showBarcodeScanner = true },
                        onNavigateToInventory = onNavigateToInventory
                    )
                }

                // Bottom sticky cart summary bar
                Surface(
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${cartState.lines.size} line(s) • ${cartState.itemCount} unit(s)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = Formatters.money(cartState.netTotal, settings.currencySymbol),
                                style = MaterialTheme.typography.titleLarge,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Button(
                            onClick = { showCartSheet = true },
                            enabled = cartState.lines.isNotEmpty(),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(50.dp)
                                .testTag("open_cart_checkout_button")
                        ) {
                            Icon(Icons.Default.ShoppingCart, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Cart & Pay", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    if (showCartSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showCartSheet = false },
            sheetState = sheetState
        ) {
            Box(modifier = Modifier.height(620.dp)) {
                CartCheckoutContent(
                    cartState = cartState,
                    settings = settings,
                    onIncrementItem = onIncrementItem,
                    onDecrementItem = onDecrementItem,
                    onEditCartLine = { editCartLine = it },
                    onRemoveItem = onRemoveItem,
                    onEditItemDiscount = { discountTargetLine = it },
                    onSetCartDiscount = onSetCartDiscount,
                    onSetPaymentMethod = onSetPaymentMethod,
                    onSetCashTenderedText = onSetCashTenderedText,
                    onClearCart = onClearCart,
                    onCompleteCheckout = {
                        onCompleteCheckout()
                        showCartSheet = false
                    }
                )
            }
        }
    }

    if (showBarcodeScanner) {
        BarcodeScannerDialog(
            title = "POS Continuous Scanner",
            subtitle = "Keep camera open to scan items back-to-back",
            continuousMode = true,
            cartSummaryText = "${cartState.lines.size} line(s) • ${cartState.itemCount} unit(s) • ${Formatters.money(cartState.netTotal, settings.currencySymbol)}",
            onBarcodeScanned = onBarcodeScanned,
            onDismiss = { showBarcodeScanner = false }
        )
    }

    serviceTarget?.let { svc ->
        ServiceJobDialog(
            service = svc,
            currencySymbol = settings.currencySymbol,
            onConfirm = { qty, price, details ->
                onAddServiceJob(svc, qty, price, details)
                serviceTarget = null
            },
            onDismiss = { serviceTarget = null }
        )
    }

    editCartLine?.let { line ->
        if (line.isService) {
            val parts = line.serviceDetails?.split("•")?.map { it.trim() }.orEmpty()
            val pSize = parts.firstOrNull { it in PrintOptions.PAPER_SIZES } ?: line.product.defaultPaperSize
            val pType = parts.firstOrNull { it in PrintOptions.PRINT_TYPES } ?: line.product.defaultPrintType
            val pSide = parts.firstOrNull { it in PrintOptions.SIDES } ?: line.product.defaultSides
            val extraNote = parts.filterNot {
                it in PrintOptions.PAPER_SIZES || it in PrintOptions.PRINT_TYPES || it in PrintOptions.SIDES
            }.joinToString(" • ")
            ServiceJobDialog(
                service = line.product,
                currencySymbol = settings.currencySymbol,
                initialQuantity = line.quantity,
                initialUnitPrice = line.effectiveUnitPrice,
                initialPaperSize = pSize,
                initialPrintType = pType,
                initialSides = pSide,
                initialNote = extraNote,
                confirmLabel = "Update Line",
                onConfirm = { qty, price, details ->
                    onUpdateCartLine(line.lineId, qty, price, details)
                    editCartLine = null
                },
                onDismiss = { editCartLine = null }
            )
        } else {
            EditCartLineDialog(
                title = line.product.name,
                unitLabel = line.product.unitLabel,
                isService = false,
                maxStock = line.product.stockQty,
                defaultUnitPrice = line.product.sellingPrice,
                currentQuantity = line.quantity,
                currentUnitPrice = line.effectiveUnitPrice,
                currencySymbol = settings.currencySymbol,
                onApply = { qty, price ->
                    onUpdateCartLine(line.lineId, qty, price, null)
                    editCartLine = null
                },
                onDismiss = { editCartLine = null }
            )
        }
    }

    discountTargetLine?.let { line ->
        ItemDiscountDialog(
            line = line,
            currencySymbol = settings.currencySymbol,
            onApply = { discountAmount ->
                onSetItemDiscount(line.lineId, discountAmount)
                discountTargetLine = null
            },
            onDismiss = { discountTargetLine = null }
        )
    }
}

@Composable
private fun PosCatalogPane(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    typeFilter: PosTypeFilter,
    onTypeFilterChange: (PosTypeFilter) -> Unit,
    physicalCount: Int,
    serviceCount: Int,
    categories: List<String>,
    selectedCategory: String,
    onCategorySelect: (String) -> Unit,
    products: List<ProductEntity>,
    allProductsCount: Int,
    cartQtyByProductId: Map<Long, Int>,
    settings: BusinessSettings,
    onTapItem: (ProductEntity) -> Unit,
    onOpenScanner: () -> Unit,
    onNavigateToInventory: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Unified Search Bar + Scan Barcode Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Search product, service, ID, barcode...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("pos_search_input")
            )

            Surface(
                onClick = onOpenScanner,
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier
                    .size(54.dp)
                    .testTag("pos_scan_barcode_button")
            ) {
                Icon(
                    imageVector = Icons.Default.QrCodeScanner,
                    contentDescription = "Scan barcode to add to bill",
                    tint = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        // Item Type Filter Row (All / Products / Services)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(PosTypeFilter.entries) { filter ->
                val count = when (filter) {
                    PosTypeFilter.ALL -> allProductsCount
                    PosTypeFilter.PRODUCTS -> physicalCount
                    PosTypeFilter.SERVICES -> serviceCount
                }
                FilterChip(
                    selected = typeFilter == filter,
                    onClick = { onTypeFilterChange(filter) },
                    leadingIcon = if (filter == PosTypeFilter.SERVICES) {
                        { Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else null,
                    label = { Text("${filter.label} ($count)") },
                    modifier = Modifier.testTag("pos_type_${filter.name.lowercase()}")
                )
            }
        }

        // Category Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val allCats = listOf("All") + categories
            items(allCats) { cat ->
                FilterChip(
                    selected = selectedCategory == cat,
                    onClick = { onCategorySelect(cat) },
                    label = { Text(cat) }
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        if (allProductsCount == 0) {
            EmptyStatePanel(
                icon = Icons.Default.Inventory2,
                title = "No products or services yet",
                message = "Add stationery products and printing services in Inventory to start billing.",
                action = {
                    Button(onClick = onNavigateToInventory) {
                        Text("Go to Inventory")
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else if (products.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Default.Search,
                title = "No matching items",
                message = "Try a different keyword, item type, or category.",
                modifier = Modifier.fillMaxSize()
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(products, key = { it.id }) { item ->
                    val inCartQty = cartQtyByProductId[item.id] ?: 0
                    val isService = item.isService
                    val isOut = !isService && item.stockQty <= 0
                    val isLow = !isService && item.stockQty in 1..item.lowStockThreshold

                    Surface(
                        onClick = { onTapItem(item) },
                        enabled = !isOut,
                        shape = RoundedCornerShape(16.dp),
                        color = when {
                            inCartQty > 0 -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            isService -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f)
                            else -> MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            width = if (inCartQty > 0) 1.5.dp else 1.dp,
                            color = when {
                                inCartQty > 0 -> MaterialTheme.colorScheme.primary
                                isService -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
                                else -> MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pos_product_card_${item.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (isService) {
                                        Icon(
                                            imageVector = Icons.Default.Print,
                                            contentDescription = "Service item",
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    } else if (!item.barcode.isNullOrBlank()) {
                                        Icon(
                                            imageVector = Icons.Default.QrCode2,
                                            contentDescription = "Has barcode",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    Text(
                                        text = if (isService) ServiceCategory.displayLabel(item.serviceCategory) else item.sku,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMono,
                                        color = if (isService) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (inCartQty > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primary
                                    ) {
                                        Text(
                                            text = "x$inCartQty",
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                minLines = 2
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = Formatters.money(item.sellingPrice, settings.currencySymbol),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isService) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = when {
                                        isService -> "/ ${item.unitLabel}"
                                        isOut -> "Out"
                                        else -> "${item.stockQty} left"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        isService -> MaterialTheme.colorScheme.secondary
                                        isOut -> StatusDanger
                                        isLow -> StatusWarning
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CartCheckoutContent(
    cartState: CartUiState,
    settings: BusinessSettings,
    onIncrementItem: (String) -> Unit,
    onDecrementItem: (String) -> Unit,
    onEditCartLine: (CartLineDraft) -> Unit,
    onRemoveItem: (String) -> Unit,
    onEditItemDiscount: (CartLineDraft) -> Unit,
    onSetCartDiscount: (Double, Boolean) -> Unit,
    onSetPaymentMethod: (String) -> Unit,
    onSetCashTenderedText: (String) -> Unit,
    onClearCart: () -> Unit,
    onCompleteCheckout: () -> Unit
) {
    var cartDiscountInput by remember(cartState.cartDiscountValue) {
        mutableStateOf(
            if (cartState.cartDiscountValue == 0.0) ""
            else cartState.cartDiscountValue.toString().removeSuffix(".0")
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Current Bill (${cartState.itemCount})",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            if (cartState.lines.isNotEmpty()) {
                TextButton(onClick = onClearCart) {
                    Text("Clear", color = StatusDanger)
                }
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

        if (cartState.lines.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Default.ShoppingCart,
                title = "Cart is empty",
                message = "Tap products or printing services to build a bill.",
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(cartState.lines, key = { it.lineId }) { line ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (line.isService) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        },
                        border = if (line.isService) {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f))
                        } else null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (line.isService) {
                                            Surface(
                                                shape = RoundedCornerShape(5.dp),
                                                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                                            ) {
                                                Text(
                                                    text = "SVC",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.secondary,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = line.product.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (!line.serviceDetails.isNullOrBlank()) {
                                        Text(
                                            text = line.serviceDetails,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Text(
                                        text = "${line.quantity} × ${Formatters.money(line.effectiveUnitPrice, settings.currencySymbol)}" +
                                            if (line.unitPriceOverride != null) " (Custom)" else " / ${line.product.unitLabel}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMono,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = Formatters.money(line.lineNet, settings.currencySymbol),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Stepper + tap qty to edit
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        onClick = { onDecrementItem(line.lineId) },
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .size(38.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Remove,
                                            contentDescription = "Decrease quantity",
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                    Text(
                                        text = line.quantity.toString(),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp)
                                    )
                                    Surface(
                                        onClick = { onIncrementItem(line.lineId) },
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .size(38.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = "Increase quantity",
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { onEditCartLine(line) },
                                        modifier = Modifier.testTag("edit_cart_line_${line.lineId}")
                                    ) {
                                        Icon(
                                            Icons.Default.Edit,
                                            contentDescription = "Edit quantity, options, or price",
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    TextButton(onClick = { onEditItemDiscount(line) }) {
                                        Icon(
                                            Icons.Default.Discount,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(3.dp))
                                        Text(
                                            if (line.itemDiscount > 0.0) "-${Formatters.decimal(line.itemDiscount)}" else "Disc"
                                        )
                                    }
                                    IconButton(onClick = { onRemoveItem(line.lineId) }) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Remove item",
                                            tint = StatusDanger
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Cart-level Discount & Payment Section
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = cartDiscountInput,
                            onValueChange = { raw ->
                                cartDiscountInput = raw
                                val parsed = raw.toDoubleOrNull() ?: 0.0
                                onSetCartDiscount(parsed, cartState.isCartDiscountPercent)
                            },
                            label = {
                                Text(if (cartState.isCartDiscountPercent) "Cart Discount (%)" else "Cart Discount (${settings.currencySymbol})")
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("cart_discount_input")
                        )
                        OutlinedButton(
                            onClick = {
                                onSetCartDiscount(
                                    cartState.cartDiscountValue,
                                    !cartState.isCartDiscountPercent
                                )
                            },
                            modifier = Modifier.height(54.dp)
                        ) {
                            Text(if (cartState.isCartDiscountPercent) "%" else settings.currencySymbol)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = cartState.paymentMethod == PaymentMethod.CASH,
                            onClick = { onSetPaymentMethod(PaymentMethod.CASH) },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                            icon = { Icon(Icons.Default.Payments, contentDescription = null) },
                            modifier = Modifier.testTag("payment_cash_toggle")
                        ) {
                            Text("Cash")
                        }
                        SegmentedButton(
                            selected = cartState.paymentMethod == PaymentMethod.CARD,
                            onClick = { onSetPaymentMethod(PaymentMethod.CARD) },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                            icon = { Icon(Icons.Default.CreditCard, contentDescription = null) },
                            modifier = Modifier.testTag("payment_card_toggle")
                        ) {
                            Text("Card")
                        }
                    }

                    if (cartState.paymentMethod == PaymentMethod.CASH) {
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = cartState.cashTenderedText,
                            onValueChange = onSetCashTenderedText,
                            label = { Text("Cash Received (${settings.currencySymbol})") },
                            placeholder = { Text(Formatters.decimal(cartState.netTotal)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cash_tendered_input")
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val exact = cartState.netTotal
                            val quickAmounts = listOf(exact, 500.0, 1000.0, 2000.0, 5000.0)
                                .filter { it >= exact || it == exact }
                                .distinct()
                            items(quickAmounts) { amt ->
                                OutlinedButton(
                                    onClick = {
                                        onSetCashTenderedText(
                                            if (amt % 1.0 == 0.0) amt.toInt().toString()
                                            else String.format(java.util.Locale.US, "%.2f", amt)
                                        )
                                    }
                                ) {
                                    Text(
                                        if (amt == exact) "Exact" else Formatters.money(amt, settings.currencySymbol)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Totals & Complete Sale Button
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Subtotal", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        Formatters.money(cartState.subtotal, settings.currencySymbol),
                        fontFamily = JetBrainsMono
                    )
                }
                if (cartState.totalDiscount > 0.0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Discount", style = MaterialTheme.typography.bodyMedium, color = StatusWarning)
                        Text(
                            "-${Formatters.money(cartState.totalDiscount, settings.currencySymbol)}",
                            fontFamily = JetBrainsMono,
                            color = StatusWarning
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Net Total",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        Formatters.money(cartState.netTotal, settings.currencySymbol),
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (cartState.paymentMethod == PaymentMethod.CASH) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Change Due",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (cartState.isCashSufficient) StatusSuccess else StatusDanger
                        )
                        Text(
                            text = if (cartState.isCashSufficient) {
                                Formatters.money(cartState.changeDue, settings.currencySymbol)
                            } else {
                                "Insufficient cash"
                            },
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            color = if (cartState.isCashSufficient) StatusSuccess else StatusDanger
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Button(
                onClick = onCompleteCheckout,
                enabled = cartState.lines.isNotEmpty() && cartState.isCashSufficient && !cartState.isProcessing,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("complete_bill_button")
            ) {
                Text(
                    text = when {
                        cartState.isProcessing -> "Processing..."
                        settings.printerAddress.isNotBlank() -> "Complete Bill & Print"
                        else -> "Complete Bill"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun ItemDiscountDialog(
    line: CartLineDraft,
    currencySymbol: String,
    onApply: (Double) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember {
        mutableStateOf(
            if (line.itemDiscount == 0.0) ""
            else line.itemDiscount.toString().removeSuffix(".0")
        )
    }
    var isPercent by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Item Discount: ${line.product.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Line Gross: ${Formatters.money(line.lineGross, currencySymbol)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isPercent,
                        onClick = { isPercent = false },
                        label = { Text("Fixed ($currencySymbol)") }
                    )
                    FilterChip(
                        selected = isPercent,
                        onClick = { isPercent = true },
                        label = { Text("Percent (%)") }
                    )
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(if (isPercent) "Discount %" else "Discount Amount") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val raw = input.toDoubleOrNull() ?: 0.0
                val amount = if (isPercent) {
                    line.lineGross * (raw.coerceIn(0.0, 100.0) / 100.0)
                } else {
                    raw.coerceIn(0.0, line.lineGross)
                }
                onApply(amount)
            }) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
