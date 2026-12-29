package com.example.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.license.LicenceState
import com.example.license.ReadOnlyReason

fun readOnlyMessage(reason: ReadOnlyReason): String = when (reason) {
    ReadOnlyReason.EXPIRED -> "Your subscription has ended. Renew it to make new bills. Old records are still available."
    ReadOnlyReason.SUSPENDED -> "This licence is deactivated. Contact your supplier to make new bills. Old records are still available."
    ReadOnlyReason.OFFLINE_TOO_LONG -> "Connect to the internet to confirm your licence, then you can make new bills again."
    ReadOnlyReason.PHONE_REMOVED -> "This phone was removed from the licence. Enter a new activation code to make new bills."
}

fun licenceWarning(state: LicenceState): String? = when {
    state is LicenceState.ReadOnly -> readOnlyMessage(state.reason)
    state is LicenceState.Active && state.daysUntilExpiry <= 7 ->
        "Your subscription ends in ${days(state.daysUntilExpiry)}. Contact your supplier to renew."
    state is LicenceState.Active && state.daysUntilCheckNeeded <= 5 ->
        "Connect to the internet within ${days(state.daysUntilCheckNeeded)} to keep billing."
    else -> null
}

private fun days(count: Int) = if (count == 1) "1 day" else "$count days"

@Composable
fun NoticeBar(message: String, actionLabel: String, isUrgent: Boolean, onAction: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (isUrgent) colors.errorContainer else colors.secondaryContainer,
        contentColor = if (isUrgent) colors.onErrorContainer else colors.onSecondaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("notice_bar")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 4.dp)
        ) {
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp)
            )
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}
