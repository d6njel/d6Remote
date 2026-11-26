package de.d6downloader.remote

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import de.d6downloader.remote.crypto.PairRequest
import de.d6downloader.remote.data.Remote
import kotlinx.coroutines.launch

@Composable
fun PairScreen(remote: Remote, canCancel: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    var code by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun pair(request: PairRequest) {
        busy = true
        status = "Warte auf den PC (bis zu 60 s) …"
        // Im Bereich der App, damit eine Drehung das Koppeln nicht abbricht.
        remote.scope.launch {
            val error = remote.pair(request)
            busy = false
            status = error ?: ""
            if (error == null) onDone()
        }
    }

    if (canCancel) BackHandler(onBack = onDone)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Mit dem PC koppeln", style = MaterialTheme.typography.titleLarge)
        Text("Am PC im d6Downloader: Einstellungen, Abschnitt „Handy“, „Handy koppeln …“.")
        Button(enabled = !busy, onClick = {
            val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            GmsBarcodeScanning.getClient(context, options).startScan()
                .addOnSuccessListener { barcode ->
                    val request = PairRequest.parseUri(barcode.rawValue.orEmpty())
                    if (request == null) status = "Das ist kein Kopplungs-Code von d6Downloader." else pair(request)
                }
                .addOnFailureListener {
                    status = "Scannen geht auf diesem Gerät gerade nicht. Bitte den Code eintippen."
                }
        }) { Text("QR-Code scannen") }
        Text("Oder den Code vom PC eintippen:")
        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text("Code (26 Zeichen)") },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = server,
            onValueChange = { server = it },
            label = { Text("Server (nur bei eigenem ntfy)") },
            placeholder = { Text(PairRequest.DEFAULT_SERVER) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(enabled = !busy && code.isNotBlank(), onClick = {
            val request = PairRequest.fromCode(code, server)
            if (request == null) {
                status = if (PairRequest.parseServer(server) == null) "Der Server muss eine https-Adresse sein."
                else "Der Code stimmt nicht. Bitte noch einmal vergleichen."
            } else {
                pair(request)
            }
        }) { Text("Koppeln") }
        if (busy) CircularProgressIndicator()
        if (status.isNotEmpty()) Text(status)
        if (canCancel) TextButton(onClick = onDone) { Text("Abbrechen") }
    }
}
