package it.liberafvg.dashcam70mai.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import it.liberafvg.dashcam70mai.net.Mai70LiveStream

/**
 * Impostazioni: abbinamento importato, reset, associazione legacy (BindByBanya)
 * e diagnostica di rete (la stessa della vecchia schermata di connessione).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: UiState,
    onBack: () -> Unit,
    onImport: () -> Unit,
    onReset: () -> Unit,
    onDisconnect: () -> Unit,
    onPair: () -> Unit,
    onManualIpChange: (String) -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onTestRtsp: () -> Unit,
    onSwitchCamera: (Mai70LiveStream.CameraChannel) -> Unit,
    onCopied: () -> Unit,
    onLiveProbe: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Impostazioni") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Indietro")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Text("Abbinamento", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                if (state.hasImport) "Abbinamento importato presente (cifrato sul telefono)."
                else "Nessun abbinamento importato.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onImport, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                Text(if (state.hasImport) "Modifica abbinamento importato" else "Importa abbinamento")
            }
            if (state.hasImport) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text("Rimuovi abbinamento importato")
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onPair,
                enabled = !state.pairing,
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text(if (state.hasToken) "Associa di nuovo (BindByBanya)" else "Associa (BindByBanya)")
            }
            if (state.hasToken) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onDisconnect,
                    enabled = !state.disconnecting,
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Text("Scollega")
                }
            }

            if (!state.error.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                Text(state.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (!state.notice.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(state.notice, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(24.dp))
            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(if (showAdvanced) "Nascondi avanzate" else "Avanzate")
            }
            AnimatedVisibility(visible = showAdvanced) {
                Column {
                    Text(
                        "Indirizzo IP della dashcam (lascia vuoto per il rilevamento automatico).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = state.manualIp,
                        onValueChange = onManualIpChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Indirizzo IP") },
                        placeholder = { Text("192.168.0.1") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        enabled = !state.pairing
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { showDiagnostics = !showDiagnostics }) {
                Text(if (showDiagnostics) "Nascondi diagnostica" else "Diagnostica")
            }
            AnimatedVisibility(visible = showDiagnostics) {
                Column {
                    if (state.diagnosing) {
                        Text("Aggiorno la diagnostica…", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        text = state.diagnosticText.ifBlank { "Nessun dato ancora. Tocca Aggiorna." },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (state.diagnosticText.isNotBlank()) {
                                    clipboard.setText(AnnotatedString(
                                        state.diagnosticText +
                                            if (state.liveLog.isNotBlank()) "\n\n=== Diretta ===\n" + state.liveLog else ""
                                    ))
                                    onCopied()
                                }
                            },
                            enabled = state.diagnosticText.isNotBlank()
                        ) { Text("Copia") }
                        OutlinedButton(onClick = onRefreshDiagnostics, enabled = !state.diagnosing && !state.pairing) {
                            Text("Aggiorna")
                        }
                        OutlinedButton(onClick = onTestRtsp, enabled = !state.rtspTesting && !state.pairing) {
                            Text(if (state.rtspTesting) "Provo video…" else "Prova video (RTSP)")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Cambio fotocamera di prova (setwifistream; mappatura 1/2 da verificare sul campo).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Mai70LiveStream.CameraChannel.values().forEach { cam ->
                            if (cam == state.liveCamera) {
                                Button(onClick = { onSwitchCamera(cam) }, enabled = !state.rtspTesting && !state.pairing) {
                                    Text(cam.label)
                                }
                            } else {
                                OutlinedButton(onClick = { onSwitchCamera(cam) }, enabled = !state.rtspTesting && !state.pairing) {
                                    Text(cam.label)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("Diagnostica diretta", fontWeight = FontWeight.SemiBold)
            Text(
                "Sonda RTSP completa: OPTIONS, DESCRIBE con SDP intero, SETUP+PLAY via TCP e via UDP, più i tentativi del lettore con tutte le cause d'errore.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onLiveProbe, enabled = !state.liveProbing && state.connected) {
                    Text(if (state.liveProbing) "Sonda in corso…" else "Sonda RTSP")
                }
                OutlinedButton(onClick = {
                    clipboard.setText(AnnotatedString(state.liveLog))
                    onCopied()
                }, enabled = state.liveLog.isNotBlank()) { Text("Copia diagnostica") }
            }
            if (state.liveLog.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(state.liveLog, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, modifier = Modifier.fillMaxWidth())
            }

            Spacer(Modifier.height(24.dp))
            Text(
                "L'app non usa internet e non invia dati altrove.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            )
        }
    }
}
