package app.tabguard.core.ui

import app.tabguard.core.ui.YouTubeSearch.Mode.*
import org.junit.Assert.*
import org.junit.Test

class YouTubeSearchTest {
    private fun app(vararg ids: String) = YouTubeSearch.native(ids.toSet())

    @Test fun appSeparatesQueriesFromSuggestionsAndInlinePlayback() {
        assertEquals(BROWSE, app("results", "player_view", "youtube_logo"))
        assertEquals(INPUT, app("search_edit_text", "results_recycler_view"))
        assertEquals(RESULTS, app("search_query", "results", "player_view"))
        assertEquals(BROWSE, app("results", "watch_player", "modern_miniplayer_close"))
        assertEquals(RESULTS, app("search_query", "watch_player", "modern_miniplayer_close"))
        assertEquals(WATCH, app("watch_player", "watch_list"))
        assertEquals(WATCH, app("watch_player"))
        assertEquals(WATCH, app("watch_while_time_bar_view_overlay", "watch_list"))
        assertEquals(WATCH, app("watch_while_time_bar_view_overlay"))
        assertEquals(BROWSE, app("watch_while_time_bar_view_overlay", "modern_miniplayer_close"))
        assertEquals(RESULTS, app("watch_while_time_bar_view_overlay", "modern_miniplayer_close", "search_query"))
        assertEquals(SHORTS, app("watch_player", "reel_progress_bar"))
        assertEquals(SHORTS, app("reel_watch_player", "search_query"))
        assertEquals(SHORTS, app("reel_recycler", "reel_player_page_container", "reel_time_bar"))
        assertEquals(RESULTS, app("search_query", "reel_item_thumbnail"))
    }

    @Test fun webMatchesOnlyYouTubePages() {
        for (url in listOf("youtube.com.evil.test", "https://youtube.com@other.org/watch?v=a",
            "https://example.org/?youtube.com", "music.youtube.com", "other.org/shorts/abc", ""))
            assertNull(YouTubeSearch.web(url))
        for (path in listOf("", "/", "/feed/subscriptions", "/feed/explore", "/@artist",
            "/playlist?list=a", "/results?search_query=", "/results?other=search_query=a", "/watchlater"))
            assertEquals(BROWSE, YouTubeSearch.web("m.youtube.com$path"))
        assertEquals(RESULTS, YouTubeSearch.web("m.youtube.com/results?sp=a&search_query=kotlin+android"))
        assertEquals(WATCH, YouTubeSearch.web("https://www.youtube.com/watch?v=abc&t=33"))
        assertEquals(WATCH, YouTubeSearch.web("youtube.com/live/abc"))
        assertEquals(WATCH, YouTubeSearch.web("youtu.be/abc"))
        assertEquals(SHORTS, YouTubeSearch.web("youtube.com/shorts/abc?x=1"))
    }
}
