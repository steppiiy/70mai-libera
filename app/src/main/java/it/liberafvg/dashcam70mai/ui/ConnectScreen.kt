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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ConnectScreen(
    state: UiState,
    onPair: () -> Unit,
    onConnectImported: () -> Unit,
    onImport: () -> Unit,
    onOpenSession: () -> Unit,
    onManualIpChange: (String) -> Unit,
    onRefreshDiagnostics: () -> Unit,
    onTestRtsp: () -> Unit,
    onSwitchCamera: (it.liberafvg.dashcam70mai.net.Mai70LiveStream.CameraChannel) -> Unit,
    onCopied: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = "70mai Libera",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Apri, scarica ed elimina i file della dashcam senza l'app ufficiale. L'app parla solo con la dashcam, sul suo Wi-Fi.",
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(28.dp))
        Text("Come collegarsi", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Spacer(Modifier.height(12.dp))
        Step("1", "Accendi la dashcam e attiva il suo Wi-Fi (rete 70mai_T800E_xxxx, 2,4 GHz).")
        Step("2", "Nelle impostazioni di Android collegati a quella rete. La password predefinita è 12345678.")
        Step("3", "Lascia la connessione attiva anche se Android dice che è senza internet. Puoi tenere accesi i dati mobili: l'app usa il Wi-Fi della camera.")
        Step("4", "Torna in questa app e tocca Associa. Entro 30 secondi premi il tasto power sulla dashcam.")

        if (state.mobileDataActive && !state.pairing) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "I dati mobili risultano accesi. Va bene: l'app forza il traffico sul Wi-Fi della dashcam, così non passa dal 4G.",
                style = MaterialTheme.typography.bodyMedium
            )
        }

        if (state.pairing) {
            Spacer(Modifier.height(32.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val seconds = state.secondsLeft
                val confirming = state.phase?.startsWith("premi il tasto power") == true
                if (seconds != null) {
                    Text(
                        text = if (confirming) {
                            "Premi il tasto power sulla dashcam entro 30 secondi"
                        } else {
                            "La dashcam non ha ancora risposto alla richiesta. Se suona o chiede conferma, premi il tasto power."
                        },
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        fontSize = 18.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = seconds.toString(),
                        fontSize = 56.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    state.phase?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                    }
                } else {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = state.phase?.replaceFirstChar { it.uppercase() }
                            ?: if (state.diagnosing) "Cerco la dashcam sul Wi-Fi…" else "Avvio associazione…",
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            Spacer(Modifier.height(28.dp))
            if (state.hasImport) {
                Button(
                    onClick = onConnectImported,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("Collega (chiave importata)", fontSize = 18.sp)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onImport,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("Modifica abbinamento importato")
                }
            } else {
                Button(
                    onClick = onImport,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("Importa abbinamento", fontSize = 18.sp)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onPair,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text(if (state.hasToken) "Associa di nuovo (BindByBanya)" else "Associa (BindByBanya)")
                }
            }
            if (state.hasToken) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenSession,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("Apri i file già associati")
                }
            }
        }

        if (!state.error.isNullOrBlank()) {
            Spacer(Modifier.height(20.dp))
            Text(
                text = state.error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        if (!state.notice.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(state.notice, style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(Modifier.height(24.dp))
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
                                clipboard.setText(AnnotatedString(state.diagnosticText))
                                onCopied()
                            }
                        },
                        enabled = state.diagnosticText.isNotBlank()
                    ) {
                        Text("Copia")
                    }
                    OutlinedButton(onClick = onRefreshDiagnostics, enabled = !state.diagnosing && !state.pairing) {
                        Text("Aggiorna")
                    }
                    OutlinedButton(onClick = onTestRtsp, enabled = !state.rtspTesting && !state.pairing) {
                        Text(if (state.rtspTesting) "Provo video…" else "Prova video (RTSP)")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Fotocamera in diretta (T800E: 3 ottiche). Il cambio usa setwifistream; serve prima un collegamento. Mappatura DA VERIFICARE sulla camera.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    it.liberafvg.dashcam70mai.net.Mai70LiveStream.CameraChannel.values().forEach { cam ->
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

        TextButton(onClick = { showAdvanced = !showAdvanced }) {
            Text(if (showAdvanced) "Nascondi avanzate" else "Avanzate")
        }
        AnimatedVisibility(visible = showAdvanced) {
            Column {
                Text(
                    text = "Se conosci l'indirizzo della dashcam, puoi scriverlo qui. Lascia vuoto per usare quello rilevato automaticamente.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.manualIp,
                    onValueChange = onManualIpChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Indirizzo IP della dashcam") },
                    placeholder = { Text("192.168.0.1") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    enabled = !state.pairing
                )
            }
        }

        Spacer(Modifier.height(32.dp))
        Text(
            text = "L'app non usa internet e non invia dati altrove.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
        )
    }
}

@Composable
private fun Step(number: String, text: String) {
    Text(
        text = "$number. $text",
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}
