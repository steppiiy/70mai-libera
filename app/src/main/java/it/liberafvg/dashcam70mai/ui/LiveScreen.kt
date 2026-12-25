@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package it.liberafvg.dashcam70mai.ui

import android.view.ViewGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView
import it.liberafvg.dashcam70mai.net.Mai70LiveStream
import it.liberafvg.dashcam70mai.util.CameraAngle
import it.liberafvg.dashcam70mai.util.ErrorChain
import it.liberafvg.dashcam70mai.util.LiveAttempt

/**
 * Diretta RTSP della T800E (media3 ExoPlayer) con catena di tentativi:
 * UDP (come l'app ufficiale) → RTP su TCP → RTP su TCP con socketFactory.
 * Ogni errore, con tutte le cause, finisce nel log della diretta.
 */
@Composable
fun LiveScreen(
    state: UiState,
    onBack: () -> Unit,
    onSwitchCamera: (Mai70LiveStream.CameraChannel) -> Unit,
    socketFactory: () -> javax.net.SocketFactory?,
    onLog: (String) -> Unit,
    onProbe: () -> Unit,
    onRetry: () -> Unit,
    onCopied: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val rtspUrl = state.cameraHost?.let { Mai70LiveStream.rtspUrl(it) }

    // Si azzera (nella composizione stessa) a ogni ingresso, cambio ottica o «Riprova».
    var attemptIndex by remember(state.playerReloadTick) { mutableIntStateOf(0) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var buffering by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    // Segnale «questo tentativo è fallito» dal listener (gestito nel LaunchedEffect).
    var failedTick by remember { mutableIntStateOf(0) }
    var lastFailure by remember { mutableStateOf<String?>(null) }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    lastFailure = "${error.errorCodeName}\n" + ErrorChain.format(error)
                    failedTick++
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    buffering = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_READY) playing = true
                }
            })
        }
    }

    LaunchedEffect(rtspUrl, state.liveReady, state.playerReloadTick, attemptIndex) {
        if (!state.liveReady) return@LaunchedEffect
        if (rtspUrl == null) {
            playerError = "Dashcam non collegata: nessun indirizzo della camera. Torna indietro e ricollegati."
            return@LaunchedEffect
        }
        val attempt = LiveAttempt.chain.getOrNull(attemptIndex) ?: return@LaunchedEffect
        playerError = null
        buffering = true
        playing = false
        val startTick = failedTick
        onLog("Lettore: tentativo ${attemptIndex + 1}/${LiveAttempt.chain.size} — ${attempt.label} — $rtspUrl")
        try {
            val factory = RtspMediaSource.Factory()
                .setForceUseRtpTcp(attempt.forceTcp)
                .setTimeoutMs(8_000)
                .setDebugLoggingEnabled(true)
            if (attempt.customSocketFactory) {
                val sf = socketFactory()
                if (sf != null) factory.setSocketFactory(sf) else onLog("  (socketFactory della camera non disponibile)")
            }
            player.stop()
            player.setMediaSource(factory.createMediaSource(MediaItem.fromUri(rtspUrl)))
            player.prepare()
            player.playWhenReady = true
        } catch (e: Exception) {
            lastFailure = ErrorChain.format(e)
            failedTick++
        }
        // Attende: riproduzione, errore o timeout.
        val deadline = System.currentTimeMillis() + ATTEMPT_TIMEOUT_MS
        while (!playing && failedTick == startTick && System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(200)
        }
        if (playing) {
            onLog("  → in riproduzione (${attempt.label})")
            return@LaunchedEffect
        }
        val why = if (failedTick != startTick) lastFailure ?: "errore sconosciuto"
        else "nessuna immagine entro ${ATTEMPT_TIMEOUT_MS / 1000} s"
        onLog("  → fallito: " + why.replace("\n", "\n     "))
        player.stop()
        if (attemptIndex + 1 < LiveAttempt.chain.size) {
            attemptIndex++
        } else {
            playerError = "La diretta non parte (provati UDP e TCP). Ultimo errore: " +
                why.lineSequence().first() + ". Tocca «Dettagli» per il log completo."
        }
    }

    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
            }
            Text("Live", style = MaterialTheme.typography.titleLarge)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            this.player = player
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    }
                )
                if ((state.livePreparing || (buffering && !playing)) && playerError == null) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = Color.White)
                }
            }

            val status = when {
                state.livePreparing -> "Preparo la diretta (esco dalla modalità album)…"
                playerError != null -> null
                playing -> "In diretta · ${LiveAttempt.chain.getOrNull(attemptIndex)?.label ?: ""}"
                state.liveReady -> "Tentativo ${attemptIndex + 1}/${LiveAttempt.chain.size}: ${LiveAttempt.chain.getOrNull(attemptIndex)?.label ?: ""}…"
                else -> null
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

            playerError?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRetry) { Text("Riprova") }
                    OutlinedButton(onClick = { showDetails = !showDetails }) {
                        Text(if (showDetails) "Nascondi dettagli" else "Dettagli")
                    }
                }
            }

            Text("Fotocamera", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CameraAngle.displayOrder.forEach { angle ->
                    val channel = when (angle) {
                        CameraAngle.FRONT -> Mai70LiveStream.CameraChannel.FRONT
                        CameraAngle.INSIDE -> Mai70LiveStream.CameraChannel.INSIDE
                        CameraAngle.REAR -> Mai70LiveStream.CameraChannel.REAR
                    }
                    if (state.liveCamera == channel) {
                        Button(onClick = { onSwitchCamera(channel) }, enabled = !state.rtspTesting) { Text(angle.label) }
                    } else {
                        OutlinedButton(onClick = { onSwitchCamera(channel) }, enabled = !state.rtspTesting) { Text(angle.label) }
                    }
                }
            }
            if (state.rtspTesting) {
                Text("Cambio fotocamera in corso…", style = MaterialTheme.typography.bodySmall)
            }

            if (!showDetails && playerError == null) {
                TextButton(onClick = { showDetails = true }) { Text("Dettagli diretta") }
            }
            if (showDetails) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onProbe, enabled = !state.liveProbing) {
                        Text(if (state.liveProbing) "Sonda in corso…" else "Sonda RTSP")
                    }
                    OutlinedButton(onClick = {
                        clipboard.setText(AnnotatedString(state.liveLog))
                        onCopied()
                    }, enabled = state.liveLog.isNotBlank()) { Text("Copia diagnostica") }
                }
                Text(
                    state.liveLog.ifBlank { "Nessun dato ancora." },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

private const val ATTEMPT_TIMEOUT_MS = 12_000L
