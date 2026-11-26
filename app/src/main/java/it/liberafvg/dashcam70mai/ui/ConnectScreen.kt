package it.liberafvg.dashcam70mai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ConnectScreen(
    state: UiState,
    onPair: () -> Unit,
    onOpenSession: () -> Unit
) {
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
        Step("3", "Torna in questa app e tocca Associa.")
        Step("4", "Entro 30 secondi premi il tasto power sulla dashcam per confermare.")

        if (state.pairing) {
            Spacer(Modifier.height(32.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val seconds = state.secondsLeft
                if (seconds != null) {
                    Text(
                        text = "Premi il tasto power della dashcam entro 30 secondi",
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
                } else {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Avvio associazione…", textAlign = TextAlign.Center)
                }
            }
        } else {
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = onPair,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Text(if (state.hasToken) "Associa di nuovo" else "Associa", fontSize = 18.sp)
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

        Spacer(Modifier.height(32.dp))
        Text(
            text = "Indirizzo della dashcam: 192.168.0.1. Nessun account, nessun tracker.",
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
