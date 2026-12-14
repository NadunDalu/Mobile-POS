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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Discount
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Payments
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
import com.example.data.local.ProductEntity
import com.example.data.preferences.BusinessSettings
import com.example.data.repository.CartLineDraft
import com.example.ui.components.EmptyStatePanel
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.util.Formatters
import com.example.viewmodel.CartUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosScreen(
    products: List<ProductEntity>,
    categories: List<String>,
    cartState: CartUiState,
    settings: BusinessSettings,
    onAddProduct: (ProductEntity) -> Unit,
    onIncrementItem: (Long) -> Unit,
    onDecrementItem: (Long) -> Unit,
    onRemoveItem: (Long) -> Unit,
    onSetItemDiscount: (Long, Double) -> Unit,
    onSetCartDiscount: (Double, Boolean) -> Unit,
    onSetPaymentMethod: (String) -> Unit,
    onSetCashTenderedText: (String) -> Unit,
    onClearCart: () -> Unit,
    onCompleteCheckout: () -> Unit,
    onNavigateToInventory: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var showCartSheet by remember { mutableStateOf(false) }
    var discountTargetLine by remember { mutableStateOf<CartLineDraft?>(null) }

    val filteredProducts = remember(products, searchQuery, selectedCategory) {
        products.filter { prod ->
            val matchesCat = selectedCategory == "All" || prod.category.equals(selectedCategory, ignoreCase = true)
            val q = searchQuery.trim()
            val matchesSearch = q.isBlank() ||
                prod.name.contains(q, ignoreCase = true) ||
                prod.sku.contains(q, ignoreCase = true)
            matchesCat && matchesSearch
        }
    }

    val cartQtyByProductId = remember(cartState.lines) {
        cartState.lines.associate { it.product.id to it.quantity }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideLayout = maxWidth >= 720.dp

        if (isWideLayout) {
            // Side-by-side POS counter for tablets/foldables
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(1.35f)
                        .fillMaxHeight()
                ) {
                    PosCatalogPane(
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        categories = categories,
                        selectedCategory = selectedCategory,
                        onCategorySelect = { selectedCategory = it },
                        products = filteredProducts,
                        allProductsCount = products.size,
                        cartQtyByProductId = cartQtyByProductId,
                        settings = settings,
                        onAddProduct = onAddProduct,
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
            // Phone layout: Full product catalog + persistent sticky Checkout bar
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f)) {
                    PosCatalogPane(
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        categories = categories,
                        selectedCategory = selectedCategory,
                        onCategorySelect = { selectedCategory = it },
                        products = filteredProducts,
                        allProductsCount = products.size,
                        cartQtyByProductId = cartQtyByProductId,
                        settings = settings,
                        onAddProduct = onAddProduct,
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
                                text = "${cartState.itemCount} item(s) in cart",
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

    discountTargetLine?.let { line ->
        ItemDiscountDialog(
            line = line,
            currencySymbol = settings.currencySymbol,
            onApply = { discountAmount ->
                onSetItemDiscount(line.product.id, discountAmount)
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
    categories: List<String>,
    selectedCategory: String,
    onCategorySelect: (String) -> Unit,
    products: List<ProductEntity>,
    allProductsCount: Int,
    cartQtyByProductId: Map<Long, Int>,
    settings: BusinessSettings,
    onAddProduct: (ProductEntity) -> Unit,
    onNavigateToInventory: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Search product name or SKU...") },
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
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .testTag("pos_search_input")
        )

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

        Spacer(modifier = Modifier.height(8.dp))

        if (allProductsCount == 0) {
            EmptyStatePanel(
                icon = Icons.Default.Inventory2,
                title = "No products in stock",
                message = "Add products in Inventory to start ringing up sales.",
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
                message = "Try a different keyword or category.",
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
                items(products, key = { it.id }) { product ->
                    val inCartQty = cartQtyByProductId[product.id] ?: 0
                    val isOut = product.stockQty <= 0
                    val isLow = product.stockQty in 1..product.lowStockThreshold

                    Surface(
                        onClick = { onAddProduct(product) },
                        enabled = !isOut,
                        shape = RoundedCornerShape(16.dp),
                        color = if (inCartQty > 0) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            width = if (inCartQty > 0) 1.5.dp else 1.dp,
                            color = if (inCartQty > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pos_product_card_${product.id}")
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
                                Text(
                                    text = product.sku,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMono,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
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
                                text = product.name,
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
                                    text = Formatters.money(product.sellingPrice, settings.currencySymbol),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = if (isOut) "Out" else "${product.stockQty} left",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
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
    onIncrementItem: (Long) -> Unit,
    onDecrementItem: (Long) -> Unit,
    onRemoveItem: (Long) -> Unit,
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
                message = "Tap products to add them to the bill.",
                modifier = Modifier.weight(1f)
            )
        } else {
            // Scrollable cart items + checkout controls
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(cartState.lines, key = { it.product.id }) { line ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = line.product.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${Formatters.money(line.product.sellingPrice, settings.currencySymbol)} each",
                                        style = MaterialTheme.typography.bodySmall,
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
                                // Stepper
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        onClick = { onDecrementItem(line.product.id) },
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.size(38.dp)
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
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                    Surface(
                                        onClick = { onIncrementItem(line.product.id) },
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier.size(38.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Add,
                                            contentDescription = "Increase quantity",
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(onClick = { onEditItemDiscount(line) }) {
                                        Icon(
                                            Icons.Default.Discount,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            if (line.itemDiscount > 0.0) {
                                                "-${Formatters.decimal(line.itemDiscount)}"
                                            } else {
                                                "Disc"
                                            }
                                        )
                                    }
                                    IconButton(onClick = { onRemoveItem(line.product.id) }) {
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
                    text = if (cartState.isProcessing) "Processing..." else "Complete Bill & Print",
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
