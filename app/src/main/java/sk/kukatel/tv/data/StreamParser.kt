package sk.kukatel.tv.data

/** Everything we can read from a stream's free-text name/description. */
data class StreamTags(
    val quality: Int? = null,
    val hdr: List<String> = emptyList(),
    val codec: String? = null,
    val audio: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val sizeBytes: Long? = null,
    /** Subtitle languages named in the stream text, e.g. "CZ titulky". */
    val subLanguages: List<String> = emptyList(),
)

data class SourceStream(
    val moduleName: String,
    val title: String,
    val url: String,
    val subtitles: List<StremioSub>,
    val tags: StreamTags,
)

/** Playback preferences; user-editable in stage 6, defaults until then. */
data class PlaybackPrefs(
    val qualityOrder: List<Int> = listOf(2160, 1080, 720, 480),
    val audioLang: String = "en",
    val subtitleLang: String = "",
)

/** "cze"/"cs" -> "CZ": the short forms people read on TV. */
fun languageLabel(code: String): String = when (val c = code.lowercase().substringBefore('-')) {
    "cs", "cze", "ces", "cz" -> "CZ"
    "sk", "slo", "slk" -> "SK"
    "en", "eng" -> "EN"
    "de", "ger", "deu" -> "DE"
    "fr", "fre", "fra" -> "FR"
    "es", "spa" -> "ES"
    "it", "ita" -> "IT"
    "pl", "pol" -> "PL"
    "ru", "rus" -> "RU"
    "hu", "hun" -> "HU"
    else -> c.uppercase()
}

object StreamParser {
    private val ic = RegexOption.IGNORE_CASE
    private fun r(p: String) = Regex(p, ic)

    private val q2160 = r("""\b(2160p|4k|uhd)\b""")
    private val q1080 = r("""\b(1080p|fhd)\b""")
    private val q720 = r("""\b720p\b""")
    private val q480 = r("""\b(480p|sd)\b""")

    private val dv = r("""\b(dolby[ ._-]?vision|dovi|dv)\b""")
    private val hdr10p = r("""hdr10(\+|plus)""")
    private val hdr = r("""\bhdr(10)?\b""")

    private val hevc = r("""\b(hevc|x265|h[ .]?265)\b""")
    private val avc = r("""\b(avc|x264|h[ .]?264)\b""")
    private val av1 = r("""\bav1\b""")

    private val atmos = r("""\batmos\b""")
    private val trueHd = r("""\btruehd\b""")
    private val dts = r("""\bdts(?:[ .-]?(?:hd(?:[ .-]?ma)?|x|es))?\b""")
    private val ddPlus = r("""\bdd\+|\bddp|\be-?ac-?3\b|dolby digital plus""")
    private val dd = r("""\b(?:dd|ac-?3)(?:[ ._-]?[257]\.[01])?\b|dolby digital""")
    private val ch71 = r("""(?:^|[^0-9])7\.1(?:[^0-9]|$)""")
    private val ch51 = r("""(?:^|[^0-9])5\.1(?:[^0-9]|$)""")
    private val ch20 = r("""(?:^|[^0-9])2\.0(?:[^0-9]|$)""")

    private val size = r("""(\d+(?:[.,]\d+)?)\s?(gb|gib|mb|mib)\b""")

    /** Not \b: that one does not treat "č" as a letter. */
    private fun word(alternatives: String) = """(?<![\p{L}0-9])(?:$alternatives)(?![\p{L}0-9])"""

    private val languageWords = listOf(
        "en" to "eng|english|(?-i:EN)",
        "cs" to "cze|ces|czech|cz|czdab|česk[ýáé]|cesky|čeština|cestina|🇨🇿",
        "sk" to "slo|slk|slovak|sk|skdab|slovensk[ýáé]|slovensky|slovenčina|slovencina|🇸🇰",
        "de" to "ger|german|deutsch|🇩🇪",
        "fr" to "fre|french|vff|truefrench|🇫🇷",
        "es" to "spa|spanish|latino|🇪🇸",
        "it" to "ita|italian|🇮🇹",
        "pl" to "pol|polish|🇵🇱",
        "ru" to "rus|russian|🇷🇺",
        "hu" to "hun|hungarian|🇭🇺",
        "multi" to "multi|dual",
    )
    // Flags are matched without the word boundary: they are often written back to back.
    private val languages = languageWords.map { (code, words) ->
        val flags = words.split('|').filter { it.first().isSurrogate() }
        val rest = (words.split('|') - flags.toSet()).joinToString("|")
        code to r((listOf(word(rest)) + flags + if (code == "en") listOf("🇬🇧", "🇺🇸") else emptyList()).joinToString("|"))
    }

    private val anyLanguage = languageWords.dropLast(1).joinToString("|") { it.second }
    private fun languageList(separators: String) = "(?:${word(anyLanguage)})(?:\\s*[$separators]\\s*(?:${word(anyLanguage)}))*"
    private const val SUB_WORD = "titulky|subtitles|subs|sub|tit"
    // "CZ titulky" is tried before "titulky: CZ", so in "SK titulky CZ dabing" the CZ stays an audio language.
    private val subsAfter = r("${languageList("/+&")}[ ._-]?${word(SUB_WORD)}")
    private val subsBefore = r("${word(SUB_WORD)}[ :._-]{0,3}${languageList(",/+&")}")

    private fun languagesIn(text: String) = languages.filter { (_, re) -> re.containsMatchIn(text) }.map { it.first }

    fun parse(text: String, videoSize: Long? = null): StreamTags {
        val quality = when {
            q2160.containsMatchIn(text) -> 2160
            q1080.containsMatchIn(text) -> 1080
            q720.containsMatchIn(text) -> 720
            q480.containsMatchIn(text) -> 480
            else -> null
        }
        val hdrTags = buildList {
            if (dv.containsMatchIn(text)) add("DV")
            when {
                hdr10p.containsMatchIn(text) -> add("HDR10+")
                hdr.containsMatchIn(text) -> add("HDR")
            }
        }
        val codec = when {
            hevc.containsMatchIn(text) -> "HEVC"
            av1.containsMatchIn(text) -> "AV1"
            avc.containsMatchIn(text) -> "AVC"
            else -> null
        }
        val audio = buildList {
            if (atmos.containsMatchIn(text)) add("Atmos")
            if (trueHd.containsMatchIn(text)) add("TrueHD")
            dts.find(text)?.let {
                val v = it.value.lowercase()
                add(if ("hd" in v) "DTS-HD" else if (v.endsWith("x")) "DTS:X" else "DTS")
            }
            // DD+ first: "DD+" would otherwise also match the plain DD pattern.
            if (ddPlus.containsMatchIn(text)) add("DD+") else if (dd.containsMatchIn(text)) add("DD")
            if (ch71.containsMatchIn(text)) add("7.1")
            if (ch51.containsMatchIn(text)) add("5.1")
            if (ch20.containsMatchIn(text)) add("2.0")
        }
        // Subtitle mentions are cut out first, so their language is not taken for an audio track.
        val subtitleParts = mutableListOf<String>()
        val rest = listOf(subsAfter, subsBefore).fold(text) { t, re -> re.replace(t) { subtitleParts += it.value; " " } }
        val langs = languagesIn(rest)
        val bytes = videoSize ?: size.find(text)?.let {
            val n = it.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let null
            val unit = if (it.groupValues[2].lowercase().startsWith("g")) 1L shl 30 else 1L shl 20
            (n * unit).toLong()
        }
        return StreamTags(quality, hdrTags, codec, audio, langs, bytes, languagesIn(subtitleParts.joinToString(" ")))
    }

    private fun audioScore(t: StreamTags) = when {
        "Atmos" in t.audio || "TrueHD" in t.audio -> 3
        "DTS-HD" in t.audio || "DTS:X" in t.audio || "DD+" in t.audio -> 2
        t.audio.isNotEmpty() -> 1
        else -> 0
    }

    /** Best match first: preferred quality, then preferred audio language, then HDR/audio quality, then size. */
    fun sort(streams: List<SourceStream>, prefs: PlaybackPrefs = PlaybackPrefs()): List<SourceStream> =
        streams.sortedWith(
            compareBy<SourceStream> { s ->
                prefs.qualityOrder.indexOf(s.tags.quality).let { if (it < 0) Int.MAX_VALUE else it }
            }
                .thenByDescending { s ->
                    when {
                        prefs.audioLang in s.tags.languages -> 2
                        s.tags.languages.isEmpty() || "multi" in s.tags.languages -> 1
                        else -> 0
                    }
                }
                .thenByDescending { it.tags.hdr.size }
                .thenByDescending { audioScore(it.tags) }
                .thenByDescending { it.tags.sizeBytes ?: 0L }
        )
}
