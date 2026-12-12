package app.opentv.ui.artwork

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import app.opentv.core.ServiceLocator
import app.opentv.data.artwork.*
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** Composed cards only: cancellation plus a bounded repository queue avoids lineup-wide searches. */
@Composable
fun ProgrammeArtwork(query: ArtworkQuery, providerUrl: String?, modifier: Modifier=Modifier, landscape: Boolean=false) {
    val graph=ServiceLocator.get(LocalContext.current)
    val repository=graph.artworkRepository
    val enabled by graph.settings.tmdbArtworkEnabled.collectAsState()
    val automatic by graph.settings.tmdbAutomaticMatching.collectAsState()
    val credential by graph.settings.tmdbApiKey.collectAsState()
    val generation by repository.generation.collectAsState()
    var result by remember(query.key) { mutableStateOf<ArtworkResult?>(null) }
    var providerPortrait by remember(providerUrl) { mutableStateOf(false) }
    var failed by remember(query.key,providerUrl,generation) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(query.key,enabled,automatic,credential,generation,landscape) {
        result=null
        if(enabled && credential.isNotBlank()) { delay(220);result=repository.resolve(query,landscape) }
    }
    val verified=result?.takeIf { enabled && it.url !in failed }
    val choice=when {
        landscape && verified?.landscapeUrl != null && verified.landscapeUrl !in failed -> verified.landscapeUrl
        verified?.portrait==true -> verified.url
        providerPortrait && providerUrl !in failed -> providerUrl
        verified!=null -> verified.url
        else -> providerUrl
    }
    val url=choice?.takeIf { it !in failed }
    Box(modifier.background(app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFF07172C))),contentAlignment=Alignment.Center) {
        Text("Z",color=app.opentv.ui.theme.ThemeRuntime.adapt(Color(0xFF275A8A)),fontSize=32.sp)
        if(landscape && !url.isNullOrBlank()) {
            AsyncImage(url,null,imageLoader=repository.imageLoader,contentScale=ContentScale.Fit,
                modifier=Modifier.fillMaxSize(),onError={failed=failed+url})
        }
        if(!landscape && !providerUrl.isNullOrBlank() && providerUrl !in failed && (url==providerUrl || verified?.portrait!=true))
            CroppedArtwork(providerUrl,repository.imageLoader,url==providerUrl,onFailure={failed=failed+providerUrl}){providerPortrait=it}
        if(!landscape && !url.isNullOrBlank() && url!=providerUrl)
            CroppedArtwork(url,repository.imageLoader,true,onFailure={failed=failed+url})
    }
}
