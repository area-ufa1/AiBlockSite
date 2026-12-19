package app.tabguard.core.ui

import app.tabguard.core.text.extractHost

/** Decide from UI structure and address, never from video titles or the user's query. */
object YouTubeSearch {
    enum class Mode { BROWSE, INPUT, RESULTS, WATCH, SHORTS }

    val shortsMarkers = setOf("reel_player_page_container", "reel_time_bar", "reel_progress_bar", "reel_watch_player")

    fun dismissId(ids: Set<String>, relatedHeight: Int, playerHeight: Int): String? = when {
        "touch_area" in ids && "video_title" in ids && "play_button" in ids && "cancel_button" in ids ->
            "cancel_button"
        "engagement_close_button" in ids && "related_endscreen_results" in ids &&
            relatedHeight > playerHeight / 4 && playerHeight > 0 -> "engagement_close_button"
        else -> null
    }

    private val controls = setOf(
        "player_control_next_button", "player_control_next_button_touch_area", "autonav_toggle",
        "autonav_toggle_button", "related_chip_cloud", "fullscreen_watch_next_chips",
        "info_card_teaser", "info_card_button", "card_teaser", "endscreen_video",
        "endscreen_element", "video_suggestion", "suggested_video", "ytp-ce-video",
        "ytp-ce-playlist", "ytp-cards-teaser", "ytp-endscreen-content", "ytp-upnext"
    )
    private val labels = setOf(
        "другие видео", "ещё видео", "еще видео", "следующее видео", "похожие видео",
        "рекомендуемое видео", "смотреть далее", "посмотреть другие видео", "больше видео",
        "другие ролики", "следующий ролик", "рекомендации", "подсказки", "показать подсказки",
        "next video", "more videos", "suggested video", "related videos", "recommended video",
        "up next", "watch next", "show cards", "more like this", "autoplay", "автовоспроизведение"
    )

    fun recommendation(id: String?, label: String?): Boolean =
        id in controls || (label != null && label.length < 80 && label.trimEnd('.', '…').lowercase() in labels)

    /** Native Shorts search grid. Require two adjacent portrait tiles and comparable heights. */
    fun portraitPair(width: Int, w1: Int, w2: Int, h1: Int, h2: Int): Boolean =
        width > 0 && w1 in width * 4 / 10..width * 52 / 100 && w2 in width * 4 / 10..width * 52 / 100 &&
            h1 > w1 * 13 / 10 && h2 > w2 * 13 / 10 && kotlin.math.abs(h1 - h2) < width / 12

    /** On edge-to-edge layouts the last visible strip sometimes has no accessible children. */
    fun extendGrid(width: Int, height: Int, rowWidth: Int, rowHeight: Int, gap: Int): Boolean =
        rowWidth >= width * 9 / 10 && rowHeight >= height * 2 / 3 && gap in 1..width / 3

    fun native(ids: Set<String>): Mode = when {
        shortsMarkers.any { it in ids } -> Mode.SHORTS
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
