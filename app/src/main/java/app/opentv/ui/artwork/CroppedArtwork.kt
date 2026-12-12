package app.opentv.ui.artwork

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CroppedArtwork(url:String?,loader:ImageLoader,visible:Boolean,onFailure:()->Unit={},onPortrait:(Boolean)->Unit={}) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var crop by remember(url){mutableStateOf<PosterCrop?>(null)}
    val request=remember(url){ImageRequest.Builder(context).data(url).size(512,512).allowHardware(false).build()}
    AsyncImage(request,null,imageLoader=loader,contentScale=ContentScale.Crop,
        alignment=BiasAlignment(crop?.horizontalBias ?: 0f,0f),
        modifier=Modifier.fillMaxSize().alpha(if(visible && crop?.usable==true) 1f else 0f),
        onSuccess={success->scope.launch {
            val result=withContext(Dispatchers.Default){runCatching {PosterCropping.inspect(success.result.drawable)}.getOrElse {PosterCrop(false,false)}}
            crop=result;onPortrait(result.usable && result.portrait)
            if(!result.usable) onFailure()
        }},onError={onFailure()})
}
