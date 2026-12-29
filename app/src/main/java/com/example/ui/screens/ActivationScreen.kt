package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

/** [onCancel] is given when old records are still available behind this screen. */
@Composable
fun ActivationScreen(
    isConfigured: Boolean,
    isBusy: Boolean,
    error: String?,
    initialShopId: String = "",
    onActivate: (shopId: String, code: String) -> Unit,
    onCancel: (() -> Unit)? = null
) {
    var shopId by rememberSaveable { mutableStateOf(initialShopId) }
    var code by rememberSaveable { mutableStateOf("") }
    val canSubmit = shopId.isNotBlank() && code.isNotBlank() && !isBusy

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .imePadding()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp)
            ) {
                Text("Activate SwiftTill", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                if (!isConfigured) {
                    Text("This copy of SwiftTill was built without licence settings. Ask your supplier for the correct version.")
                    return@Column
                }
                Text(
                    "Enter the Shop ID and activation code from your supplier. You need internet for this step.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = shopId,
                    onValueChange = { shopId = it },
                    label = { Text("Shop ID") },
                    placeholder = { Text("SHOP-XXXXXXXX") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("activation_shop_id")
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("Activation code") },
                    placeholder = { Text("XXXXX-XXXXX-XXXXX-XXXXX") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (canSubmit) onActivate(shopId, code) }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("activation_code")
                )
                if (error != null) {
                    Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("activation_error"))
                }
                Button(
                    onClick = { onActivate(shopId, code) },
                    enabled = canSubmit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("activation_submit")
                ) {
                    Text(if (isBusy) "Activating..." else "Activate this phone")
                }
                if (onCancel != null) {
                    TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Back to old records") }
                }
            }
        }
    }
}
