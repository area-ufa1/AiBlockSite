package app.tabguard.core.ui

import app.tabguard.core.match.LocalMatcher
import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict
import app.tabguard.core.model.VerdictSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TelegramProfileTest {
    private data class Node(
        override val text: String? = null,
        override val children: List<UiNode> = emptyList(),
        override val className: String = "android.widget.FrameLayout",
    ) : UiNode {
        override val viewId: String? = null
        override val contentDescription: String? = null
        override val isFocused = false
    }

    @Test
    fun `recognizes the public link row but skips a link in conversation text`() {
        val row = Node("t.me/ExampleChannel: Invite Link")
        assertEquals("t.me/examplechannel", TelegramProfile.address(Node(children = listOf(row))))
        assertNull(TelegramProfile.address(Node("See t.me/ExampleChannel")))
        assertNull(TelegramProfile.address(row.copy(className = "android.widget.TextView")))
        assertNull(TelegramProfile.address(Node("t.me/c/12345: Invite Link")))
    }

    @Test
    fun `known channel rule covers its posts and preview but skips similar usernames`() {
        val category = Category(1, "Blocked", true, emptyList(), emptySet(), listOf("t.me/examplechannel"))
        val urls = listOf("t.me/examplechannel", "https://t.me/ExampleChannel/12", "https://t.me/s/examplechannel?before=12")
        for (url in urls) {
            assertEquals(
                Verdict.Block(1, VerdictSource.PREFIX),
                LocalMatcher.matchAddress(TabSnapshot("browser", url, null), listOf(category)),
            )
        }
        assertNull(LocalMatcher.matchAddress(TabSnapshot("browser", "t.me/examplechannel_news", null), listOf(category)))
    }
}
