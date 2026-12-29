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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.CategoryEntity
import com.example.data.local.ProductEntity
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.SearchableCategoryDropdown
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusWarning
import com.example.util.ProductIdGenerator

@Composable
fun CategoryManagementScreen(
    categories: List<CategoryEntity>,
    products: List<ProductEntity>,
    onCreateCategory: (name: String, prefix: String, onResult: (Boolean, String, CategoryEntity?) -> Unit) -> Unit,
    onUpdateCategory: (CategoryEntity, newName: String, newPrefix: String, onResult: (Boolean, String) -> Unit) -> Unit,
    onDeleteCategory: (CategoryEntity, reassignTo: CategoryEntity?, onResult: (Boolean, String) -> Unit) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showFormDialog by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<CategoryEntity?>(null) }

    val productCounts = remember(categories, products) {
        categories.associate { cat ->
            cat.id to products.count { prod ->
                prod.categoryId == cat.id || prod.category.equals(cat.name, ignoreCase = true)
            }
        }
    }

    val filtered = remember(categories, searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) categories
        else categories.filter {
            it.name.contains(q, ignoreCase = true) ||
                it.prefix.contains(q, ignoreCase = true)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search categories or prefixes...") },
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
                    .testTag("category_search_input")
            )

            if (categories.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Category,
                    title = "No categories yet",
                    message = "Create product categories with unique prefixes (e.g., STN, ELE, FOOD) before adding products.",
                    action = {
                        Button(
                            onClick = {
                                editingCategory = null
                                showFormDialog = true
                            },
                            modifier = Modifier.testTag("empty_add_category_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Create Category")
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (filtered.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Default.Search,
                    title = "No matching categories",
                    message = "Try a different category name or prefix.",
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filtered, key = { it.id }) { category ->
                        val count = productCounts[category.id] ?: 0
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("category_card_${category.prefix}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            text = category.prefix,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontFamily = JetBrainsMono,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = category.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$count product(s) • ID format: ${category.prefix}-XXXX-001",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                Row {
                                    IconButton(
                                        onClick = {
                                            editingCategory = category
                                            showFormDialog = true
                                        },
                                        modifier = Modifier.testTag("edit_category_${category.prefix}")
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit category")
                                    }
                                    IconButton(
                                        onClick = { deleteTarget = category },
                                        modifier = Modifier.testTag("delete_category_${category.prefix}")
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Delete category",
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

        FloatingActionButton(
            onClick = {
                editingCategory = null
                showFormDialog = true
            },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("add_category_fab")
        ) {
            Icon(Icons.Default.Add, contentDescription = "Add Category")
        }
    }

    if (showFormDialog) {
        CategoryFormDialog(
            initial = editingCategory,
            existingCategories = categories,
            onSubmit = { name, prefix, onError ->
                val target = editingCategory
                if (target == null) {
                    onCreateCategory(name, prefix) { ok, msg, _ ->
                        if (ok) showFormDialog = false else onError(msg)
                    }
                } else {
                    onUpdateCategory(target, name, prefix) { ok, msg ->
                        if (ok) showFormDialog = false else onError(msg)
                    }
                }
            },
            onDismiss = { showFormDialog = false }
        )
    }

    deleteTarget?.let { target ->
        val assignedCount = productCounts[target.id] ?: 0
        val alternatives = categories.filter { it.id != target.id }
        DeleteCategoryDialog(
            category = target,
            assignedProductCount = assignedCount,
            alternativeCategories = alternatives,
            onConfirmDelete = { reassignTo, onError ->
                onDeleteCategory(target, reassignTo) { ok, msg ->
                    if (ok) deleteTarget = null else onError(msg)
                }
            },
            onDismiss = { deleteTarget = null }
        )
    }
}

@Composable
private fun CategoryFormDialog(
    initial: CategoryEntity?,
    existingCategories: List<CategoryEntity>,
    onSubmit: (name: String, prefix: String, onError: (String) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var prefix by remember { mutableStateOf(initial?.prefix ?: "") }
    var prefixEditedManually by remember { mutableStateOf(initial != null) }
    var error by remember { mutableStateOf<String?>(null) }

    val existingPrefixes = remember(existingCategories, initial) {
        existingCategories
            .filter { it.id != initial?.id }
            .map { it.prefix }
            .toSet()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New Category" else "Edit Category") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { value ->
                        name = value
                        error = null
                        if (!prefixEditedManually) {
                            prefix = if (value.trim().isBlank()) ""
                            else ProductIdGenerator.suggestCategoryPrefix(value, existingPrefixes)
                        }
                    },
                    label = { Text("Category Name *") },
                    placeholder = { Text("e.g. Stationery, Electronics") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("category_name_input")
                )

                OutlinedTextField(
                    value = prefix,
                    onValueChange = { value ->
                        prefixEditedManually = true
                        prefix = value.uppercase().filter { it.isLetterOrDigit() }.take(6)
                        error = null
                    },
                    label = { Text("Unique Prefix *") },
                    placeholder = { Text("e.g. STN, ELE, FOOD") },
                    supportingText = {
                        Text(
                            "Used in auto Product IDs: ${prefix.ifBlank { "STN" }}-ATBP-001",
                            fontFamily = JetBrainsMono
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("category_prefix_input")
                )

                if (initial != null) {
                    Text(
                        text = "Existing Product IDs will remain unchanged.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    val cleanPrefix = ProductIdGenerator.normalizePrefix(prefix)
                    when {
                        cleanName.isBlank() -> error = "Category name is required."
                        cleanPrefix.length < 2 -> error = "Prefix must be at least 2 letters/digits."
                        else -> onSubmit(cleanName, cleanPrefix) { err -> error = err }
                    }
                },
                modifier = Modifier.testTag("save_category_button")
            ) {
                Text(if (initial == null) "Create" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun DeleteCategoryDialog(
    category: CategoryEntity,
    assignedProductCount: Int,
    alternativeCategories: List<CategoryEntity>,
    onConfirmDelete: (reassignTo: CategoryEntity?, onError: (String) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTarget by remember { mutableStateOf(alternativeCategories.firstOrNull()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete '${category.name}'?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (assignedProductCount == 0) {
                    Text("No products are assigned to this category. It can be safely deleted.")
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StatusWarning.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = StatusWarning)
                            Text(
                                text = "$assignedProductCount product(s) currently belong to '${category.name}'.",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (alternativeCategories.isEmpty()) {
                        Text(
                            text = "Create another category first so you can reassign these products before deleting.",
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusDanger
                        )
                    } else {
                        Text(
                            text = "Choose a category to reassign them to:",
                            style = MaterialTheme.typography.bodySmall
                        )
                        SearchableCategoryDropdown(
                            categories = alternativeCategories,
                            selectedCategory = selectedTarget,
                            label = "Reassign Products To *",
                            onCategorySelected = {
                                selectedTarget = it
                                error = null
                            }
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
                    if (assignedProductCount > 0 && selectedTarget == null) {
                        error = "Select a target category to reassign products."
                    } else {
                        onConfirmDelete(
                            if (assignedProductCount > 0) selectedTarget else null
                        ) { err -> error = err }
                    }
                },
                enabled = assignedProductCount == 0 || selectedTarget != null,
                colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
                modifier = Modifier.testTag("confirm_delete_category_button")
            ) {
                Text(if (assignedProductCount > 0) "Reassign & Delete" else "Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
