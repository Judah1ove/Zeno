package app.opentv

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.opentv.core.*
import app.opentv.data.artwork.*
import app.opentv.data.remote.TmdbClient
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class)
class ArtworkMatchingTest {
    private val context get()=ApplicationProvider.getApplicationContext<Application>()
    private val settings get()=AppSettings.get(context)
    private var requests=mutableListOf<Request>()
    private var handler: (Request)->Pair<Int,String> = { 404 to "{}" }
    private val http=OkHttpClient.Builder().addInterceptor { chain ->
        val request=chain.request();requests+=request
        val (code,body)=handler(request)
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()
    private fun client(token:String="fixture-read-token")=TmdbClient(http,settings,"https://tmdb.invalid/3/".toHttpUrl(),{token},{true},0)
    private val movie="""{"id":12,"title":"Arrival","release_date":"2016-11-11","poster_path":"/original.jpg","original_language":"fr","images":{"posters":[{"file_path":"/french.jpg","iso_639_1":"fr","width":1000,"aspect_ratio":0.667},{"file_path":"/english.jpg","iso_639_1":"en","width":600,"aspect_ratio":0.667}]}}"""
    @Before fun setup() { context.getSharedPreferences("opentv_settings",0).edit().clear().commit();settings.setTmdbArtworkEnabled(true);settings.setTmdbAutomaticMatching(true) }
    private fun route() { handler={ request -> when(request.url.encodedPath) {
        "/3/search/movie" -> 200 to """{"results":[$movie]}"""
        "/3/movie/12" -> 200 to movie
        "/3/configuration" -> 200 to """{"images":{"secure_base_url":"https://image.tmdb.org/t/p/","poster_sizes":["w500","original"],"backdrop_sizes":["w780","original"]}}"""
        else -> 200 to """{"results":[]}"""
    } } }
    @Test fun `provider decoration cleans without destroying numeric titles`() {
        assertEquals("Arrival",ArtworkQuery("US | Arrival UHD (2016)").cleanTitle)
        assertEquals(2016,ArtworkQuery("US | Arrival UHD (2016)").releaseYear)
        assertEquals("The Office",ArtworkQuery("The Office S02E05 HD").cleanTitle)
        assertEquals(MediaKind.TV,ArtworkQuery("The Office S02E05 HD").mediaKind)
        assertEquals("1984",ArtworkQuery("1984").cleanTitle)
        assertEquals("Blade Runner 2049",ArtworkQuery("Blade Runner 2049").cleanTitle)
        assertNull(ArtworkQuery("Blade Runner 2049").releaseYear)
    }
    @Test fun `exact movie year selects English portrait and read token is not in URL`() {
        route();val meta=client().lookup(ArtworkQuery("US | Arrival HD",2016,MediaKind.MOVIE))!!
        assertEquals("https://image.tmdb.org/t/p/w500/english.jpg",meta.posterUrl)
        assertEquals(MediaKind.MOVIE,meta.mediaKind)
        assertTrue(requests.none { it.url.toString().contains("fixture-read-token") })
        assertEquals("Bearer fixture-read-token",requests.first().header("Authorization"))
    }
    @Test fun `incorrect year and duplicate title refuse uncertain results`() {
        route();assertNull(client().lookup(ArtworkQuery("Arrival",2001,MediaKind.MOVIE)))
        handler={200 to """{"results":[$movie,${movie.replace("\"id\":12","\"id\":13")}]}"""}
        assertNull(client().lookup(ArtworkQuery("Arrival",2016,MediaKind.MOVIE)))
    }
    @Test fun `TV series type and season validate supplied identity`() {
        val show="""{"id":22,"name":"The Office","first_air_date":"2005-03-24","number_of_seasons":9,"backdrop_path":"/office.jpg"}"""
        route();val fallback=handler;handler={r->if(r.url.encodedPath=="/3/tv/22") 200 to show else fallback(r)}
        val meta=client().lookup(ArtworkQuery("The Office",2005,MediaKind.TV,"22",2,5))!!
        assertNull(meta.posterUrl);assertTrue(meta.backdropUrl!!.endsWith("/office.jpg"))
        assertNull(client().lookup(ArtworkQuery("The Office",2005,MediaKind.TV,"22",20,1)))
    }
    @Test fun `unavailable supplied ID falls back to exact search and misses are cached`() {
        route();val fallback=handler;handler={r->if(r.url.encodedPath=="/3/movie/999") 404 to "{}" else fallback(r)}
        val c=client();assertNotNull(c.lookup(ArtworkQuery("Arrival",2016,MediaKind.MOVIE,"999")))
        val q=ArtworkQuery("Unrelated live bulletin",kind=MediaKind.TV)
        assertNull(c.lookup(q));val n=requests.size;assertNull(c.lookup(q));assertEquals(n,requests.size)
    }
    @Test fun `authentication and network errors are safe and back off`() {
        handler={401 to "{}"};val c=client("secret-read-token")
        assertNull(c.lookup(ArtworkQuery("Arrival",2016,MediaKind.MOVIE)))
        assertTrue(c.lastFailure!!.contains("credential"));assertFalse(c.lastFailure!!.contains("secret"))
        val n=requests.size;c.lookup(ArtworkQuery("Another",kind=MediaKind.TV));assertEquals(n,requests.size)
        handler={throw SocketTimeoutException("private request URL")}
        val offline=client();assertNull(offline.lookup(ArtworkQuery("Arrival",2016,MediaKind.MOVIE)))
        assertEquals("TMDB connection failed. Existing artwork is preserved.",offline.lastFailure)
    }
    @Test fun `persistent matches survive repository recreation and automatic off uses cache`()= runBlocking {
        route();val first=ArtworkRepository(context,settings,client());first.clear()
        val q=ArtworkQuery("Arrival",2016,MediaKind.MOVIE)
        assertNotNull(first.resolve(q));val n=requests.size;first.imageLoader.shutdown()
        val second=ArtworkRepository(context,settings,client());settings.setTmdbAutomaticMatching(false)
        assertNotNull(second.resolve(q));assertEquals(n,requests.size)
        assertNull(second.resolve(ArtworkQuery("Never searched",kind=MediaKind.MOVIE)))
        second.clear();second.imageLoader.shutdown()
    }
    @Test fun `landscape metadata shares persistent cache with portrait and old records upgrade safely`()=runBlocking {
        route()
        val previousHandler=handler
        handler={ request ->
            val response=previousHandler(request)
            response.first to response.second.replace("\"poster_path\":", "\"backdrop_path\":\"/landscape.jpg\",\"poster_path\":")
        }
        val q=ArtworkQuery("Arrival",2016,MediaKind.MOVIE)
        val first=ArtworkRepository(context,settings,client());first.clear()
        val portrait=first.resolve(q)!!
        assertTrue(portrait.portrait);assertTrue(portrait.landscapeUrl!!.endsWith("/landscape.jpg"))
        val calls=requests.size
        val restored=ArtworkRepository(context,settings,client())
        assertEquals(portrait,restored.resolve(q,landscape=true));assertEquals(calls,requests.size)
        first.imageLoader.shutdown();restored.imageLoader.shutdown()
        // Simulate the Phase 1 on-disk record: no landscape fields.
        val file=java.io.File(context.filesDir,"tmdb-artwork-matches.json")
        val records=org.json.JSONObject(file.readText())
        records.getJSONObject(q.key).apply {remove("landscape");remove("landscapeChecked")}
        file.writeText(records.toString())
        handler={throw SocketTimeoutException("fixture outage")}
        val offline=ArtworkRepository(context,settings,client())
        val retained=offline.resolve(q,landscape=true)!!
        assertEquals(portrait.url,retained.url);assertNull(retained.landscapeUrl)
        assertEquals(portrait.url,offline.resolve(q)!!.url)
        offline.clear();offline.imageLoader.shutdown()
    }
    @Test fun `rate limit pauses subsequent requests and disabled artwork makes no requests`() {
        handler={429 to "{}"};val c=client();assertNull(c.lookup(ArtworkQuery("Arrival",2016,MediaKind.MOVIE)))
        assertTrue(c.lastFailure!!.contains("pause"));val n=requests.size
        c.lookup(ArtworkQuery("Different",kind=MediaKind.TV));assertEquals(n,requests.size)
        val disabled=TmdbClient(http,settings,"https://tmdb.invalid/3/".toHttpUrl(),{"fixture"},{false},0)
        assertNull(disabled.lookup(ArtworkQuery("Arrival")));assertEquals(n,requests.size)
    }
    @Test fun `news sports and weather stay on provider artwork without title searches`() {
        route();val p=app.opentv.data.model.Programme(feedId=1,epgChannelId="fixture",startUtcMillis=1,endUtcMillis=2,title="Arrival",category="News")
        assertFalse(p.artworkQuery().allowSearch);assertNull(client().lookup(p.artworkQuery()));assertTrue(requests.isEmpty())
    }
    @Test fun `temporary metadata failure expires and never becomes a week long unmatched result`()=runBlocking {
        var now=1_000_000L
        val c=TmdbClient(http,settings,"https://tmdb.invalid/3/".toHttpUrl(),{"fixture"},{true},0,clock={now})
        val repository=ArtworkRepository(context,settings,c,clock={now});repository.clear()
        handler={throw SocketTimeoutException("fixture outage")}
        val q=ArtworkQuery("Arrival",2016,MediaKind.MOVIE)
        assertNull(repository.resolve(q))
        now+=61_000L;route()
        assertNotNull(repository.resolve(q));repository.clear();repository.imageLoader.shutdown()
    }
    @Test fun `credential store encrypts persists clears and refuses insecure fallback`() {
        val cipher=object:SecretCipher {
            override fun encrypt(value:String)=java.util.Base64.getEncoder().encodeToString(value.reversed().toByteArray())
            override fun decrypt(value:String)=String(java.util.Base64.getDecoder().decode(value)).reversed()
        }
        val store=CredentialStore(context,cipher);assertTrue(store.save("private-fixture"))
        assertEquals("private-fixture",CredentialStore(context,cipher).read())
        assertFalse(context.getSharedPreferences("zeno_credentials",0).getString("tmdb","")!!.contains("private-fixture"))
        val broken=CredentialStore(context,object:SecretCipher {
            override fun encrypt(value:String):String=error("unavailable")
            override fun decrypt(value:String):String=error("unavailable")
        })
        assertFalse(broken.save("new-secret"));assertEquals("private-fixture",store.read())
        assertTrue(store.save(""));assertEquals("",store.read())
    }
}
