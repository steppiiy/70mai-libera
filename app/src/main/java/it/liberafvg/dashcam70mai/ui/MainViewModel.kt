package it.liberafvg.dashcam70mai.ui

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.github.trunone.mai70protocol.Mai70Exception
import com.github.trunone.mai70protocol.Mai70PairingException
import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.BuildConfig
import it.liberafvg.dashcam70mai.DashcamApp
import it.liberafvg.dashcam70mai.download.DownloadService
import it.liberafvg.dashcam70mai.download.DownloadUiState
import it.liberafvg.dashcam70mai.util.CameraIps
import it.liberafvg.dashcam70mai.util.ConnectionErrors
import it.liberafvg.dashcam70mai.util.DiagnosticReport
import it.liberafvg.dashcam70mai.util.ErrorKind
import it.liberafvg.dashcam70mai.util.ProbeAttempt
import it.liberafvg.dashcam70mai.util.WifiDiagnostic
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen { Connect, Files }

data class UiState(
    val screen: Screen = Screen.Connect,
    val hasToken: Boolean = false,
    val pairing: Boolean = false,
    val secondsLeft: Int? = null,
    val loadingFiles: Boolean = false,
    val files: Map<Category, List<FileEntry>> = emptyMap(),
    val counts: Map<Category, Int> = emptyMap(),
    val selectedCategory: Category = Category.NORMAL,
    val error: String? = null,
    val notice: String? = null,
    val deleteTarget: FileEntry? = null,
    val disconnecting: Boolean = false,
    val diagnosing: Boolean = false,
    val diagnosticText: String = "",
    val manualIp: String = "",
    val mobileDataActive: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DashcamApp
    private val _state = MutableStateFlow(
        UiState(
            hasToken = app.tokenStore.hasAnyToken(),
            manualIp = app.tokenStore.manualIp().orEmpty()
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()
    val download: StateFlow<DownloadUiState> = DownloadService.state

    private var countdownJob: Job? = null

    init {
        refreshDiagnostics(waitMs = 1_500L)
    }

    fun setManualIp(value: String) {
        _state.update { it.copy(manualIp = value) }
        app.tokenStore.setManualIp(value)
    }

    fun refreshDiagnostics(waitMs: Long = 4_000L) {
        if (_state.value.pairing) return
        viewModelScope.launch {
            if (_state.value.pairing) return@launch
            _state.update { it.copy(diagnosing = true) }
            app.transport.clearAttempts()
            val wifi = runCatching { app.cameraNetwork.refresh(waitMs) }
                .getOrElse { err ->
                    WifiDiagnostic(
                        wifiFound = false,
                        notes = listOf(ConnectionErrors.formatException(err)),
                        networkPermissionLikelyBlocked = ConnectionErrors.classify(err) == ErrorKind.PERMISSION
                    )
                }
            _state.update {
                it.copy(
                    diagnosing = false,
                    mobileDataActive = wifi.mobileDataActive,
                    diagnosticText = buildReport(wifi, emptyList(), app.transport.attempts.toList())
                )
            }
        }
    }

    fun openExistingSession() {
        viewModelScope.launch {
            _state.update {
                it.copy(
                    screen = Screen.Files,
                    error = null,
                    notice = null,
                    loadingFiles = true
                )
            }
            refreshFiles(showError = true)
        }
    }

    fun startPairing() {
        if (_state.value.pairing) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    pairing = true,
                    secondsLeft = null,
                    error = null,
                    notice = null,
                    diagnosing = true
                )
            }
            app.transport.clearAttempts()
            try {
                val wifi = app.cameraNetwork.refresh(waitMs = 5_000L)
                val candidates = CameraIps.candidates(
                    manual = _state.value.manualIp,
                    gateway = wifi.gateway,
                    phoneIpv4 = wifi.phoneIpv4
                )
                _state.update {
                    it.copy(
                        diagnosing = false,
                        mobileDataActive = wifi.mobileDataActive,
                        diagnosticText = buildReport(wifi, candidates, app.transport.attempts.toList())
                    )
                }
                if (wifi.networkPermissionLikelyBlocked) {
                    failPairing(DiagnosticReport.userMessage(wifi, app.transport.attempts), wifi, candidates)
                    return@launch
                }
                val host = findReachableHost(candidates)
                val attempts = app.transport.attempts.toList()
                _state.update {
                    it.copy(diagnosticText = buildReport(wifi, candidates, attempts))
                }
                if (host == null) {
                    failPairing(DiagnosticReport.userMessage(wifi, attempts), wifi, candidates)
                    return@launch
                }
                val clientIp = app.cameraNetwork.lastSnapshot.phoneIpv4 ?: "192.168.0.2"
                val client = app.newClient(host)
                val token = client.pair(
                    onWaitingForButton = {
                        startCountdown(PAIR_SECONDS)
                    },
                    maxAttempts = PAIR_SECONDS,
                    delayMs = 1_000L,
                    clientIp = clientIp
                )
                countdownJob?.cancel()
                _state.update {
                    it.copy(diagnosticText = buildReport(app.cameraNetwork.lastSnapshot, candidates, app.transport.attempts.toList()))
                }
                if (token.isBlank()) {
                    _state.update {
                        it.copy(
                            pairing = false,
                            secondsLeft = null,
                            error = "L'associazione non ha restituito una chiave di sessione."
                        )
                    }
                    return@launch
                }
                _state.update {
                    it.copy(
                        pairing = false,
                        secondsLeft = null,
                        hasToken = true,
                        screen = Screen.Files,
                        loadingFiles = true,
                        error = null
                    )
                }
                refreshFiles(showError = true)
            } catch (e: Mai70PairingException) {
                countdownJob?.cancel()
                val wifi = app.cameraNetwork.lastSnapshot
                val attempts = app.transport.attempts.toList()
                failPairing(
                    DiagnosticReport.userMessage(wifi, attempts, e.message),
                    wifi,
                    CameraIps.candidates(_state.value.manualIp, wifi.gateway, wifi.phoneIpv4)
                )
            } catch (e: Exception) {
                countdownJob?.cancel()
                val wifi = app.cameraNetwork.lastSnapshot
                val attempts = app.transport.attempts.toList() + ProbeAttempt(
                    ip = app.currentHost,
                    url = "pair()",
                    bind = "client",
                    outcome = ConnectionErrors.formatException(e),
                    kind = ConnectionErrors.classify(e)
                )
                failPairing(
                    DiagnosticReport.userMessage(wifi, attempts, e.message),
                    wifi,
                    CameraIps.candidates(_state.value.manualIp, wifi.gateway, wifi.phoneIpv4)
                )
            }
        }
    }

    fun refreshFiles(showError: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(loadingFiles = true, error = if (showError) it.error else null) }
            val client = app.client ?: app.newClient()
            try {
                val wifi = app.cameraNetwork.refresh(waitMs = 3_000L)
                val clientIp = wifi.phoneIpv4
                if (!clientIp.isNullOrBlank()) {
                    runCatching { client.register(clientIp) }
                }
                val counts = runCatching { client.getFileCounts() }.getOrDefault(emptyMap())
                val grouped = linkedMapOf<Category, List<FileEntry>>()
                val categories = orderedCategories()
                for (category in categories) {
                    val listed = client.listFiles(category)
                    if (listed.isNotEmpty()) {
                        grouped[category] = listed.sortedByDescending { it.name }
                    }
                }
                val selected = when {
                    grouped.containsKey(_state.value.selectedCategory) -> _state.value.selectedCategory
                    grouped.isNotEmpty() -> grouped.keys.first()
                    else -> Category.NORMAL
                }
                _state.update {
                    it.copy(
                        loadingFiles = false,
                        files = grouped,
                        counts = counts,
                        selectedCategory = selected,
                        error = null
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loadingFiles = false,
                        error = if (it.files.isEmpty() || showError) {
                            humanError(e, "Non riesco a leggere i file. Controlla il Wi-Fi della dashcam. Se succede di nuovo, torna indietro e copia la diagnostica.")
                        } else it.error,
                        notice = if (it.files.isNotEmpty() && !showError) {
                            "Aggiornamento non riuscito: restano i file già caricati."
                        } else it.notice
                    )
                }
            }
        }
    }

    fun selectCategory(category: Category) {
        _state.update { it.copy(selectedCategory = category) }
    }

    fun askDelete(entry: FileEntry) {
        _state.update { it.copy(deleteTarget = entry) }
    }

    fun cancelDelete() {
        _state.update { it.copy(deleteTarget = null) }
    }

    fun confirmDelete() {
        val target = _state.value.deleteTarget ?: return
        viewModelScope.launch {
            val client = app.client ?: app.newClient()
            _state.update { it.copy(deleteTarget = null, loadingFiles = true, error = null) }
            try {
                client.delete(target)
                _state.update { current ->
                    val updated = current.files.mapValues { (cat, list) ->
                        if (cat == target.category) list.filterNot { it.name == target.name && it.path == target.path } else list
                    }.filterValues { it.isNotEmpty() }
                    current.copy(
                        loadingFiles = false,
                        files = updated,
                        notice = "Eliminato ${target.name}"
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        loadingFiles = false,
                        error = humanError(e, "Eliminazione non riuscita.")
                    )
                }
            }
        }
    }

    fun startDownload(context: Context, entry: FileEntry) {
        if (download.value is DownloadUiState.Running) {
            _state.update { it.copy(notice = "C'è già un download in corso.") }
            return
        }
        DownloadService.start(context.applicationContext, entry)
    }

    fun cancelDownload(context: Context) {
        DownloadService.cancel(context.applicationContext)
    }

    fun ackDownload() {
        DownloadService.ackTerminal()
    }

    fun markCopied() {
        _state.update { it.copy(notice = "Diagnostica copiata.") }
    }

    fun consumeNotice() {
        _state.update { it.copy(notice = null) }
    }

    fun consumeError() {
        _state.update { it.copy(error = null) }
    }

    fun disconnect() {
        viewModelScope.launch {
            _state.update { it.copy(disconnecting = true) }
            val client = app.client
            if (client != null) {
                runCatching { client.setAlbumMode(enable = false) }
            }
            app.clearSession()
            countdownJob?.cancel()
            _state.value = UiState(
                hasToken = false,
                screen = Screen.Connect,
                manualIp = app.tokenStore.manualIp().orEmpty()
            )
            refreshDiagnostics()
        }
    }

    fun backToConnect() {
        _state.update { it.copy(screen = Screen.Connect, error = null, notice = null) }
        refreshDiagnostics()
    }

    private suspend fun findReachableHost(candidates: List<String>): String? {
        for (ip in candidates) {
            val rootOk = app.transport.probeReachable(ip)
            if (rootOk) return ip
            val cgiOk = app.transport.probeReachableCgi(ip)
            if (cgiOk) return ip
        }
        return null
    }

    private fun failPairing(message: String, wifi: WifiDiagnostic, candidates: List<String>) {
        _state.update {
            it.copy(
                pairing = false,
                secondsLeft = null,
                diagnosing = false,
                error = message,
                diagnosticText = buildReport(wifi, candidates, app.transport.attempts.toList())
            )
        }
    }

    private fun buildReport(
        wifi: WifiDiagnostic,
        triedIps: List<String>,
        attempts: List<ProbeAttempt>
    ): String {
        return DiagnosticReport.format(
            appVersion = BuildConfig.VERSION_NAME,
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            wifi = wifi,
            triedIps = triedIps,
            attempts = attempts
        )
    }

    private fun startCountdown(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            for (left in seconds downTo 0) {
                _state.update { it.copy(secondsLeft = left) }
                if (left == 0) break
                delay(1_000)
            }
        }
    }

    private fun orderedCategories(): List<Category> = listOf(
        Category.NORMAL,
        Category.EVENT,
        Category.PARKING,
        Category.PHOTO,
        Category.TIME_LAPSE,
        Category.UNKNOWN
    )

    private fun humanError(e: Exception, fallback: String): String {
        if (e is Mai70Exception && !e.message.isNullOrBlank()) {
            return fallback
        }
        return fallback
    }

    companion object {
        const val PAIR_SECONDS = 30
    }
}
