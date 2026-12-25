@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package it.liberafvg.dashcam70mai.ui

import android.net.Uri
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.github.trunone.mai70protocol.models.FileEntry
import it.liberafvg.dashcam70mai.util.FilePresentation

/**
 * Riproduzione di una registrazione: file locale se già scaricato, altrimenti
 * streaming HTTP progressivo dalla dashcam (con avanzamento/seek via Range),
 * sul Wi-Fi della camera (processo vincolato con bindProcessToNetwork).
 */
@Composable
fun PlaybackScreen(
    state: UiState,
    onBack: () -> Unit,
    onDownload: (FileEntry) -> Unit,
    onFailed: (String) -> Unit
) {
    val context = LocalContext.current
    val entry = state.playerEntry
    val uri = state.playerLocalUri ?: state.playerRemoteUrl
    var error by remember { mutableStateOf<String?>(null) }

    val player = remember {
        val http = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(30_000)
            .setAllowCrossProtocolRedirects(true)
        val sources = DefaultDataSource.Factory(context, http)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources))
            .build().apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(e: PlaybackException) {
                        val chain = it.liberafvg.dashcam70mai.util.ErrorChain.format(e)
                        error = e.errorCodeName
                        onFailed("${e.errorCodeName}\n$chain")
                    }
                })
            }
    }

    LaunchedEffect(uri) {
        error = null
        if (uri != null) {
            player.setMediaItem(MediaItem.fromUri(Uri.parse(uri)))
            player.prepare()
            player.playWhenReady = true
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
            }
            Text(
                entry?.name ?: "Riproduci",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)
            )
        }
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = true
                        this.player = player
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    }
                }
            )
            if (state.playerPreparing) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when {
                    state.playerLocalUri != null -> "Riproduzione dal telefono (già scaricato)"
                    state.playerRemoteUrl != null -> "Streaming dalla dashcam"
                    else -> ""
                },
                style = MaterialTheme.typography.bodySmall
            )
            entry?.let { Text(FilePresentation.formatSize(it.size), style = MaterialTheme.typography.bodySmall) }
            val err = state.playerError ?: error?.let { "Riproduzione non riuscita ($it)." }
            err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (entry != null && state.playerLocalUri == null) {
                if (err != null) {
                    Button(onClick = { onDownload(entry) }) { Text("Scarica") }
                } else {
                    OutlinedButton(onClick = { onDownload(entry) }) { Text("Scarica") }
                }
            }
        }
    }
}
