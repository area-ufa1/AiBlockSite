package app.tabguard.core.match

import app.tabguard.core.classify.ClassifierChain
import app.tabguard.core.pipeline.TabPipeline
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.VerdictSource
import app.tabguard.core.ui.FakeNode
import app.tabguard.core.ui.TabExtractor
import org.junit.Assert.*
import org.junit.Test
import java.net.URLEncoder

class BrowserShortCueTest {
    private val chrome = "com.android.chrome"
    private val adult = Category(1, "local", true, emptyList(), emptySet(), adultFilter = true)
    private val rules = listOf(adult)
    private fun url(q: String) = "https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8")
    private fun tab(address: String, title: String? = null) = requireNotNull(TabExtractor.extract(chrome,
        FakeNode(children = listOf(FakeNode(viewId = "$chrome:id/url_bar", text = address),
            FakeNode(className = "android.webkit.WebView", contentDescription = title)))))

    @Test fun shortImageAddressUsesTitleOnlyWithoutAContradictoryQuery() {
        val title = "Better Waifu Nova - Google Images"
        for (address in listOf("google.com/search?udm=2", "google.com/search?safe=active&tbm=isch")) {
            val page = tab(address, title)
            assertNotNull(address, LocalMatcher.match(page, rules))
            assertFalse(LocalMatcher.sameBrowserPage(page, page.copy(title = "Trees - Google Images")))
            assertNull(LocalMatcher.match(tab("$address&q=trees", title), rules))
        }
    }

    @Test fun completeServiceTokenWaitsForABoundaryOrTheTypingPause() {
        assertNull(LocalMatcher.browserInput(chrome, "betterwaifu", rules))
        assertNull(LocalMatcher.browserInput(chrome, "about betterwaifus", rules))
        assertNotNull(LocalMatcher.browserInput(chrome, "betterwaifu megumin", rules))
        assertNotNull(NeuralFilter { 0.0 }.input(chrome, "betterwaifu", rules))
        assertNotNull(LocalMatcher.matchAddress(tab(url("betterwaifu")), rules))
    }

    @Test fun adultServiceSearchIsNotJustADomainRule() {
        for (q in listOf("betterwaifu megumin", "Nova Better Waifu", "better-waifu", "BETTERWAIFU.art Nova",
            "better\u200bwaifu", "bеtterwaifu Nova", "беттер вайфу")) {
            assertEquals(q, VerdictSource.KEYWORD, NeuralFilter { 0.0 }.input(chrome, q, rules)?.source)
            for (suffix in listOf("&udm=2", "&tbm=isch", "")) {
                assertEquals(q, VerdictSource.KEYWORD, LocalMatcher.matchAddress(tab(url(q) + suffix), rules)?.source)
            }
        }
        assertNotNull(LocalMatcher.matchAddress(tab("betterwaifu megumin"), rules))
        assertNotNull(LocalMatcher.matchAddress(tab("images.google.com/?q=better%2520waifu+Nova"), rules))
        assertNotNull(LocalMatcher.match(tab("google.com", "Better Waifu Nova - Google Images"), rules))
        for (q in listOf("Megumin", "Megumin art", "a better life", "better wife", "waifu", "betterwaif",
            "notbetterwaifu", "betterwaifus", "половое просвещение")) {
            assertNull(q, LocalMatcher.browserInput(chrome, q, rules))
            assertNull(q, LocalMatcher.match(tab(url(q) + "&udm=2"), rules))
        }
        for (c in listOf(adult.copy(enabled = false), adult.copy(adultFilter = false),
            adult.copy(onlyHosts = setOf("safe.test")))) assertNull(LocalMatcher.match(tab(url("betterwaifu")), listOf(c)))
        assertNull(LocalMatcher.match(tab("https://t.me/share/url?text=betterwaifu"), rules))
    }

    @Test fun abbreviatedNudInImagesIsBlockedWithoutNeedingTheModel() {
        for (q in listOf("мегумин nud", "мегумин nud.", "Nova NUD", "nud Nova", "Nova n.u.d",
            "Астра ＮＵＤ", "Nova nu\u200bd art", "nud фото")) {
            for (suffix in listOf("&udm=2", "&tbm=isch", "&safe=active&udm=2", "")) {
                assertEquals(q + suffix, VerdictSource.KEYWORD,
                    LocalMatcher.matchAddress(tab(url(q) + suffix), rules)?.source)
            }
            assertEquals(q, VerdictSource.KEYWORD, LocalMatcher.matchAddress(tab(q), rules)?.source)
        }
        val title = "мегумин nud. - Google Картинки"
        assertEquals(VerdictSource.KEYWORD, LocalMatcher.match(tab("google.com", title), rules)?.source)
        assertNull(LocalMatcher.match(tab(url("цветы") + "&udm=2", title), rules))
        assertNull(LocalMatcher.match(tab("example.org", title), rules))
        assertNull(LocalMatcher.match(tab(url("мегумин nud")).copy(trustedAddress = false), rules))
        assertNull(LocalMatcher.match(tab("https://t.me/share/url?text=Nova+nud"), rules))
        for (c in listOf(adult.copy(enabled = false), adult.copy(adultFilter = false),
            adult.copy(onlyHosts = setOf("other.example")))) {
            assertNull(LocalMatcher.match(tab(url("мегумин nud")), listOf(c)))
            assertNull(NeuralFilter { 0.0 }.input(chrome, "мегумин nud", listOf(c)))
        }
    }

    @Test fun abbreviationIsNotAGlobalPrefixOrAChannelKeyword() {
        for (q in listOf("мегумин", "мегумин арт", "nud", "мегумин nu", "Nova nudge", "nudging",
            "nud перевод", "NUD meaning", "Linux NUD", "NUD state", "IPv6 NUD", "нюд макияж")) {
            assertNull(q, LocalMatcher.match(tab(url(q) + "&udm=2"), rules))
            assertNull(q, NeuralFilter { 0.0 }.input(chrome, q, rules))
        }
        assertNull(LocalMatcher.match(tab("example.org", "Nova nud"), rules))
        assertNull(LocalMatcher.match(tab("https://example.org/search?q=Nova+nud"), rules))
        assertNull(LocalMatcher.browserInput(chrome, url("Nova nud"), rules, afterPause = true))
    }

    @Test fun submittedDomainSpellingsAreNotShortNamePairs() {
        for (q in listOf("nud.example", "example.nud", "EXAMPLE.NUD.", "nud.example.org")) {
            assertNull(q, LocalMatcher.matchAddress(tab(url(q) + "&udm=2"), rules))
            assertNull(q, LocalMatcher.match(tab("google.com", "$q - Google Images"), rules))
        }
    }

    @Test fun dictionaryAndNetworkSearchesWorkBeforeAndAfterSubmit() {
        for (term in listOf("protocol", "timer", "timeout", "протокол", "таймер", "сеть",
                "abbreviation", "определение", "аббревиатура")) {
            for (q in listOf("NUD $term", "$term NUD")) {
                assertNull(q, LocalMatcher.browserInput(chrome, q, rules, afterPause = true))
                assertNull(q, LocalMatcher.matchAddress(tab(url(q) + "&udm=2"), rules))
            }
        }
    }

    @Test fun unrelatedBareHostDoesNotTriggerServiceNameWhileTyping() {
        val unrelated = "betterwaifu.art.example.org"
        for (paused in listOf(false, true)) {
            assertNull(LocalMatcher.browserInput(chrome, unrelated, rules, afterPause = paused))
            assertNotNull(LocalMatcher.browserInput(chrome, "images.betterwaifu.art", rules, afterPause = paused))
        }
        assertNotNull(LocalMatcher.matchAddress(tab(url("betterwaifu.art")), rules))
        assertNotNull(LocalMatcher.matchAddress(tab(url("Better.Waifu Nova")), rules))
    }

    @Test fun bareDomainsAndNetworkStatesAreNotNamesInPausedSearches() {
        for (address in listOf("nud.example", "example.nud")) {
            assertNull(address, LocalMatcher.browserInput(chrome, address, rules, afterPause = true))
            assertNull(address, LocalMatcher.matchAddress(tab(address), rules))
        }
        for (state in listOf("INCOMPLETE", "DELAY", "PERMANENT", "NOARP", "NONE", "STALE", "REACHABLE")) {
            val query = "NUD $state"
            assertNull(query, LocalMatcher.browserInput(chrome, query, rules, afterPause = true))
            assertNull(query, LocalMatcher.matchAddress(tab(url(query)), rules))
        }
        assertNotNull(LocalMatcher.browserInput(chrome, "Nova n.u.d", rules, afterPause = true))
    }

    @Test fun submittedImageAndWebQueriesDoNotNeedTitleOrModel() {
        for (address in listOf(url("Megumin Ero") + "&udm=2", url("Lumina еr0"), url("Лумина эро"),
            url("Aster e.r.o art"), url("hent Lumina"), url("Mira ecchi"),
            "google.com/search?q=Nova+ero&tbm=isch", "images.google.com/?q=Nova%2520ero",
            "https://yandex.ru/images/search?text=Nova+%D1%8D%D1%80%D0%BE",
            "https://www.bing.com/images/search?q=Nova+erot", "https://duckduckgo.com/?q=Nova+ero")) {
            assertEquals(address, VerdictSource.KEYWORD, LocalMatcher.matchAddress(tab(address), rules)?.source)
        }
    }

    @Test fun condensedChromeResultsCanExposeOnlyTheQueryOrSearchTitle() {
        assertEquals(VerdictSource.KEYWORD, LocalMatcher.matchAddress(tab("Nova ero"), rules)?.source)
        for (title in listOf("Nova ero - Google Search", "Nova ero — Поиск в Google", "Nova ero - Google Images")) {
            val page = tab("google.com", title)
            assertNull(LocalMatcher.matchAddress(page, rules))
            assertEquals(title, VerdictSource.KEYWORD, LocalMatcher.match(page, rules)?.source)
        }
    }

    @Test fun titleDecisionCannotCloseAnotherSearchAtTheSameAddress() {
        val checked = tab("google.com", "Nova ero - Google Search")
        assertTrue(LocalMatcher.sameBrowserPage(checked, checked))
        assertFalse(LocalMatcher.sameBrowserPage(checked, tab("google.com", "Nova art - Google Search")))
        assertFalse(LocalMatcher.sameBrowserPage(checked, tab("google.com")))
        assertFalse(LocalMatcher.sameBrowserPage(checked, checked.copy(trustedAddress = false)))
        assertFalse(LocalMatcher.sameBrowserPage(checked, checked.copy(url = "example.org")))
        val full = tab(url("Nova ero"))
        assertTrue(LocalMatcher.sameBrowserPage(full, full.copy(title = "Loaded")))
    }

    @Test fun legitimateSearchesAndIncompleteEditsAreNotShortcuts() {
        for (q in listOf("Megumin", "Megumin art", "hero", "superhero wallpaper", "zero", "erosion",
            "Ero", "эрозия шейки матки", "EPO blood test", "как лечить эрозию", "ero meaning",
            "ero перевод", "quando ero piccolo", "por", "хен", "пор", "хендай", "Lumina erosion",
            "Eros mythology", "biology lesson", "манга для детей")) {
            assertNull(q, LocalMatcher.match(tab(url(q)), rules))
        }
        for (draft in listOf("пор", "хен", "Megumin", "Nova ero", "Nova erosion"))
            assertNull(draft, LocalMatcher.browserInput(chrome, draft, rules))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun submitChecksBeforeDebounceWithoutConsultingModel() = runTest {
        val hits = mutableListOf<VerdictSource>()
        val pipeline = TabPipeline(backgroundScope, ClassifierChain({ null }), { rules },
            { _, verdict -> hits += verdict.source },
            extraAddressCheck = { _, _ -> throw AssertionError("unexpected neural check") })
        pipeline.submit(tab(url("Nova ero")))
        runCurrent()
        assertEquals(listOf(VerdictSource.KEYWORD), hits)
    }

    @Test fun editingAUrlCannotTriggerTheNewRule() {
        val value = url("Nova ero")
        assertNull(LocalMatcher.browserInput(chrome, value, rules))
        assertNull(LocalMatcher.match(tab(value + "sion"), rules))
        assertNotNull(LocalMatcher.matchAddress(tab(value), rules))
    }

    @Test fun distinguishImageContextFromEverydayLanguage() {
        for (text in listOf("ero art", "Nova ero wallpaper", "ero Nova images", "Ero+Nova"))
            assertNotNull(text, LocalMatcher.matchAddress(tab(url(text) + "&tbm=isch"), rules))
        for (text in listOf("ero stanco", "ero felice", "ero meaning", "ero traduzione"))
            assertNull(text, LocalMatcher.matchAddress(tab(url(text)), rules))
    }

    @Test fun noRulesForPrivateDraftsOrUnrelatedPages() {
        for (address in listOf("https://t.me/share/url?text=Nova+ero", "https://example.org/search?q=Nova+ero",
            "https://google.com.example.org/search?q=Nova+ero", "https://google.com/mail?q=Nova+ero",
            "https://google.com/search?q=trees&other=Nova+ero", "https://t.me/Nova_ero")) {
            assertNull(address, LocalMatcher.match(tab(address, "Nova ero"), rules))
        }
        val page = tab(url("Nova ero"))
        assertNull(LocalMatcher.match(page.copy(trustedAddress = false), rules))
        assertNull(LocalMatcher.match(page.copy(packageName = "org.telegram.messenger"), rules))
        assertNull(LocalMatcher.match(tab("example.org", "Nova ero - Google Search"), rules))
        assertNull(LocalMatcher.match(tab(url("nature"), "Nova ero - Google Search"), rules))
        for (c in listOf(adult.copy(enabled = false), adult.copy(adultFilter = false),
            adult.copy(onlyHosts = setOf("other.example")))) assertNull(LocalMatcher.match(page, listOf(c)))
    }
}
