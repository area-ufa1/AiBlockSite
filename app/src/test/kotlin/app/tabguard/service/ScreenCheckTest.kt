package app.tabguard.service

import app.tabguard.core.model.TabSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenCheckTest {
    @Test fun sameWindowAndTextInADifferentFieldStartsANewDeadline() = runTest {
        val check = ScreenCheck<String>(this)
        val tab = TabSnapshot("org.telegram.messenger", null, null, 10)
        val hits = mutableListOf<String>()
        fun submit(field: String) = check.submit(tab, "18+", source = field) {
            delay(700)
            hits.add(field)
        }
        submit("A")
        delay(699)
        submit("B")
        delay(2)
        assertEquals(emptyList<String>(), hits)
        submit("B")
        delay(699)
        assertEquals(listOf("B"), hits)
    }

    @Test fun identicalEventsDoNotStarveChecksAndNewScreensCancelStaleWork() = runTest {
        val check = ScreenCheck<String>(this)
        val tab = TabSnapshot("app", null, null, 10)
        val hits = mutableListOf<String>()
        repeat(6) {
            check.submit(tab, "channel") { delay(50); hits.add("channel") }
            delay(10)
        }
        assertEquals(listOf("channel"), hits)
        check.submit(tab, "new") { delay(50); hits.add("stale") }
        delay(10)
        check.submit(tab.copy(windowId=11), "new") { hits.add("current") }
        delay(60)
        check.submit(tab,"draft") { delay(50); hits.add("draft") }
        delay(10)
        check.cancel()
        delay(60)
        assertEquals(listOf("channel", "current"), hits)
    }
}
