package app.tabguard.core.match

import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.VerdictSource
import app.tabguard.core.ui.TelegramContent
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class NeuralFilterTest {
    private val adult = Category(4, "renamed", true, listOf("порно"), emptySet(), adultFilter = true)
    private val rules = listOf(adult)
    private val calls = mutableListOf<String>()
    private val model = NeuralFilter { text -> calls += text; if ("пример" in text) 0.70 else 0.69 }

    @Test fun modelAddsDecisionsWithoutOverridingRules() {
        assertEquals(VerdictSource.NEURAL, model.input("browser", "пример текста", rules)?.source)
        assertNull(model.input("browser", "аниме тгк", rules))
        calls.clear()
        assertEquals(VerdictSource.KEYWORD, model.input("browser", "тян эро", rules)?.source)
        for (c in listOf(adult.copy(enabled=false), adult.copy(adultFilter=false), adult.copy(onlyHosts=setOf("example.org"))))
            assertNull(model.input("browser","пример текста",listOf(c)))
        assertTrue(calls.isEmpty())
    }

    @Test fun onlyDecodedTermsNeverDraftOrURLParameters() {
        fun url(s: String) = TabSnapshot("browser",s,null)
        assertNotNull(model.address(url("https://google.com/search?q=пример+текста&key=secret"),rules))
        assertEquals(listOf("пример текста"),calls)
        calls.clear()
        for(s in listOf("https://t.me/user?text=пример+текста","tg://resolve?domain=user&text=пример",
            "https://example.org/post?text=пример","https://claude.ai/search?q=пример"))
            assertNull(model.input("browser",s,rules))
        assertTrue(calls.isEmpty())
    }

    @Test fun telegramLinesAreIndependentAndDraftParametersAreNeverScored() {
        val screen = TelegramContent.Screen(false,listOf("Мир книг","Фото https://t.me/user?text=черновик","пример подписи"))
        assertEquals(VerdictSource.NEURAL,screen.match(rules,model)?.source)
        assertTrue(calls.none { "черновик" in it || "https" in it || "книг Фото" in it })
        calls.clear()
        assertEquals(VerdictSource.KEYWORD, TelegramContent.Screen(false,listOf("пример названия","порно")).match(rules,model)?.source)
        assertTrue(calls.isEmpty())
    }

    @Test fun nestedAndPastedDraftLinksAreIgnored() {
        for (q in listOf("см. https://t.me/user?text=пример+порно",
            "https://google.com/search?q=https%3A%2F%2Ft.me%2Fuser%3Ftext%3Dпример%2Bпорно",
            "https://google.com/search?q=https://t.me/user?text=пример",
            "ссылка tg://resolve?domain=user&text=пример")) {
            assertNull(model.input("browser",q,rules))
        }
        assertTrue(calls.none { "пример" in it })
    }

    @Test fun medicalContextAndFailures() {
        val high = NeuralFilter { 0.99 }
        for (q in listOf("половое воспитание", "женское здоровье тгк","половое просвещение", "консультация гинеколога"))
            assertNull(high.input("browser",q,rules))
        assertNotNull(high.input("browser","половое воспитание тян эро",rules))
        assertNull(NeuralFilter { error("model unavailable") }.input("browser","обычный текст",rules))
        assertThrows(CancellationException::class.java) {
            NeuralFilter { throw CancellationException() }.input("browser","пример текста",rules)
        }
    }

    @Test fun greedySubwordsAndBounds() {
        val vocab = listOf("[PAD]", "[UNK]", "[CLS]", "[SEP]", "тя", "##н", "эро", "!", "Т", "##ян")
        val tokenizer = WordPiece(vocab)
        assertArrayEquals(longArrayOf(2,4,5,6,7,3),tokenizer.encode("тян эро!"))
        assertArrayEquals(longArrayOf(2,8,9,1,3),tokenizer.encode("Тян неизвестно"))
        assertTrue(tokenizer.encode("эро ".repeat(1000)).size <= 64)
    }
}
