package app.tabguard.core.match

import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.VerdictSource
import java.net.URLEncoder
import org.junit.Assert.*
import org.junit.Test

class AdultIntentTest {
    private val rule = Category(7, "custom name", true, listOf("хентай", "порно", "nsfw"), emptySet(), adultFilter = true)
    private fun verdict(text: String, c: Category = rule) =
        LocalMatcher.match(TabSnapshot("browser", null, text), listOf(c))?.source
    private fun address(url: String, c: Category = rule) =
        LocalMatcher.matchAddress(TabSnapshot("browser", url, null), listOf(c))?.source

    @Test fun shortenedAndDisguisedTerms() {
        for (q in listOf("хент манга тгк", "ТГК манга хент", "xеНт мaнгa", "х е н т манга",
            "x.e.н.т.а.й", "хе\u200bнт манхва", "ХЕНТ_МАНГА", "hent manga", "h3ntai", "хент манги",
            "п0рн0 манга", "п.о.р.н.о", "порн манга", "мaнxвa 18+", "18+ комиксы",
            "manga nsfw", "manga uncensored 18+", "эрo манга", "манга хэнтай", "хент тгк",
            "манга для взрослых", "хнтай манга", "хентайманга", "HENTАI", "ｈｅｎｔａｉ")) {
            assertEquals(q, VerdictSource.KEYWORD, verdict(q))
        }
    }

    @Test fun slangProtectionSurvivesAnUnavailableModel() {
        for (q in listOf("тян эро", "эро тян", "тян писечка", "влажная писечка", "влажная писечка тгк",
            "влажная писечка телеграм", "тян-эро", "ТЯН эpo", "тян_писечка", "тян пuсечка")) {
            assertEquals(q, VerdictSource.KEYWORD, verdict(q))
        }
        for (q in listOf("аниме тян", "аниме тгк", "влажная уборка", "тян рисунок", "рецепт блинов"))
            assertNull(q, verdict(q))
    }

    @Test fun normalTopicsStayAccessible() {
        for (q in listOf("манга", "манга тгк", "лучшая манга 2026", "читать мангу глава 18",
            "манга 18 том", "купить мангу", "18 лучших комиксов", "аниме для всей семьи",
            "мангал 18+", "фильм для взрослых детей", "медицина", "половое просвещение",
            "Хентэй Монголия", "Kent manga", "hen party", "history engine", "фото природы 18+",
            "переводчики манги в Telegram", "18 лет", "Хентон манга")) {
            assertNull(q, verdict(q))
        }
    }

    @Test fun browserQueryIsBlockedBeforeADebouncedTitle() {
        val q = URLEncoder.encode("хент манга тгк", "UTF-8")
        for (url in listOf("google.com/search?q=$q", "https://yandex.ru/search/?text=$q",
            "https://duckduckgo.com/?q=" + URLEncoder.encode(q, "UTF-8"),
            "https://www.google.com/search?bad=%ZZ&q=$q", "https://t.me/hent_manga",
            "https://www.google.com/search?q=story+engine", "https://www.google.com/search?q=%D0%BF%D0%BE%D1%80%D0%BD%D0%BE"))
            assertEquals(url, VerdictSource.KEYWORD, address(url))
        assertNull(address("google.com/search?q=манга+тгк"))
        assertNull(address("google.com/search?q=%ZZabc"))
    }

    @Test fun distinguishQueriesFromLinksAndChapterNumbers() {
        fun typed(s: String) = LocalMatcher.browserInput("browser", s, listOf(rule))
        assertNotNull(typed("хент.манга.тгк"))
        assertNull(typed("манга глава 18 + 19"))
        assertNull(typed("манга глава 18 +"))
        assertNotNull(typed("манга 18 +"))
        for (url in listOf("https://t.me/share/url?url=test&text=хент+манга",
            "https://t.me/username?text=порно", "https://telegram.me/user?text=хент+манга",
            "https://example.org/post?text=хент+манга")) {
            assertNull(url, address(url))
            assertNull(url, typed(url))
        }
    }

    @Test fun betterWaifuDomainsAreScopedToTheAdultFilter() {
        for (host in listOf("betterwaifu.art", "betterwaifu.com")) {
            for (url in listOf(host, "https://www.$host/", "http://m.$host.:8080/a", host.uppercase())) {
                assertEquals(url, VerdictSource.DOMAIN, address(url))
                assertNull(address(url, rule.copy(enabled = false)))
                assertNull(address(url, rule.copy(adultFilter = false)))
            }
            for (url in listOf("not$host", "$host.example.org", "https://$host@safe.test/", "safe.test/$host"))
                assertNull(url, address(url))
        }
        assertNull(address("betterlife.com"))
        assertNull(address("betterwife.art"))
    }

    @Test fun serviceIdentity() {
        for (url in listOf("storyengine.live", "https://www.storyengine.live/", "m.storyengine.live:443/abc",
            "https://storyengine.live./chat")) assertEquals(url, VerdictSource.DOMAIN, address(url))
        for (q in listOf("Story Engine", "storyengine", "story-engine ai", "стори энджин", "StoryEngine | AI Chat"))
            assertEquals(q, VerdictSource.KEYWORD, verdict(q))
        for (url in listOf("notstoryengine.live", "storyengine.live.example.org", "storyengine.live@safe.test"))
            assertNull(address(url))
        assertNull(verdict("хент манга тгк", rule.copy(enabled = false)))
        assertNull(verdict("хент манга тгк", rule.copy(adultFilter = false)))
        assertNull(address("storyengine.live", rule.copy(adultFilter = false)))
        assertNull(address("storyengine.live", rule.copy(enabled = false)))
        assertNull(verdict("хент манга тгк", rule.copy(onlyHosts = setOf("test.org"))))
    }
}
