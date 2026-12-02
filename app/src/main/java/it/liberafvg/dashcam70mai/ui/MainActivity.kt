package it.liberafvg.dashcam70mai.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import com.github.trunone.mai70protocol.models.FileEntry

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var pendingDownload: FileEntry? = null

    private val storagePermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val entry = pendingDownload
        pendingDownload = null
        if (granted && entry != null) {
            viewModel.startDownload(this, entry)
        }
    }

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val entry = pendingDownload
        pendingDownload = null
        if (entry != null) {
            maybeStartDownload(entry, requestNotifications = false)
        }
    }

    private val localNetworkPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Pair anyway: the diagnostics show whether the permission was granted.
        viewModel.startPairing()
    }

    /**
     * Android 17+ gates LAN traffic behind ACCESS_LOCAL_NETWORK (dropped
     * packets, no error). With targetSdk 35 it is normally granted with
     * INTERNET; if it is not, ask once before pairing.
     */
    private fun pairWithLocalNetworkCheck() {
        if (Build.VERSION.SDK_INT >= 37) {
            val granted = ContextCompat.checkSelfPermission(
                this, MainViewModel.LOCAL_NETWORK_PERMISSION
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                localNetworkPermission.launch(MainViewModel.LOCAL_NETWORK_PERMISSION)
                return
            }
        }
        viewModel.startPairing()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshDiagnostics(waitMs = 2_000L)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaiTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val state by viewModel.state.collectAsState()
                    val download by viewModel.download.collectAsState()
                    when (state.screen) {
                        Screen.Connect -> ConnectScreen(
                            state = state,
                            onPair = { pairWithLocalNetworkCheck() },
                            onConnectImported = { viewModel.connectImported() },
                            onImport = { viewModel.goToImport() },
                            onOpenSession = { viewModel.openExistingSession() },
                            onManualIpChange = viewModel::setManualIp,
                            onRefreshDiagnostics = { viewModel.refreshDiagnostics() },
                            onTestRtsp = { viewModel.testRtsp() },
                            onSwitchCamera = { viewModel.switchCameraAndProbe(it) },
                            onCopied = { viewModel.markCopied() }
                        )
                        Screen.Import -> ImportScreen(
                            state = state,
                            onSave = { viewModel.saveImport(it) },
                            onClear = { viewModel.clearImport() },
                            onBack = { viewModel.backToConnect() },
                            onConsumeMessages = { viewModel.consumeImportMessages() }
                        )
                        Screen.Files -> FileListScreen(
                            state = state,
                            download = download,
                            onSelectCategory = viewModel::selectCategory,
                            onRefresh = { viewModel.refreshFiles() },
                            onDownload = { maybeStartDownload(it) },
                            onAskDelete = viewModel::askDelete,
                            onCancelDelete = viewModel::cancelDelete,
                            onConfirmDelete = viewModel::confirmDelete,
                            onCancelDownload = { viewModel.cancelDownload(this) },
                            onAckDownload = viewModel::ackDownload,
                            onDisconnect = viewModel::disconnect,
                            onBack = viewModel::backToConnect,
                            onConsumeNotice = viewModel::consumeNotice,
                            onConsumeError = viewModel::consumeError
                        )
                    }
                }
            }
        }
    }

    private fun maybeStartDownload(entry: FileEntry, requestNotifications: Boolean = true) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingDownload = entry
                storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }
        if (requestNotifications && Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingDownload = entry
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.startDownload(this, entry)
    }
}
