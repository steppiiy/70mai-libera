package it.liberafvg.dashcam70mai.download

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import it.liberafvg.dashcam70mai.DashcamApp
import it.liberafvg.dashcam70mai.R
import it.liberafvg.dashcam70mai.util.FilePresentation
import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            job?.cancel()
            stopSelf()
            return START_NOT_STICKY
        }
        val name = intent?.getStringExtra(EXTRA_NAME) ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        val path = intent.getStringExtra(EXTRA_PATH) ?: ""
        val size = intent.getLongExtra(EXTRA_SIZE, 0L)
        val type = intent.getIntExtra(EXTRA_CATEGORY, Category.UNKNOWN.type)
        val entry = FileEntry(
            path = path,
            name = name,
            size = size,
            category = Category.fromType(type)
        )
        val names = intent.getStringArrayExtra(EXTRA_BATCH_NAMES)
        val batch = if (names != null && names.size > 1) {
            val paths = intent.getStringArrayExtra(EXTRA_BATCH_PATHS) ?: arrayOfNulls<String>(names.size)
            val sizes = intent.getLongArrayExtra(EXTRA_BATCH_SIZES) ?: LongArray(names.size)
            val cats = intent.getIntArrayExtra(EXTRA_BATCH_CATS) ?: IntArray(names.size)
            names.indices.map { i -> FileEntry(paths[i] ?: "", names[i], sizes[i], Category.fromType(cats[i])) }
        } else listOf(entry)
        startInForeground(name, progress = 0)
        job?.cancel()
        job = scope.launch { if (batch.size > 1) downloadBatch(batch) else download(entry) }
        return START_NOT_STICKY
    }

    /** Coda sequenziale: un file alla volta, nell'ordine scelto. */
    private suspend fun downloadBatch(entries: List<FileEntry>) {
        val app = application as DashcamApp
        val client = app.client ?: app.newClient()
        var ok = 0
        val failed = mutableListOf<String>()
        var folder = ""
        acquireWakeLock()
        try {
            for ((i, entry) in entries.withIndex()) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                val index = i + 1
                var target: DownloadTarget? = null
                try {
                    _state.value = DownloadUiState.Running(entry.name, 0, entry.size, index, entries.size)
                    startInForeground("Download $index/${entries.size}: ${entry.name}", 0)
                    target = MediaStoreWriter.createTarget(this, entry)
                    client.openFile(entry).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var copied = 0L
                        val total = entry.size.coerceAtLeast(0L)
                        while (true) {
                            kotlinx.coroutines.currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            target.stream.write(buffer, 0, read)
                            copied += read
                            val percent = if (total > 0L) ((copied * 100L) / total).toInt().coerceIn(0, 99) else 0
                            _state.value = DownloadUiState.Running(entry.name, copied, total, index, entries.size)
                            startInForeground("Download $index/${entries.size}: ${entry.name}", percent)
                        }
                        target.stream.flush()
                    }
                    target.stream.close()
                    MediaStoreWriter.finalize(this, target, success = true)
                    ok++
                    folder = MediaStoreWriter.folderLabel(entry)
                    _batchDone.value = _batchDone.value + entry.name
                } catch (c: kotlinx.coroutines.CancellationException) {
                    runCatching { target?.stream?.close() }
                    target?.let { MediaStoreWriter.finalize(this, it, success = false) }
                    throw c
                } catch (e: Exception) {
                    runCatching { target?.stream?.close() }
                    target?.let { MediaStoreWriter.finalize(this, it, success = false) }
                    failed += entry.name
                }
            }
            _state.value = DownloadUiState.BatchDone(ok, failed.toList(), entries.size, folder)
        } catch (c: kotlinx.coroutines.CancellationException) {
            _state.value = DownloadUiState.BatchDone(ok, failed.toList(), entries.size, folder, cancelled = true)
        } finally {
            releaseWakeLock()
            stopSelf()
        }
    }

    private suspend fun download(entry: FileEntry) {
        val app = application as DashcamApp
        val client = app.client ?: app.newClient()
        var target: DownloadTarget? = null
        try {
            _state.value = DownloadUiState.Running(entry.name, 0, entry.size)
            acquireWakeLock()
            target = MediaStoreWriter.createTarget(this, entry)
            client.openFile(entry).use { input ->
                val buffer = ByteArray(64 * 1024)
                var copied = 0L
                val total = entry.size.coerceAtLeast(0L)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    target.stream.write(buffer, 0, read)
                    copied += read
                    val percent = if (total > 0L) ((copied * 100L) / total).toInt().coerceIn(0, 99) else 0
                    _state.value = DownloadUiState.Running(entry.name, copied, total)
                    startInForeground(entry.name, percent)
                }
                target.stream.flush()
            }
            target.stream.close()
            MediaStoreWriter.finalize(this, target, success = true)
            _state.value = DownloadUiState.Done(entry.name, MediaStoreWriter.folderLabel(entry))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            runCatching { target?.stream?.close() }
            target?.let { MediaStoreWriter.finalize(this, it, success = false) }
            _state.value = DownloadUiState.Idle
            throw cancelled
        } catch (e: Exception) {
            runCatching { target?.stream?.close() }
            target?.let { MediaStoreWriter.finalize(this, it, success = false) }
            val message = e.message?.takeIf { it.isNotBlank() } ?: "Download non riuscito"
            _state.value = DownloadUiState.Error(entry.name, message)
        } finally {
            releaseWakeLock()
            stopSelf()
        }
    }

    private fun startInForeground(name: String, progress: Int) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.download_notification_title))
            .setContentText(name)
            .setSmallIcon(R.drawable.ic_notification)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress, progress <= 0)
            .setContentIntent(openAppIntent())
            .addAction(
                0,
                if (name.startsWith("Download ")) "Annulla coda" else "Annulla",
                android.app.PendingIntent.getService(
                    this, 1,
                    Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /** Riapre l'app esistente (singleTop) senza crearne una nuova né cambiarne la schermata. */
    private fun openAppIntent(): android.app.PendingIntent {
        val intent = Intent(this, it.liberafvg.dashcam70mai.ui.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return android.app.PendingIntent.getActivity(
            this, 0, intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "70maiLibera:download").apply {
            setReferenceCounted(false)
            acquire(3 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "downloads"
        const val NOTIFICATION_ID = 71
        private const val EXTRA_NAME = "name"
        private const val EXTRA_PATH = "path"
        private const val EXTRA_SIZE = "size"
        private const val EXTRA_CATEGORY = "category"
        private const val EXTRA_BATCH_NAMES = "batch_names"
        private const val EXTRA_BATCH_PATHS = "batch_paths"
        private const val EXTRA_BATCH_SIZES = "batch_sizes"
        private const val EXTRA_BATCH_CATS = "batch_cats"
        const val ACTION_CANCEL = "it.liberafvg.dashcam70mai.DOWNLOAD_CANCEL"

        private val _state = MutableStateFlow<DownloadUiState>(DownloadUiState.Idle)
        val state: StateFlow<DownloadUiState> = _state.asStateFlow()

        fun start(context: Context, entry: FileEntry) {
            val intent = Intent(context, DownloadService::class.java).apply {
                putExtra(EXTRA_NAME, entry.name)
                putExtra(EXTRA_PATH, entry.path)
                putExtra(EXTRA_SIZE, entry.size)
                putExtra(EXTRA_CATEGORY, entry.category.type)
            }
            context.startForegroundService(intent)
        }

        private val _batchDone = MutableStateFlow<Set<String>>(emptySet())
        /** Nomi dei file completati nella coda corrente (per aggiornare «Scaricato»). */
        val batchDone: StateFlow<Set<String>> = _batchDone.asStateFlow()

        fun startBatch(context: Context, entries: List<FileEntry>) {
            if (entries.isEmpty()) return
            if (entries.size == 1) { start(context, entries.first()); return }
            _batchDone.value = emptySet()
            val intent = Intent(context, DownloadService::class.java).apply {
                putExtra(EXTRA_NAME, entries.first().name)
                putExtra(EXTRA_BATCH_NAMES, entries.map { it.name }.toTypedArray())
                putExtra(EXTRA_BATCH_PATHS, entries.map { it.path }.toTypedArray())
                putExtra(EXTRA_BATCH_SIZES, entries.map { it.size }.toLongArray())
                putExtra(EXTRA_BATCH_CATS, entries.map { it.category.type }.toIntArray())
            }
            context.startForegroundService(intent)
        }

        fun cancel(context: Context) {
            context.startService(Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL))
        }

        fun ackTerminal() {
            val current = _state.value
            if (current is DownloadUiState.Done || current is DownloadUiState.Error || current is DownloadUiState.BatchDone) {
                _state.value = DownloadUiState.Idle
            }
        }
    }
}

sealed class DownloadUiState {
    data object Idle : DownloadUiState()
    data class Running(
        val name: String,
        val copied: Long,
        val total: Long,
        /** Posizione nella coda (1..queueTotal); 1/1 per un download singolo. */
        val queueIndex: Int = 1,
        val queueTotal: Int = 1
    ) : DownloadUiState()
    data class BatchDone(
        val ok: Int,
        val failed: List<String>,
        val total: Int,
        val folder: String,
        val cancelled: Boolean = false
    ) : DownloadUiState()
    data class Done(val name: String, val folder: String) : DownloadUiState()
    data class Error(val name: String, val message: String) : DownloadUiState()
}

