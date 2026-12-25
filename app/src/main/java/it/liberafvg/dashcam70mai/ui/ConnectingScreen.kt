package it.liberafvg.dashcam70mai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Schermata iniziale: tenta il collegamento automatico alla dashcam se c'è un
 * abbinamento importato. Mostra lo stato passo-passo (fase corrente), in caso
 * d'errore un messaggio chiaro in italiano con la diagnostica grezza e un
 * pulsante «Copia diagnostica», e un pulsante «Riprova» che riparte sempre.
 */
@Composable
fun ConnectingScreen(
    state: UiState,
    onConnect: () -> Unit,
    onImport: () -> Unit,
    onCopied: () -> Unit
) {
    val clipboard = LocalClipboardManager.current

    // Avvio automatico una sola volta all'ingresso. Il ViewModel evita i
    // doppioni; NON è più bloccato dalla presenza di un vecchio token.
    LaunchedEffect(state.autoConnectTried) {
        if (!state.autoConnectTried && !state.connecting && !state.pairing) {
            onConnect()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 28.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(16.dp))
        Text(
            "70mai Libera",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(36.dp))

        val busy = state.connecting || state.pairing
        if (busy) {
            CircularProgressIndicator()
            Spacer(Modifier.height(20.dp))
            Text(
                "Connessione alla dashcam…",
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                textAlign = TextAlign.Center
            )
            state.phase?.let {
                Spacer(Modifier.height(10.dp))
                Text(
                    it.replaceFirstChar { c -> c.uppercase() },
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
            state.secondsLeft?.let {
                Spacer(Modifier.height(8.dp))
                Text("$it s", fontWeight = FontWeight.Bold, fontSize = 22.sp)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "Tieni la dashcam accesa e il telefono sul suo Wi-Fi (rete 70mai_T800E_…).",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f)
            )
        } else {
            if (!state.error.isNullOrBlank()) {
                Text(
                    "Collegamento non riuscito",
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    state.error,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text("Pronto a collegarsi alla dashcam.", textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text("Riprova a collegarti", fontSize = 18.sp)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onImport,
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                Text(if (state.hasImport) "Modifica abbinamento" else "Importa abbinamento")
            }
        }

        // Log passo-passo / diagnostica: sempre disponibile, mai silenzioso.
        if (state.diagnosticText.isNotBlank()) {
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Diagnostica", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(state.diagnosticText))
                    onCopied()
                }) { Text("Copia diagnostica") }
            }
            Text(
                text = state.diagnosticText,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
