package de.d6downloader.remote

import android.content.ClipboardManager
import android.os.Bundle
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import de.d6downloader.remote.data.Entry
import de.d6downloader.remote.data.Remote
import de.d6downloader.remote.data.Status
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var remote: Remote

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        remote = Remote.get(this)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.safeDrawingPadding()) {
                        val pairing by remote.pairing.collectAsState()
                        var repair by rememberSaveable { mutableStateOf(false) }
                        val current = pairing
                        if (current == null || repair) {
                            PairScreen(remote, canCancel = current != null, onDone = { repair = false })
                        } else {
                            SendScreen(remote, current.pcName, onPair = { repair = true })
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { remote.poll() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SendScreen(remote: Remote, pcName: String, onPair: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val history by remote.history.collectAsState()
    var text by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf("manual") }
    var notice by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var confirmUnpair by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val links = remember(text) { LinkExtractor.extract(text) }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("An $pcName", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Box {
                TextButton(onClick = { menu = true }) { Text("Menü") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Verbindung testen") }, onClick = {
                        menu = false
                        notice = "Teste …"
                        scope.launch { notice = remote.ping() }
                    })
                    DropdownMenuItem(text = { Text("Neu koppeln") }, onClick = { menu = false; onPair() })
                    DropdownMenuItem(text = { Text("Entkoppeln") }, onClick = { menu = false; confirmUnpair = true })
                    DropdownMenuItem(text = { Text("Verlauf löschen") }, onClick = { menu = false; confirmClear = true })
                }
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it; source = "manual" },
            label = { Text("Link einfügen") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 5,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = {
                val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                val pasted = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(context)?.toString() else null
                if (!pasted.isNullOrBlank()) {
                    text = pasted
                    source = "clipboard"
                } else {
                    notice = "Die Zwischenablage ist leer"
                }
            }) { Text("Einfügen") }
            Button(enabled = links.isNotEmpty(), onClick = {
                val sending = links
                val from = source
                text = ""
                notice = ""
                scope.launch {
                    val ids = remote.send(sending, from)
                    if (ids == null) {
                        notice = "Zu viele Links: Bitte in kleineren Teilen senden"
                        text = sending.joinToString("\n")
                    } else {
                        remote.await(ids)
                    }
                }
            }) { Text("An PC senden") }
            if (links.isNotEmpty()) Text(linkCount(links.size))
        }
        if (notice.isNotEmpty()) Text(notice, style = MaterialTheme.typography.bodyMedium)
        HorizontalDivider()
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                scope.launch {
                    notice = remote.poll().orEmpty()
                    refreshing = false
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (history.isEmpty()) item { Text("Noch nichts gesendet.", Modifier.padding(vertical = 8.dp)) }
                items(history, key = { it.id }) { entry ->
                    HistoryRow(entry, onResend = { scope.launch { remote.resend(listOf(entry.id)) } })
                    HorizontalDivider()
                }
            }
        }
    }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text("Entkoppeln?") },
            text = { Text("Zum Senden muss danach neu gekoppelt werden.") },
            confirmButton = {
                TextButton(onClick = { confirmUnpair = false; remote.scope.launch { remote.unpair() } }) { Text("Entkoppeln") }
            },
            dismissButton = { TextButton(onClick = { confirmUnpair = false }) { Text("Abbrechen") } },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Verlauf löschen?") },
            text = { Text("Alle Einträge werden entfernt. Rückmeldungen zu offenen Sendungen siehst du dann nicht mehr.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; remote.clearHistory() }) { Text("Löschen") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun HistoryRow(entry: Entry, onResend: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        val more = if (entry.count > 1) " (+${entry.count - 1})" else ""
        Text(entry.first + more, style = MaterialTheme.typography.bodyMedium)
        val bad = entry.status == Status.FAILED || entry.status == Status.REJECTED || entry.status == Status.EXPIRED
        val time = DateUtils.getRelativeTimeSpanString(entry.time).toString()
        val detail = if (entry.detail.isEmpty()) "" else ": ${entry.detail}"
        Text(
            "$time · ${entry.label}$detail",
            style = MaterialTheme.typography.bodySmall,
            color = if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (entry.status == Status.FAILED && entry.text != null) {
            TextButton(onClick = onResend) { Text("Erneut senden") }
        }
    }
}
