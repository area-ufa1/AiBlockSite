package app.tabguard.core.ui

import app.tabguard.core.ui.YouTubeSearch.Mode.*
import org.junit.Assert.*
import org.junit.Test

class YouTubeSearchTest {
    @Test fun endAndSwipeNeedPlayerSpecificEvidence() {
        val end = setOf("touch_area", "video_title", "cancel_button", "play_button", "close_button")
        assertEquals("cancel_button", YouTubeSearch.dismissId(end, 0, 608))
        assertNull(YouTubeSearch.dismissId(setOf("cancel_button", "play_button"), 0, 608))
        val drawer = setOf("engagement_close_button", "fullscreen_watch_next_chips", "related_endscreen_results")
        assertEquals("engagement_close_button", YouTubeSearch.dismissId(drawer, 786, 1080))
        assertNull(YouTubeSearch.dismissId(drawer, 24, 1080))
        assertNull(YouTubeSearch.dismissId(setOf("engagement_close_button"), 786, 1080))
    }

    @Test fun doNotMaskPlaybackOrArbitraryTitles() {
        for (label in listOf("Другие видео", "More videos", "Следующее видео", "Next video", "Рекомендуемое видео"))
            assertTrue(YouTubeSearch.recommendation("", label))
        for (label in listOf("Повторить", "Пауза", "Как делать другие видео", "Воспроизвести видео", "Настройки"))
            assertFalse(YouTubeSearch.recommendation("", label))
        assertTrue(YouTubeSearch.recommendation("player_control_next_button", ""))
        assertTrue(YouTubeSearch.recommendation("ytp-ce-video", ""))
        assertFalse(YouTubeSearch.recommendation("watch_while_time_bar_view_overlay", ""))
    }

    @Test fun twoPortraitTilesInSearchAreNotNormalRows() {
        assertTrue(YouTubeSearch.portraitPair(1080, 539, 539, 918, 918))
        assertFalse(YouTubeSearch.portraitPair(1080, 539, 539, 300, 300))
        assertFalse(YouTubeSearch.portraitPair(1080, 920, 100, 915, 915))
        assertFalse(YouTubeSearch.portraitPair(1080, 530, 530, 910, 140))
    }

    @Test fun shortsAreRecognizedDuringLoading() {
        assertEquals(SHORTS, app("reel_recycler", "reel_player_page_container"))
        assertEquals(SHORTS, app("reel_time_bar"))
        assertEquals(SHORTS, YouTubeSearch.web("m.youtube.com/shorts?x=y"))
        assertEquals(WATCH, YouTubeSearch.web("m.youtube.com/watch?v=shorts"))
    }

    @Test fun coverClippedEdgesOfAFullShortsGridOnly() {
        assertTrue(YouTubeSearch.extendGrid(1080, 1944, 1080, 1844, 100))
        assertTrue(YouTubeSearch.extendGrid(1080, 1944, 1080, 1744, 200))
        assertFalse(YouTubeSearch.extendGrid(1080, 1944, 1080, 922, 200))
        assertFalse(YouTubeSearch.extendGrid(1080, 1944, 538, 1700, 240))
        assertFalse(YouTubeSearch.extendGrid(1080, 1944, 1080, 1520, 424))
    }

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
