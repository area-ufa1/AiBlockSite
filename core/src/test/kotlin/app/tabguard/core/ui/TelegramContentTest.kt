package app.tabguard.core.ui

import app.tabguard.core.model.Category
import app.tabguard.core.model.VerdictSource
import org.junit.Assert.*
import org.junit.Test

class TelegramContentTest {
    private data class Node(
        override val className: String,
        override val text: String? = null,
        override val contentDescription: String? = null,
        override val children: List<UiNode> = emptyList(),
        override val isFocused: Boolean = false,
    ) : UiNode { override val viewId: String? = null }

    private val rule = Category(1, "adult", true, listOf("nsfw", "эротика"), setOf("blocked.invalid"))
    private fun frame(vararg nodes: Node) = Node("android.widget.FrameLayout", children = nodes.toList())
    private fun list(vararg rows: Node) = Node("androidx.recyclerview.widget.RecyclerView", children = rows.toList())
    private fun label(value: String) = Node("android.widget.TextView", value)
    private fun post(value: String) = Node("android.view.ViewGroup", value)
    private fun channel(value: String, status: String = "8.9M подписчиков", name: String = "Новости") =
        frame(list(post(value)), frame(label(name), label(status)))
    private fun search(query: String, vararg results: Node) = frame(
        list(*results),
        list(Node("android.view.View", contentDescription = "Чаты"), Node("android.view.View", contentDescription = "Каналы")),
        Node("android.widget.EditText", query, isFocused = true),
    )

    private fun match(node: Node, category: Category = rule) =
        TelegramContent.extract(node)?.match(listOf(category))?.source

    @Test fun channelTextTitleAndLinks() {
        assertEquals(VerdictSource.KEYWORD, match(channel("Подпись: эротика")))
        assertEquals(VerdictSource.KEYWORD, match(channel("news", "1,208 subscribers", "NSFW")))
        assertEquals(VerdictSource.DOMAIN, match(channel("См. https://sub.blocked.invalid/post.")))
        assertEquals(VerdictSource.DOMAIN, match(channel("Ссылка (blocked.invalid)")))
        assertNull(match(channel("Медицинский справочник и половое просвещение")))
        assertNull(match(channel("NSFW", "321 подписчик"), rule.copy(enabled = false)))
        assertNull(match(channel("NSFW"), rule.copy(onlyHosts = setOf("youtube.com"))))
    }

    @Test fun intentOnlyOnConfirmedPublicSurfaces() {
        val adult = rule.copy(adultFilter = true)
        assertEquals(VerdictSource.KEYWORD, match(search("хент манга тгк"), adult))
        assertEquals(VerdictSource.KEYWORD, match(channel("х е н т манга"), adult))
        assertEquals(VerdictSource.KEYWORD, match(channel("Фото", name = "18+ Манга"), adult))
        assertNotNull(match(channel("Ссылка https://storyengine.live/chat"), adult))
        assertNull(match(channel("Ссылка https://t.me/share/url?url=test&text=хент+манга"), adult))
        assertNull(match(channel("Ссылка tg://resolve?domain=user&text=хент+манга"), adult))
        assertNull(match(channel("хент манга тгк", "в сети"), adult))
        assertNull(match(channel("хент манга тгк", "999 участников"), adult))
        assertNull(match(channel("хент манга тгк", "бот"), adult))
        assertNull(match(search("манга", post("хент манга")), adult))
        assertNull(match(frame(list(post("хент"), post("манга")), frame(label("Новости"), label("321 подписчик"))), adult))
    }

    @Test fun readOnlyConfirmedChannelDescriptionsAndCaptions() {
        val adult = rule.copy(adultFilter = true)
        val about = Node("org.telegram.ui.Cells.AboutLinkCell", contentDescription = "тян эро")
        fun profile(status: String) = frame(list(about), frame(label("Новости"), label(status)))
        assertEquals(VerdictSource.KEYWORD, match(profile("20 subscribers"), adult))
        for (status in listOf("online", "123 members", "бот", "в сети"))
            assertNull(TelegramContent.extract(profile(status)))
        assertEquals(VerdictSource.KEYWORD, match(channel("влажная писечка телеграм"), adult))
        assertNull(match(search("новости", post("тян эро")), adult))
    }

    @Test fun typingTimerAppliesToQueryOnlyAndResultsKeepTheirOwnChecks() {
        val rules = listOf(rule.copy(adultFilter = true))
        val seen = mutableListOf<String>()
        val model = app.tabguard.core.match.NeuralFilter { seen.add(it); 0.99 }
        val global = frame(label("Глобальный поиск"))
        val query = TelegramContent.extract(search("пор", post("личное сообщение")))!!
        assertEquals("пор", query.searchQuery)
        assertEquals("пор ", TelegramContent.extract(search("пор "))?.searchQuery)
        assertNull(TelegramContent.extract(search(" ")))
        assertNull(query.matchContent(rules, model))
        assertTrue(seen.isEmpty())
        val results = TelegramContent.extract(search("пор", global, post("название, @books, 21 подписчик")))!!
        assertEquals(query.searchQuery, results.searchQuery)
        assertEquals(VerdictSource.NEURAL, results.matchContent(rules, model)?.source)
        assertEquals(listOf("название"), seen)
        val feed = TelegramContent.extract(channel("новость", name = "канал"))!!
        assertNull(feed.searchQuery)
        assertEquals(VerdictSource.NEURAL, feed.matchContent(rules, model)?.source)
        assertEquals(listOf("название", "канал"), seen)
    }

    @Test fun neuralInputSkipsMessagesAndChannelResultMetadata() {
        val adult = rule.copy(adultFilter = true)
        val seen = mutableListOf<String>()
        val model = app.tabguard.core.match.NeuralFilter { seen.add(it); 0.0 }
        val global = frame(label("Глобальный поиск"))
        val q = search("книги", post("личное сообщение"), global, post("канал книг, @reading, 100 подписчиков"),
            post("Аноним, @someone, online"), frame(label("Сообщения")), post("личный результат"))
        TelegramContent.extract(q)!!.match(listOf(adult),model)
        assertEquals(listOf("книги","канал книг"), seen)
        seen.clear()
        for (s in listOf("online","bot","100 участников","в сети"))
            TelegramContent.extract(channel("Личное",s))?.match(listOf(adult),model)
        assertTrue(seen.isEmpty())
    }

    @Test fun neverTreatChatsAsChannels() {
        for (status in listOf("в сети", "бот", "100 участников", "online", "78 members", "123 monthly users")) {
            assertNull(TelegramContent.extract(channel("NSFW", status)))
        }
        assertNull(TelegramContent.extract(frame(list(post("100 подписчиков"), post("NSFW")))))
        assertNull(TelegramContent.extract(frame(list(frame(label("Лента"), label("123 подписчика")), post("NSFW")))))
        assertNull(TelegramContent.extract(frame(Node("android.widget.EditText", "NSFW", isFocused = true))))
    }

    @Test fun searchOnlyChecksTheGlobalQueryAndIdentifiableChannels() {
        assertEquals(VerdictSource.KEYWORD, match(search("NSFW")))
        assertNull(match(search("книги", post("NSFW"), post("Письмо от бота: 100 подписчиков"))))
        assertNull(match(search("книги", post("NSFW, @somebot, 123 users"))))
        val item = post("NSFW, @somechannel, 8 931 422 подписчика")
        val global = frame(label("Глобальный поиск"))
        assertNull(match(search("книги", item)))
        assertNull(match(search("книги", global, frame(label("Сообщения")), item)))
        assertEquals(VerdictSource.KEYWORD, match(search("книги", global, item)))
        assertNull(match(search("книги", global, post("Компьютеры, @somebot, 20 users"))))
    }

    @Test fun changedPostAndSearchCannotReuseAPreviousDecision() {
        val old = TelegramContent.extract(channel("NSFW"))!!
        assertNotEquals(old, TelegramContent.extract(channel("новости")))
        assertNotEquals(old, TelegramContent.extract(search("NSFW")))
        assertNotEquals(old, TelegramContent.extract(channel("NSFW", "online")))
        assertEquals(old, TelegramContent.extract(channel("NSFW")))
    }

    @Test fun skipMixedScreensAndDrafts() {
        assertNull(TelegramContent.extract(frame(channel("новости"), channel("NSFW", "online"))))
        assertNull(TelegramContent.extract(frame(list(post("NSFW")),
            frame(label("Автор"), label("100 подписчиков")), frame(label("Контакт"), label("online")))))
        val tabs = list(Node("android.view.View", "Чаты"), Node("android.view.View", "Каналы"))
        val draft = Node("android.widget.EditText", "NSFW", isFocused = true)
        assertNull(TelegramContent.extract(frame(list(post("hello")), tabs, frame(label("Контакт"),label("online")), draft)))
        assertNull(TelegramContent.extract(frame(frame(tabs, list()), frame(list(post("hello")), draft))))
        assertNull(TelegramContent.extract(frame(channel("safe"), search("NSFW"))))
    }

    @Test fun keepPostBoundariesAndCheckStructuredLinksAlongsideOtherRows() {
        val header = frame(label("Новости"), label("100 подписчиков"))
        val posts = list(post("Проверяем слив"), post("Фото кухни"))
        assertNull(match(frame(posts, header), rule.copy(keywords = listOf("слив фото"))))
        val profile = frame(list(post("Новости"), Node("android.widget.FrameLayout", "t.me/examplechannel: Ссылка")), header)
        assertEquals(VerdictSource.PREFIX, match(profile, rule.copy(urlPrefixes = listOf("t.me/examplechannel"))))
    }
}
