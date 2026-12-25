package it.liberafvg.dashcam70mai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import it.liberafvg.dashcam70mai.download.SelectionLogic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.download.DownloadUiState
import it.liberafvg.dashcam70mai.util.CameraAngle
import it.liberafvg.dashcam70mai.util.FilePresentation
import it.liberafvg.dashcam70mai.util.Recording

/**
 * Sezione «Video»: due modalità, «Cartelle» (per categoria, con una scheda per
 * ripresa che mostra le ottiche Fronte/Interno/Retro) e «Timeline» (tutte le
 * riprese unite e raggruppate per giorno, con gli eventi evidenziati).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoScreen(
    state: UiState,
    download: DownloadUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSetMode: (VideoMode) -> Unit,
    onSelectCategory: (Category) -> Unit,
    onDownload: (FileEntry) -> Unit,
    onPlay: (FileEntry) -> Unit,
    isDownloaded: (String) -> Boolean,
    downloadedTick: Int,
    onCancelDownload: () -> Unit,
    onAckDownload: () -> Unit,
    onConsumeNotice: () -> Unit,
    onConsumeError: () -> Unit,
    onEnterSelection: () -> Unit = {},
    onExitSelection: () -> Unit = {},
    onToggleSelected: (FileEntry) -> Unit = {},
    onToggleSelectAll: () -> Unit = {},
    onDownloadSelected: () -> Unit = {}
) {
    val selectableKeys = remember(state.videoMode, state.selectedCategory, state.recordings, state.timeline, downloadedTick, download) {
        val entries = if (state.videoMode == VideoMode.TIMELINE) {
            state.timeline.flatMap { day -> day.clips.flatMap { rec -> rec.cameras.mapNotNull { rec.files[it] } } }
        } else {
            state.recordings[state.selectedCategory].orEmpty().flatMap { rec -> rec.cameras.mapNotNull { rec.files[it] } }
        }
        SelectionLogic.selectable(entries, isDownloaded).map { SelectionLogic.key(it) }.toSet()
    }
    val allSelected = selectableKeys.isNotEmpty() && state.selected.containsAll(selectableKeys)

    Scaffold(
        topBar = {
            if (state.selectionMode) {
                TopAppBar(
                    title = { Text("${state.selected.size} selezionati", maxLines = 1) },
                    navigationIcon = {
                        IconButton(onClick = onExitSelection) {
                            Icon(Icons.Default.Close, contentDescription = "Esci dalla selezione")
                        }
                    },
                    actions = {
                        TextButton(onClick = onToggleSelectAll) {
                            Text(if (allSelected) "Deseleziona tutti" else "Seleziona tutti")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text("Video") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                        }
                    },
                    actions = {
                        TextButton(onClick = onEnterSelection) { Text("Seleziona") }
                        IconButton(onClick = onRefresh, enabled = !state.loadingFiles) {
                            Icon(Icons.Default.Refresh, contentDescription = "Aggiorna")
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (state.selectionMode) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = onExitSelection, modifier = Modifier.weight(1f)) { Text("Annulla") }
                        Button(
                            onClick = onDownloadSelected,
                            enabled = state.selected.isNotEmpty() && download !is DownloadUiState.Running,
                            modifier = Modifier.weight(1f)
                        ) { Text("Scarica (${state.selected.size})") }
                    }
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                SegmentedButton(
                    selected = state.videoMode == VideoMode.FOLDERS,
                    onClick = { onSetMode(VideoMode.FOLDERS) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Cartelle") }
                SegmentedButton(
                    selected = state.videoMode == VideoMode.TIMELINE,
                    onClick = { onSetMode(VideoMode.TIMELINE) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Timeline") }
            }

            DownloadStatus(download, onCancelDownload, onAckDownload)
            if (!state.notice.isNullOrBlank()) NoticeRow(state.notice, onConsumeNotice)
            if (!state.error.isNullOrBlank()) NoticeRow(state.error, onConsumeError, error = true)

            if (state.loadingFiles && state.recordings.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (state.videoMode == VideoMode.FOLDERS) {
                FolderView(state, onSelectCategory, onDownload, onPlay, isDownloaded, downloadedTick, download, onToggleSelected)
            } else {
                TimelineView(state, onDownload, onPlay, isDownloaded, downloadedTick, download, onToggleSelected)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderView(
    state: UiState,
    onSelectCategory: (Category) -> Unit,
    onDownload: (FileEntry) -> Unit,
    onPlay: (FileEntry) -> Unit,
    isDownloaded: (String) -> Boolean,
    downloadedTick: Int,
    download: DownloadUiState
,
    onToggleSelected: (FileEntry) -> Unit) {
    val categories = if (state.recordings.isNotEmpty()) {
        state.recordings.keys.toList()
    } else {
        listOf(Category.NORMAL, Category.EVENT, Category.PARKING, Category.PHOTO)
    }
    val selected = if (state.recordings.containsKey(state.selectedCategory)) {
        state.selectedCategory
    } else categories.firstOrNull() ?: Category.NORMAL
    val recordings = state.recordings[selected].orEmpty()

    Column(Modifier.fillMaxSize()) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(categories) { cat ->
                FilterChip(
                    selected = cat == selected,
                    onClick = { onSelectCategory(cat) },
                    label = { Text(FilePresentation.categoryLabel(cat)) }
                )
            }
        }
        if (recordings.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nessuna registrazione in questa cartella.")
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(recordings) { rec -> RecordingCard(rec, onDownload, onPlay, isDownloaded, downloadedTick, download, selectionMode = state.selectionMode, selected = state.selected, onToggleSelected = onToggleSelected) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimelineView(
    state: UiState,
    onDownload: (FileEntry) -> Unit,
    onPlay: (FileEntry) -> Unit,
    isDownloaded: (String) -> Boolean,
    downloadedTick: Int,
    download: DownloadUiState
,
    onToggleSelected: (FileEntry) -> Unit) {
    if (state.timeline.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Nessuna registrazione da mostrare nella Timeline.")
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        state.timeline.forEach { day ->
            item(key = "day-" + day.label) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        day.label,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (day.hasEvents) {
                        Spacer(Modifier.width(8.dp))
                        AssistChip(
                            onClick = {},
                            label = { Text("Eventi") },
                            colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                labelColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        )
                    }
                }
            }
            items(day.clips, key = { it.category.name + "-" + it.key }) { rec ->
                RecordingCard(rec, onDownload, onPlay, isDownloaded, downloadedTick, download, showCategory = true, selectionMode = state.selectionMode, selected = state.selected, onToggleSelected = onToggleSelected)
            }
        }
    }
}

@Composable
private fun RecordingCard(
    rec: Recording,
    onDownload: (FileEntry) -> Unit,
    onPlay: (FileEntry) -> Unit,
    isDownloaded: (String) -> Boolean,
    downloadedTick: Int,
    download: DownloadUiState,
    showCategory: Boolean = false,
    selectionMode: Boolean = false,
    selected: Set<String> = emptySet(),
    onToggleSelected: (FileEntry) -> Unit = {}
) {
    val running = (download as? DownloadUiState.Running)?.name
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (rec.isEvent) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        } else CardDefaults.cardColors()
    ) {
        Column(Modifier.padding(12.dp)) {
            val title = rec.primary?.let { FilePresentation.formatDate(it.name) } ?: rec.key
            Text(title, fontWeight = FontWeight.SemiBold)
            val sub = buildString {
                if (showCategory) append(FilePresentation.categoryLabel(rec.category))
                if (rec.isEvent) { if (isNotEmpty()) append(" · "); append("Evento") }
                rec.primary?.let { if (isNotEmpty()) append(" · "); append(FilePresentation.formatSize(it.size)) }
            }
            if (sub.isNotBlank()) {
                Text(sub, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            }
            Spacer(Modifier.height(4.dp))
            CameraAngle.displayOrder.forEach { angle ->
                val entry = rec.files[angle] ?: return@forEach
                val isDownloading = running == entry.name
                val local = remember(entry.name, downloadedTick, download) { isDownloaded(entry.name) }
                Row(
                    modifier = Modifier.fillMaxWidth().then(
                        if (selectionMode && !local) Modifier.clickable { onToggleSelected(entry) } else Modifier
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (selectionMode) {
                        Checkbox(
                            checked = SelectionLogic.key(entry) in selected,
                            onCheckedChange = { onToggleSelected(entry) },
                            enabled = !local
                        )
                    }
                    Text(
                        angle.label + if (local) " ✓" else "",
                        modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.SemiBold
                    )
                    if (!selectionMode) TextButton(onClick = { onPlay(entry) }) { Text("Riproduci") }
                    if (local) {
                        Text("Scaricato", style = MaterialTheme.typography.bodySmall)
                    } else if (!selectionMode) {
                        TextButton(onClick = { onDownload(entry) }, enabled = !isDownloading) {
                            Text(if (isDownloading) "Scarico…" else "Scarica")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadStatus(
    download: DownloadUiState,
    onCancel: () -> Unit,
    onAck: () -> Unit
) {
    when (download) {
        is DownloadUiState.Idle -> {}
        is DownloadUiState.Running -> {
            Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        if (download.queueTotal > 1) "Download ${download.queueIndex}/${download.queueTotal}: ${download.name}…"
                        else "Scarico ${download.name}…",
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    if (download.total > 0) {
                        LinearProgressIndicator(
                            progress = { (download.copied.toFloat() / download.total).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            FilePresentation.formatSize(download.copied) +
                                if (download.total > 0) " / ${FilePresentation.formatSize(download.total)}" else "",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall
                        )
                        TextButton(onClick = onCancel) { Text(if (download.queueTotal > 1) "Annulla coda" else "Annulla") }
                    }
                }
            }
        }
        is DownloadUiState.Done -> {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Salvato ${download.name} in ${download.folder}", modifier = Modifier.weight(1f))
                TextButton(onClick = onAck) { Text("OK") }
            }
        }
        is DownloadUiState.BatchDone -> {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val msg = buildString {
                    append(if (download.cancelled) "Coda annullata: " else "")
                    append("Scaricati ${download.ok} di ${download.total}")
                    if (download.folder.isNotBlank()) append(" in ${download.folder}")
                    if (download.failed.isNotEmpty()) append(". Non riusciti: ${download.failed.size}")
                }
                Text(msg, modifier = Modifier.weight(1f),
                    color = if (download.failed.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground)
                TextButton(onClick = onAck) { Text("OK") }
            }
        }
        is DownloadUiState.Error -> {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Download di ${download.name} non riuscito. ${download.message}",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onAck) { Text("OK") }
            }
        }
    }
}

@Composable
private fun NoticeRow(text: String, onDismiss: () -> Unit, error: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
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
