package com.anisync.android.presentation.settings

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.anisync.android.data.backup.BackupManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

@HiltViewModel
class BackupRestoreViewModel @Inject constructor(
    val backupManager: BackupManager,
) : ViewModel()

/**
 * Settings > Backup & Restore (AnymeX-style): export one backup file,
 * import it back with a preview + merge/replace choice. Passwords and
 * tokens are never included; signing in again after a restore on a new
 * install is expected and stated in the UI.
 */
@Composable
fun BackupRestoreScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: BackupRestoreViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = viewModel.backupManager

    var busy by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var preview by remember { mutableStateOf<BackupManager.BackupPreview?>(null) }
    var restored by remember { mutableStateOf(false) }
    var lastBackupAt by remember { mutableStateOf(manager.lastBackupAtMs) }
    var lastBackupName by remember { mutableStateOf(manager.lastBackupName) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "Creating backup…"
        statusMessage = null
        scope.launch {
            manager.exportTo(uri)
                .onSuccess { name ->
                    lastBackupAt = manager.lastBackupAtMs
                    lastBackupName = name
                    statusMessage = true to "Backup saved as $name"
                }
                .onFailure { err ->
                    statusMessage = false to "Backup failed: ${err.message ?: "unknown error"}"
                }
            busy = null
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "Reading backup…"
        statusMessage = null
        scope.launch {
            manager.readPreview(uri)
                .onSuccess { preview = it }
                .onFailure { err ->
                    statusMessage = false to (err.message ?: "Could not read that backup file")
                }
            busy = null
        }
    }

    fun runRestore(merge: Boolean) {
        val current = preview ?: return
        preview = null
        busy = "Restoring…"
        scope.launch {
            manager.restore(current, merge)
                .onSuccess { result ->
                    restored = true
                    statusMessage = true to
                        "Restored ${result.preferenceFiles} settings groups, " +
                        "${result.extensionRepos} extension repos, " +
                        "${result.installedExtensions} extensions and " +
                        "${result.downloads} downloads. Restart the app to apply everything."
                }
                .onFailure { err ->
                    statusMessage = false to "Restore failed: ${err.message ?: "unknown error"}"
                }
            busy = null
        }
    }

    SettingsScreenScaffold(
        title = "Backup & Restore",
        onBackClick = onBackClick,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Backup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "One file, everything local",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    BackupInfoRow(
                        icon = Icons.Default.Settings,
                        text = "Settings, theme, player/reader options and guest mode",
                    )
                    BackupInfoRow(
                        icon = Icons.Default.Extension,
                        text = "Extension repositories and your installed-extension list " +
                            "(extensions reinstall from their repos)",
                    )
                    BackupInfoRow(
                        icon = Icons.Default.Download,
                        text = "Downloads index and tracker library/progress caches " +
                            "(downloaded files themselves stay in storage)",
                    )
                    BackupInfoRow(
                        icon = Icons.Default.Lock,
                        text = "Passwords and login tokens are never included. " +
                            "After restoring on a new install, sign in again — " +
                            "your settings and library will already be here.",
                    )
                    if (lastBackupAt > 0L) {
                        Text(
                            text = "Last backup: $lastBackupName · " +
                                DateFormat.getDateTimeInstance(
                                    DateFormat.MEDIUM, DateFormat.SHORT
                                ).format(Date(lastBackupAt)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (busy != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 4.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    Text(busy!!, style = MaterialTheme.typography.bodyMedium)
                }
            }

            statusMessage?.let { (ok, message) ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (ok) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (ok) {
                                Icons.Default.CheckCircle
                            } else {
                                Icons.Default.ErrorOutline
                            },
                            contentDescription = null,
                            tint = if (ok) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (ok) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onErrorContainer
                            },
                        )
                    }
                }
            }

            Button(
                onClick = { exportLauncher.launch(manager.suggestedFileName()) },
                enabled = busy == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Export backup", fontWeight = FontWeight.Bold)
            }

            FilledTonalButton(
                onClick = {
                    importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                enabled = busy == null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import backup", fontWeight = FontWeight.Bold)
            }

            if (restored) {
                FilledTonalButton(
                    onClick = {
                        val launchIntent = context.packageManager
                            .getLaunchIntentForPackage(context.packageName)
                        if (launchIntent != null) {
                            val restart = Intent.makeRestartActivityTask(
                                launchIntent.component
                            )
                            context.startActivity(restart)
                            Runtime.getRuntime().exit(0)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text("Restart app now", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    preview?.let { current ->
        AlertDialog(
            onDismissRequest = { preview = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.Restore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = { Text("Restore this backup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Created " + DateFormat.getDateTimeInstance(
                            DateFormat.MEDIUM, DateFormat.SHORT
                        ).format(Date(current.createdAtMs)) +
                            if (current.appVersionName.isNotBlank()) {
                                " · app v${current.appVersionName}"
                            } else {
                                ""
                            }
                    )
                    Text("• ${current.preferenceKeys} settings in ${current.preferenceFiles} groups")
                    Text("• ${current.extensionRepos} extension repositories")
                    Text("• ${current.installedExtensions} installed extensions (reinstall from repos)")
                    Text("• ${current.downloads} downloads in the index")
                    if (current.savedThreads > 0) {
                        Text("• ${current.savedThreads} saved forum threads")
                    }
                    if (current.accountNames.isNotEmpty()) {
                        Text("• Accounts: ${current.accountNames.joinToString(", ")}")
                    }
                    Text(
                        "Replace overwrites current local data. Merge keeps current " +
                            "values and only adds what's missing. Your current login " +
                            "is not touched either way.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { runRestore(merge = false) }) { Text("Replace") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { runRestore(merge = true) }) { Text("Merge") }
                    TextButton(onClick = { preview = null }) { Text("Cancel") }
                }
            },
        )
    }
}

@Composable
private fun BackupInfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(18.dp)
                .padding(top = 1.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
