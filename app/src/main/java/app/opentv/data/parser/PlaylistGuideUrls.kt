package app.opentv.data.parser

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Only interprets URLs actually supplied by a playlist/provider; never invents an endpoint. */
object PlaylistGuideUrls {
    fun split(raw: String): List<String> = raw.trim().replace("&amp;", "&")
        .split(Regex("(?i)(?:,\\s*|\\s+)(?=https?://)"))
        .map(String::trim).filter(String::isNotBlank).distinct()

    fun absolute(raw: String): List<String> = split(raw).mapNotNull { it.toHttpUrlOrNull()?.toString() }.distinct()

    fun resolve(raw: String, finalPlaylistUrl: String): List<String> {
        val base = finalPlaylistUrl.toHttpUrlOrNull() ?: return emptyList()
        return split(raw).mapNotNull { base.resolve(it)?.toString() }.distinct()
    }
}
