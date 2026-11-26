package de.d6downloader.remote

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import de.d6downloader.remote.data.Remote
import de.d6downloader.remote.data.Status
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** „Teilen“ → „An PC senden“: Links herausziehen, senden, die Quittung zeigen (bis 60 s), schließen. */
class ShareActivity : ComponentActivity() {
    private var ids by mutableStateOf<List<String>>(emptyList())
    private var message by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val remote = Remote.get(this)
        val shared = if (intent?.action == Intent.ACTION_SEND) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() else null
        val links = LinkExtractor.extract(shared)
        val pc = remote.pairing.value?.pcName

        setContent {
            AppTheme {
                Surface {
                    Column(Modifier.width(320.dp).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("An ${pc ?: "PC"} senden", style = MaterialTheme.typography.titleMedium)
                        val history by remote.history.collectAsState()
                        if (message.isNotEmpty()) Text(message)
                        val sentNow = history.filter { it.id in ids }
                        for (entry in sentNow) {
                            val detail = if (entry.detail.isEmpty()) "" else ": ${entry.detail}"
                            Text("${linkCount(entry.count)}: ${entry.label}$detail")
                        }
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                            if (pc == null) {
                                TextButton(onClick = {
                                    startActivity(Intent(this@ShareActivity, MainActivity::class.java))
                                    finish()
                                }) { Text("App öffnen und koppeln") }
                            }
                            val failed = sentNow.filter { it.status == Status.FAILED && it.text != null }.map { it.id }
                            if (failed.isNotEmpty()) {
                                TextButton(onClick = {
                                    lifecycleScope.launch {
                                        remote.resend(failed)
                                        closeOnSuccess(remote)
                                    }
                                }) { Text("Erneut senden") }
                            }
                            TextButton(onClick = { finish() }) { Text("Schließen") }
                        }
                    }
                }
            }
        }

        // Nach einer Neuerstellung nicht noch einmal senden.
        if (savedInstanceState != null) {
            message = "Der Stand steht in der App."
            return
        }
        when {
            pc == null -> message = "Noch nicht mit einem PC gekoppelt."
            links.isEmpty() -> message = "Kein Link im geteilten Text."
            else -> lifecycleScope.launch {
                message = "Sende ${linkCount(links.size)} …"
                val sent = remote.send(links, "share")
                if (sent == null) {
                    message = "Zu viele Links auf einmal."
                    return@launch
                }
                ids = sent
                message = ""
                remote.await(sent)
                closeOnSuccess(remote)
            }
        }
    }

    /** Schließt den Dialog kurz nach dem Erfolg aller Sendungen. */
    private suspend fun closeOnSuccess(remote: Remote) {
        val result = remote.history.value.filter { it.id in ids }
        if (result.all { it.status == Status.QUEUED || it.status == Status.ARRIVED }) {
            delay(2500)
            finish()
        }
    }
}
