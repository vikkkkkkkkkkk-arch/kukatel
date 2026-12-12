package sk.kukatel.tv.data

/** Everything we can read from a stream's free-text name/description. No lookbehind (older Android regex engines). */
data class StreamTags(
    val quality: Int? = null,
    val hdr: List<String> = emptyList(),
    val codec: String? = null,
    val audio: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val sizeBytes: Long? = null,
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

    private val languages = listOf(
        "en" to r("""\b(eng|english)\b|🇬🇧|🇺🇸"""),
        "cs" to r("""\b(cze|czech|cz|čeština)\b|🇨🇿"""),
        "sk" to r("""\b(slo|slovak|slovenčina)\b|🇸🇰"""),
        "de" to r("""\b(ger|german|deutsch)\b|🇩🇪"""),
        "fr" to r("""\b(fre|french|vff|truefrench)\b|🇫🇷"""),
        "es" to r("""\b(spa|spanish|latino)\b|🇪🇸"""),
        "it" to r("""\b(ita|italian)\b|🇮🇹"""),
        "pl" to r("""\b(pol|polish)\b|🇵🇱"""),
        "ru" to r("""\b(rus|russian)\b|🇷🇺"""),
        "hu" to r("""\b(hun|hungarian)\b|🇭🇺"""),
        "multi" to r("""\b(multi|dual)\b"""),
    )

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
        val langs = languages.filter { (_, re) -> re.containsMatchIn(text) }.map { it.first }
        val bytes = videoSize ?: size.find(text)?.let {
            val n = it.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@let null
            val unit = if (it.groupValues[2].lowercase().startsWith("g")) 1L shl 30 else 1L shl 20
            (n * unit).toLong()
        }
        return StreamTags(quality, hdrTags, codec, audio, langs, bytes)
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
