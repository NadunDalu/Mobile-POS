package com.example.ui.screens

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.backup.BackupRepository
import com.example.backup.BackupStatus
import com.example.backup.DriveBackup
import com.example.util.Formatters
import com.example.util.restartApp
import com.example.viewmodel.BackupEvent
import com.example.viewmodel.BackupPurpose
import com.example.viewmodel.BackupUiState
import com.example.viewmodel.BackupViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Connects [BackupContent] to Google sign-in, the file picker and the app restart. */
@Composable
fun BackupScreen(
    viewModel: BackupViewModel,
    backupEmail: String,
    onNotify: (String) -> Unit,
    onShowArchive: () -> Unit
) {
    val context = LocalContext.current
    val status by viewModel.status.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    var filePurpose by rememberSaveable { mutableStateOf(BackupPurpose.VIEW_BILLS) }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) viewModel.consentGiven() else viewModel.consentDeclined()
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) viewModel.saveToFile(uri)
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.open(uri, filePurpose)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is BackupEvent.Message -> onNotify(event.text)
                is BackupEvent.AskConsent -> consent.launch(IntentSenderRequest.Builder(event.intent.intentSender).build())
                BackupEvent.ShowArchive -> onShowArchive()
                BackupEvent.RestartApp -> restartApp(context)
            }
        }
    }

    BackupContent(
        backupEmail = backupEmail,
        status = status ?: return,
        ui = ui,
        onSetPassword = viewModel::setPassword,
        onLoadBackups = viewModel::loadDriveBackups,
        onBackUpNow = viewModel::backUpNow,
        onOpenBackup = viewModel::open,
        onDeleteBackup = viewModel::deleteBackup,
        onSaveFile = { viewModel.suggestFileName(saveFile::launch) },
        onOpenFile = {
            filePurpose = it
            openFile.launch(arrayOf("*/*"))
        },
        onSubmitPassword = viewModel::submitPassword,
        onCancelPassword = viewModel::cancelPassword,
        onUndoRestore = viewModel::undoRestore
    )
}

private class Confirmation(val title: String, val text: String, val action: String, val onConfirm: () -> Unit)

@Composable
fun BackupContent(
    backupEmail: String,
    status: BackupStatus,
    ui: BackupUiState,
    onSetPassword: (String) -> Unit,
    onLoadBackups: () -> Unit,
    onBackUpNow: () -> Unit,
    onOpenBackup: (DriveBackup, BackupPurpose) -> Unit,
    onDeleteBackup: (DriveBackup) -> Unit,
    onSaveFile: () -> Unit,
    onOpenFile: (BackupPurpose) -> Unit,
    onSubmitPassword: (String) -> Unit,
    onCancelPassword: () -> Unit,
    onUndoRestore: () -> Unit
) {
    var showPasswordForm by rememberSaveable { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf<Confirmation?>(null) }
    val idle = ui.activity == null

    fun confirmRestore(from: String, start: () -> Unit) {
        confirmation = Confirmation(
            title = "Restore this backup?",
            text = "All products and bills on this phone will be replaced with $from. Bills made after that backup will no longer show. " +
                "You can undo the restore from this screen.",
            action = "Restore",
            onConfirm = start
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("backup_screen")
    ) {
        ui.activity?.let { activity ->
            item {
                Text("$activity...", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )
            }
        }

        item {
            SectionCard("Weekly backup") {
                Text("Your records are backed up to Google Drive at the end of every week, on Sunday evening or as soon as the phone is next online.")
                Text("Google account: $backupEmail", fontWeight = FontWeight.SemiBold)
                Text(
                    if (status.lastBackupAt > 0L) "Last backup: ${Formatters.dateTime(status.lastBackupAt)}" else "No backup made yet.",
                    modifier = Modifier.testTag("backup_last")
                )
                status.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (status.hasPassword) {
                    Button(onClick = onBackUpNow, enabled = idle, modifier = Modifier.testTag("backup_now")) { Text("Back up now") }
                } else {
                    Text("Set a backup password to begin. It protects your records if someone else opens the file.")
                }
                OutlinedButton(
                    onClick = { showPasswordForm = true },
                    enabled = idle,
                    modifier = Modifier.testTag("backup_password")
                ) { Text(if (status.hasPassword) "Change backup password" else "Set backup password") }
            }
        }

        item {
            SectionCard("Backups in Google Drive") {
                val backups = ui.driveBackups
                if (backups?.isEmpty() == true) Text("No backups in Google Drive yet.")
                if (backups == null) Text("See your saved backups, view old bills or restore your records.")
                OutlinedButton(onClick = onLoadBackups, enabled = idle, modifier = Modifier.testTag("backup_load")) {
                    Text(if (backups == null) "Show my backups" else "Refresh list")
                }
            }
        }
        items(ui.driveBackups.orEmpty(), key = { it.id }) { backup ->
            DriveBackupRow(
                backup = backup,
                enabled = idle,
                onView = { onOpenBackup(backup, BackupPurpose.VIEW_BILLS) },
                onRestore = {
                    confirmRestore("the backup from ${Formatters.dateTime(backup.createdAt)}") {
                        onOpenBackup(backup, BackupPurpose.RESTORE)
                    }
                },
                onDelete = {
                    confirmation = Confirmation(
                        title = "Delete this backup?",
                        text = "The backup from ${Formatters.dateTime(backup.createdAt)} will be permanently deleted from Google Drive.",
                        action = "Delete",
                        onConfirm = { onDeleteBackup(backup) }
                    )
                }
            )
        }

        item {
            SectionCard("Backup files") {
                Text("Use a backup file saved on this phone, a memory card or a computer.")
                OutlinedButton(onClick = { onOpenFile(BackupPurpose.VIEW_BILLS) }, enabled = idle) { Text("View old bills from a file") }
                OutlinedButton(
                    onClick = { confirmRestore("the file you choose") { onOpenFile(BackupPurpose.RESTORE) } },
                    enabled = idle
                ) { Text("Restore from a file") }
                OutlinedButton(onClick = onSaveFile, enabled = idle && status.hasPassword) { Text("Save a backup file") }
            }
        }

        if (ui.canUndoRestore) {
            item {
                SectionCard("Undo last restore") {
                    Text("Go back to the records this phone had before the last restore.")
                    OutlinedButton(
                        onClick = {
                            confirmation = Confirmation(
                                title = "Undo the last restore?",
                                text = "The records from before the restore will replace the current ones. Bills made since the restore will no longer show.",
                                action = "Undo restore",
                                onConfirm = onUndoRestore
                            )
                        },
                        enabled = idle
                    ) { Text("Undo restore") }
                }
            }
        }
    }

    confirmation?.let { current ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(current.title) },
            text = { Text(current.text) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmation = null
                        current.onConfirm()
                    },
                    modifier = Modifier.testTag("confirm_action")
                ) { Text(current.action) }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancel") } }
        )
    }

    if (showPasswordForm) {
        NewPasswordDialog(
            onSave = {
                showPasswordForm = false
                onSetPassword(it)
            },
            onDismiss = { showPasswordForm = false }
        )
    }

    if (ui.passwordNeededFor != null) {
        var password by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = onCancelPassword,
            title = { Text("Backup password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Enter the password that was set when this backup was made.")
                    PasswordField(password, { password = it }, "Backup password", ui.passwordError)
                }
            },
            confirmButton = {
                Button(onClick = { onSubmitPassword(password) }, enabled = idle && password.isNotEmpty()) {
                    Text(if (idle) "Open backup" else "Opening...")
                }
            },
            dismissButton = { TextButton(onClick = onCancelPassword, enabled = idle) { Text("Cancel") } }
        )
    }
}

@Composable
private fun NewPasswordDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set backup password") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Write this password down. Nobody can recover it, and you need it to restore on a new phone.")
                PasswordField(password, { password = it }, "New password", null, Modifier.testTag("new_backup_password"))
                PasswordField(repeated, { repeated = it }, "Repeat password", error, Modifier.testTag("repeat_backup_password"))
                Text("Backups already made keep their old password.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    error = when {
                        password.length < BackupRepository.MIN_PASSWORD -> "Use at least ${BackupRepository.MIN_PASSWORD} characters."
                        password != repeated -> "The passwords do not match."
                        else -> null
                    }
                    if (error == null) onSave(password)
                },
                modifier = Modifier.testTag("save_backup_password")
            ) { Text("Save password") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, error: String?, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun DriveBackupRow(backup: DriveBackup, enabled: Boolean, onView: () -> Unit, onRestore: () -> Unit, onDelete: () -> Unit) {
    var showMenu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(Formatters.dateTime(backup.createdAt), fontWeight = FontWeight.SemiBold)
            Text("${(backup.sizeBytes / 1024).coerceAtLeast(1)} KB", style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = onView, enabled = enabled) { Text("View bills") }
        IconButton(onClick = { showMenu = true }, enabled = enabled) {
            Icon(Icons.Default.MoreVert, contentDescription = "More options for this backup")
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(text = { Text("Restore") }, onClick = { showMenu = false; onRestore() })
                DropdownMenuItem(text = { Text("Delete") }, onClick = { showMenu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}
