/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.data.repo

import android.util.Log
import app.opentv.data.db.ChannelDao
import app.opentv.data.db.EpgChannelAliasDao
import app.opentv.data.db.EpgFeedDao
import app.opentv.data.db.ProgrammeDao
import app.opentv.data.db.SourceDao
import app.opentv.data.model.EpgChannelAlias
import app.opentv.data.model.EpgFeed
import app.opentv.data.model.Programme
import app.opentv.data.model.Source
import app.opentv.data.model.SourceKind
import app.opentv.data.parser.ChannelNameNormalizer
import app.opentv.data.parser.XmltvParser
import app.opentv.data.parser.M3uParser
import app.opentv.data.parser.PlaylistGuideUrls
import app.opentv.data.remote.XtreamApi
import java.io.BufferedInputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Owns the electronic programme guide, end to end: feeds in, matched channels out.
 *
 * ## The feed model
 *
 * Guide data can come from three places at once — the provider's own XMLTV (usually thin or
 * empty), the curated free sources shipped with the app, and URLs the user adds. Each is an
 * [EpgFeed] row; every enabled feed is downloaded and merged into one guide. After a sync,
 * [EpgMatcher] joins provider channels to guide channels by normalised name, which is what
 * makes a free national guide light up channels named `UK| BBC ONE FHD`.
 *
 * ## The failure this class exists to prevent
 *
 * The standard way to refresh an EPG is: delete everything, download the new XMLTV, insert
 * it. It is simple and it is why so many IPTV players lose their guide — one stalled
 * download and the user is left with nothing, plus advice to reinstall.
 *
 * OpenTV never deletes before it has the replacement:
 *
 * - Programmes are **upserted in batches** as they stream out of the parser. The unique index
 *   on `(feedId, epgChannelId, startUtcMillis)` makes a re-run idempotent, so a sync that
 *   dies at 60% leaves 60% of a fresher guide behind — strictly better than before.
 * - Old programmes are pruned **by age**, only after at least one feed succeeds.
 * - A failed feed leaves that feed's previous data intact and records the reason on the
 *   feed row, where the settings screen shows it — no silent failure.
 */
class EpgRepository(
    private val programmeDao: ProgrammeDao,
    private val feedDao: EpgFeedDao,
    private val aliasDao: EpgChannelAliasDao,
    private val channelDao: ChannelDao,
    private val sourceDao: SourceDao,
    private val api: XtreamApi,
    private val http: OkHttpClient,
) {
    private val syncMutex = Mutex()
    private val feedEditMutex = Mutex()
    private val responseMetadata=hashMapOf<Long,Triple<String?,String?,String>>()
    private class NotModified:java.io.IOException()
    private suspend fun catalogueFingerprint():String {
        val hash=java.security.MessageDigest.getInstance("SHA-256")
        channelDao.allForMatching().sortedBy {it.id}.forEach {c->
            hash.update("${c.id}|${c.name}|${c.displayName}|${c.epgChannelId}|${c.epgOverrideId}|${c.number}\n".toByteArray())
        }
        return hash.digest().joinToString(""){"%02x".format(it)}
    }

    suspend fun setPriority(id:Long,priority:Int)=feedDao.setPriority(id,priority.coerceIn(0,1000))
    private fun feedRegion(feed:EpgFeed):Int = when {
        feed.name.startsWith("USA",true) -> when {feed.name.contains("local",true)->1;feed.name.contains("sports",true)->2;feed.name.contains("specialty",true)->3;else->0}
        feed.name.startsWith("Canada",true)->4
        feed.name.startsWith("UK",true)->5
        feed.providerSourceId!=null->6
        else->7
    }
    private fun sortedFeeds(feeds:List<EpgFeed>)=feeds.sortedWith(compareBy<EpgFeed>{feedRegion(it)}.thenBy{it.priority}.thenBy{it.id})

    data class SyncSummary(
        val feedsSucceeded: Int,
        val feedsFailed: Int,
        val programmesWritten: Int,
        val channelsMatched: Int,
        val channelsTotal: Int,
        val fallbackMatched: Int = 0,
        val feedsEnabled: Int = 0,
    )

    // ---- Reads -----------------------------------------------------------------------------

    fun observeFeeds(): Flow<List<EpgFeed>> = feedDao.observeAll().map {sortedFeeds(it)}

    fun observeWindow(fromUtcMillis: Long, toUtcMillis: Long): Flow<List<Programme>> =
        combine(programmeDao.observeWindow(fromUtcMillis,toUtcMillis),feedDao.observeAll()) {programmes,feeds->mergeEpgSchedules(programmes,feeds)}.flowOn(Dispatchers.Default)

    fun observeGuideWindow(fromUtcMillis: Long, toUtcMillis: Long): Flow<List<Programme>> =
        combine(programmeDao.observeGuideWindow(fromUtcMillis,toUtcMillis),feedDao.observeAll()) { programmes,feeds -> programmes to feeds }
            .conflate()
            .transform { (programmes,feeds) ->
                emit(mergeEpgSchedules(programmes,feeds))
                // First cached result is immediate. Batch writes coalesce while the UI consumes it.
                kotlinx.coroutines.delay(500)
            }
            .retryWhen { error, attempt ->
                if(error is CancellationException) throw error
                if(attempt<2) { kotlinx.coroutines.delay(1000);true } else false
            }
            .catch { error ->
                Log.e("ZenoGuide", "Guide cache read failed: ${error.javaClass.simpleName}")
                app.opentv.core.StatusBus.set("Unable to read guide data. Reopen TV Guide to retry.")
            }
            .flowOn(Dispatchers.Default)

    fun observeNow(nowUtcMillis: Long): Flow<List<Programme>> =
        combine(programmeDao.observeNow(nowUtcMillis),feedDao.observeAll()) {programmes,feeds->mergeEpgSchedules(programmes,feeds)}.flowOn(Dispatchers.Default)

    suspend fun upcoming(epgChannelId: String, nowUtcMillis: Long, limit: Int = 12): List<Programme> {
        val feeds=feedDao.enabled()
        val candidates=programmeDao.scheduleCandidates(epgChannelId,nowUtcMillis,(limit.coerceIn(1,500)*feeds.size.coerceAtLeast(1)).coerceAtMost(10000))
        return withContext(Dispatchers.Default){mergeEpgSchedules(candidates,feeds).sortedBy {it.startUtcMillis}.take(limit.coerceAtLeast(0))}
    }

    // ---- Feed management -------------------------------------------------------------------

    suspend fun addCustomFeed(name: String, url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        feedDao.byUrl(trimmed)?.let { return it.enabled }
        val id = insertLimited(
            EpgFeed(name = name.trim().ifBlank { trimmed }, url = trimmed, enabled = true),
        )
        return feedDao.byId(id)?.enabled == true
    }

    suspend fun setFeedEnabled(id: Long, enabled: Boolean): Boolean = feedEditMutex.withLock {
        if(enabled) return@withLock feedDao.enableWithinLimit(id)>0
        feedDao.setEnabled(id,false)
        true
    }

    private suspend fun insertLimited(feed: EpgFeed): Long {
        val id=feedDao.insert(feed.copy(enabled=false))
        if(id>0 && feed.enabled) setFeedEnabled(id,true)
        return id
    }

    suspend fun removeFeed(feed: EpgFeed) = feedEditMutex.withLock {
        // A removed feed takes its guide data with it — orphaned programmes would otherwise
        // keep matching channels forever with content that never refreshes.
        programmeDao.deleteForFeed(feed.id)
        aliasDao.deleteForFeed(feed.id)
        feedDao.delete(feed.id)
    }

    /**
     * Makes sure the standing feed rows exist: one per provider source, plus the curated
     * built-in list. Insert-if-absent, so user toggles survive every call.
     */
    suspend fun ensureFeeds() {
        // Upgrade old installations without deleting sources, aliases or cached listings.
        feedDao.enforceEnabledLimit()
        // Preserve row IDs, enabled choices, cached programmes and sync history while
        // migrating only publisher-confirmed retired built-in endpoints.
        for (feed in feedDao.all().filter { it.builtIn }) {
            RETIRED_FEED_URLS[feed.url]?.let { replacement -> feedDao.update(feed.copy(url = replacement)) }
        }
        for (source in sourceDao.enabled()) {
            // A plain playlist/portal has no implicit /xmltv.php endpoint. Its declared
            // XMLTV URL (when present) is used by the same streaming download path.
            if (source.kind == SourceKind.STALKER && source.epgUrl.isNullOrBlank()) continue
            if (feedDao.forProvider(source.id) == null) {
                insertLimited(
                    EpgFeed(
                        name = "${source.name} (provider guide)",
                        providerSourceId = source.id,
                        enabled = true,
                        lastResult = if (source.kind == SourceKind.M3U && source.epgUrl.isNullOrBlank())
                            "No XMLTV URL saved. Smart EPG Sync will check the playlist header." else "",
                    ),
                )
            }
            // Multiple declared guides are separate feeds: one bad URL cannot hide a good one.
            val primary = feedDao.forProvider(source.id)
            PlaylistGuideUrls.absolute(source.epgUrl.orEmpty()).drop(1).forEachIndexed { index, url ->
                if (feedDao.byUrl(url) == null) insertLimited(EpgFeed(
                    name = "${source.name} (Playlist Guide ${index + 2})", url = url,
                    providerSourceId = source.id, enabled = primary?.enabled ?: true))
            }
        }
        val usEnabled = feedDao.all().any { it.name == "USA — epgshare01" && it.enabled }
        for ((name, url) in BUILT_IN_FEEDS) {
            if (feedDao.byUrl(url) == null) {
                // Off by default: shipping a switched-on 20 MB download for a country the
                // user may not live in would be rude. The EPG settings screen makes
                // enabling one a single click.
                insertLimited(EpgFeed(name = name, url = url, builtIn = true,
                    enabled = usEnabled && name in setOf("USA — local stations", "USA — sports")))
            }
        }
    }

    // ---- Sync ------------------------------------------------------------------------------

    /** Downloads every enabled feed, merges, prunes, and re-runs the matcher. */
    suspend fun syncAll(nowUtcMillis: Long, force: Boolean = false, onProgress: (String) -> Unit = {}, onlyFeedId: Long? = null): SyncSummary =
        syncMutex.withLock { withContext(Dispatchers.IO) {
            ensureFeeds()
            maybeAutoEnableRegionalFeed()
            val discoveryFailures = discoverMissingPlaylistGuides(onlyFeedId)
            ensureFeeds()

            var succeeded = 0
            var failed = 0
            var written = 0

            val enabled = feedDao.enabled().filter { onlyFeedId == null || it.id == onlyFeedId }
                .sortedBy { if (it.providerSourceId != null) 0 else 1 }
            for ((index, feed) in enabled.withIndex()) {
                onProgress("Downloading guide ${index + 1} of ${enabled.size}: ${feed.name}")
                if (!force && nowUtcMillis - feed.lastSyncMillis < REFRESH_INTERVAL_MILLIS) {
                    succeeded++
                    continue
                }
                val expectedUrl=feedUrl(feed)
                val result=discoveryFailures[feed.id]?.let { FeedResult.Failed(it) } ?: syncFeed(feed, nowUtcMillis, expectedUrl)
                feedEditMutex.withLock {
                if(feedCurrent(feed,expectedUrl)) when (result) {
                    is FeedResult.Success -> {
                        succeeded++
                        written += result.programmes
                        feedDao.markSynced(
                            feed.id,
                            nowUtcMillis,
                            if(result.cached) "Not modified — cached listings kept." else "${result.programmes} relevant programmes, ${result.channels} guide channels",
                        )
                        responseMetadata.remove(feed.id)?.let {feedDao.setCacheHeaders(feed.id,it.first,it.second,it.third)}
                        /* cached metadata is committed only after successful parsing */
                        // Keep cached rows on failed or interrupted refresh.
                    }
                    is FeedResult.Failed -> {
                        responseMetadata.remove(feed.id)
                        failed++
                        // The stamp is NOT advanced on failure, so the next sync retries
                        // rather than waiting out the interval on a feed that never landed.
                        feedDao.markSynced(feed.id, feed.lastSyncMillis, result.reason)
                        Log.w(TAG, "Feed '${feed.name}' failed: ${result.reason}")
                    }
                } else { responseMetadata.remove(feed.id); failed++ }
                }
            }

            if (succeeded > 0) {
                programmeDao.deleteEndedBefore(nowUtcMillis - RETENTION_PAST_MILLIS)
            }

            onProgress("Matching channel IDs, names and aliases…")
            val report = matchChannels(nowUtcMillis)
            SyncSummary(succeeded, failed, written, report.matched, report.total, report.fallback, enabled.size)
        } }

    private sealed interface FeedResult {
        data class Success(val programmes: Int, val channels: Int, val cached:Boolean=false) : FeedResult
        data class Failed(val reason: String) : FeedResult
    }

    private suspend fun feedCurrent(feed: EpgFeed, expectedUrl: String?): Boolean {
        val current=feedDao.byId(feed.id) ?: return false
        return current.enabled && feedUrl(current)==expectedUrl
    }

    private suspend fun writeFeedBatch(feed: EpgFeed, expectedUrl: String?, batch: List<Programme>) = feedEditMutex.withLock {
        check(feedCurrent(feed,expectedUrl)) { "Source changed during update; saved listings retained. Retry when the current update finishes." }
        programmeDao.upsertAll(batch)
    }

    private suspend fun syncFeed(feed: EpgFeed, nowUtcMillis: Long, expectedUrl: String?): FeedResult {
        val batch = ArrayList<Programme>(BATCH_SIZE)
        val aliases = ArrayList<EpgChannelAlias>(256)
        var written = 0
        var usable = 0

        try {
            openFeedStream(feed).use { stream ->
                val stats = XmltvParser.parse(
                    input = stream,
                    feedId = feed.id,
                    onChannelAlias = { id, displayName ->
                        aliases += EpgChannelAlias(
                            feedId = feed.id,
                            epgId = id,
                            displayName = displayName ?: id,
                            normalizedKey = ChannelNameNormalizer.normalize(displayName ?: id).groupKey,
                        )
                    },
                    onProgramme = { programme ->
                        if (programme.endUtcMillis > nowUtcMillis) usable++
                        // Skip anything that finished before the retention cut-off; no point
                        // writing rows we are about to prune.
                        // Retain the publisher's complete future schedule, including stations
                        // that may be assigned manually later. Streaming batches bound import
                        // memory; observeGuideWindow bounds the UI independently of disk storage.
                        if (programme.endUtcMillis >= nowUtcMillis - RETENTION_PAST_MILLIS) {
                            batch += programme
                            if (batch.size >= BATCH_SIZE) {
                                writeFeedBatch(feed,expectedUrl,batch)
                                written += batch.size
                                batch.clear()
                            }
                        }
                    },
                )
                if (batch.isNotEmpty()) {
                    writeFeedBatch(feed,expectedUrl,batch)
                    written += batch.size
                }
                if (aliases.isNotEmpty()) {
                    aliases.chunked(BATCH_SIZE).forEach { values -> feedEditMutex.withLock {
                        check(feedCurrent(feed,expectedUrl)) { "Source changed during update; cached listings retained." }
                        aliasDao.upsertAll(values)
                    } }
                }

                if (written == 0 && stats.programmeCount == 0) {
                    return FeedResult.Failed("Downloaded, but contained no XMLTV programmes. Check the guide URL; a login page is not a guide.")
                }
                if (usable == 0) return FeedResult.Failed("Downloaded guide has no current or upcoming listings. Saved listings were kept; check this source's update time.")
                return FeedResult.Success(written, stats.channelCount)
            }
        } catch (_:NotModified) {
            return FeedResult.Success(0,0,true)
        } catch (e: CancellationException) {
            responseMetadata.remove(feed.id)
            throw e
        } catch (e: Exception) {
            responseMetadata.remove(feed.id)
            // Deliberately no cleanup. Whatever was written is newer than what was there,
            // and what was there is still there.
            val reason = when (e) {
                is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "Guide download timed out. Retry, or check this source's URL."
                is java.net.UnknownHostException -> "Guide server could not be reached. Check the network and source URL."
                is IllegalArgumentException -> "The guide URL is invalid. Use URL to enter a valid HTTP or HTTPS XMLTV address."
                else -> e.message?.take(180) ?: "Guide download or XML parsing failed. Check the source URL and retry."
            }
            return FeedResult.Failed(reason)
        }
    }

    /**
     * Opens a feed as a decompressed XML stream.
     *
     * Several of the free guide sources publish `.gz` files (a national guide compresses
     * roughly 10:1), and providers occasionally gzip xmltv.php without saying so. Sniffing
     * the first two bytes for the gzip magic number handles both, regardless of what the
     * URL or the headers claim.
     */
    private suspend fun openFeedStream(feed: EpgFeed): InputStream {
        val raw: InputStream = when {
            feed.url != null -> {
                val builder = Request.Builder().url(feed.url)
                val catalogue=catalogueFingerprint()
                if(feed.cacheCatalogue==catalogue && feed.lastSyncMillis>0 && programmeDao.countUpcomingForFeed(feed.id,System.currentTimeMillis())>0) {
                    feed.etag?.let {builder.header("If-None-Match",it)}
                    feed.lastModified?.let {builder.header("If-Modified-Since",it)}
                }
                if (feed.providerSourceId != null) {
                    val source = sourceDao.byId(feed.providerSourceId)
                        ?: throw IllegalStateException("Provider for this guide no longer exists.")
                    builder.header("User-Agent", source.userAgent)
                }
                val response = http.newCall(builder.build()).execute()
                if(response.code==200) responseMetadata[feed.id]=Triple(response.header("ETag"),response.header("Last-Modified"),catalogue)
                if(response.code==304) {response.close();throw NotModified()}
                if (!response.isSuccessful) {
                    response.close()
                    val detail = when (response.code) {
                        401 -> "Authorization failed (HTTP 401). Check the provider's guide URL and access."
                        403 -> "Guide access denied (HTTP 403). Check permission with the guide provider."
                        404 -> "Guide URL was not found (HTTP 404). Correct or replace it using URL."
                        else -> "Guide download failed (HTTP ${response.code})."
                    }
                    throw IllegalStateException(detail)
                }
                response.body?.byteStream() ?: throw IllegalStateException("The server returned an empty guide.")
            }
            feed.providerSourceId != null -> {
                val source: Source = sourceDao.byId(feed.providerSourceId)
                    ?: throw IllegalStateException("Provider for this guide no longer exists.")
                if (source.kind != SourceKind.XTREAM && source.epgUrl.isNullOrBlank()) {
                    throw IllegalStateException("This source has no XMLTV URL. Add its guide URL below, or enable a regional guide.")
                }
                api.openEpgStream(source)
            }
            else -> throw IllegalStateException("Feed has no URL and no provider.")
        }

        val buffered = BufferedInputStream(raw, 8 * 1024)
        buffered.mark(2)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        return if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(buffered) else buffered
    }

    // ---- Matching --------------------------------------------------------------------------

    /**
     * Joins every channel to the merged guide by normalised name.
     * Returns (channels with a working guide id, total channels).
     */
    data class MatchReport(val matched: Int, val total: Int, val fallback: Int)
    suspend fun runMatcher(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        matchChannels(System.currentTimeMillis()).let { it.matched to it.total }
    }
    suspend fun coverage(nowMillis: Long): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val populated = programmeDao.channelIdsWithUpcoming(nowMillis).toHashSet()
        val channels = channelDao.allForMatching()
        channels.count { it.epgCandidates.any(populated::contains) } to channels.size
    }
    private suspend fun matchChannels(nowMillis: Long): MatchReport {
        val enabledIds = feedDao.enabled().map { it.id }.toSet()
        val aliases = aliasDao.all().filter { it.feedId in enabledIds }
        val populated = programmeDao.channelIdsWithUpcoming(nowMillis).toHashSet()
        val index = EpgAutoMatcher.buildIndex(aliases.filter { it.epgId in populated }.map { it.epgId to it.displayName }
            + populated.map { it to it })
        val providerIndexes = feedDao.enabled().filter { it.providerSourceId != null }.groupBy { it.providerSourceId!! }
            .mapValues { (_, feeds) ->
                val ids = feeds.map { it.id }.toSet()
                EpgAutoMatcher.buildIndex(aliases.filter { it.feedId in ids && it.epgId in populated }.map { it.epgId to it.displayName })
            }
        val channels = channelDao.allForMatching()
        var matched = 0
        var fallback = 0
        for (channel in channels) {
            val input = EpgAutoMatcher.Input(channel.name, channel.displayName, channel.groupKey, channel.epgChannelId, channel.number)
            val match = when {
                !channel.epgOverrideId.isNullOrBlank() -> null
                channel.epgChannelId in populated -> index.match(input)
                else -> providerIndexes[channel.sourceId]?.match(input) ?: index.match(input)
            }
            val newMatch = match?.epgId
            if (newMatch != channel.matchedEpgId) {
                channelDao.setMatchedEpgId(channel.id, newMatch)
            }
            // Never count the old automatic ID after it has just been replaced or cleared.
            val explicit = if (!channel.epgOverrideId.isNullOrBlank()) channel.epgOverrideId in populated else channel.epgChannelId in populated
            if (explicit || newMatch != null) matched++
            if (!explicit && match?.tier == EpgAutoMatcher.Tier.FALLBACK) fallback++
        }

        Log.i(
            TAG,
            "Matcher: $matched of ${channels.size} channels have a working guide " +
                "(${aliases.size} guide aliases, ${populated.size} populated guide channels)",
        )
        return MatchReport(matched, channels.size, fallback)
    }

    suspend fun setManualOverride(channelId: Long, epgId: String?) =
        channelDao.setEpgOverride(channelId, epgId)

    suspend fun matchingChannels(query: String): List<app.opentv.data.model.Channel> = withContext(Dispatchers.IO) {
        channelDao.allForMatching().filter { query.isBlank() || it.name.contains(query, true) || it.displayName.contains(query, true) }.take(100)
    }
    suspend fun matchingGuides(query: String): List<EpgChannelAlias> = withContext(Dispatchers.IO) {
        val enabled = feedDao.enabled().map { it.id }.toSet()
        val populated = programmeDao.channelIdsWithUpcoming(System.currentTimeMillis()).toSet()
        aliasDao.all().filter { it.feedId in enabled && it.epgId in populated &&
            (query.isBlank() || it.displayName.contains(query, true) || it.epgId.contains(query, true)) }.distinctBy { it.epgId }.take(100)
    }
    suspend fun replaceFeedUrl(original: EpgFeed, url: String) = withContext(Dispatchers.IO) { feedEditMutex.withLock {
        val feed=feedDao.byId(original.id) ?: return@withLock
        if (feed.providerSourceId != null && feed.url == null) {
            val source = sourceDao.byId(feed.providerSourceId) ?: return@withLock
            sourceDao.update(source.copy(epgUrl = url.trim()))
            feedDao.markSynced(feed.id, feed.lastSyncMillis, "Guide URL changed. Retry this source or run Smart EPG Sync.")
        } else feedDao.update(feed.copy(url = url.trim(),cacheCatalogue=null,etag=null,lastModified=null,lastSyncMillis=0, lastResult = "Guide URL changed. Run Smart EPG Sync."))
    } }

    suspend fun feedUrl(feed: EpgFeed): String? = withContext(Dispatchers.IO) {
        feed.url ?: feed.providerSourceId?.let { sourceDao.byId(it)?.epgUrl }
    }

    suspend fun removeProviderFeeds(sourceId: Long) {
        feedDao.all().filter { it.providerSourceId == sourceId }.forEach { removeFeed(it) }
    }

    /** Read bounded metadata only. A playlist without a declaration never gets a guessed URL. */
    private suspend fun discoverMissingPlaylistGuides(onlyFeedId: Long?): Map<Long, String> {
        val failures = hashMapOf<Long, String>()
        for (feed in feedDao.enabled().filter { it.providerSourceId != null && it.url == null && (onlyFeedId == null || it.id == onlyFeedId) }) {
            val source = sourceDao.byId(feed.providerSourceId!!) ?: continue
            if (source.kind != SourceKind.M3U) continue
            val configured = source.epgUrl.orEmpty()
            if (configured.isNotBlank() && PlaylistGuideUrls.split(configured).all { PlaylistGuideUrls.absolute(it).isNotEmpty() }) continue
            try {
                val request = Request.Builder().url(source.url).header("User-Agent", source.userAgent).build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("Playlist guide discovery failed (HTTP ${response.code}). Other guides can still update.")
                    val body = response.body?.source() ?: throw IllegalStateException("The playlist returned no guide metadata.")
                    body.request(65_536)
                    val prefix = body.readUtf8(minOf(65_536L, body.buffer.size))
                    val header = prefix.lineSequence().map { it.trim().removePrefix("\uFEFF").trim() }
                        .take(32).takeWhile { !it.startsWith("#EXTINF", true) }
                        .firstOrNull { it.startsWith("#EXTM3U", true) }
                    val declaration = header?.let { M3uParser.parse(it + "\n", source.id).declaredEpgUrl }
                    val urls = declaration?.let { PlaylistGuideUrls.resolve(it, response.request.url.toString()) }.orEmpty()
                    if (urls.isEmpty()) throw IllegalStateException("This playlist declares no usable XMLTV URL. Add the provider's guide URL or enable a regional guide.")
                    if (configured.isNotBlank() && configured.trim() != declaration?.trim())
                        throw IllegalStateException("The saved XMLTV URL is invalid and differs from the playlist declaration. Your setting was kept; replace it using URL.")
                    sourceDao.adoptDeclaredEpgUrl(source.id, urls.joinToString(","), source.epgUrl)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures[feed.id] = when (e) {
                    is IllegalStateException -> e.message.orEmpty().take(180)
                    is java.net.SocketTimeoutException, is java.io.InterruptedIOException -> "Playlist guide discovery timed out. Other guide sources can still update."
                    else -> "Playlist guide metadata could not be read. Refresh the playlist or enter its XMLTV URL."
                }
            }
        }
        return failures
    }

    /**
     * Turns on the free guide for the user's region, once, on a pristine install.
     *
     * The reasoning: a provider guide is usually empty, and "go and find Guide settings"
     * is a hurdle most people meet as a blank guide and give up on. The app already knows
     * the region — the normaliser reads it off the `UK|` prefixes the provider itself
     * ships — so when a clear majority of channels agree, enable that region's built-in.
     *
     * Guard rails: only when every built-in is untouched (never enabled, never synced)
     * and no custom feed exists. Switch it off and it stays off — a choice the user has
     * made is never overridden.
     */
    private suspend fun maybeAutoEnableRegionalFeed() {
        val all = feedDao.all()
        val builtIns = all.filter { it.builtIn }
        if (builtIns.isEmpty()) return
        val pristine = builtIns.all { !it.enabled && it.lastSyncMillis == 0L } &&
            all.none { !it.builtIn && it.providerSourceId == null }
        if (!pristine) return

        val regionCounts = HashMap<String, Int>()
        for (channel in channelDao.allForMatching()) {
            val region = ChannelNameNormalizer.normalize(channel.name).region ?: continue
            regionCounts.merge(region, 1, Int::plus)
        }
        val top = regionCounts.maxByOrNull { it.value } ?: return
        if (top.value < MIN_CHANNELS_FOR_AUTO_REGION) return

        val feedName = REGION_TO_FEED[top.key] ?: return
        val feed = builtIns.firstOrNull { it.name == feedName } ?: return
        setFeedEnabled(feed.id, true)
        if (top.key in setOf("US", "USA")) {
            builtIns.filter { it.name in setOf("USA — local stations", "USA — sports") }.forEach { setFeedEnabled(it.id, true) }
        }
        Log.i(TAG, "Auto-enabled '${feed.name}' — ${top.value} channels tagged ${top.key}")
    }

    companion object {
        private const val TAG = "EpgRepository"

        /** Writes per transaction. Large enough to be fast, small enough not to hold WAL open. */
        const val BATCH_SIZE = 500

        /** Keep finished programmes for a day so "what was on" still works. */
        val RETENTION_PAST_MILLIS: Long = TimeUnit.DAYS.toMillis(1)

        /** Feeds publish rolling windows; refreshing more often than this is rude. */
        val REFRESH_INTERVAL_MILLIS: Long = TimeUnit.HOURS.toMillis(24)

        /**
         * The curated built-in list. Criteria for being here: free, no key or signup,
         * openly licensed or explicitly public, and reachable as plain XMLTV(.gz).
         * All ship disabled; the user turns on the one for where they live.
         *
         * The UK Freeview entry is GPL-3.0 (same licence as OpenTV), regenerated every
         * 12 h, ~270 channels with logos — verified working before it earned this slot.
         */
        /** A region needs at least this many prefixed channels before we act on it. */
        const val MIN_CHANNELS_FOR_AUTO_REGION = 5

        /** Region tag (as providers write it) → built-in feed name to auto-enable. */
        val REGION_TO_FEED: Map<String, String> = mapOf(
            "UK" to "UK — Freeview (free-to-air)",
            "GB" to "UK — Freeview (free-to-air)",
            "US" to "USA — epgshare01",
            "USA" to "USA — epgshare01",
            "CA" to "Canada — epgshare01",
            "AU" to "Australia — epgshare01",
            "AUS" to "Australia — epgshare01",
        )

        val BUILT_IN_FEEDS: List<Pair<String, String>> = listOf(
            "UK — Freeview (free-to-air)" to
                "https://raw.githubusercontent.com/dp247/Freeview-EPG/master/epg.xml",
            "UK — epgshare01 (Sky lineup)" to
                "https://epgshare01.online/epgshare01/epg_ripper_UK1.xml.gz",
            "USA — epgshare01" to
                "https://epgshare01.online/epgshare01/epg_ripper_US2.xml.gz",
            "USA — local stations" to
                "https://epgshare01.online/epgshare01/epg_ripper_US_LOCALS1.xml.gz",
            "USA — sports" to
                "https://epgshare01.online/epgshare01/epg_ripper_US_SPORTS1.xml.gz",
            "USA — specialty streaming (Plex)" to
                "https://epgshare01.online/epgshare01/epg_ripper_PLEX1.xml.gz",
            "Canada — epgshare01" to
                "https://epgshare01.online/epgshare01/epg_ripper_CA2.xml.gz",
            "Australia — epgshare01" to
                "https://epgshare01.online/epgshare01/epg_ripper_AU1.xml.gz",
        )
        val RETIRED_FEED_URLS = mapOf(
            "https://epgshare01.online/epgshare01/epg_ripper_US1.xml.gz" to "https://epgshare01.online/epgshare01/epg_ripper_US2.xml.gz",
            "https://epgshare01.online/epgshare01/epg_ripper_CA1.xml.gz" to "https://epgshare01.online/epgshare01/epg_ripper_CA2.xml.gz",
        )
    }
}
