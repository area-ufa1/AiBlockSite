package app.tabguard.service

import app.tabguard.core.classify.Classifier
import app.tabguard.core.match.NeuralFilter
import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict
import app.tabguard.core.model.VerdictSource
import app.tabguard.core.pipeline.TabPipeline
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TypedQueryTest {
    private val rules = listOf(Category(1, "adult", true, listOf("порн", "хентай"), emptySet(), adultFilter = true))
    private val apps = listOf("com.android.chrome", "com.yandex.browser", "org.telegram.messenger")
    private val scored = mutableListOf<String>()
    private val model = NeuralFilter { scored.add(it); if (it in setOf("пор", "хен")) 0.96 else 0.0 }

    @Test fun typingThroughPrefixesScoresOnlyTheCompletedWord() = runTest {
        for (pkg in apps) for ((prefix, word) in listOf("пор" to "порт", "хен" to "хендай")) {
            val check = ScreenCheck<String>(this)
            val tab = TabSnapshot(pkg, null, null, 10)
            val hits = mutableListOf<String>()
            fun type(text: String) = check.submit(tab, text) {
                if (checkTypedQuery(pkg, text, rules, model) != null) hits.add(text)
            }
            scored.clear()
            type(prefix)
            advanceTimeBy(650)
            type(word)
            advanceTimeBy(699)
            assertTrue(scored.isEmpty())
            advanceTimeBy(1)
            runCurrent()
            assertEquals(listOf(word), scored)
            assertTrue(hits.isEmpty())
        }
    }

    @Test fun duplicateEventsDoNotPostponeTheDeadline() = runTest {
        for (pkg in apps) {
            val tab = TabSnapshot(pkg, null, null, 10)
            val check = ScreenCheck<String>(this)
            val hits = mutableListOf<VerdictSource>()
            repeat(7) {
                check.submit(tab, "пор") { checkTypedQuery(pkg, "пор", rules, model)?.let { hits.add(it.source) } }
                advanceTimeBy(100)
            }
            assertTrue(hits.isEmpty())
            runCurrent()
            assertEquals(listOf(VerdictSource.NEURAL), hits)
        }
    }

    @Test fun leavingAndReturningToSameFieldStartsAFreshPause() = runTest {
        val tab = TabSnapshot(apps.first(), null, null, 10)
        val check = ScreenCheck<String>(this)
        fun type() = check.submit(tab, "пор") { checkTypedQuery(tab.packageName, "пор", rules, model) }
        type()
        advanceTimeBy(650)
        check.cancel()
        type()
        advanceTimeBy(699)
        assertTrue(scored.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("пор"), scored)
    }

    @Test fun explicitRulesBypassTheWait() = runTest {
        for (pkg in apps) for (text in listOf("порно", "хентай", "тян эро")) {
            assertEquals(VerdictSource.KEYWORD, checkTypedQuery(pkg, text, rules, model)?.source)
        }
        assertEquals(0L, testScheduler.currentTime)
        assertTrue(scored.isEmpty())
    }

    @Test fun submittingSearchCancelsDraftAndChecksThePageImmediately() = runTest {
        val tab = TabSnapshot(apps.first(), null, null, 10)
        val draft = ScreenCheck<String>(this)
        val hits = mutableListOf<VerdictSource>()
        draft.submit(tab, "хен") { checkTypedQuery(tab.packageName, "хен", rules, model)?.let { hits.add(it.source) } }
        advanceTimeBy(50)
        draft.cancel()
        val pipeline = TabPipeline(backgroundScope, Classifier { _, _ -> Verdict.Allow }, { rules },
            { _, block -> hits.add(block.source) }, extraAddressCheck = model::address)
        pipeline.submit(tab.copy(url = "https://www.google.com/search?q=%D1%85%D0%B5%D0%BD"))
        runCurrent()
        assertEquals(listOf(VerdictSource.NEURAL), hits)
        advanceTimeBy(1000)
        assertEquals(listOf("хен"), scored)
    }
}
