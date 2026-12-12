package app.opentv.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.opentv.core.ServiceLocator
import app.opentv.ui.components.TvOutlinedTextField
import app.opentv.ui.theme.SettingsMetrics
import app.opentv.ui.theme.tvFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun TmdbSettingsScreen(onBack: () -> Unit) {
    val graph = ServiceLocator.get(LocalContext.current)
    val settings = graph.settings
    val enabled by settings.tmdbArtworkEnabled.collectAsState()
    val automatic by settings.tmdbAutomaticMatching.collectAsState()
    val saved by settings.tmdbApiKey.collectAsState()
    var field by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var cache by remember { mutableStateOf("Reading cache…") }
    val generation by graph.artworkRepository.generation.collectAsState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(generation) { cache = graph.artworkRepository.status() }
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(SettingsMetrics.inset)
            .testTag("tmdb-settings"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "TMDB Integration",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            "Find accurate movie and series artwork. Your own API key or read access token stays on this device.",
            style = MaterialTheme.typography.bodyMedium,
        )
        ArtworkToggle("Enable TMDB Artwork", enabled, settings::setTmdbArtworkEnabled)
        TvOutlinedTextField(
            field,
            { field = it },
            Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("TMDB API Key") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
            supportingText = {
                Text(
                    if (saved.isBlank()) "Enter an API key or read access token."
                    else "Credential saved ••••••••. Enter a new value to replace it.",
                )
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    if (settings.setTmdbApiKey(field)) {
                        field = ""
                        message = "Credential saved securely."
                        scope.launch { graph.artworkRepository.credentialsChanged() }
                    } else
                        message =
                            "Secure storage is unavailable. The previous credential was preserved."
                },
                enabled = field.isNotBlank(),
                modifier = Modifier.tvFocus(),
            ) {
                Text("Save Credential")
            }
            OutlinedButton(
                onClick = {
                    settings.setTmdbApiKey("")
                    field = ""
                    message = "Credential removed."
                },
                enabled = saved.isNotBlank(),
                modifier = Modifier.tvFocus(),
            ) {
                Text("Remove")
            }
        }
        OutlinedButton(
            onClick = {
                busy = true
                scope.launch {
                    message = withContext(Dispatchers.IO) { graph.tmdbClient.testConnection() }
                    busy = false
                }
            },
            enabled = !busy && saved.isNotBlank(),
            modifier = Modifier.tvFocus(),
        ) {
            Text(if (busy) "Testing…" else "Test Connection")
        }
        ArtworkToggle("Automatic Poster Matching", automatic, settings::setTmdbAutomaticMatching)
        Text(
            "Matching uses exact titles, year and programme type. Ambiguous titles keep existing artwork. Live news and sports may have no TMDB match.",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(
            onClick = {
                busy = true
                scope.launch {
                    graph.artworkRepository.clear()
                    cache = graph.artworkRepository.status()
                    message = "Artwork cache cleared."
                    busy = false
                }
            },
            enabled = !busy,
            modifier = Modifier.tvFocus(),
        ) {
            Text("Clear Artwork Cache")
        }
        Text("Artwork Cache Status", style = MaterialTheme.typography.titleMedium)
        Text(cache, style = MaterialTheme.typography.bodySmall)
        message?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("tmdb-status"),
            )
        }
    }
}

@Composable
internal fun ArtworkToggle(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 42.dp)
            .tvFocus()
            .clickable { change(!checked) }
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(checked, onCheckedChange = null)
    }
}
