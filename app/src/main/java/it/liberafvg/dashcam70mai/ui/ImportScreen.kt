package it.liberafvg.dashcam70mai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.liberafvg.dashcam70mai.data.ImportValidation

@Composable
fun ImportScreen(
    state: UiState,
    onSave: (it.liberafvg.dashcam70mai.data.ImportedPairing) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    onConsumeMessages: () -> Unit
) {
    var userId by remember { mutableStateOf("") }
    var publicKey by remember { mutableStateOf("") }
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var btAesKey by remember { mutableStateOf("") }
    var btMac by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.Top
    ) {
        Text("Importa abbinamento", fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            "Incolla i dati dell'abbinamento già fatto con l'app ufficiale (dal database DashCam_db). " +
                "Puoi incollare una sola riga nel campo qui sotto, oppure riempire i campi a mano. " +
                "I dati restano cifrati sul telefono e non lasciano l'app.",
            style = MaterialTheme.typography.bodyMedium
        )

        Spacer(Modifier.height(20.dp))
        Text("Incolla la riga completa (consigliato)", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            "Formato: USER_ID|WIFI_PUBLIC_KEY|SSID|PASSWORD  (vedi README per il comando sqlite3).",
            style = MaterialTheme.typography.bodySmall
        )
        Spacer(Modifier.height(8.dp))
        var pasteLine by remember { mutableStateOf("") }
        OutlinedTextField(
            value = pasteLine,
            onValueChange = { pasteLine = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Riga USER_ID|WIFI_PUBLIC_KEY|SSID|PASSWORD") },
            minLines = 2
        )
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = {
            val parsed = ImportValidation.parsePipeLine(pasteLine)
            if (parsed == null) {
                localError = "La riga non è nel formato atteso (servono almeno 4 campi separati da «|»)."
            } else {
                userId = parsed.userId
                publicKey = parsed.wifiPublicKey
                ssid = parsed.ssid
                password = parsed.wifiPassword
                parsed.btAesKey?.let { btAesKey = it }
                parsed.btMac?.let { btMac = it }
                localError = null
            }
        }) { Text("Compila i campi dalla riga") }

        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = userId,
            onValueChange = { userId = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("USER_ID (solo cifre)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = publicKey,
            onValueChange = { publicKey = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("WIFI_PUBLIC_KEY (base64 RSA)") },
            minLines = 2
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = ssid,
            onValueChange = { ssid = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("SSID (rete 70mai_T800E_xxxx)") }
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Password hotspot") }
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = btAesKey,
            onValueChange = { btAesKey = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("BT_AES_KEY (opzionale, 32 caratteri)") }
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = btMac,
            onValueChange = { btMac = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("BT_MAC (opzionale)") }
        )

        val shownError = localError ?: state.importError
        if (!shownError.isNullOrBlank()) {
            Spacer(Modifier.height(16.dp))
            Text(shownError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (!state.importNotice.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(state.importNotice, style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = {
                val result = ImportValidation.validate(userId, publicKey, ssid, password, btAesKey, btMac)
                if (result.pairing == null) {
                    localError = result.error
                } else {
                    localError = null
                    onConsumeMessages()
                    onSave(result.pairing)
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text("Salva abbinamento", fontSize = 18.sp) }

        if (state.hasImport) {
            Spacer(Modifier.height(12.dp))
            TextButton(onClick = onClear) { Text("Rimuovi l'abbinamento importato") }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onBack) { Text("Indietro") }
    }
}
