package com.vanisetv.app.data

/** One playable link for a channel, with the headers it needs. */
data class Stream(val url: String, val userAgent: String?, val referrer: String?)

/**
 * One entry of the local channels.m3u file.
 *
 * [extinf] is the original #EXTINF line (minus our own vanise-hidden attribute) and
 * [extraLines] are any option lines (#EXTVLCOPT etc.) between it and the URL, so the
 * file can be written back without losing anything.
 */
data class Channel(
    val name: String,
    val url: String,
    val tvgId: String,
    val logo: String,
    val groups: List<String>,
    val quality: String,
    val geoBlocked: Boolean,
    val not247: Boolean,
    val userAgent: String?,
    val referrer: String?,
    val extinf: String,
    val extraLines: List<String>,
    var hidden: Boolean,
    /** 1 or 2: which channel source (Settings › Channel sources) this entry came from. */
    var source: Int = 1,
    /**
     * Other links for the same channel, found in a later source under the same name.
     * The player tries them when [url] fails (CNN Brasil: List 1's link died, List 2's works).
     */
    var backups: List<Stream> = emptyList(),
    /** The link that last played, tried first next time. Null means [url]. */
    var working: String? = null,
) {
    /** Every link, the one that last worked first. */
    val streams: List<Stream>
        get() {
            val all = listOf(Stream(url, userAgent, referrer)) + backups
            val w = working ?: return all
            val i = all.indexOfFirst { it.url == w }
            return if (i <= 0) all else listOf(all[i]) + all.filterIndexed { j, _ -> j != i }
        }

    /** Stable identity across refreshes (stream URLs change more often than ids and names). */
    val key: String get() = "$tvgId|$name"

    val mainGroup: String get() = groups.firstOrNull() ?: "Undefined"

    /** Name without accents, capitals or punctuation; computed once, used for search and A–Z sorting. */
    val searchKey: String by lazy { Sources.normalize(name) }

    val isNovela: Boolean
        get() = name.contains("novela", ignoreCase = true) ||
            groups.any { it.contains("novela", ignoreCase = true) }
}

/** A row of the category chip in Live TV. [id] is "all", "novelas" or a group name. */
data class Category(val id: String, val label: String, val channels: List<Channel>)
