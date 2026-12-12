/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.data.remote

import app.opentv.core.AppSettings
import app.opentv.data.artwork.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class TmdbMeta(val tmdbId: String? = null, val posterUrl: String? = null, val backdropUrl: String? = null,
    val overview: String? = null, val cast: String? = null, val director: String? = null, val genre: String? = null,
    val rating: Double? = null, val year: Int? = null, val portrait: Boolean = true, val mediaKind: MediaKind = MediaKind.UNKNOWN,
    val imdbId: String? = null)

/** One bounded read-only client. Errors never include a request URL, response body or credential. */
class TmdbClient(http: OkHttpClient, private val settings: AppSettings,
    private val base: HttpUrl = "https://api.themoviedb.org/3/".toHttpUrl(),
    private val credential: () -> String = { settings.tmdbApiKey.value },
    private val enabled: () -> Boolean = { settings.tmdbArtworkEnabled.value && settings.tmdbAutomaticMatching.value },
    private val minimumIntervalMillis: Long = 300L, private val clock: () -> Long = System::currentTimeMillis) {
    private val http = http.newBuilder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS)
        .callTimeout(20,TimeUnit.SECONDS).build()
    private var lastCredential = ""
    private var nextRequestAt = 0L
    private var blockedUntil = 0L
    private var imageConfig: JSONObject? = null
    @Volatile var lastFailure: String? = null
        private set
    private data class Recent(val at:Long,val meta:TmdbMeta?,val failure:String?)
    private val recent = object : LinkedHashMap<String,Recent>(64,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,Recent>?) = size > 128
    }
    fun hasCredential() = credential().isNotBlank()
    fun isConfigured() = hasCredential() && enabled()
    fun movieMeta(title: String, year: Int?, tmdbId: String?) = lookup(ArtworkQuery(title,year,MediaKind.MOVIE,tmdbId))
    fun seriesMeta(title: String, year: Int?, tmdbId: String?) = lookup(ArtworkQuery(title,year,MediaKind.TV,tmdbId))
    fun imdbId(title: String, year: Int?, isMovie: Boolean, tmdbId: String?) =
        lookup(ArtworkQuery(title,year,if(isMovie) MediaKind.MOVIE else MediaKind.TV,tmdbId))?.imdbId

    @Synchronized fun testConnection(): String = try {
        val response=get("authentication")
        if (response.optBoolean("success",true)) "Connected to TMDB." else "TMDB did not accept this credential."
    } catch (_: Exception) { lastFailure ?: "TMDB connection failed." }

    @Synchronized fun lookup(query: ArtworkQuery): TmdbMeta? {
        if (!isConfigured() || !query.allowSearch || query.cleanTitle.isBlank()) return null
        resetCredential()
        recent[query.key]?.takeIf { clock()-it.at < if(it.failure!=null) 60_000L else 5*60_000L }?.let { lastFailure=it.failure; return it.meta }
        lastFailure=null
        val result=try {
            val kinds=if(query.mediaKind==MediaKind.UNKNOWN) listOf(MediaKind.MOVIE,MediaKind.TV) else listOf(query.mediaKind)
            val supplied=query.tmdbId?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
            var direct: TmdbMeta?=null
            if (supplied!=null && kinds.size==1) {
                val objectData=try { get("${path(kinds.single())}/$supplied",mapOf("language" to "en-US","append_to_response" to "images,credits,external_ids","include_image_language" to "en,null")) } catch (e: Exception) { if(lastFailure=="This TMDB title is unavailable.") {lastFailure=null;null} else throw e }
                if (objectData!=null && agrees(objectData,query,kinds.single())) direct=details(objectData,kinds.single())
            }
            if (direct!=null) direct else {
                val candidates=kinds.flatMap { kind ->
                    val params=mutableMapOf("query" to query.cleanTitle,"language" to "en-US","include_adult" to "false")
                    query.releaseYear?.let { params[if(kind==MediaKind.MOVIE) "year" else "first_air_date_year"]=it.toString() }
                    get("search/${path(kind)}",params).optJSONArray("results").objects().filter { agrees(it,query,kind) }.map { kind to it }
                }.distinctBy { (kind,data) -> kind to data.optLong("id") }
                if(candidates.size!=1) null else {
                    val (kind,candidate)=candidates.single()
                    val data=get("${path(kind)}/${candidate.getLong("id")}",mapOf("language" to "en-US","append_to_response" to "images,credits,external_ids","include_image_language" to "en,null"))
                    if(agrees(data,query,kind)) details(data,kind) else null
                }
            }
        } catch (_: Exception) { if(lastFailure==null) lastFailure="TMDB metadata could not be read."; null }
        if(result!=null) lastFailure=null
        recent[query.key]=Recent(clock(),result,lastFailure)
        return result
    }

    private fun agrees(data: JSONObject, query: ArtworkQuery, kind: MediaKind): Boolean {
        val names=if(kind==MediaKind.MOVIE) listOf(data.text("title"),data.text("original_title")) else listOf(data.text("name"),data.text("original_name"))
        if(names.none { it!=null && ArtworkQuery.normalized(it)==ArtworkQuery.normalized(query.cleanTitle) }) return false
        val year=data.text(if(kind==MediaKind.MOVIE) "release_date" else "first_air_date")?.take(4)?.toIntOrNull()
        if(query.releaseYear!=null && year!=query.releaseYear) return false
        if(kind==MediaKind.TV && query.season!=null && data.has("number_of_seasons") && query.season>data.optInt("number_of_seasons")) return false
        return data.optLong("id",0)>0 && !data.optBoolean("adult",false)
    }

    private fun details(data: JSONObject, kind: MediaKind): TmdbMeta {
        val images=imageConfig ?: get("configuration").getJSONObject("images").also { imageConfig=it }
        val imageBase=images.optString("secure_base_url","https://image.tmdb.org/t/p/")
        require(imageBase.startsWith("https://"))
        fun configuredSize(key: String, preferred: String): String {
            val sizes=images.optJSONArray(key)?.let { array -> (0 until array.length()).map { array.optString(it) } }.orEmpty()
            return if(preferred in sizes) preferred else sizes.filter { it.startsWith("w") }.maxByOrNull { it.drop(1).toIntOrNull() ?: 0 } ?: "original"
        }
        val original=data.text("original_language")
        val posters=data.optJSONObject("images")?.optJSONArray("posters").objects()
            .filter { it.optDouble("aspect_ratio",2.0) in .5.. .85 && it.optInt("width",0)>=300 && it.text("file_path")!=null }
            .sortedWith(compareByDescending<JSONObject> { when(it.text("iso_639_1")) { "en"->3; original->2; null->1; else->0 } }
                .thenByDescending { it.optInt("width") })
        val poster=posters.firstOrNull()?.text("file_path") ?: data.text("poster_path")
        val backdrop=data.text("backdrop_path")
        fun imageUrl(file: String?, size: String): String? = file?.takeIf { it.startsWith('/') && !it.contains("..") && !it.contains(":") }?.let { imageBase.trimEnd('/')+"/"+size+it }
        val cast=data.optJSONObject("credits")?.optJSONArray("cast").objects().take(12).mapNotNull { it.text("name") }.joinToString(", ").ifBlank { null }
        val director=data.optJSONObject("credits")?.optJSONArray("crew").objects().firstOrNull { it.text("job")=="Director" }?.text("name")
        return TmdbMeta(tmdbId=data.getLong("id").toString(),posterUrl=imageUrl(poster,configuredSize("poster_sizes","w500")),backdropUrl=imageUrl(backdrop,configuredSize("backdrop_sizes","w780")),
            overview=data.text("overview"),cast=cast,director=director,genre=data.optJSONArray("genres").objects().mapNotNull { it.text("name") }.joinToString(", ").ifBlank { null },
            rating=data.optDouble("vote_average",0.0).takeIf { it>0 },year=data.text(if(kind==MediaKind.MOVIE) "release_date" else "first_air_date")?.take(4)?.toIntOrNull(),
            portrait=poster!=null,mediaKind=kind,imdbId=(data.text("imdb_id") ?: data.optJSONObject("external_ids")?.text("imdb_id"))?.takeIf { it.matches(Regex("tt[0-9]+")) })
    }

    @Synchronized fun clearCache() { recent.clear(); imageConfig=null; lastFailure=null; blockedUntil=0 }

    private fun resetCredential() {
        val current=credential().trim()
        if(current!=lastCredential) { lastCredential=current; blockedUntil=0; recent.clear(); imageConfig=null }
    }
    private fun get(endpoint: String, params: Map<String,String> = emptyMap()): JSONObject {
        resetCredential()
        if(lastCredential.isEmpty()) { lastFailure="Enter a TMDB API key or read access token first."; error("Missing credential") }
        if(clock()<blockedUntil) { lastFailure=lastFailure ?: "TMDB is temporarily unavailable. Try again later."; error("Backoff") }
        val wait=nextRequestAt-clock()
        if(wait>0) Thread.sleep(wait.coerceAtMost(1000))
        nextRequestAt=clock()+minimumIntervalMillis
        val b=base.newBuilder()
        endpoint.split('/').forEach { b.addPathSegment(it) }
        params.forEach { (key,value)->b.addQueryParameter(key,value) }
        val token=lastCredential.removePrefix("Bearer ").trim()
        val request=if(token.matches(Regex("[a-fA-F0-9]{32}"))) Request.Builder().url(b.addQueryParameter("api_key",token).build())
            else Request.Builder().url(b.build()).header("Authorization","Bearer $token")
        try {
            http.newCall(request.header("Accept","application/json").build()).execute().use { response ->
                if(!response.isSuccessful) {
                    lastFailure=when(response.code) {
                        401,403->"TMDB did not accept this credential. Check the API key or read access token."
                        429->"TMDB requested a pause. Artwork matching will retry later."
                        404->"This TMDB title is unavailable."
                        else->"TMDB is unavailable (HTTP ${response.code}). Existing artwork is preserved."
                    }
                    if(response.code in listOf(401,403,429) || response.code>=500) blockedUntil=clock()+
                        (response.header("Retry-After")?.toLongOrNull()?.coerceIn(1,86400)?.times(1000) ?: if(response.code==429) 60_000L else 300_000L)
                    error("TMDB request failed")
                }
                val body=response.body ?: error("Empty TMDB response")
                if(body.contentLength()>4_000_000) error("Large TMDB response")
                val bytes=body.byteStream().use { input ->
                    val output=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192)
                    while(output.size()<=4_000_000) {
                        val read=input.read(buffer,0,minOf(buffer.size,4_000_001-output.size()))
                        if(read<0) break
                        output.write(buffer,0,read)
                    }; output.toByteArray()
                }
                if(bytes.size>4_000_000) error("Large TMDB response")
                return JSONObject(bytes.toString(Charsets.UTF_8))
            }
        } catch (error: java.io.IOException) {
            lastFailure="TMDB connection failed. Existing artwork is preserved."
            blockedUntil=clock()+30_000
            throw IllegalStateException("TMDB connection failed")
        }
    }
    private fun path(kind: MediaKind)=if(kind==MediaKind.MOVIE) "movie" else "tv"
    private fun JSONArray?.objects(): List<JSONObject> = if(this==null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.text(key: String): String? = if(isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it!="null" }
}
