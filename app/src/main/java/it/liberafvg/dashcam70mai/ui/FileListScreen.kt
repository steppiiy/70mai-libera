package it.liberafvg.dashcam70mai.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.download.DownloadUiState
import it.liberafvg.dashcam70mai.util.FilePresentation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileListScreen(
    state: UiState,
    download: DownloadUiState,
    onSelectCategory: (Category) -> Unit,
    onRefresh: () -> Unit,
    onDownload: (FileEntry) -> Unit,
    onAskDelete: (FileEntry) -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onCancelDownload: () -> Unit,
    onAckDownload: () -> Unit,
    onDisconnect: () -> Unit,
    onBack: () -> Unit,
    onConsumeNotice: () -> Unit,
    onConsumeError: () -> Unit
) {
    val categories = if (state.files.isNotEmpty()) {
        state.files.keys.toList()
    } else {
        listOf(Category.NORMAL, Category.EVENT, Category.PARKING, Category.PHOTO)
    }
    val visible = state.files[state.selectedCategory].orEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("File sulla dashcam") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                },
                actions = {
                    IconButton(onClick = onRefresh, enabled = !state.loadingFiles) {
                        Icon(Icons.Default.Refresh, contentDescription = "Aggiorna")
                    }
                    TextButton(onClick = onDisconnect) {
                        Text("Disassocia")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Text(
                text = "Durante la consultazione la dashcam può mettere in pausa la registrazione.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )

            DownloadBanner(
                state = download,
                onCancel = onCancelDownload,
                onAck = onAckDownload
            )

            if (!state.notice.isNullOrBlank()) {
                NoticeRow(state.notice, onConsumeNotice)
            }
            if (!state.error.isNullOrBlank()) {
                NoticeRow(state.error, onConsumeError, error = true)
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categories, key = { it.name }) { category ->
                    val count = state.files[category]?.size ?: state.counts[category] ?: 0
                    FilterChip(
                        selected = state.selectedCategory == category,
                        onClick = { onSelectCategory(category) },
                        label = { Text("${FilePresentation.categoryLabel(category)} ($count)") }
                    )
                }
            }

            when {
                state.loadingFiles && state.files.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text("Carico i file dalla scheda…")
                        }
                    }
                }
                visible.isEmpty() -> {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (state.files.isEmpty()) "Nessun file trovato sulla scheda."
                            else "Nessun file in questa sezione."
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(visible, key = { "${it.path}/${it.name}" }) { entry ->
                            FileRow(
                                entry = entry,
                                busy = download is DownloadUiState.Running,
                                onDownload = { onDownload(entry) },
                                onDelete = { onAskDelete(entry) }
                            )
                        }
                        item { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }

    val target = state.deleteTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = { Text("Eliminare il file?") },
            text = {
                Text("«${target.name}» verrà rimosso dalla scheda della dashcam. Questa operazione non si può annullare.")
            },
            confirmButton = {
                TextButton(onClick = onConfirmDelete) { Text("Elimina") }
            },
            dismissButton = {
                TextButton(onClick = onCancelDelete) { Text("Annulla") }
            }
        )
    }
}

@Composable
private fun FileRow(
    entry: FileEntry,
    busy: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(entry.name, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${FilePresentation.formatDate(entry.name)}  ·  ${FilePresentation.formatSize(entry.size)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                )
            }
            TextButton(onClick = onDownload, enabled = !busy) {
                Text("Scarica")
            }
            TextButton(onClick = onDelete, enabled = !busy) {
                Text("Elimina")
            }
        }
    }
}

@Composable
private fun DownloadBanner(
    state: DownloadUiState,
    onCancel: () -> Unit,
    onAck: () -> Unit
) {
    when (state) {
        is DownloadUiState.Idle -> Unit
        is DownloadUiState.Running -> {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("Scarico ${state.name}", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    val progress = if (state.total > 0L) {
                        (state.copied.toFloat() / state.total.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (state.total > 0L) {
                                "${FilePresentation.formatSize(state.copied)} di ${FilePresentation.formatSize(state.total)}"
                            } else {
                                FilePresentation.formatSize(state.copied)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onCancel) { Text("Annulla") }
                    }
                }
            }
        }
        is DownloadUiState.Done -> {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Salvato ${state.name} in ${state.folder}",
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onAck) { Text("OK") }
                }
            }
        }
        is DownloadUiState.Error -> {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Download di ${state.name} non riuscito. ${state.message}",
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onAck) { Text("OK") }
                }
            }
        }
    }
}

@Composable
private fun NoticeRow(text: String, onDismiss: () -> Unit, error: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        TextButton(onClick = onDismiss) { Text("OK") }
    }
}
