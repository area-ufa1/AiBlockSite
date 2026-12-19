package app.tabguard.core.ui

import app.tabguard.core.text.extractHost

/** Decide from UI structure and address, never from video titles or the user's query. */
object YouTubeSearch {
    enum class Mode { BROWSE, INPUT, RESULTS, WATCH, SHORTS }

    fun native(ids: Set<String>): Mode = when {
        "reel_progress_bar" in ids || "reel_watch_player" in ids ||
            "reel_player_page_container" in ids || "reel_time_bar" in ids -> Mode.SHORTS
        ("watch_player" in ids || "watch_while_time_bar_view_overlay" in ids) &&
            "modern_miniplayer_close" !in ids -> Mode.WATCH
        "search_edit_text" in ids -> Mode.INPUT
        "search_query" in ids -> Mode.RESULTS
        else -> Mode.BROWSE
    }

    fun web(address: String): Mode? {
        val host = extractHost(address)
        if (host !in setOf("youtube.com", "m.youtube.com", "youtu.be")) return null
        val url = address.substringAfter("://").substringBefore('#')
        val path = url.substringBefore('?').substringAfter('/', "").trimEnd('/')
        val params = url.substringAfter('?', "").split('&')
        fun has(key: String) = params.any { it.startsWith("$key=") && it.substringAfter('=').isNotBlank() }
        return when {
            path == "shorts" || path.startsWith("shorts/") -> Mode.SHORTS
            host == "youtu.be" && path.isNotEmpty() -> Mode.WATCH
            path == "results" && has("search_query") -> Mode.RESULTS
            path == "watch" && has("v") -> Mode.WATCH
            path.startsWith("live/") || path.startsWith("embed/") || path.startsWith("v/") -> Mode.WATCH
            else -> Mode.BROWSE
        }
    }
}
