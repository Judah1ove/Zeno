package app.opentv.data.artwork

import android.content.Context
import android.util.AtomicFile
import app.opentv.core.AppSettings
import app.opentv.data.remote.TmdbClient
import coil.ImageLoader
import coil.disk.DiskCache
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Visible callers cancel stale requests; a single queue prevents catalogue-sized request bursts.
 */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
class ArtworkRepository(
    context: Context,
    private val settings: AppSettings,
    private val client: TmdbClient,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val queued = AtomicInteger()
    private val file = AtomicFile(File(context.filesDir, "tmdb-artwork-matches.json"))
    private var records: JSONObject? = null
    val generation = MutableStateFlow(0L)
    val imageLoader =
        ImageLoader.Builder(context.applicationContext)
            .memoryCache {
                coil.memory.MemoryCache.Builder(context.applicationContext)
                    .maxSizeBytes(16 * 1024 * 1024)
                    .build()
            }
            .allowRgb565(true)
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, "tmdb-artwork-images"))
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .build()

    private fun records(): JSONObject =
        records
            ?: runCatching {
                    file.openRead().bufferedReader().use { JSONObject(it.readText()) }
                }
                .getOrDefault(JSONObject())
                .also { records = it }

    suspend fun resolve(query: ArtworkQuery, landscape: Boolean = false): ArtworkResult? =
        withContext(Dispatchers.IO) {
            if (!settings.tmdbArtworkEnabled.value || !client.hasCredential() || !query.allowSearch)
                return@withContext null
            if (queued.incrementAndGet() > 24) {
                queued.decrementAndGet()
                return@withContext null
            }
            try {
                mutex.withLock {
                    val stored = records().optJSONObject(query.key)
                    if (stored != null && stored.optLong("until") > clock() &&
                        (!landscape || !stored.has("url") || stored.optBoolean("landscapeChecked") || stored.optLong("landscapeRetryAfter") > clock() || !settings.tmdbAutomaticMatching.value))
                        return@withLock decode(stored)
                    if (!settings.tmdbAutomaticMatching.value) return@withLock null
                    val meta = client.lookup(query)
                    // An optional landscape upgrade must never erase a valid portrait on outage.
                    if (landscape && stored != null && stored.has("url") && meta == null && client.lastFailure != null) {
                        stored.put("landscapeRetryAfter", clock() + 60_000L)
                        save()
                        return@withLock decode(stored)
                    }
                    val url = meta?.posterUrl ?: meta?.backdropUrl
                    val result =
                        if (meta != null && url != null && meta.tmdbId != null)
                            ArtworkResult(url, meta.posterUrl != null, meta.tmdbId, meta.mediaKind, meta.backdropUrl)
                        else null
                    val lifetime =
                        if (client.lastFailure != null) 60_000L
                        else if (result == null) 7 * 86_400_000L else 30 * 86_400_000L
                    val entry =
                        JSONObject()
                            .put("until", clock() + lifetime)
                            .put("transient", client.lastFailure != null)
                            .put("landscapeChecked", true)
                    result?.let {
                        entry
                            .put("url", it.url)
                            .put("portrait", it.portrait)
                            .put("id", it.tmdbId)
                            .put("kind", it.kind.name)
                            .put("landscape", it.landscapeUrl)
                    }
                    records().put(query.key, entry)
                    if (records().length() > 2000) {
                        val oldest =
                            records().keys().asSequence().minByOrNull {
                                records().optJSONObject(it)?.optLong("until") ?: 0
                            }
                        if (oldest != null) records().remove(oldest)
                    }
                    save()
                    result
                }
            } finally {
                queued.decrementAndGet()
            }
        }

    private fun decode(entry: JSONObject): ArtworkResult? =
        entry
            .optString("url")
            .takeIf { it.startsWith("https://") }
            ?.let {
                runCatching {
                    ArtworkResult(
                        it,
                        entry.optBoolean("portrait"),
                        entry.getString("id"),
                        MediaKind.valueOf(entry.getString("kind")),
                        entry.optString("landscape").takeIf { url -> url.startsWith("https://") },
                    )
                }
                    .getOrNull()
            }

    private fun save() {
        var stream: java.io.FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(records().toString().toByteArray())
            file.finishWrite(stream)
        } catch (_: Exception) {
            if (stream != null) file.failWrite(stream)
        }
    }

    suspend fun credentialsChanged() =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                client.clearCache()
                val expired =
                    records()
                        .keys()
                        .asSequence()
                        .filter { records().optJSONObject(it)?.optBoolean("transient") == true }
                        .toList()
                expired.forEach { records().remove(it) }
                save()
                generation.value++
            }
        }

    suspend fun clear() =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                records = JSONObject()
                file.delete()
                client.clearCache()
                imageLoader.memoryCache?.clear()
                imageLoader.diskCache?.clear()
                generation.value++
            }
        }

    suspend fun status(): String =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val entries =
                    records()
                        .keys()
                        .asSequence()
                        .mapNotNull { records().optJSONObject(it) }
                        .filter { it.optLong("until") > clock() }
                        .toList()
                val matched = entries.count { it.has("url") }
                "$matched posters cached · ${entries.size-matched} unmatched titles remembered · ${(imageLoader.diskCache?.size ?: 0)/1024/1024} MB images"
            }
        }
}
