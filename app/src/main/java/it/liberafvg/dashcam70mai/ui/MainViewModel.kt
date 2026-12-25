package it.liberafvg.dashcam70mai.ui

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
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
import it.liberafvg.dashcam70mai.util.ResultCodes
import it.liberafvg.dashcam70mai.data.ImportedPairing
import it.liberafvg.dashcam70mai.net.CameraPairing
import it.liberafvg.dashcam70mai.net.CameraRtsp
import it.liberafvg.dashcam70mai.net.Mai70LiveStream
import com.github.trunone.mai70protocol.models.Authority
import it.liberafvg.dashcam70mai.util.WifiDiagnostic
import it.liberafvg.dashcam70mai.util.ErrorChain
import it.liberafvg.dashcam70mai.util.FilePresentation
import it.liberafvg.dashcam70mai.util.ClipGrouping
import it.liberafvg.dashcam70mai.util.CameraAngle
import it.liberafvg.dashcam70mai.net.T800EFileLister
import it.liberafvg.dashcam70mai.net.T800EListing
import it.liberafvg.dashcam70mai.download.LocalMedia
import it.liberafvg.dashcam70mai.download.SelectionLogic
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen { Connecting, Import, Home, Live, Video, Settings, Player }

enum class VideoMode { FOLDERS, TIMELINE }

data class UiState(
    val screen: Screen = Screen.Connecting,
    val hasToken: Boolean = false,
    val hasImport: Boolean = false,
    val importError: String? = null,
    val importNotice: String? = null,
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
    val mobileDataActive: Boolean = false,
    val phase: String? = null,
    val rtspTesting: Boolean = false,
    val liveCamera: Mai70LiveStream.CameraChannel = Mai70LiveStream.CameraChannel.FRONT,
    val recordings: Map<Category, List<it.liberafvg.dashcam70mai.util.Recording>> = emptyMap(),
    val timeline: List<it.liberafvg.dashcam70mai.util.DaySection> = emptyList(),
    val videoMode: VideoMode = VideoMode.FOLDERS,
    val connecting: Boolean = false,
    val autoConnectTried: Boolean = false,
    val playerReloadTick: Int = 0,
    val cameraHost: String? = null,
    val connected: Boolean = false,
    /** Diretta pronta: modalità album chiusa, il lettore può partire. */
    val liveReady: Boolean = false,
    val livePreparing: Boolean = false,
    /** Log della diretta: tentativi del lettore con cause, sonda RTSP. */
    val liveLog: String = "",
    val liveProbing: Boolean = false,
    val playerEntry: FileEntry? = null,
    val playerLocalUri: String? = null,
    val playerRemoteUrl: String? = null,
    val playerError: String? = null,
    val playerPreparing: Boolean = false,
    val selectionMode: Boolean = false,
    val selected: Set<String> = emptySet(),
    /** Cambia quando un download finisce, per ricontrollare i file locali. */
    val downloadedTick: Int = 0
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DashcamApp
    private val _state = MutableStateFlow(
        UiState(
            hasToken = app.tokenStore.hasAnyToken(),
            hasImport = app.importStore.has(),
            manualIp = app.tokenStore.manualIp().orEmpty(),
            screen = if (app.importStore.has()) Screen.Connecting else Screen.Import
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()
    val download: StateFlow<DownloadUiState> = DownloadService.state
    val batchDone: StateFlow<Set<String>> = DownloadService.batchDone

    private var countdownJob: Job? = null
    private var diagnosticsJob: Job? = null
    private var connectJob: Job? = null
    private var connectWatchdog: Job? = null

    /** Context of the current/last run, so the report can be rebuilt live. */
    @Volatile
    private var reportWifi: WifiDiagnostic = WifiDiagnostic(wifiFound = false)
    @Volatile
    private var reportCandidates: List<String> = emptyList()
    @Volatile
    private var reportPhase: String? = null

    init {
        // Every HTTP/TCP attempt refreshes the diagnostics text immediately,
        // so a report copied while pairing is still running is accurate.
        viewModelScope.launch {
            app.cameraNetwork.mobileDataFlow.collect { active ->
                _state.update { it.copy(mobileDataActive = active) }
                reportWifi = reportWifi.copy(mobileDataActive = active)
            }
        }
        viewModelScope.launch {
            app.transport.attemptsFlow.collect { attempts ->
                _state.update { it.copy(diagnosticText = buildReport(attempts)) }
            }
        }
        refreshDiagnostics(waitMs = 1_500L)
    }

    private fun publishReport(
        wifi: WifiDiagnostic = reportWifi,
        candidates: List<String> = reportCandidates,
        phase: String? = reportPhase
    ) {
        reportWifi = wifi
        reportCandidates = candidates
        reportPhase = phase
        _state.update { it.copy(phase = phase, diagnosticText = buildReport(app.transport.attempts)) }
    }

    fun setManualIp(value: String) {
        _state.update { it.copy(manualIp = value) }
        app.tokenStore.setManualIp(value)
    }

    fun refreshDiagnostics(waitMs: Long = 4_000L) {
        if (_state.value.pairing) return
        diagnosticsJob?.cancel()
        diagnosticsJob = viewModelScope.launch {
            if (_state.value.pairing) return@launch
            _state.update { it.copy(diagnosing = true) }
            // The attempts of the last pairing are kept: coming back from
            // Settings or from the chat app (onResume) must not wipe them.
            val wifi = runCatching { app.cameraNetwork.refresh(waitMs) }
                .getOrElse { err ->
                    WifiDiagnostic(
                        wifiFound = false,
                        notes = listOf(ConnectionErrors.formatException(err)),
                        networkPermissionLikelyBlocked = ConnectionErrors.classify(err) == ErrorKind.PERMISSION
                    )
                }
            if (_state.value.pairing) return@launch
            _state.update { it.copy(diagnosing = false, mobileDataActive = wifi.mobileDataActive) }
            publishReport(
                wifi = wifi,
                phase = if (app.transport.attempts.isEmpty()) "rete aggiornata" else "rete aggiornata; tentativi dell'ultima associazione qui sotto"
            )
        }
    }

    // ---- Import "Importa abbinamento" ---------------------------------

    /** Schermata da cui si è aperta l'importazione (per «Indietro»). */
    private var importReturn: Screen? = null

    fun goToImport() {
        importReturn = _state.value.screen.takeIf { it != Screen.Import }
        _state.update { it.copy(screen = Screen.Import, importError = null, importNotice = null) }
    }

    /** «Indietro» di sistema. Ritorna false se la schermata è radice (l'app si chiude). */
    fun onSystemBack(): Boolean {
        val st = _state.value
        if (st.screen == Screen.Video && st.selectionMode) {
            exitSelection()
            return true
        }
        val target = BackNavigation.target(st.screen, importReturn, st.connected) ?: return false
        when (st.screen) {
            Screen.Player -> closePlayer()
            Screen.Import -> closeImport()
            else -> if (target == Screen.Home) goHome() else _state.update { it.copy(screen = target, error = null, notice = null) }
        }
        return true
    }

    fun saveImport(pairing: ImportedPairing) {
        viewModelScope.launch {
            runCatching {
                app.importStore.save(pairing)
                app.tokenStore.setPairingUserId(pairing.userId)
            }.onFailure { e ->
                _state.update { it.copy(importError = "Salvataggio non riuscito: ${e.javaClass.simpleName}") }
                return@launch
            }
            _state.update {
                it.copy(
                    hasImport = true,
                    importError = null,
                    importNotice = "Abbinamento importato e salvato (cifrato sul telefono).",
                    screen = Screen.Connecting,
                    autoConnectTried = false,
                    notice = null
                )
            }
        }
    }

    fun clearImport() {
        app.importStore.clear()
        _state.update { it.copy(hasImport = false, importNotice = "Abbinamento importato rimosso.") }
    }

    fun consumeImportMessages() {
        _state.update { it.copy(importError = null, importNotice = null) }
    }

    /**
     * T800E re-connect using the imported credentials: SecretKeyConfirm over
     * the camera Wi-Fi, then register + file listing (no BindByBanya, no
     * power-button press, no cloud).
     */
    fun connectImported() {
        if (_state.value.pairing || _state.value.connecting) return
        val imported = app.importStore.load()
        if (imported == null) {
            _state.update { it.copy(autoConnectTried = true, error = "Nessun abbinamento importato. Tocca «Importa abbinamento».") }
            return
        }
        // Stato impostato SUBITO (non dentro la coroutine), così due chiamate
        // ravvicinate non partono entrambe e la UI mostra subito l'avanzamento.
        _state.update {
            it.copy(pairing = true, connecting = true, connected = false, autoConnectTried = true, secondsLeft = null, error = null, notice = null, diagnosing = true)
        }
        diagnosticsJob?.cancel()
        connectWatchdog?.cancel()
        connectJob = viewModelScope.launch {
            app.transport.clearAttempts()
            publishReport(candidates = emptyList(), phase = "Passo 1/4: cerco il Wi-Fi della dashcam…")
            if (Build.VERSION.SDK_INT >= 37 && ContextCompat.checkSelfPermission(app, LOCAL_NETWORK_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
                failPairing(
                    "Permesso «Dispositivi nelle vicinanze» (rete locale) negato: senza, Android blocca il traffico verso la dashcam. Consentilo in Impostazioni › App › 70mai Libera › Autorizzazioni e tocca «Riprova».",
                    app.cameraNetwork.lastSnapshot, emptyList()
                )
                return@launch
            }
            try {
                val wifi = app.cameraNetwork.refresh(waitMs = 5_000L)
                val candidates = CameraIps.candidates(
                    manual = _state.value.manualIp,
                    gateway = wifi.gateway,
                    phoneIpv4 = wifi.phoneIpv4
                )
                _state.update { it.copy(mobileDataActive = wifi.mobileDataActive) }
                publishReport(wifi, candidates, "Passo 2/4: cerco la dashcam sulla rete (TCP porta 80)…")
                if (wifi.networkPermissionLikelyBlocked) {
                    failPairing(DiagnosticReport.userMessage(wifi, app.transport.attempts), wifi, candidates)
                    return@launch
                }
                val host = findReachableHost(candidates)
                _state.update { it.copy(diagnosing = false) }
                if (host == null) {
                    failPairing(DiagnosticReport.userMessage(wifi, app.transport.attempts), wifi, candidates)
                    return@launch
                }
                publishReport(phase = "Passo 3/4: dashcam trovata su $host, scambio chiavi (SecretKeyConfirm)…")
                val clientIp = app.cameraNetwork.lastSnapshot.phoneIpv4 ?: "192.168.0.20"
                val client = app.newClient(host)
                val pairing = CameraPairing(
                    host = host,
                    userId = imported.userId,
                    exchange = { url, readMs -> app.transport.exchange(url, readMs) },
                    note = { text -> noteApp(host, text) },
                    onPhase = { phase -> publishReport(phase = phase) },
                    onCountdown = { left -> _state.update { it.copy(secondsLeft = left) } },
                    windowSeconds = PAIR_SECONDS
                )
                val outcome = pairing.secretKeyConnect(imported.wifiPublicKey)
                if (outcome is CameraPairing.Outcome.Failed) {
                    runRtspProbe(host)
                    failPairing(secretMessage(outcome), app.cameraNetwork.lastSnapshot, candidates)
                    return@launch
                }
                val connectKey = (outcome as CameraPairing.Outcome.Success).token
                app.tokenStore.saveToken(Authority(host = host, port = DashcamApp.CAMERA_PORT), connectKey)
                publishReport(phase = "Passo 4/4: chiave di sessione ottenuta, registro il telefono (client.cgi)…")
                val registered = runCatching { client.register(clientIp) }.getOrDefault(false)
                noteApp(host, if (registered) "client.cgi register: accettato" else "client.cgi register: non confermato (proseguo comunque)")
                countdownJob?.cancel()
                publishReport(wifi = app.cameraNetwork.lastSnapshot, phase = "connessione completata")
                _state.update {
                    it.copy(
                        pairing = false,
                        connecting = false,
                        secondsLeft = null,
                        hasToken = true,
                        screen = Screen.Home,
                        loadingFiles = false,
                        cameraHost = host,
                        connected = true,
                        error = null
                    )
                }
                connectWatchdog?.cancel()
                // 0.1.9: NIENTE elenco file qui. getFileCounts/listFiles attivano
                // setaccessalbum (modalità album), che ferma la diretta e la
                // registrazione. I file si leggono solo entrando in «Video».
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                countdownJob?.cancel()
                val wifi = app.cameraNetwork.lastSnapshot
                app.transport.note(
                    ProbeAttempt(
                        ip = app.currentHost,
                        url = "connectImported()",
                        bind = "eccezione nell'app",
                        outcome = ConnectionErrors.formatException(e),
                        kind = ConnectionErrors.classify(e),
                        method = "\u2014",
                        atMillis = System.currentTimeMillis()
                    )
                )
                failPairing(
                    DiagnosticReport.userMessage(wifi, app.transport.attempts, e.message),
                    wifi,
                    CameraIps.candidates(_state.value.manualIp, wifi.gateway, wifi.phoneIpv4)
                )
            }
        }
        // Rete di sicurezza: un tentativo non resta mai appeso in silenzio.
        connectWatchdog = viewModelScope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (_state.value.connecting) {
                connectJob?.cancel()
                failPairing(
                    "La connessione non si è conclusa entro ${CONNECT_TIMEOUT_MS / 1000} secondi (fase: ${reportPhase ?: "—"}). Controlla di essere sul Wi-Fi della dashcam e tocca «Riprova». Se si ripete, tocca «Copia diagnostica» e incollala in chat.",
                    app.cameraNetwork.lastSnapshot,
                    reportCandidates
                )
            }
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
            diagnosticsJob?.cancel()
            app.transport.clearAttempts()
            publishReport(candidates = emptyList(), phase = "cerco il Wi-Fi della dashcam…")
            try {
                val wifi = app.cameraNetwork.refresh(waitMs = 5_000L)
                val candidates = CameraIps.candidates(
                    manual = _state.value.manualIp,
                    gateway = wifi.gateway,
                    phoneIpv4 = wifi.phoneIpv4
                )
                _state.update { it.copy(mobileDataActive = wifi.mobileDataActive) }
                publishReport(wifi, candidates, "provo gli indirizzi (TCP porta 80, poi HTTP)…")
                if (wifi.networkPermissionLikelyBlocked) {
                    failPairing(DiagnosticReport.userMessage(wifi, app.transport.attempts), wifi, candidates)
                    return@launch
                }
                val host = findReachableHost(candidates)
                _state.update { it.copy(diagnosing = false) }
                if (host == null) {
                    failPairing(DiagnosticReport.userMessage(wifi, app.transport.attempts), wifi, candidates)
                    return@launch
                }
                publishReport(phase = "dashcam trovata su $host: associazione (BindByBanya)…")
                val clientIp = app.cameraNetwork.lastSnapshot.phoneIpv4 ?: "192.168.0.2"
                val client = app.newClient(host)
                val pairing = CameraPairing(
                    host = host,
                    userId = app.tokenStore.pairingUserId(),
                    exchange = { url, readMs -> app.transport.exchange(url, readMs) },
                    note = { text -> noteApp(host, text) },
                    onPhase = { phase -> publishReport(phase = phase) },
                    onCountdown = { left -> _state.update { it.copy(secondsLeft = left) } },
                    windowSeconds = PAIR_SECONDS
                )
                val outcome = pairing.run()
                if (outcome is CameraPairing.Outcome.Failed) {
                    // L'associazione Wi-Fi è bloccata su questi modelli: provo
                    // il video RTSP, che l'app ufficiale apre senza token.
                    runRtspProbe(host)
                    failPairing(pairingMessage(outcome), app.cameraNetwork.lastSnapshot, candidates)
                    return@launch
                }
                val token = (outcome as CameraPairing.Outcome.Success).token
                app.tokenStore.saveToken(Authority(host = host, port = DashcamApp.CAMERA_PORT), token)
                publishReport(phase = "associazione confermata: registro il telefono (client.cgi)…")
                val registered = runCatching { client.register(clientIp) }.getOrDefault(false)
                noteApp(host, if (registered) "client.cgi register: accettato" else "client.cgi register: non confermato (proseguo comunque)")
                countdownJob?.cancel()
                publishReport(wifi = app.cameraNetwork.lastSnapshot, phase = "associazione completata")
                if (token.isBlank()) {
                    publishReport(phase = "associazione senza chiave di sessione")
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
                        connecting = false,
                        secondsLeft = null,
                        hasToken = true,
                        screen = Screen.Home,
                        loadingFiles = true,
                        connected = true,
                        error = null
                    )
                }
                refreshFiles(showError = true)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Mai70PairingException) {
                countdownJob?.cancel()
                val wifi = app.cameraNetwork.lastSnapshot
                val attempts = app.transport.attempts
                failPairing(
                    DiagnosticReport.userMessage(wifi, attempts, e.message),
                    wifi,
                    CameraIps.candidates(_state.value.manualIp, wifi.gateway, wifi.phoneIpv4)
                )
            } catch (e: Exception) {
                countdownJob?.cancel()
                val wifi = app.cameraNetwork.lastSnapshot
                app.transport.note(
                    ProbeAttempt(
                        ip = app.currentHost,
                        url = "pair()",
                        bind = "eccezione nell'app",
                        outcome = ConnectionErrors.formatException(e),
                        kind = ConnectionErrors.classify(e),
                        method = "—",
                        atMillis = System.currentTimeMillis()
                    )
                )
                val attempts = app.transport.attempts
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
                // 0.1.10: elenco per ottica con i tipi della T800E (fronte/interno/retro).
                runCatching { client.setAlbumMode(enable = true) }
                val lister = T800EFileLister(
                    exchange = { url, ms -> app.transport.exchange(url, ms) },
                    log = { noteLive("elenco: $it") }
                )
                noteLive("— Elenco file (tutte le ottiche) —")
                val listedAll = runCatching { lister.listAll(client.getAuthority()) }
                    .onFailure { noteLive("elenco per ottica fallito: " + it.javaClass.simpleName + ": " + it.message) }
                    .getOrNull()
                for (category in categories) {
                    val merged = LinkedHashMap<String, FileEntry>()
                    listedAll?.byCategory?.get(category)?.forEach { merged.putIfAbsent(it.path.trim('/') + "/" + it.name, it) }
                    // elenco della libreria (tipi 0..3/5), unito per sicurezza
                    runCatching { client.listFiles(category) }.getOrDefault(emptyList())
                        .forEach { merged.putIfAbsent(it.path.trim('/') + "/" + it.name, it) }
                    if (merged.isNotEmpty()) {
                        grouped[category] = merged.values.sortedByDescending { it.name }
                    }
                }
                noteLive("elenco unito: " + grouped.entries.joinToString(", ") { (c, l) ->
                    FilePresentation.categoryLabel(c) + " " + l.size + " (fronte " +
                        l.count { ClipGrouping.cameraOf(it.name, it.path).let { a -> a == null || a == CameraAngle.FRONT } } +
                        ", interno " + l.count { ClipGrouping.cameraOf(it.name, it.path) == CameraAngle.INSIDE } +
                        ", retro " + l.count { ClipGrouping.cameraOf(it.name, it.path) == CameraAngle.REAR } + ")"
                })
                val selected = when {
                    grouped.containsKey(_state.value.selectedCategory) -> _state.value.selectedCategory
                    grouped.isNotEmpty() -> grouped.keys.first()
                    else -> Category.NORMAL
                }
                val recordings = grouped.mapValues { (_, list) ->
                    it.liberafvg.dashcam70mai.util.ClipGrouping.groupRecordings(list)
                }
                val timeline = it.liberafvg.dashcam70mai.util.Timeline.build(recordings.values.flatten())
                _state.update { st ->
                    st.copy(
                        loadingFiles = false,
                        files = grouped,
                        recordings = recordings,
                        timeline = timeline,
                        counts = counts,
                        selectedCategory = selected,
                        cameraHost = app.currentHost ?: st.cameraHost,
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
                hasImport = app.importStore.has(),
                screen = if (app.importStore.has()) Screen.Connecting else Screen.Import,
                autoConnectTried = false,
                manualIp = app.tokenStore.manualIp().orEmpty()
            )
            refreshDiagnostics()
        }
    }

    fun goHome() {
        if (_state.value.screen == Screen.Video) leaveAlbumIfIdle()
        // La Home esiste solo a connessione riuscita (SecretKeyConfirm ok).
        _state.update {
            if (it.connected) it.copy(screen = Screen.Home, error = null, notice = null)
            else it.copy(screen = Screen.Connecting, autoConnectTried = false, notice = null)
        }
    }

    /** Chiude la schermata di importazione tornando dove ha senso. */
    fun closeImport() {
        val back = importReturn
        importReturn = null
        _state.update {
            it.copy(
                screen = when {
                    back == Screen.Settings -> Screen.Settings
                    back == Screen.Connecting -> Screen.Connecting
                    it.hasImport -> Screen.Connecting
                    else -> Screen.Import
                },
                importError = null,
                importNotice = null
            )
        }
    }

    fun goLive() {
        _state.update { it.copy(screen = Screen.Live, error = null, notice = null, liveReady = false) }
        prepareLive()
    }

    /**
     * Prima della diretta: esce dalla modalità album (`setaccessalbum.cgi
     * -enable=1`, come fa l'app ufficiale uscendo dall'album:
     * `manager/c0.j()` → `hisicardvapi/c.E()` → `constants/c.Z1(false)`),
     * poi registra di nuovo il telefono e fa partire il lettore.
     */
    fun prepareLive() {
        viewModelScope.launch {
            _state.update { it.copy(livePreparing = true) }
            val host = _state.value.cameraHost ?: app.currentHost
            noteLive("— Diretta: preparazione (host ${host ?: "sconosciuto"}) —")
            try {
                runCatching { app.cameraNetwork.refresh(waitMs = 2_000L) }
                val client = app.client ?: host?.let { app.newClient(it) }
                if (client != null) {
                    val exited = runCatching { client.setAlbumMode(enable = false) }
                    noteLive("setaccessalbum -enable=1 (esci dall'album): " +
                        exited.fold({ if (it) "ok" else "nessuna conferma" }, { ErrorChain.format(it).lineSequence().first() }))
                    val ip = app.cameraNetwork.lastSnapshot.phoneIpv4
                    if (!ip.isNullOrBlank()) {
                        val reg = runCatching { client.register(ip) }
                        noteLive("client.cgi register $ip: " + reg.fold({ if (it) "ok" else "non confermato" }, { it.javaClass.simpleName }))
                    }
                } else {
                    noteLive("nessun client: salto setaccessalbum")
                }
            } finally {
                _state.update { it.copy(livePreparing = false, liveReady = true, playerReloadTick = it.playerReloadTick + 1) }
            }
        }
    }

    fun noteLive(text: String) {
        val ts = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ITALY).format(java.util.Date())
        _state.update {
            val joined = (it.liveLog + "\n" + "$ts $text").trim()
            it.copy(liveLog = if (joined.length > 20_000) joined.takeLast(20_000) else joined)
        }
    }

    fun clearLiveLog() {
        _state.update { it.copy(liveLog = "") }
    }

    /** Sonda RTSP completa (OPTIONS, DESCRIBE+SDP, SETUP/PLAY TCP e UDP). */
    fun runLiveProbe() {
        if (_state.value.liveProbing) return
        viewModelScope.launch {
            _state.update { it.copy(liveProbing = true) }
            try {
                val wifi = runCatching { app.cameraNetwork.refresh(waitMs = 2_000L) }.getOrNull()
                val host = _state.value.cameraHost ?: app.currentHost ?: wifi?.gateway ?: "192.168.0.1"
                app.client?.let { c ->
                    val r = runCatching { c.setAlbumMode(enable = false) }
                    noteLive("sonda: setaccessalbum -enable=1: " + r.fold({ if (it) "ok" else "nessuna conferma" }, { it.javaClass.simpleName }))
                }
                val rtsp = CameraRtsp(
                    socketFactoryProvider = { app.cameraNetwork.network()?.socketFactory },
                    note = { app.transport.note(it) }
                )
                val report = runCatching { rtsp.liveProbe(host) }.getOrElse { "Sonda fallita:\n" + ErrorChain.format(it) }
                noteLive("— Sonda RTSP —\n" + report.trimEnd())
            } finally {
                _state.update { it.copy(liveProbing = false) }
            }
        }
    }

    fun goVideo() {
        _state.update { it.copy(screen = Screen.Video, error = null, notice = null) }
        // Sempre: rientra in modalità album (serve a elencare e scaricare).
        refreshFiles(showError = true)
    }

    /** Uscendo da «Video»: chiude la modalità album (riprende la registrazione). */
    private fun leaveAlbumIfIdle() {
        if (download.value is DownloadUiState.Running) return
        val client = app.client ?: return
        viewModelScope.launch { runCatching { client.setAlbumMode(enable = false) } }
    }

    // ---- Riproduzione (streaming o file già scaricato) ----------------

    /** URL remoto risolto per nome file (riusato per lo scaricamento). */
    private val resolvedUrls = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun resolvedUrl(name: String): String? = resolvedUrls[name]

    fun play(entry: FileEntry) {
        _state.update {
            it.copy(screen = Screen.Player, playerEntry = entry, playerLocalUri = null, playerRemoteUrl = null,
                playerError = null, playerPreparing = true, notice = null, error = null)
        }
        viewModelScope.launch {
            val local = runCatching { LocalMedia.find(app, entry.name) }.getOrNull()
            if (local != null) {
                noteLive("riproduzione locale: ${entry.name}")
                _state.update { it.copy(playerLocalUri = local.toString(), playerPreparing = false) }
                return@launch
            }
            try {
                val client = app.client ?: app.newClient()
                runCatching { client.setAlbumMode(enable = true) }
                val host = client.getAuthority().host
                val candidates = T800EListing.urlCandidates(
                    host, entry,
                    runCatching { client.getFileUrlCandidates(entry.category.categoryName, entry.name, entry.path) }.getOrDefault(emptyList())
                )
                noteLive("— Riproduzione in streaming: ${entry.name} —")
                var chosen: String? = null
                for (url in candidates) {
                    val r = probeUrl(url)
                    noteLive("  HEAD/GET $url → $r")
                    if (r.startsWith("OK")) { chosen = url; break }
                }
                if (chosen == null) {
                    _state.update { it.copy(playerPreparing = false, playerError = "Non riesco ad aprire ${entry.name} in streaming. Puoi scaricarlo.") }
                } else {
                    resolvedUrls[entry.name] = chosen
                    _state.update { it.copy(playerRemoteUrl = chosen, playerPreparing = false) }
                }
            } catch (e: Exception) {
                _state.update { it.copy(playerPreparing = false, playerError = "Riproduzione non riuscita: ${e.javaClass.simpleName}") }
            }
        }
    }

    // ---- Selezione multipla e coda di download -------------------------

    /** File della vista corrente (cartella selezionata o tutta la Timeline), nell'ordine mostrato. */
    fun currentViewEntries(): List<FileEntry> {
        val st = _state.value
        return if (st.videoMode == VideoMode.TIMELINE) {
            st.timeline.flatMap { day -> day.clips.flatMap { rec -> rec.cameras.mapNotNull { rec.files[it] } } }
        } else {
            st.recordings[st.selectedCategory].orEmpty().flatMap { rec -> rec.cameras.mapNotNull { rec.files[it] } }
        }
    }

    private fun isLocal(name: String) = localUriOf(name) != null

    fun enterSelection() {
        _state.update { it.copy(selectionMode = true, selected = emptySet()) }
    }

    fun exitSelection() {
        _state.update { it.copy(selectionMode = false, selected = emptySet()) }
    }

    fun toggleSelected(entry: FileEntry) {
        if (isLocal(entry.name)) return
        _state.update { it.copy(selected = SelectionLogic.toggle(it.selected, entry)) }
    }

    fun toggleSelectAll() {
        val entries = currentViewEntries()
        _state.update { it.copy(selected = SelectionLogic.toggleAll(it.selected, entries, ::isLocal)) }
    }

    fun downloadSelected(context: Context) {
        val st = _state.value
        if (download.value is DownloadUiState.Running) {
            _state.update { it.copy(notice = "C'è già un download in corso.") }
            return
        }
        val queue = SelectionLogic.queue(st.selected, currentViewEntries(), ::isLocal)
        if (queue.isEmpty()) {
            _state.update { it.copy(notice = "Nessun file da scaricare.") }
            return
        }
        DownloadService.startBatch(context.applicationContext, queue)
        exitSelection()
    }

    fun markDownloadFinished() {
        _state.update { it.copy(downloadedTick = it.downloadedTick + 1) }
    }

    fun closePlayer() {
        _state.update { it.copy(screen = Screen.Video, playerEntry = null, playerLocalUri = null, playerRemoteUrl = null, playerError = null) }
    }

    fun playerFailed(message: String) {
        noteLive("lettore: $message")
        _state.update { it.copy(playerError = "Riproduzione non riuscita. $message") }
    }

    fun localUriOf(name: String): String? = runCatching { LocalMedia.find(app, name)?.toString() }.getOrNull()

    /** Controlla che l'URL risponda 200/206 con dati non HTML. */
    private suspend fun probeUrl(url: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val sf = app.cameraNetwork.network()?.socketFactory
            val conn = (if (sf != null) java.net.URL(url).openConnection(java.net.Proxy.NO_PROXY) else java.net.URL(url).openConnection()) as java.net.HttpURLConnection
            if (sf != null) { /* process già vincolato al Wi-Fi della camera */ }
            conn.connectTimeout = 5_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("Range", "bytes=0-63")
            val code = conn.responseCode
            val type = conn.contentType ?: ""
            val len = conn.contentLengthLong
            conn.disconnect()
            if ((code == 200 || code == 206) && !type.contains("html", true) && !type.contains("json", true)) "OK $code $type len=$len"
            else "HTTP $code $type"
        } catch (e: Exception) {
            e.javaClass.simpleName + ": " + (e.message ?: "")
        }
    }

    fun goSettings() {
        _state.update { it.copy(screen = Screen.Settings, error = null, notice = null) }
        refreshDiagnostics()
    }

    fun setVideoMode(mode: VideoMode) {
        _state.update { it.copy(videoMode = mode) }
    }

    /**
     * Avvia un tentativo di collegamento. Chiamata all'avvio, al ritorno in
     * primo piano e dal pulsante «Riprova». NON è bloccata dalla presenza di
     * un vecchio token: la riconnessione locale rifà sempre SecretKeyConfirm.
     */
    fun autoConnect() {
        val st = _state.value
        if (st.pairing || st.connecting) return
        if (!app.importStore.has()) {
            _state.update { it.copy(screen = Screen.Import) }
            return
        }
        connectImported()
    }

    /**
     * Ritorno in primo piano: se siamo sulla schermata di connessione, non
     * siamo collegati e non c'è un tentativo in corso, riprova da solo.
     */
    fun onForeground() {
        val st = _state.value
        if (st.screen != Screen.Connecting || st.connected || st.pairing || st.connecting) return
        if (!st.autoConnectTried || st.error == null) return
        // Solo se il permesso di rete locale c'è: evita cicli con la finestra
        // del permesso (che a sua volta provoca onResume).
        val permOk = Build.VERSION.SDK_INT < 37 ||
            ContextCompat.checkSelfPermission(app, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED
        if (permOk) {
            // Riarma l'avvio automatico: la ConnectingScreen richiama onConnect
            // (passando dal controllo permessi dell'Activity).
            _state.update { it.copy(autoConnectTried = false) }
        }
    }

    /** SocketFactory della rete Wi-Fi della camera, per il lettore RTSP. */
    fun cameraSocketFactory(): javax.net.SocketFactory? =
        app.cameraNetwork.network()?.socketFactory

    /**
     * 1. TCP connect to port 80 on every candidate (3 s each), through the
     *    camera Wi-Fi. 2. On the first address that accepts, a short
     *    `GET /` and an unsigned `getfilecount.cgi` (read-only), only to log
     *    how the web server answers: the TCP connection alone is enough to
     *    go on with pairing. 3. If no address accepts TCP, one HTTP GET to
     *    the first candidate on both paths, to record the exact error.
     *
     * In 0.1.1 the only check was `GET /` with the download client (read
     * timeout 5 minutes) and the report was rebuilt only at the end, so the
     * app could sit for minutes showing "Nessun tentativo HTTP registrato".
     */
    private suspend fun findReachableHost(candidates: List<String>): String? {
        val accepting = mutableListOf<String>()
        for (ip in candidates) {
            publishReport(phase = "TCP $ip:80…")
            if (app.transport.tcpProbe(ip, port = 80, timeoutMs = 3_000)) {
                accepting += ip
                break
            }
        }
        val host = accepting.firstOrNull()
        if (host != null) {
            publishReport(phase = "HTTP di prova su $host…")
            app.transport.probeHttp("http://$host/")
            val ts = System.currentTimeMillis() / 1000L
            app.transport.probeHttp("http://$host/cgi-bin/getfilecount.cgi?-timestamp=$ts")
            // Diagnostica: alcune 70mai espongono RTSP (554) o telnet (23)
            // senza associazione. Serve a capire se c'è una via ai file
            // quando l'associazione via Wi-Fi è bloccata (vedi BUILD-NOTES 0.1.3b).
            publishReport(phase = "sondo altre porte della dashcam (554, 23)…")
            app.transport.tcpProbe(host, port = 554, timeoutMs = 2_000)
            app.transport.tcpProbe(host, port = 23, timeoutMs = 2_000)
            return host
        }
        val first = candidates.firstOrNull() ?: return null
        publishReport(phase = "nessuna risposta TCP: HTTP di controllo su $first…")
        val code = app.transport.probeHttp("http://$first/")
        return if (code != null) first else null
    }

    /**
     * Seleziona una delle tre fotocamere della T800E e prova la diretta.
     *
     * Invia `setwifistream.cgi?&-sensor=<n>` (firmata con la connectKey di
     * sessione, serve quindi un collegamento già fatto) e poi lancia la sonda
     * RTSP su `/livestream/12` (l'unico URL della T800E; vedi Mai70LiveStream).
     * Se non c'è una sessione, salta il cambio e prova solo il frontale.
     */
    /**
     * Cambio camera per il lettore in diretta: invia `setwifistream -sensor=<n>`
     * (firmata con la chiave di sessione) e forza il ricaricamento del flusso
     * RTSP incrementando [UiState.playerReloadTick]. Nessuna sonda diagnostica.
     */
    fun switchLiveCamera(channel: Mai70LiveStream.CameraChannel) {
        if (_state.value.rtspTesting) return
        _state.update { it.copy(liveCamera = channel, rtspTesting = true) }
        viewModelScope.launch {
            try {
                val wifi = app.cameraNetwork.refresh(waitMs = 2_000L)
                val candidates = CameraIps.candidates(_state.value.manualIp, wifi.gateway, wifi.phoneIpv4)
                val host = _state.value.cameraHost
                    ?: candidates.firstOrNull { app.transport.tcpProbe(it, port = 80, timeoutMs = 2_000) }
                if (host != null) {
                    val token = app.tokenStore.getToken(Authority(host = host, port = DashcamApp.CAMERA_PORT))
                    if (!token.isNullOrBlank()) {
                        val authority = Authority(host = host, port = DashcamApp.CAMERA_PORT, token = token)
                        val ts = System.currentTimeMillis() / 1000L
                        val url = Mai70LiveStream.switchCgiUrl(authority, channel, ts)
                        runCatching { app.transport.exchange(url, 8_000) }
                    }
                    _state.update { it.copy(cameraHost = host) }
                }
            } finally {
                _state.update { it.copy(rtspTesting = false, playerReloadTick = it.playerReloadTick + 1) }
            }
        }
    }

    fun switchCameraAndProbe(channel: Mai70LiveStream.CameraChannel) {
        if (_state.value.pairing || _state.value.rtspTesting) return
        viewModelScope.launch {
            _state.update { it.copy(rtspTesting = true, liveCamera = channel) }
            try {
                val wifi = app.cameraNetwork.refresh(waitMs = 3_000L)
                val candidates = CameraIps.candidates(_state.value.manualIp, wifi.gateway, wifi.phoneIpv4)
                reportWifi = wifi
                reportCandidates = candidates
                val host = candidates.firstOrNull { app.transport.tcpProbe(it, port = 80, timeoutMs = 2_000) }
                    ?: candidates.firstOrNull { app.transport.tcpProbe(it, port = 554, timeoutMs = 2_000) }
                if (host == null) {
                    publishReport(phase = "nessuna dashcam raggiungibile per il cambio camera")
                    return@launch
                }
                val token = app.tokenStore.getToken(Authority(host = host, port = DashcamApp.CAMERA_PORT))
                if (token.isNullOrBlank()) {
                    noteApp(host, "Cambio camera «${channel.label}»: nessuna chiave di sessione (collegati prima con l'abbinamento importato). Provo solo il frontale.")
                } else {
                    val authority = Authority(host = host, port = DashcamApp.CAMERA_PORT, token = token)
                    val ts = System.currentTimeMillis() / 1000L
                    val url = Mai70LiveStream.switchCgiUrl(authority, channel, ts)
                    publishReport(phase = "cambio camera: setwifistream -sensor=${channel.sensor} (${channel.label})…")
                    val (code, body) = app.transport.exchange(url, 10_000)
                    val rc = ResultCodes.extract(body)
                    noteApp(
                        host,
                        if (code != null && rc == "0") "setwifistream -sensor=${channel.sensor} (${channel.label}): accettato (ResultCode 0). DA VERIFICARE che il feed /livestream/12 sia cambiato."
                        else "setwifistream -sensor=${channel.sensor} (${channel.label}): ResultCode ${rc ?: "—"} (HTTP ${code ?: "nessuna risposta"})."
                    )
                }
                runRtspProbe(host)
            } finally {
                _state.update { it.copy(rtspTesting = false) }
            }
        }
    }

    /**
     * Raw RTSP OPTIONS/DESCRIBE diagnostic on port 554, over the bound Wi-Fi
     * socket. Can be launched on its own from the Diagnostica button.
     */
    fun testRtsp() {
        if (_state.value.pairing || _state.value.rtspTesting) return
        viewModelScope.launch {
            _state.update { it.copy(rtspTesting = true) }
            try {
                val wifi = app.cameraNetwork.refresh(waitMs = 3_000L)
                val candidates = CameraIps.candidates(_state.value.manualIp, wifi.gateway, wifi.phoneIpv4)
                val host = candidates.firstOrNull { app.transport.tcpProbe(it, port = 554, timeoutMs = 2_000) }
                reportWifi = wifi
                reportCandidates = candidates
                if (host == null) {
                    publishReport(phase = "nessuna dashcam con la porta 554 aperta")
                } else {
                    runRtspProbe(host)
                }
            } finally {
                _state.update { it.copy(rtspTesting = false) }
            }
        }
    }

    private suspend fun runRtspProbe(host: String) {
        val rtsp = CameraRtsp(
            socketFactoryProvider = { app.cameraNetwork.network()?.socketFactory },
            note = { app.transport.note(it) },
            onPhase = { phase -> publishReport(phase = phase) }
        )
        val result = rtsp.probe(host)
        val summary = when {
            result.describeOk -> "RTSP: la dashcam ha descritto un flusso su ${result.okPath}. Il video in diretta potrebbe funzionare senza associazione."
            result.reachable -> "RTSP: il server risponde ma non ha dato un flusso (DESCRIBE non riuscito su tutti i percorsi provati)."
            else -> "RTSP: nessuna risposta sulla porta 554."
        }
        noteApp(host, summary)
        publishReport(phase = summary)
    }

    /** Records what the app decided (not a network call) in the attempt log. */
    private fun noteApp(host: String, text: String) {
        app.transport.note(
            ProbeAttempt(
                ip = host,
                url = text,
                bind = "decisione dell'app",
                outcome = "",
                kind = null,
                method = "APP",
                atMillis = System.currentTimeMillis()
            )
        )
    }

    /** Italian messages for the SecretKeyConfirm path, with the raw camera ResultCode. */
    private fun secretMessage(outcome: CameraPairing.Outcome.Failed): String {
        val rc = outcome.resultCode
        return when (outcome.reason) {
            CameraPairing.Failure.SECRET_RSA ->
                "La WIFI_PUBLIC_KEY importata non è una chiave RSA valida: ricontrolla di averla copiata per intero dalla colonna WIFI_PUBLIC_KEY."
            CameraPairing.Failure.SECRET_NO_ANSWER ->
                "La dashcam non ha risposto alla richiesta SecretKeyConfirm. Controlla di essere ancora sul suo Wi-Fi e riprova."
            CameraPairing.Failure.SECRET_REJECTED ->
                "La dashcam ha rifiutato la chiave di sessione (ResultCode ${rc ?: "sconosciuto"}). Di solito significa che l'USER_ID non combacia con l'account che ha fatto l'abbinamento, oppure che la WIFI_PUBLIC_KEY non è più valida. Copia la diagnostica e incollala in chat."
            CameraPairing.Failure.SECRET_NO_TOKEN ->
                "La dashcam ha risposto ma senza Token (ResultCode ${rc ?: "sconosciuto"}). Copia la diagnostica e incollala in chat."
            CameraPairing.Failure.SECRET_DECRYPT ->
                "La dashcam ha dato un Token, ma non sono riuscito a decifrarlo nella chiave di sessione (ResultCode ${rc ?: "0"}). Copia la diagnostica e incollala in chat."
            else -> pairingMessage(outcome)
        }
    }

    /** Messages that say what really happened: the camera WAS reached. */
    private fun pairingMessage(outcome: CameraPairing.Outcome.Failed): String = when (outcome.reason) {
        CameraPairing.Failure.NO_ANSWER ->
            "La dashcam ha smesso di rispondere durante l'associazione. Controlla di essere ancora sul suo Wi-Fi e riprova."
        CameraPairing.Failure.EMPTY_BIND ->
            "La dashcam risponde, ma non ha accettato la richiesta di associazione (risposta vuota, nessuna richiesta sul display). Copia la diagnostica e incollala in chat."
        CameraPairing.Failure.BIND_REJECTED ->
            "La dashcam ha rifiutato l'associazione: ${ResultCodes.meaning(outcome.resultCode.orEmpty())} (codice ${outcome.resultCode}). Copia la diagnostica e incollala in chat."
        CameraPairing.Failure.UNRECOGNIZED ->
            "La dashcam ha risposto all'associazione in un formato che l'app non riconosce. Copia la diagnostica e incollala in chat."
        CameraPairing.Failure.CONFIRM_TIMEOUT ->
            "La dashcam ha chiesto la conferma, ma il tasto power non risulta premuto entro $PAIR_SECONDS secondi. Tocca Associa e premilo appena senti il segnale."
        CameraPairing.Failure.SECRET_RSA,
        CameraPairing.Failure.SECRET_NO_ANSWER,
        CameraPairing.Failure.SECRET_REJECTED,
        CameraPairing.Failure.SECRET_NO_TOKEN,
        CameraPairing.Failure.SECRET_DECRYPT ->
            secretMessage(outcome)
    }

    private fun failPairing(message: String, wifi: WifiDiagnostic, candidates: List<String>) {
        countdownJob?.cancel()
        app.transport.note(
            ProbeAttempt(
                ip = app.currentHost,
                url = "messaggio mostrato: $message",
                bind = "decisione dell'app",
                outcome = "",
                kind = null,
                method = "APP",
                atMillis = System.currentTimeMillis()
            )
        )
        reportWifi = wifi
        reportCandidates = candidates
        reportPhase = "associazione non riuscita: $message"
        _state.update {
            it.copy(
                pairing = false,
                connecting = false,
                connected = false,
                secondsLeft = null,
                diagnosing = false,
                error = message,
                diagnosticText = buildReport(app.transport.attempts)
            )
        }
    }

    private fun localNetworkPermission(): String {
        if (Build.VERSION.SDK_INT < 37) return "non previsto prima di Android 17"
        val granted = ContextCompat.checkSelfPermission(
            app, LOCAL_NETWORK_PERMISSION
        ) == PackageManager.PERMISSION_GRANTED
        return if (granted) "concesso" else "NEGATO (Impostazioni > App > 70mai Libera > Autorizzazioni > Dispositivi nelle vicinanze)"
    }

    private fun buildReport(attempts: List<ProbeAttempt>): String {
        return DiagnosticReport.format(
            appVersion = BuildConfig.VERSION_NAME,
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            wifi = reportWifi,
            triedIps = reportCandidates,
            attempts = attempts,
            phase = reportPhase,
            localNetworkPermission = localNetworkPermission(),
            droppedAttempts = app.transport.droppedAttempts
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
        const val CONNECT_TIMEOUT_MS = 75_000L
        const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
    }
}
