package app.opentv.data.repo

import app.opentv.data.parser.ChannelNameNormalizer
import java.text.Normalizer
import java.util.Locale

/** Deterministic two-pass matching. Ambiguous stations and conflicting regions remain unmatched. */
object EpgAutoMatcher {
    enum class Tier { EXACT, FALLBACK }
    data class Match(val epgId: String, val tier: Tier)
    data class Input(val name: String, val displayName: String = name, val groupKey: String = "",
        val providerId: String? = null, val number: Int? = null)
    private val countries = setOf("US", "UK", "GB", "CA", "AU", "USA", "AUS", "DE", "FR", "IT", "ES", "IE", "NZ")
    private fun region(value: String?) = when (value?.uppercase(Locale.ROOT)) {
        "GB" -> "UK"; "USA" -> "US"; "AUS" -> "AU"; else -> value?.uppercase(Locale.ROOT)
    }
    private fun idRegion(id: String) = id.substringAfterLast('.', "").substringBefore('_').trimEnd(Char::isDigit)
        .uppercase(Locale.ROOT).takeIf { it in countries }?.let(::region)
    // '+' is part of station identity (AMC versus AMC+), not punctuation to discard.
    private fun clean(name: String) = ChannelNameNormalizer.normalize(name.replace("+", " PlusSign ")
        .replace(Regex("(?i)\\bplus\\b"), "PlusSign"))
    private fun key(name: String) = clean(name).groupKey
    private val numerals = mapOf("one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5",
        "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9", "ten" to "10")
    private val networkQualifiers = listOf("classic", "international", "plussign", "extra", "kids", "junior",
        "news", "sports", "sport", "east", "west", "pacific", "atlantic", "world", "action", "comedy", "family", "movies")
        .map { it to Regex("(?i)(?:\\b|(?<=[a-z]))$it(?:\\b|$)") }
    private fun identityFlags(raw: String): Set<String> = clean(raw).baseName.let { text ->
        networkQualifiers.filter { it.second.containsMatchIn(text) }.map { it.first }.toSet()
    }
    private fun signature(raw: String, number: Int? = null): String {
        var text = clean(raw).baseName.lowercase(Locale.ROOT)
        if (number != null) text = text.replace(Regex("^0*${number}\\s*[|:.–—-]\\s*"), "")
            .replace(Regex("^0*${number}\\s+(?=[a-z])"), "")
        // Namespace country suffixes describe the guide, not the station's identity.
        if (idRegion(text) != null) text = text.substringBeforeLast('.')
        text = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        text = text.replace(Regex("(?i)^([kw][a-z]{3,4})[- ]?(?:dt|tv)$"), "$1")
        val tokens = text.replace('&', ' ').replace(Regex("(?<=[a-z])(?=[0-9])|(?<=[0-9])(?=[a-z])"), " ")
            .split(Regex("[^a-z0-9]+")).filter(String::isNotBlank)
            .map { numerals[it] ?: it }.filter { it !in setOf("channel", "network", "television") }
        return tokens.sorted().joinToString("")
    }
    private fun stations(raw:String):Set<String> {
        val pattern=Regex("(?i)(?<![A-Z0-9])([KW][A-Z]{2,3})(?:[-. ](DT|TV|LD|CD)([0-9]+)?)?(?![A-Z0-9])")
        return pattern.findAll(raw).map {match->
            match.groupValues[1].uppercase(Locale.ROOT)+match.groupValues[3].takeIf {it.isNotBlank() && it!="1"}.orEmpty()
        }.toSet()
    }
    class Index internal constructor(aliases: List<Pair<String, String>>) {
        private val ids = aliases.map { it.first }.toSet()
        private val exact = HashMap<String, MutableSet<String>>()
        private val fallback = HashMap<String, MutableSet<String>>()
        private val regions = HashMap<String, MutableSet<String>>()
        private val identities = HashMap<String, MutableSet<String>>()
        private val stationIndex=HashMap<String,MutableSet<String>>()
        private val sortedFallback: List<String>
        init {
            aliases.forEach { (id, name) ->
                val station=stations(id).ifEmpty {stations(name)}
                station.forEach {stationIndex.getOrPut(it){hashSetOf()}.add(id)}
                identities.getOrPut(id) { hashSetOf() }.addAll(identityFlags(name))
                listOfNotNull(idRegion(id), region(clean(name).region)).forEach { regions.getOrPut(id) { hashSetOf() }.add(it) }
                for (value in listOf(name, id)) {
                    key(value).takeIf { it.length >= 2 }?.let { exact.getOrPut(it) { hashSetOf() }.add(id) }
                    signature(value).takeIf { it.length >= 2 }?.let { fallback.getOrPut(it) { hashSetOf() }.add(id) }
                }
            }
            sortedFallback = fallback.keys.sorted()
        }
        private fun choose(candidates: Set<String>, wantedRegion: String?): String? {
            val allowed = candidates.filter { id -> wantedRegion == null || regions[id].isNullOrEmpty() || wantedRegion in regions[id].orEmpty() }
            val regional = if (wantedRegion == null) emptyList() else allowed.filter { wantedRegion in regions[it].orEmpty() }
            return (regional.ifEmpty { allowed }).singleOrNull()
        }
        fun match(input: Input): Match? {
            input.providerId?.takeIf { it in ids }?.let { return Match(it, Tier.EXACT) }
            val wanted = region(clean(input.name).region) ?: input.providerId?.let(::idRegion)
            val names = listOf(input.displayName, input.name)
            val named = names.map(::key).filter { it.length >= 2 }.flatMap { exact[it].orEmpty() }.toSet()
            choose(named, wanted)?.let { return Match(it, Tier.EXACT) }
            if (named.isNotEmpty()) return null
            val stationKeys=(names+listOfNotNull(input.providerId)).flatMap {stations(it)}.toSet()
            if(stationKeys.size==1) {
                return choose(stationIndex[stationKeys.single()].orEmpty(),wanted)?.let {Match(it,Tier.FALLBACK)}
            } else if(stationKeys.size>1) return null
            val exactKeys = listOf(input.groupKey) + listOfNotNull(input.providerId?.let(::key))
            val direct = exactKeys.filter { it.length >= 2 }.flatMap { exact[it].orEmpty() }.toSet()
            choose(direct, wanted)?.let { return Match(it, Tier.EXACT) }
            // Do not turn an ambiguous exact alias into a guess through a weaker rule.
            if (direct.isNotEmpty()) return null
            val keys = names.map { signature(it, input.number) } + listOfNotNull(input.providerId?.let { signature(it) })
            val candidates = keys.filter { it.length >= 2 }.flatMap { fallback[it].orEmpty() }.toSet()
            if (candidates.isNotEmpty()) return choose(candidates, wanted)?.let { Match(it, Tier.FALLBACK) }
            val extended = hashSetOf<String>()
            // Preserve the old unique-prefix capability, with numeric guards (BBC 1 != BBC 10)
            // and indexed ranges rather than a full scan for every provider channel.
            for (key in keys.filter { it.length >= 4 }) {
                val digits = key.filter(Char::isDigit)
                fun add(candidate: String) {
                    if (candidate.filter(Char::isDigit) == digits) extended.addAll(fallback[candidate].orEmpty())
                }
                for (length in 4 until key.length) add(key.take(length))
                val found = sortedFallback.binarySearch(key)
                var i = if (found < 0) -found - 1 else found
                while (i < sortedFallback.size && sortedFallback[i].startsWith(key)) { add(sortedFallback[i]); i++ }
            }
            val identity = identityFlags(input.name) + identityFlags(input.displayName)
            return choose(extended.filter { identities[it].orEmpty() == identity }.toSet(), wanted)?.let { Match(it, Tier.FALLBACK) }
        }
    }
    fun buildIndex(aliases: Iterable<Pair<String, String>>) = Index(aliases.toList())
}
