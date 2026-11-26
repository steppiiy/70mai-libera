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
        startInForeground(name, progress = 0)
        job = scope.launch { download(entry) }
        return START_NOT_STICKY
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

        fun cancel(context: Context) {
            context.startService(Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL))
        }

        fun ackTerminal() {
            val current = _state.value
            if (current is DownloadUiState.Done || current is DownloadUiState.Error) {
                _state.value = DownloadUiState.Idle
            }
        }
    }
}

sealed class DownloadUiState {
    data object Idle : DownloadUiState()
    data class Running(val name: String, val copied: Long, val total: Long) : DownloadUiState()
    data class Done(val name: String, val folder: String) : DownloadUiState()
    data class Error(val name: String, val message: String) : DownloadUiState()
}

