package app.tabguard.core.ui

import app.tabguard.core.model.TabSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

data class FakeNode(
    override val viewId: String? = null,
    override val className: String? = null,
    override val text: String? = null,
    override val contentDescription: String? = null,
    override val isFocused: Boolean = false,
    override val children: List<UiNode> = emptyList(),
) : UiNode

class TabExtractorTest {
    @Test fun onlyFocusedNativeBrowserFieldsAreQueries() {
        val chrome = "com.android.chrome"
        val yandex = "com.yandex.browser"
        fun field(id: String) = FakeNode(viewId = id, className = "android.widget.EditText",
            isFocused = true, text = "хент манга тгк")
        val bar = field("$chrome:id/url_bar")
        assertEquals(bar.text, TabExtractor.searchInput(chrome, bar))
        assertEquals("пор ", TabExtractor.searchInput(chrome, bar.copy(text = "пор ")))
        assertNull(TabExtractor.searchInput(chrome, bar.copy(text = " ")))
        assertEquals(bar.text, TabExtractor.searchInput(yandex, field("$yandex:id/suggest_omnibox_query_edit")))
        assertNull(TabExtractor.searchInput(chrome, bar.copy(isFocused = false)))
        assertNull(TabExtractor.searchInput(yandex, bar))
        assertNull(TabExtractor.searchInput(chrome, field("$chrome:id/password")))
        assertNull(TabExtractor.searchInput(chrome, field("url_bar")))
        assertNull(TabExtractor.searchInput(chrome, FakeNode(className = "android.webkit.WebView", children = listOf(bar))))
    }

    @Test fun chromeInlineSuggestionIsNotTypedUntilAccepted() {
        val chrome = "com.android.chrome"
        val field = FakeNode(viewId = "$chrome:id/url_bar", className = "android.widget.EditText",
            isFocused = true, text = "хентай")
        assertEquals("хен", TabExtractor.searchInput(chrome, field, 3, 6))
        assertEquals("хен", TabExtractor.searchInput(chrome, field, 6, 3))
        assertEquals(field.text, TabExtractor.searchInput(chrome, field, 6, 6))
        assertEquals(field.text, TabExtractor.searchInput(chrome, field, -1, -1))
        assertEquals(field.text, TabExtractor.searchInput(chrome, field, 2, 5))
    }

    @Test fun onlyVerifiedAddressesGoToNeuralSearch() {
        val pkg = "com.android.chrome"
        val rules = listOf(app.tabguard.core.model.Category(1,"adult",true,emptyList(),emptySet(),adultFilter=true))
        val model = app.tabguard.core.match.NeuralFilter { 0.95 }
        fun check(id:String?): Any? {
            val field = FakeNode(viewId=id,className="android.widget.EditText",text="https://google.com/search?q=пример")
            return model.address(requireNotNull(TabExtractor.extract(pkg,field)),rules)
        }
        assertNotNull(check("$pkg:id/url_bar"))
        assertNull(check(null))
        assertNull(check("another.package:id/url_bar"))
        assertNull(check("$pkg:id/notes"))
    }

    private fun webView(title: String?, desc: String? = null) =
        FakeNode(className = "android.webkit.WebView", text = title, contentDescription = desc)

    @Test
    fun `chrome url bar and webview title`() {
        val root = FakeNode(children = listOf(
            FakeNode(viewId = "com.android.chrome:id/url_bar", className = "android.widget.EditText", text = "pornhub.com"),
            FakeNode(children = listOf(webView("Free videos"))),
        ))
        assertEquals(TabSnapshot("com.android.chrome", "pornhub.com", "Free videos"), TabExtractor.extract("com.android.chrome", root))
    }

    @Test
    fun `firefox url bar id`() {
        val root = FakeNode(children = listOf(
            FakeNode(viewId = "org.mozilla.firefox:id/mozac_browser_toolbar_url_view", className = "android.widget.TextView", text = "example.com/a"),
        ))
        assertEquals(TabSnapshot("org.mozilla.firefox", "example.com/a", null), TabExtractor.extract("org.mozilla.firefox", root))
    }

    @Test
    fun `unknown browser falls back to url-like EditText`() {
        val root = FakeNode(children = listOf(
            FakeNode(className = "android.widget.EditText", text = "https://news.example.org/x"),
            webView("News"),
        ))
        assertEquals("https://news.example.org/x", TabExtractor.extract("some.browser", root)?.url)
    }

    @Test
    fun `edit text with search query is not a url`() {
        val root = FakeNode(children = listOf(FakeNode(className = "android.widget.EditText", text = "как приготовить борщ")))
        assertNull(TabExtractor.extract("some.browser", root))
    }

    @Test
    fun `focused url bar yields null`() {
        val root = FakeNode(children = listOf(
            FakeNode(viewId = "com.android.chrome:id/url_bar", text = "porn", isFocused = true),
        ))
        assertNull(TabExtractor.extract("com.android.chrome", root))
    }

    @Test
    fun `title from contentDescription when text blank`() {
        val root = FakeNode(children = listOf(
            FakeNode(viewId = "com.android.chrome:id/url_bar", text = "example.com"),
            webView(" ", desc = "Example Domain"),
        ))
        assertEquals("Example Domain", TabExtractor.extract("com.android.chrome", root)?.title)
    }

    @Test
    fun `deep tree is bounded`() {
        var node: UiNode = webView("deep")
        repeat(10_000) { node = FakeNode(children = listOf(node)) }
        val root = FakeNode(children = listOf(FakeNode(viewId = "com.android.chrome:id/url_bar", text = "example.com"), node))
        val start = System.nanoTime()
        val tab = TabExtractor.extract("com.android.chrome", root)
        assertNotNull(tab)
        assertTrue((System.nanoTime() - start) < 1_000_000_000L)
    }

    @Test
    fun `page content inside WebView is not searched`() {
        val form = FakeNode(className = "android.widget.EditText", text = "user@mail.example.org")
        val root = FakeNode(children = listOf(FakeNode(className = "android.webkit.WebView", text = "Login", children = listOf(form))))
        assertNull(TabExtractor.extract("some.browser", root))
    }
}
