package it.liberafvg.dashcam70mai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Schermata iniziale: tenta il collegamento automatico alla dashcam se c'è
 * un abbinamento importato. Mostra lo stato, un messaggio d'errore chiaro e
 * un pulsante «Riprova». Se non c'è abbinamento, porta all'importazione.
 */
@Composable
fun ConnectingScreen(
    state: UiState,
    onConnect: () -> Unit,
    onImport: () -> Unit
) {
    // Avvio automatico una sola volta all'ingresso (il ViewModel evita i doppioni).
    LaunchedEffect(Unit) {
        if (!state.autoConnectTried && !state.connecting && !state.pairing && !state.hasToken) {
            onConnect()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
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
                Spacer(Modifier.height(8.dp))
                Text(
                    it.replaceFirstChar { c -> c.uppercase() },
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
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
                    state.error,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text(
                    "Pronto a collegarsi alla dashcam.",
                    textAlign = TextAlign.Center
                )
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
    }
}
