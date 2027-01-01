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

    @Test fun exactDeniedChannelInGlobalSearchAndChannelIdentity() {
        val adult = rule.copy(adultFilter = true)
        for (query in listOf("PRGXXX", "@PrGxXx", "  @prgxxx  ", "＠ＰＲＧＸＸＸ", "prg\u200bxxx",
                "https://t.me/s/PRGXXX/3?single", "t.me/PRGXXX")) {
            assertEquals(query, VerdictSource.KEYWORD, match(search(query), adult))
        }
        val result = post("Some title, @PrGXXX, 8 931 подписчик")
        val global = frame(label("Глобальный поиск"))
        assertEquals(VerdictSource.KEYWORD, match(search("Some title", global, result), adult))
        assertNull(match(search("книги", global, result), adult))
        assertNull(match(search("prgx", global, result), adult))
        assertEquals(VerdictSource.KEYWORD, match(channel("photo", name = "PRGXXX"), adult))
        val profile = frame(list(Node("android.widget.FrameLayout", "t.me/PRGXXX: Ссылка")),
            frame(label("Some title"), label("120 subscribers")))
        assertEquals(VerdictSource.KEYWORD, match(profile, adult))
    }

    @Test fun channelIdentityNeverExpandsToOtherHandlesOrPrivateResults() {
        val adult = rule.copy(adultFilter = true)
        for (query in listOf("PRG", "@prgxx", "PRGXXXnews", "prgxxx_bot", "aPRGXXX", "@Telegram",
                "t.me/prgxxx2", "t.me/telegram?text=PRGXXX", "tg://resolve?domain=user&text=PRGXXX",
                "https://example.org/PRGXXX")) assertNull(query, match(search(query), adult))
        assertNull(match(search("книги", post("Some title, @PRGXXX, 8 931 подписчик")), adult))
        assertNull(match(search("книги", frame(label("Глобальный поиск")), post("A, @PRGXXX, online")), adult))
        assertNull(match(channel("фото", "online", "@PRGXXX"), adult))
        assertNull(match(channel("обычная новость", name = "PRGXXXnews"), adult))
        assertNull(match(search("PRGXXX"), rule))
        assertNull(match(search("PRGXXX"), adult.copy(enabled = false)))
        assertNull(match(search("PRGXXX"), adult.copy(onlyHosts = setOf("youtube.com"))))
    }

    @Test fun publicLinkOutranksDisplayNameAndPostsNeverActAsProfileLinks() {
        val adult = rule.copy(adultFilter = true)
        assertNull(match(channel("t.me/PRGXXX", name = "Новости"), adult))
        assertNull(match(channel("PRGXXX", name = "Новости"), adult))
        val other = frame(list(Node("android.widget.FrameLayout", "t.me/othername: Ссылка")),
            frame(label("PRGXXX"), label("120 subscribers")))
        assertNull(match(other, adult))
    }

    @Test fun onlyTheSameGlobalFieldCanBeCleared() {
        val live = search("@PRGXXX")
        val field = live.children.last()
        val another = search("@PRGXXX").children.last()
        assertTrue(TelegramContent.sameSearch(live, "@PRGXXX") { it === field })
        assertFalse(TelegramContent.sameSearch(live, "@PRGXXX") { it === another })
        assertFalse(TelegramContent.sameSearch(live, "PRGXXX") { it === field })
        assertFalse(TelegramContent.sameSearch(search("@PRGXXX"), "@PRGXXX") { it === field })
        assertFalse(TelegramContent.sameSearch(frame(field as Node), "@PRGXXX") { true })
        assertFalse(TelegramContent.sameSearch(channel("@PRGXXX", "online"), "@PRGXXX") { true })
    }

    @Test fun neutralFilmLabelsDoNotBecomeModelTriggersAfterRemovingAgeMarkers() {
        val adult = rule.copy(adultFilter = true)
        val seen = mutableListOf<String>()
        // The bundled model overestimates the isolated word left after stripping a rating.
        val model = app.tabguard.core.match.NeuralFilter {
            seen.add(it)
            if (it.startsWith("Фильм")) 0.85 else 0.01
        }
        for (body in listOf("Фильм 18+", "Фильм 🔞", "Фильм", "Фильм недели 18+")) {
            val screen = TelegramContent.extract(channel(body))!!
            assertNull(body, screen.matchContent(listOf(adult), model))
        }
        assertEquals(setOf("Новости"), seen.toSet())
        val ambiguous = TelegramContent.extract(channel("Фильм для взрослых"))!!
        assertEquals(VerdictSource.NEURAL, ambiguous.matchContent(listOf(adult), model)?.source)
        assertEquals(VerdictSource.KEYWORD, match(channel("Фильм 18+ нюдсы"), adult))
        assertEquals(VerdictSource.KEYWORD, match(channel("пост", name = "Фильм 18+"), adult))
    }

    @Test fun educationalAudienceRatingPreservesOtherRulesAndScoring() {
        val adult = rule.copy(adultFilter = true, keywords = rule.keywords + listOf("для взрослых 18", "слив видео"))
        val generic = "Приват обсуждали на лекции по безопасности паролей для взрослых 18+"
        for (body in listOf(generic, "Курсы английского для взрослых 18+", "Семинар для взрослых 18+",
                "Половое просвещение для взрослых 18+", "Медицина для взрослых 18+"))
            assertNull(body, match(channel(body), adult))
        for (body in listOf("Фильм для взрослых 18+", "Курсы для взрослых 18+ слив видео",
                "Лекция для взрослых 18+ нюдсы"))
            assertEquals(body, VerdictSource.KEYWORD, match(channel(body), adult))
        assertEquals(VerdictSource.DOMAIN, match(channel("$generic https://blocked.invalid"), adult))
        assertEquals(VerdictSource.KEYWORD, match(channel("текст", name = "Курсы для взрослых 18+"), adult))
        val screen = TelegramContent.extract(channel(generic))!!
        val custom = rule.copy(id = 2, keywords = listOf("для взрослых 18"))
        assertEquals(2L, screen.match(listOf(adult, custom))?.categoryId)
        val model = app.tabguard.core.match.NeuralFilter { if ("паролей" in it) 0.85 else 0.1 }
        assertEquals(VerdictSource.NEURAL, screen.matchContent(listOf(adult), model)?.source)
    }

    @Test fun expressionsAreNotAgeMarkedTitles() {
        val adult = rule.copy(adultFilter = true)
        for (title in listOf("Алгебра 18 + (19)", "18 + x = 32", "18 + у = 27", "18+3", "Глава 18 +"))
            assertNull(title, match(channel("Задачи", name = title), adult))
        for (title in listOf("Клуб18+", "Фото (18+)", "Кино 18+ HD", "18+ Новости", "18+ (канал)"))
            assertEquals(title, VerdictSource.KEYWORD, match(channel("текст", name = title), adult))
    }

    @Test fun utilityAndNewsSensesAreNotSexualContext() {
        val adult = rule.copy(adultFilter = true)
        for (body in listOf("Горячий слив воды", "Слив данных пользователей. Премьера фильма 18+",
                "Новости без цензуры 18+", "Политика без цензуры 🔞", "Горячие сливы из сада",
                "Слив базы данных 18+", "Приват. Новости 🔞", "Интимная гигиена 18+",
                "Приват обсуждали на лекции по безопасности паролей для взрослых 18+"))
            assertNull(body, match(channel(body), adult))
        for (body in listOf("горячие сливы", "приват 🔞", "18+ без цензуры", "новости. интим 🔞"))
            assertEquals(body, VerdictSource.KEYWORD, match(channel(body), adult))
    }

    @Test fun independentTitleAndPostCuesSurviveOrdinaryLinks() {
        val adult = rule.copy(adultFilter = true)
        for (link in listOf("https://test.me/article?single", "https://t.me/other?single",
                "https://telegram.me:443/test?t=3", "tg://resolve?domain=other")) {
            assertEquals(link, VerdictSource.KEYWORD, match(channel("Фото", name = "Новости $link 🔞"), adult))
            assertEquals(link, VerdictSource.KEYWORD, match(channel("$link — приват 🔞"), adult))
        }
    }

    @Test fun linkPayloadIsExcludedOnPortAndSearchRoutesButDomainIsStillChecked() {
        val adult = rule.copy(adultFilter = true)
        for (link in listOf("https://example.org:443/post?text=нюдсы", "https://example.org:443/path#нюдсы",
                "https://example.org/search?text=nsfw", "https://www.google.com/search?q=nsfw",
                "https://t.me:443/other?text=пример приват 🔞", "tg://resolve?domain=other&text=пример приват 🔞")) {
            assertNull(link, match(search(link), adult))
            assertNull(link, match(channel("Фото", name = link), adult))
            assertNull(link, match(channel(link), adult))
        }
        assertEquals(VerdictSource.DOMAIN, match(channel("https://blocked.invalid:443/path?text=пример"), adult))
        assertEquals(VerdictSource.PREFIX, match(channel("https://t.me/othernews?single"),
            rule.copy(urlPrefixes = listOf("t.me/othernews"))))
    }

    @Test fun linkPayloadOnAPortNeverEntersLocalModel() {
        val seen = mutableListOf<String>()
        val model = app.tabguard.core.match.NeuralFilter { seen.add(it); 0.0 }
        val page = channel("https://example.org:443/post?text=скрытыйфрагмент")
        assertNull(TelegramContent.extract(page)!!.matchContent(listOf(rule.copy(adultFilter = true)), model))
        assertTrue(seen.isNotEmpty())
        assertTrue(seen.all { it == "Новости" })
    }

    @Test fun linkParametersNeverSupplyCuesOrNeuralInput() {
        val adult = rule.copy(adultFilter = true)
        val seen = mutableListOf<String>()
        val model = app.tabguard.core.match.NeuralFilter { seen.add(it); 0.0 }
        for (url in listOf("https://example.org/post?text=приват+🔞", "example.org/u#нюдсы",
                "https://t.me/share/url?text=отчёт приват 🔞", "tg://resolve?domain=user&text=отчёт приват 🔞")) {
            assertNull(url, match(search(url), adult))
            assertNull(url, TelegramContent.extract(channel(url))!!.matchContent(listOf(adult), model))
            assertNull(url, match(channel("фото", name = url), adult))
        }
        assertTrue(seen.all { it == "Новости" })
        assertEquals(VerdictSource.DOMAIN, match(channel("https://blocked.invalid/post?text=приват+🔞"), adult))
        assertEquals(VerdictSource.KEYWORD, match(channel("приват 🔞 https://example.org"), adult))
    }

    @Test fun ageBadgeIsDecisiveOnlyForTheChannelTitle() {
        val adult = rule.copy(adultFilter = true)
        for (name in listOf("Новости 🔞", "Кино 18+", "Музыка １８＋", "Спорт 1\u200b8 +", "Фото (18+)", "Клуб18+")) {
            assertEquals(name, VerdictSource.KEYWORD, match(channel("текст", name = name), adult))
        }
        val profile = frame(list(Node("android.widget.FrameLayout", "t.me/othername: Ссылка")),
            frame(label("Новости 🔞"), label("30 subscribers")))
        assertEquals(VerdictSource.KEYWORD, match(profile, adult))
        for (text in listOf("Фильм 18+", "Фильм 🔞", "18 + 19", "Медицина 18+", "Половое просвещение 18+",
                "🔞", "Новости 18+", "Персики 🍑", "Фотографии природы 18+")) {
            assertNull(text, match(channel(text), adult))
        }
        for (name in listOf("Арифметика 18 + 19", "Глава 18 +", "118+", "18 лет", "Кино 🍿"))
            assertNull(name, match(channel("текст", name = name), adult))
        assertNull(match(channel("Ссылка t.me/share/url?text=Новости🔞"), adult))
    }

    @Test fun ageMarkedPublicResultsRequireExactIdentityAndDoNotPolluteScoring() {
        val adult = rule.copy(adultFilter = true)
        val global = frame(label("Глобальный поиск"))
        val row = post("Кино 🔞, @kino123, 55 subscribers")
        for (query in listOf("@KINO123", "kino123", "Кино 🔞", "t.me/kino123", "https://t.me/kino123/9"))
            assertEquals(query, VerdictSource.KEYWORD, match(search(query, global, row), adult))
        for (query in listOf("книги", "kino", "@kino1234", "Кино", "18+", "🔞")) {
            assertNull(query, match(search(query, global, row), adult))
        }
        val seen = mutableListOf<String>()
        val model = app.tabguard.core.match.NeuralFilter { seen.add(it); 0.99 }
        val unrelated = TelegramContent.extract(search("книги", global, row))!!
        assertNull(unrelated.matchContent(listOf(adult), model))
        assertTrue(seen.isEmpty())
        val target = TelegramContent.extract(search("kino123", global, row))!!
        assertEquals(VerdictSource.KEYWORD, target.matchContent(listOf(adult), model)?.source)
        assertTrue(seen.isEmpty())
        assertNull(match(search("🔞", global, post("🔞, @kino123, 55 subscribers")), adult))
        assertNull(match(search("книги", global, post("Манга 18+, @kino123, 55 subscribers")), adult))
    }

    @Test fun maskedExplicitTermsAndLocalContextAreMatchedPerFragment() {
        val adult = rule.copy(adultFilter = true)
        for (text in listOf("п0pн0видео", "п о р н о", "p.0.r.n", "пop\u200bнo", "н.ю.д.с.ы",
                "нЮдcы", "эр0тuка", "n_s_f_w", "приват 🔞", "сливы 18+", "интим 🔞", "без цензуры 18+",
                "горячие сливы", "приват 🍑💦", "nudes", "s3xtape", "🔞🍆💦")) {
            assertEquals(text, VerdictSource.KEYWORD, match(channel(text), adult))
            assertEquals(text, VerdictSource.KEYWORD, match(search(text), adult))
        }
        val about = Node("org.telegram.ui.Cells.AboutLinkCell", contentDescription = "приват 🔞")
        assertEquals(VerdictSource.KEYWORD, match(frame(list(about), frame(label("Кино"), label("55 subscribers"))), adult))
        for (text in listOf("приват", "приватность 18+", "сливы", "горячий чай", "Кулинария 🍆", "🍑💦",
                "фильм без цензуры", "история кино 18+", "нюдовый макияж", "Полезное видео",
                "половое воспитание", "неврология", "спортивное питание", "спорт новости",
                "t.me/share/url?text=нюдсы", "tg://resolve?domain=user&text=нюдсы")) {
            assertNull(text, match(channel(text), adult))
        }
        val split = frame(list(post("приват"), post("🔞")), frame(label("Канал"), label("45 подписчиков")))
        assertNull(match(split, adult))
    }

    @Test fun telegramCuesRespectScopeAndPrivacyAndKeepTheModel() {
        val adult = rule.copy(adultFilter = true)
        val marked = channel("нюдсы", name = "Кино 🔞")
        for (c in listOf(rule, adult.copy(enabled = false), adult.copy(onlyHosts = setOf("youtube.com"))))
            assertNull(match(marked, c))
        for (status in listOf("online", "в сети", "бот", "80 участников", "10 members"))
            assertNull(TelegramContent.extract(channel("нюдсы", status, "🔞")))
        assertNull(match(search("кино", post("Кино 🔞, @kino123, 55 subscribers")), adult))
        assertNull(match(search("kino123", frame(label("Global search")), post("Кино 🔞, @kino123, online")), adult))
        val model = app.tabguard.core.match.NeuralFilter { if (it == "неоднозначная фраза") 0.90 else 0.0 }
        val screen = TelegramContent.extract(channel("неоднозначная фраза"))!!
        assertEquals(VerdictSource.NEURAL, screen.matchContent(listOf(adult), model)?.source)
    }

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
