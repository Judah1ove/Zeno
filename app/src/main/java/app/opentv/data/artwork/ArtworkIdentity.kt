package app.opentv.data.artwork

import java.text.Normalizer
import java.util.Locale

enum class MediaKind {
    MOVIE,
    TV,
    UNKNOWN,
}

data class ArtworkQuery(
    val title: String,
    val year: Int? = null,
    val kind: MediaKind = MediaKind.UNKNOWN,
    val tmdbId: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val allowSearch: Boolean = true,
) {
    val cleanTitle: String
        get() = clean(title, year)

    val releaseYear: Int?
        get() =
            year
                ?: Regex("[\\[(]((?:19|20)\\d{2})[\\])]")
                    .find(title)
                    ?.groupValues
                    ?.get(1)
                    ?.toIntOrNull()

    val mediaKind: MediaKind
        get() =
            if (
                kind == MediaKind.UNKNOWN &&
                    (season != null ||
                        episode != null ||
                        Regex("(?i)\\bS\\d{1,2}E\\d{1,3}\\b").containsMatchIn(title))
            )
                MediaKind.TV
            else kind

    val key: String
        get() =
            "${mediaKind}|${normalized(cleanTitle)}|${releaseYear ?: ""}|${tmdbId.orEmpty()}|${season ?: ""}|$allowSearch"

    companion object {
        fun clean(raw: String, explicitYear: Int? = null): String {
            var value =
                raw.replace(Regex("^[A-Z]{2,3}\\s*[|:]\\s*"), "")
                    .replace(Regex("(?i)\\[(?:FHD|UHD|HD|SD|4K|1080P|720P|HEVC|H264|H265)]"), " ")
                    .replace(
                        Regex(
                            "(?i)\\s*\\b(?:S\\d{1,2}\\s*E\\d{1,3}|\\d{1,2}x\\d{1,3}|Season \\d+ Episode \\d+)\\b.*$",
                        ),
                        "",
                    )
            repeat(3) {
                value =
                    value.replace(
                        Regex("(?i)\\s+(?:FHD|UHD|HD|SD|4K|1080P|720P|HEVC|H264|H265)\\s*$"),
                        "",
                    )
                if (value.any(Char::isLetter))
                    value = value.replace(Regex("\\s*[\\[(](?:19|20)\\d{2}[\\])]$"), "")
                if (explicitYear != null) value = value.removeSuffix(" $explicitYear")
                value = value.trim(' ', '-', '|', ':')
            }
            return value.replace(Regex("\\s+"), " ").ifBlank { raw.trim() }
        }

        fun normalized(raw: String): String =
            Normalizer.normalize(raw, Normalizer.Form.NFKD)
                .replace(Regex("\\p{M}+"), "")
                .lowercase(Locale.ROOT)
                .filter(Char::isLetterOrDigit)
    }
}

data class ArtworkResult(
    val url: String,
    val portrait: Boolean,
    val tmdbId: String,
    val kind: MediaKind,
    val landscapeUrl: String? = null,
)

fun app.opentv.data.model.Programme.artworkQuery(): ArtworkQuery {
    val type =
        when {
            season != null || episode != null -> MediaKind.TV
            category?.lowercase(Locale.ROOT) in
                listOf("movie", "movies", "film", "cinema", "films") -> MediaKind.MOVIE
            category?.lowercase(Locale.ROOT) in
                listOf("series", "tv series", "drama series", "sitcom") -> MediaKind.TV
            else -> MediaKind.UNKNOWN
        }
    val liveOnly =
        category?.lowercase(Locale.ROOT)?.let { value ->
            listOf("news", "sports", "weather", "live event").any { it in value }
        } ?: false
    // XMLTV dates on episodes can be episode air dates, not a series premiere year.
    return ArtworkQuery(
        title,
        if (type == MediaKind.TV) null else releaseYear,
        type,
        season = season,
        episode = episode,
        allowSearch = !liveOnly,
    )
}
