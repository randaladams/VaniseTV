package com.vanisetv.app.data

/** Reads and writes the M3U playlist format used by iptv-org. */
object M3u {
    private const val HIDDEN_ATTR = "vanise-hidden"
    private const val SOURCE_ATTR = "vanise-source"
    private const val WORKING_ATTR = "vanise-working"
    /** Backup link line: #VANISE-ALT url="…" http-user-agent="…" http-referrer="…" (other players skip it). */
    private const val ALT_LINE = "#VANISE-ALT"
    private val attrRegex = Regex("""([A-Za-z0-9_-]+)="([^"]*)"""")
    private val qualityRegex = Regex("""\s*\((\d{3,4}[pi])\)""")
    private val tagRegex = Regex("""\s*\[([^\]]+)\]""")

    fun parse(text: String): List<Channel> {
        val out = ArrayList<Channel>()
        var extinf: String? = null
        val extra = ArrayList<String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTINF", ignoreCase = true) -> { extinf = line; extra.clear() }
                line.startsWith("#EXTM3U", ignoreCase = true) -> Unit
                line.startsWith("#") -> if (extinf != null) extra.add(line)
                else -> {
                    val info = extinf ?: continue
                    build(info, extra.toList(), line)?.let(out::add)
                    extinf = null
                    extra.clear()
                }
            }
        }
        return out
    }

    private fun build(extinfLine: String, extra: List<String>, url: String): Channel? {
        if (!url.startsWith("http", ignoreCase = true)) return null
        val attrs = HashMap<String, String>()
        attrRegex.findAll(extinfLine).forEach { attrs[it.groupValues[1].lowercase()] = it.groupValues[2] }

        // Title is everything after the first comma that follows the last quoted attribute.
        val lastQuote = extinfLine.lastIndexOf('"')
        val comma = extinfLine.indexOf(',', if (lastQuote >= 0) lastQuote else 0)
        var title = if (comma >= 0) extinfLine.substring(comma + 1).trim() else ""

        val quality = qualityRegex.find(title)?.groupValues?.get(1) ?: ""
        val tags = tagRegex.findAll(title).map { it.groupValues[1] }.toList()
        title = title.replace(qualityRegex, "").replace(tagRegex, "").trim()
        if (title.isEmpty()) title = attrs["tvg-name"] ?: url

        val backups = ArrayList<Stream>()
        val options = ArrayList<String>()
        for (e in extra) {
            if (!e.startsWith(ALT_LINE, ignoreCase = true)) { options += e; continue }
            val a = HashMap<String, String>()
            attrRegex.findAll(e).forEach { a[it.groupValues[1].lowercase()] = it.groupValues[2] }
            val u = a["url"]?.trim().orEmpty()
            if (u.startsWith("http", ignoreCase = true) && u != url && backups.none { it.url == u }) {
                backups += Stream(u, a["http-user-agent"]?.takeIf { it.isNotBlank() }, a["http-referrer"]?.takeIf { it.isNotBlank() })
            }
        }

        var ua: String? = attrs["http-user-agent"]
        var ref: String? = attrs["http-referrer"]
        for (e in options) {
            val v = e.substringAfter(':', "")
            when {
                v.startsWith("http-user-agent=", true) -> ua = v.substringAfter('=')
                v.startsWith("http-referrer=", true) -> ref = v.substringAfter('=')
            }
        }

        val groups = (attrs["group-title"] ?: "").split(';').map { it.trim() }.filter { it.isNotEmpty() }
        return Channel(
            name = title,
            url = url,
            tvgId = attrs["tvg-id"] ?: "",
            logo = attrs["tvg-logo"] ?: "",
            groups = groups.ifEmpty { listOf("Undefined") },
            quality = quality,
            geoBlocked = tags.any { it.contains("geo", true) },
            not247 = tags.any { it.contains("24/7", true) },
            userAgent = ua?.takeIf { it.isNotBlank() },
            referrer = ref?.takeIf { it.isNotBlank() },
            extinf = stripOwnAttrs(extinfLine),
            extraLines = options,
            hidden = attrs[HIDDEN_ATTR] == "1",
            source = attrs[SOURCE_ATTR]?.toIntOrNull() ?: 1,
            backups = backups,
            working = attrs[WORKING_ATTR]?.takeIf { w -> w.isNotBlank() && (w == url || backups.any { it.url == w }) },
        )
    }

    private fun stripOwnAttrs(line: String) = line.replace(Regex("""\s+(?:$HIDDEN_ATTR|$SOURCE_ATTR|$WORKING_ATTR)="[^"]*""""), "")

    fun write(channels: List<Channel>): String = buildString {
        append("#EXTM3U\n")
        for (c in channels) {
            // Our attributes go right after "#EXTINF:-1"
            val own = " $SOURCE_ATTR=\"${c.source}\"" +
                (if (c.hidden) " $HIDDEN_ATTR=\"1\"" else "") +
                (c.working?.let { " $WORKING_ATTR=\"$it\"" } ?: "")
            val m = Regex("""^#EXTINF:\s*-?\d+""", RegexOption.IGNORE_CASE).find(c.extinf)
            val info = if (m != null) c.extinf.substring(0, m.range.last + 1) + own + c.extinf.substring(m.range.last + 1)
            else c.extinf
            append(info).append('\n')
            c.extraLines.forEach { append(it).append('\n') }
            for (b in c.backups) {
                append(ALT_LINE).append(" url=\"").append(b.url).append('"')
                b.userAgent?.let { append(" http-user-agent=\"").append(it).append('"') }
                b.referrer?.let { append(" http-referrer=\"").append(it).append('"') }
                append('\n')
            }
            append(c.url).append('\n')
        }
    }
}
