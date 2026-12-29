package com.example.viewmodel

import android.app.Application
import android.app.PendingIntent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.backup.ArchivedBills
import com.example.backup.BackupPasswordException
import com.example.backup.BackupPasswordRequired
import com.example.backup.BackupRepository
import com.example.backup.BackupStatus
import com.example.backup.DriveBackup
import com.example.backup.DriveConsentRequired
import com.example.util.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class BackupPurpose { VIEW_BILLS, RESTORE }

data class BackupUiState(
    /** What is happening now, or null when idle. */
    val activity: String? = null,
    /** Null until the list has been loaded from Google Drive. */
    val driveBackups: List<DriveBackup>? = null,
    /** Set when a backup needs a password that is not saved on this phone. */
    val passwordNeededFor: BackupPurpose? = null,
    val passwordError: String? = null,
    val canUndoRestore: Boolean = false
)

sealed interface BackupEvent {
    data class Message(val text: String) : BackupEvent
    data class AskConsent(val intent: PendingIntent) : BackupEvent
    data object ShowArchive : BackupEvent
    data object RestartApp : BackupEvent
}

class BackupViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = BackupRepository.get(application)
    private var openedFile: File? = null
    private var afterConsent: (() -> Unit)? = null

    val status: StateFlow<BackupStatus?> =
        repository.status.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _ui = MutableStateFlow(BackupUiState(canUndoRestore = repository.canUndoRestore()))
    val ui: StateFlow<BackupUiState> = _ui.asStateFlow()

    private val _archive = MutableStateFlow<ArchivedBills?>(null)
    val archive: StateFlow<ArchivedBills?> = _archive.asStateFlow()

    private val _events = Channel<BackupEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    fun setPassword(password: String) = run("Saving password") {
        repository.setPassword(password)
        notify("Backup password saved. Keep a copy somewhere safe.")
    }

    fun loadDriveBackups() = run("Loading backups") { refreshList() }

    /** Carries on with whatever was waiting for access to Google Drive. */
    fun consentGiven() {
        afterConsent?.invoke()
        afterConsent = null
    }

    fun consentDeclined() {
        afterConsent = null
        notify("Google Drive was not connected, so weekly backups are off.")
    }

    fun backUpNow() = run("Backing up") {
        repository.backUpToDrive()
        notify("Backup saved to Google Drive.")
        refreshList()
    }

    fun deleteBackup(backup: DriveBackup) = run("Deleting backup") {
        repository.deleteDriveBackup(backup)
        refreshList()
        notify("Backup deleted.")
    }

    fun saveToFile(target: Uri) = run("Saving backup file") {
        repository.saveToFile(target)
        notify("Backup file saved.")
    }

    fun suggestFileName(onReady: (String) -> Unit) = run("Preparing") { onReady(repository.suggestedFileName()) }

    fun open(backup: DriveBackup, purpose: BackupPurpose) = run("Downloading backup") {
        openedFile = repository.fetch(backup)
        useOpened(purpose, password = null)
    }

    fun open(source: Uri, purpose: BackupPurpose) = run("Opening backup") {
        openedFile = repository.fetch(source)
        useOpened(purpose, password = null)
    }

    fun submitPassword(password: String) {
        val purpose = _ui.value.passwordNeededFor ?: return
        run("Opening backup") { useOpened(purpose, password) }
    }

    fun cancelPassword() {
        _ui.update { it.copy(passwordNeededFor = null, passwordError = null) }
        discardOpened()
    }

    fun undoRestore() = run("Undoing restore") {
        repository.undoRestore()
        _events.send(BackupEvent.RestartApp)
    }

    private suspend fun useOpened(purpose: BackupPurpose, password: String?) {
        val file = openedFile ?: return
        try {
            when (purpose) {
                BackupPurpose.VIEW_BILLS -> {
                    _archive.value = repository.readBills(file, password)
                    _events.send(BackupEvent.ShowArchive)
                }
                BackupPurpose.RESTORE -> {
                    repository.restore(file, password)
                    _events.send(BackupEvent.RestartApp)
                }
            }
            _ui.update { it.copy(passwordNeededFor = null, passwordError = null) }
            discardOpened()
        } catch (_: BackupPasswordRequired) {
            _ui.update { it.copy(passwordNeededFor = purpose, passwordError = null) }
        } catch (e: BackupPasswordException) {
            _ui.update { it.copy(passwordNeededFor = purpose, passwordError = e.message) }
        }
    }

    private fun discardOpened() {
        openedFile?.delete()
        openedFile = null
    }

    private suspend fun refreshList() {
        val backups = repository.listDriveBackups()
        _ui.update { it.copy(driveBackups = backups) }
    }

    private fun run(activity: String, block: suspend () -> Unit) {
        if (_ui.value.activity != null) return
        _ui.update { it.copy(activity = activity) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveConsentRequired) {
                afterConsent = { run(activity, block) }
                _events.send(BackupEvent.AskConsent(e.intent))
            } catch (e: Exception) {
                notify(Http.describe(e, "Something went wrong. Please try again."))
            } finally {
                _ui.update { it.copy(activity = null) }
            }
        }
    }

    private fun notify(text: String) {
        _events.trySend(BackupEvent.Message(text))
    }

    override fun onCleared() = discardOpened()
}
