package app.tabguard.service

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.tabguard.core.match.LocalMatcher
import app.tabguard.core.model.VerdictSource
import app.tabguard.core.ui.TabExtractor
import app.tabguard.core.ui.UiNode
import app.tabguard.data.AppDatabase
import app.tabguard.data.BundledLists
import app.tabguard.data.CategoryRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowserGuardTest {
    private class Node(
        override val viewId: String? = null,
        override val text: String? = null,
        override val className: String? = null,
        override val children: List<UiNode> = emptyList(),
    ) : UiNode {
        override val contentDescription: String? = null
        override val isFocused = false
    }

    @Test fun chromeAndYandexUseBundledListsLocally() = runBlocking {
        val app: Application = ApplicationProvider.getApplicationContext()
        val db = AppDatabase.build(app, inMemory = true)
        try {
            val lists = BundledLists(app.assets)
            val rules = CategoryRepository(db, lists).enabledCategories()
            val blocked = lists.domains("adult").first { !it.startsWith('#') && '.' in it }
            for ((pkg, id) in listOf("com.android.chrome" to "url_bar", "com.yandex.browser" to "bro_omnibar_address_title_text")) {
                fun checkPage(address: String, title: String): VerdictSource? {
                    val root = Node(children = listOf(
                        Node("$pkg:id/$id", address),
                        Node(text = title, className = "android.webkit.WebView"),
                    ))
                    val tab = requireNotNull(TabExtractor.extract(pkg, root))
                    return LocalMatcher.match(tab, rules)?.source
                }
                assertNull(checkPage("example.org", "Медицинский справочник и половое просвещение"))
                assertEquals(VerdictSource.KEYWORD, checkPage("example.org", "Эротика"))
                assertEquals(VerdictSource.KEYWORD, checkPage("google.com/search?q=хент+манга+тгк", "Google"))
                assertEquals(VerdictSource.DOMAIN, checkPage("https://storyengine.live/chat", "Загрузка"))
                assertNull(checkPage("google.com/search?q=манга+тгк", "Обычная манга"))
                assertEquals(VerdictSource.KEYWORD, LocalMatcher.browserInput(pkg, "хент манга тгк", rules)?.source)
                assertEquals(VerdictSource.DOMAIN, LocalMatcher.browserInput(pkg, "storyengine.live", rules)?.source)
                assertNull(LocalMatcher.browserInput(pkg, "манга тгк", rules))
                assertEquals(VerdictSource.KEYWORD, LocalMatcher.browserInput(pkg, "хент.манга.тгк", rules)?.source)
                assertNull(LocalMatcher.browserInput(pkg, "манга глава 18 + 19", rules))
                assertNull(LocalMatcher.browserInput(pkg, "https://t.me/user?text=порно", rules))
                assertNull(LocalMatcher.browserInput(pkg, "половое просвещение", rules))
                assertEquals(VerdictSource.DOMAIN, checkPage("https://$blocked/", "Test"))
            }
        } finally {
            db.close()
        }
    }
}
