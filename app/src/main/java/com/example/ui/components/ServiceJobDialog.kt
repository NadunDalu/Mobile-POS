package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.unit.dp
import com.example.data.local.PrintOptions
import com.example.data.local.ProductEntity
import com.example.data.local.ServiceCategory
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusWarning
import com.example.util.Formatters

/**
 * Counter-fast dialog for adding or editing a service line (Printing, Photocopy, Binding, etc.)
 * with quantity presets (pages/copies/units), custom unit pricing, and flexible printing options.
 */
@Composable
fun ServiceJobDialog(
    service: ProductEntity,
    currencySymbol: String,
    initialQuantity: Int = 1,
    initialUnitPrice: Double = service.sellingPrice,
    initialPaperSize: String? = service.defaultPaperSize,
    initialPrintType: String? = service.defaultPrintType,
    initialSides: String? = service.defaultSides,
    initialNote: String = "",
    confirmLabel: String = "Add to Bill",
    onConfirm: (quantity: Int, unitPrice: Double, serviceDetails: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val showPrintOptions = service.serviceCategory == ServiceCategory.PRINTING ||
        service.serviceCategory == ServiceCategory.PHOTOCOPY ||
        !service.defaultPaperSize.isNullOrBlank() ||
        !service.defaultPrintType.isNullOrBlank() ||
        !service.defaultSides.isNullOrBlank()

    var qtyText by remember { mutableStateOf(initialQuantity.coerceAtLeast(1).toString()) }
    var unitPriceText by remember {
        mutableStateOf(
            if (initialUnitPrice % 1.0 == 0.0) initialUnitPrice.toInt().toString()
            else String.format(java.util.Locale.US, "%.2f", initialUnitPrice)
        )
    }

    val knownSize = initialPaperSize?.takeIf { it in PrintOptions.PAPER_SIZES }
    var selectedPaperSize by remember {
        mutableStateOf(
            when {
                knownSize != null -> knownSize
                !initialPaperSize.isNullOrBlank() -> "Custom"
                showPrintOptions -> "A4"
                else -> ""
            }
        )
    }
    var customPaperSize by remember {
        mutableStateOf(if (knownSize == null && !initialPaperSize.isNullOrBlank()) initialPaperSize else "")
    }
    var selectedPrintType by remember {
        mutableStateOf(
            initialPrintType ?: if (service.serviceCategory == ServiceCategory.PRINTING || service.serviceCategory == ServiceCategory.PHOTOCOPY) "B&W" else ""
        )
    }
    var selectedSides by remember {
        mutableStateOf(
            initialSides ?: if (service.serviceCategory == ServiceCategory.PRINTING || service.serviceCategory == ServiceCategory.PHOTOCOPY) "Single-sided" else ""
        )
    }
    var note by remember { mutableStateOf(initialNote) }
    var error by remember { mutableStateOf<String?>(null) }

    val parsedQty = qtyText.toIntOrNull() ?: 0
    val parsedPrice = unitPriceText.toDoubleOrNull() ?: 0.0
    val lineTotal = (parsedQty.coerceAtLeast(0) * parsedPrice.coerceAtLeast(0.0))
    val isPriceModified = parsedPrice >= 0.0 && kotlin.math.abs(parsedPrice - service.sellingPrice) > 0.001

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Print, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text(service.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${ServiceCategory.displayLabel(service.serviceCategory)} • Default ${Formatters.money(service.sellingPrice, currencySymbol)} / ${service.unitLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Quantity (Pages / Copies / Units)
                Text(
                    text = "Quantity (${service.unitLabel}s)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = {
                            val next = (parsedQty - 1).coerceAtLeast(1)
                            qtyText = next.toString()
                            error = null
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Decrease quantity", modifier = Modifier.padding(12.dp))
                    }
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = {
                            qtyText = it.filter { ch -> ch.isDigit() }
                            error = null
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono, fontWeight = FontWeight.Bold),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("service_qty_input")
                    )
                    Surface(
                        onClick = {
                            qtyText = (parsedQty + 1).coerceAtLeast(1).toString()
                            error = null
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Increase quantity", modifier = Modifier.padding(12.dp))
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(1, 5, 10, 20, 25, 50, 100)) { preset ->
                        FilterChip(
                            selected = parsedQty == preset,
                            onClick = {
                                qtyText = preset.toString()
                                error = null
                            },
                            label = { Text("$preset") }
                        )
                    }
                }

                // Editable Unit Price
                OutlinedTextField(
                    value = unitPriceText,
                    onValueChange = {
                        unitPriceText = it
                        error = null
                    },
                    label = { Text("Unit Price ($currencySymbol / ${service.unitLabel})") },
                    supportingText = if (isPriceModified) {
                        { Text("Custom rate applied (default: ${Formatters.money(service.sellingPrice, currencySymbol)})", color = StatusWarning) }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMono),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("service_unit_price_input")
                )

                // Flexible Printing Options
                if (showPrintOptions) {
                    Text("Paper Size", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(PrintOptions.PAPER_SIZES) { size ->
                            FilterChip(
                                selected = selectedPaperSize == size,
                                onClick = { selectedPaperSize = size },
                                label = { Text(size) }
                            )
                        }
                    }
                    if (selectedPaperSize == "Custom") {
                        OutlinedTextField(
                            value = customPaperSize,
                            onValueChange = { customPaperSize = it },
                            label = { Text("Custom Paper Size") },
                            placeholder = { Text("e.g. 12x18 in, Envelope") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Text("Print Type", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrintOptions.PRINT_TYPES.forEach { type ->
                            FilterChip(
                                selected = selectedPrintType == type,
                                onClick = { selectedPrintType = type },
                                label = { Text(type) }
                            )
                        }
                    }

                    Text("Sides", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrintOptions.SIDES.forEach { side ->
                            FilterChip(
                                selected = selectedSides == side,
                                onClick = { selectedSides = side },
                                label = { Text(side) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Job Note (Optional)") },
                    placeholder = { Text("e.g. Glossy 120gsm, urgent") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Live Calculated Total Banner
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Calculated Total", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(
                                text = "$parsedQty × ${Formatters.money(parsedPrice.coerceAtLeast(0.0), currencySymbol)}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = JetBrainsMono,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = Formatters.money(lineTotal, currencySymbol),
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("service_calculated_total")
                        )
                    }
                }

                if (error != null) {
                    Text(error!!, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val qty = qtyText.toIntOrNull()
                    val price = unitPriceText.toDoubleOrNull()
                    when {
                        qty == null || qty <= 0 -> error = "Enter a quantity greater than 0."
                        price == null || price < 0.0 -> error = "Enter a valid non-negative unit price."
                        else -> {
                            val effectiveSize = if (selectedPaperSize == "Custom") customPaperSize.trim().ifBlank { null }
                            else selectedPaperSize.ifBlank { null }
                            val details = PrintOptions.formatServiceDetails(
                                paperSize = effectiveSize,
                                printType = selectedPrintType.ifBlank { null },
                                sides = selectedSides.ifBlank { null },
                                note = note.trim().ifBlank { null }
                            )
                            onConfirm(qty, price, details)
                        }
                    }
                },
                modifier = Modifier.testTag("confirm_service_job_button")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Allows quick editing of quantity and unit price for any existing cart line
 * (for physical items validates against available stock; for services allows custom quantities).
 */
@Composable
fun EditCartLineDialog(
    title: String,
    unitLabel: String,
    isService: Boolean,
    maxStock: Int,
    defaultUnitPrice: Double,
    currentQuantity: Int,
    currentUnitPrice: Double,
    currencySymbol: String,
    onApply: (quantity: Int, unitPrice: Double) -> Unit,
    onDismiss: () -> Unit
) {
    var qtyText by remember { mutableStateOf(currentQuantity.toString()) }
    var priceText by remember {
        mutableStateOf(
            if (currentUnitPrice % 1.0 == 0.0) currentUnitPrice.toInt().toString()
            else String.format(java.util.Locale.US, "%.2f", currentUnitPrice)
        )
    }
    var error by remember { mutableStateOf<String?>(null) }

    val parsedQty = qtyText.toIntOrNull() ?: 0
    val parsedPrice = priceText.toDoubleOrNull() ?: 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit: $title") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it.filter { ch -> ch.isDigit() }; error = null },
                    label = { Text(if (isService) "Quantity (${unitLabel}s)" else "Quantity (Max: $maxStock)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it; error = null },
                    label = { Text("Unit Price ($currencySymbol)") },
                    supportingText = if (kotlin.math.abs(parsedPrice - defaultUnitPrice) > 0.001) {
                        { Text("Default rate: ${Formatters.money(defaultUnitPrice, currencySymbol)}") }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Line Gross", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        Formatters.money(parsedQty.coerceAtLeast(0) * parsedPrice.coerceAtLeast(0.0), currencySymbol),
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (error != null) {
                    Text(error!!, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val qty = qtyText.toIntOrNull()
                val price = priceText.toDoubleOrNull()
                when {
                    qty == null || qty <= 0 -> error = "Quantity must be at least 1."
                    !isService && qty > maxStock -> error = "Only $maxStock available in stock."
                    price == null || price < 0.0 -> error = "Unit price cannot be negative."
                    else -> onApply(qty, price)
                }
            }) {
                Text("Update")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
