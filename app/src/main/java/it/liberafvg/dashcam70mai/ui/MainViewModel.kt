package it.liberafvg.dashcam70mai.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.github.trunone.mai70protocol.Mai70Client
import com.github.trunone.mai70protocol.Mai70Exception
import com.github.trunone.mai70protocol.Mai70PairingException
import com.github.trunone.mai70protocol.models.Category
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.DashcamApp
import it.liberafvg.dashcam70mai.download.DownloadService
import it.liberafvg.dashcam70mai.download.DownloadUiState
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
    val disconnecting: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DashcamApp
    private val _state = MutableStateFlow(
        UiState(hasToken = app.tokenStore.hasToken(DashcamApp.CAMERA_IP))
    )
    val state: StateFlow<UiState> = _state.asStateFlow()
    val download: StateFlow<DownloadUiState> = DownloadService.state

    private var countdownJob: Job? = null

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
                    notice = null
                )
            }
            try {
                app.transport.updateNetworkInfo()
                val clientIp = app.transport.currentIpAddress ?: "192.168.0.2"
                val client = app.newClient()
                val token = client.pair(
                    onWaitingForButton = {
                        startCountdown(PAIR_SECONDS)
                    },
                    maxAttempts = PAIR_SECONDS,
                    delayMs = 1_000L,
                    clientIp = clientIp
                )
                countdownJob?.cancel()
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
                _state.update {
                    it.copy(
                        pairing = false,
                        secondsLeft = null,
                        error = humanPairingError(e)
                    )
                }
            } catch (e: Exception) {
                countdownJob?.cancel()
                _state.update {
                    it.copy(
                        pairing = false,
                        secondsLeft = null,
                        error = humanError(e, "Impossibile associare la dashcam. Controlla di essere collegato al suo Wi-Fi.")
                    )
                }
            }
        }
    }

    fun refreshFiles(showError: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(loadingFiles = true, error = if (showError) it.error else null) }
            val client = app.client ?: app.newClient()
            try {
                app.transport.updateNetworkInfo()
                val clientIp = app.transport.currentIpAddress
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
                            humanError(e, "Non riesco a leggere i file. Controlla il Wi-Fi della dashcam.")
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
            _state.value = UiState(hasToken = false, screen = Screen.Connect)
        }
    }

    fun backToConnect() {
        _state.update { it.copy(screen = Screen.Connect, error = null, notice = null) }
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

    private fun humanPairingError(e: Mai70PairingException): String {
        val raw = e.message.orEmpty()
        return when {
            raw.contains("timed out", ignoreCase = true) ->
                "Tempo scaduto. Premi il tasto power entro 30 secondi e riprova."
            raw.contains("BindByBanya", ignoreCase = true) || raw.contains("Wi-Fi", ignoreCase = true) ->
                "Non raggiungo la dashcam. Connettiti al Wi-Fi 70mai_T800E_xxxx (password 12345678) e riprova."
            else -> humanError(e, "Associazione non riuscita.")
        }
    }

    private fun humanError(e: Exception, fallback: String): String {
        if (e is Mai70Exception && !e.message.isNullOrBlank()) {
            // Keep a short Italian wrapper; do not dump raw CGI.
            return fallback
        }
        return fallback
    }

    companion object {
        const val PAIR_SECONDS = 30
    }
}
