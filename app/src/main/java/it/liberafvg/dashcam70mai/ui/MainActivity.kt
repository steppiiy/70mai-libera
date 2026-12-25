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
        if (pendingBatch) {
            pendingBatch = false
            if (granted) maybeStartBatch()
        } else if (granted && entry != null) {
            viewModel.startDownload(this, entry)
        }
    }

    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        val entry = pendingDownload
        pendingDownload = null
        if (pendingBatch) {
            pendingBatch = false
            viewModel.downloadSelected(this)
        } else if (entry != null) {
            maybeStartDownload(entry, requestNotifications = false)
        }
    }

    // Local-network permission before BindByBanya association.
    private val localNetworkForPair = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> viewModel.startPairing() }

    // Local-network permission before the automatic connect.
    private val localNetworkForConnect = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> viewModel.autoConnect() }

    private fun localNetworkGranted(): Boolean {
        if (Build.VERSION.SDK_INT < 37) return true
        return ContextCompat.checkSelfPermission(
            this, MainViewModel.LOCAL_NETWORK_PERMISSION
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Android 17+ gates LAN traffic behind ACCESS_LOCAL_NETWORK (dropped
     * packets, no error). Ask once, up front, with a one-line reason before
     * the app tries to reach the dashcam.
     */
    private fun connectWithLocalNetworkCheck() {
        if (!localNetworkGranted()) {
            localNetworkForConnect.launch(MainViewModel.LOCAL_NETWORK_PERMISSION)
            return
        }
        viewModel.autoConnect()
    }

    private fun pairWithLocalNetworkCheck() {
        if (!localNetworkGranted()) {
            localNetworkForPair.launch(MainViewModel.LOCAL_NETWORK_PERMISSION)
            return
        }
        viewModel.startPairing()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshDiagnostics(waitMs = 2_000L)
        viewModel.onForeground()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaiTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val state by viewModel.state.collectAsState()
                    val download by viewModel.download.collectAsState()
                    val batchDone by viewModel.batchDone.collectAsState()
                    // «Indietro» di sistema: torna alla schermata precedente; esce solo dalle radici.
                    androidx.activity.compose.BackHandler(enabled = true) {
                        if (!viewModel.onSystemBack()) finish()
                    }
                    when (state.screen) {
                        Screen.Connecting -> ConnectingScreen(
                            state = state,
                            onConnect = { connectWithLocalNetworkCheck() },
                            onImport = { viewModel.goToImport() },
                            onCopied = { viewModel.markCopied() }
                        )
                        Screen.Import -> ImportScreen(
                            state = state,
                            onSave = { viewModel.saveImport(it) },
                            onClear = { viewModel.clearImport() },
                            onBack = { viewModel.closeImport() },
                            onConsumeMessages = { viewModel.consumeImportMessages() }
                        )
                        Screen.Home -> HomeScreen(
                            onLive = { viewModel.goLive() },
                            onVideo = { viewModel.goVideo() },
                            onSettings = { viewModel.goSettings() }
                        )
                        Screen.Live -> LiveScreen(
                            state = state,
                            onBack = { viewModel.goHome() },
                            onSwitchCamera = { viewModel.switchLiveCamera(it) },
                            socketFactory = { viewModel.cameraSocketFactory() },
                            onLog = { viewModel.noteLive(it) },
                            onProbe = { viewModel.runLiveProbe() },
                            onRetry = { viewModel.prepareLive() },
                            onCopied = { viewModel.markCopied() }
                        )
                        Screen.Video -> VideoScreen(
                            state = state,
                            download = download,
                            onBack = { viewModel.goHome() },
                            onRefresh = { viewModel.refreshFiles() },
                            onSetMode = { viewModel.setVideoMode(it) },
                            onSelectCategory = viewModel::selectCategory,
                            onDownload = { maybeStartDownload(it) },
                            onPlay = { viewModel.play(it) },
                            isDownloaded = { viewModel.localUriOf(it) != null },
                            downloadedTick = state.downloadedTick + batchDone.size,
                            onEnterSelection = { viewModel.enterSelection() },
                            onExitSelection = { viewModel.exitSelection() },
                            onToggleSelected = { viewModel.toggleSelected(it) },
                            onToggleSelectAll = { viewModel.toggleSelectAll() },
                            onDownloadSelected = { maybeStartBatch() },
                            onCancelDownload = { viewModel.cancelDownload(this) },
                            onAckDownload = viewModel::ackDownload,
                            onConsumeNotice = viewModel::consumeNotice,
                            onConsumeError = viewModel::consumeError
                        )
                        Screen.Player -> PlaybackScreen(
                            state = state,
                            onBack = { viewModel.closePlayer() },
                            onDownload = { maybeStartDownload(it) },
                            onFailed = { viewModel.playerFailed(it) }
                        )
                        Screen.Settings -> SettingsScreen(
                            state = state,
                            onBack = { viewModel.goHome() },
                            onImport = { viewModel.goToImport() },
                            onReset = { viewModel.clearImport() },
                            onDisconnect = { viewModel.disconnect() },
                            onPair = { pairWithLocalNetworkCheck() },
                            onManualIpChange = viewModel::setManualIp,
                            onRefreshDiagnostics = { viewModel.refreshDiagnostics() },
                            onTestRtsp = { viewModel.testRtsp() },
                            onSwitchCamera = { viewModel.switchCameraAndProbe(it) },
                            onCopied = { viewModel.markCopied() },
                            onLiveProbe = { viewModel.runLiveProbe() }
                        )
                    }
                }
            }
        }
    }

    private var pendingBatch = false

    private fun maybeStartBatch() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingBatch = true
                storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingBatch = true
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        viewModel.downloadSelected(this)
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
