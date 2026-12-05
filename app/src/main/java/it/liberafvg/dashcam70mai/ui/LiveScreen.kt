@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package it.liberafvg.dashcam70mai.ui

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.PlayerView
import it.liberafvg.dashcam70mai.net.Mai70LiveStream
import it.liberafvg.dashcam70mai.util.CameraAngle

/**
 * Diretta RTSP della T800E con lettore media3 ExoPlayer.
 *
 * Il flusso è sempre `rtsp://<host>:554/livestream/12`; il cambio ottica usa
 * `setwifistream.cgi -sensor` (vedi [Mai70LiveStream]) e forza il ricaricamento
 * del lettore. Il traffico passa dal Wi-Fi della camera perché il processo è
 * vincolato a quella rete (bindProcessToNetwork in CameraNetwork).
 */
@Composable
fun LiveScreen(
    state: UiState,
    onBack: () -> Unit,
    onSwitchCamera: (Mai70LiveStream.CameraChannel) -> Unit,
    socketFactory: () -> javax.net.SocketFactory?
) {
    val context = LocalContext.current
    val host = state.cameraHost
    val rtspUrl = host?.let { Mai70LiveStream.rtspUrl(it) }

    var playerError by remember { mutableStateOf<String?>(null) }
    var buffering by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf(false) }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    playerError = "Impossibile riprodurre la diretta (${error.errorCodeName}). " +
                        "Controlla di essere sul Wi-Fi della dashcam e riprova."
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    buffering = playbackState == Player.STATE_BUFFERING
                    if (playbackState == Player.STATE_READY) playing = true
                }
            })
        }
    }

    // (Ri)carica il flusso al primo ingresso, al cambio host o dopo un cambio ottica.
    LaunchedEffect(rtspUrl, state.playerReloadTick) {
        if (rtspUrl == null) {
            playerError = "Dashcam non collegata: nessun indirizzo della camera. Torna indietro e ricollegati."
            return@LaunchedEffect
        }
        playerError = null
        buffering = true
        playing = false
        try {
            val factory = RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)   // RTP interleaved su TCP (niente UDP attraverso l'hotspot)
                .setTimeoutMs(8_000)
            // Socket aperti esplicitamente sulla rete Wi-Fi della camera.
            val sf = socketFactory()
            if (sf != null) factory.setSocketFactory(sf)
            val source = factory.createMediaSource(MediaItem.fromUri(rtspUrl))
            player.stop()
            player.setMediaSource(source)
            player.prepare()
            player.playWhenReady = true
        } catch (e: Exception) {
            playerError = "Avvio diretta non riuscito: ${e.javaClass.simpleName}: ${e.message ?: ""}"
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(LIVE_TIMEOUT_MS)
        if (!playing && playerError == null) {
            player.stop()
            playerError = "La diretta non è partita entro ${LIVE_TIMEOUT_MS / 1000} secondi ($rtspUrl). " +
                "Controlla di essere ancora sul Wi-Fi della dashcam e tocca «Riprova»."
        }
    }

    DisposableEffect(Unit) {
        onDispose { player.release() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
            }
            Text("Live", style = MaterialTheme.typography.titleLarge)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            ) {
                if (rtspUrl == null) {
                    Text(
                        "Dashcam non collegata. Torna alla Home e attendi la connessione.",
                        modifier = Modifier.align(Alignment.Center),
                        textAlign = TextAlign.Center
                    )
                } else {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = true
                                this.player = player
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        }
                    )
                    if (buffering && playerError == null) {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                            color = Color.White
                        )
                    }
                }
            }

            playerError?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
                Button(onClick = { onSwitchCamera(state.liveCamera) }) { Text("Riprova") }
            }

            Text("Fotocamera", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CameraAngle.displayOrder.forEach { angle ->
                    val channel = when (angle) {
                        CameraAngle.FRONT -> Mai70LiveStream.CameraChannel.FRONT
                        CameraAngle.INSIDE -> Mai70LiveStream.CameraChannel.INSIDE
                        CameraAngle.REAR -> Mai70LiveStream.CameraChannel.REAR
                    }
                    val selected = state.liveCamera == channel
                    if (selected) {
                        Button(
                            onClick = { onSwitchCamera(channel) },
                            enabled = !state.rtspTesting
                        ) { Text(angle.label) }
                    } else {
                        OutlinedButton(
                            onClick = { onSwitchCamera(channel) },
                            enabled = !state.rtspTesting
                        ) { Text(angle.label) }
                    }
                }
            }
            if (state.rtspTesting) {
                Text("Cambio fotocamera in corso…", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private const val LIVE_TIMEOUT_MS = 15_000L
