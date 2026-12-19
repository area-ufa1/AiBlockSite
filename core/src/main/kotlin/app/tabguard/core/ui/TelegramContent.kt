package app.tabguard.core.ui

import app.tabguard.core.match.LocalMatcher
import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict

/** Transient accessibility text from Telegram. Never stored in the database or logged. */
object TelegramContent {
    private const val LIST = "androidx.recyclerview.widget.RecyclerView"
    private const val FRAME = "android.widget.FrameLayout"
    private const val LABEL = "android.widget.TextView"
    private const val ROW = "android.view.ViewGroup"
    private const val COUNT = """\d[\d.,\s\u00a0\u202f]*[kmbкм]?\s*(?:подписчик(?:а|ов)?|subscribers?)"""
    private val subscribers = Regex(COUNT, RegexOption.IGNORE_CASE)
    private val channelResult = Regex(""",\s*@[a-z0-9_]{4,32},\s*$COUNT$""", RegexOption.IGNORE_CASE)
    private val links = Regex("""(?i)(?<![\p{L}\d@._-])(?:https?://)?(?:[\p{L}\d-]+\.)+[\p{L}]{2,}(?:[/?#][^\s]*)?""")
    private val searchTabs = setOf("чаты", "chats")
    private val channelTabs = setOf("каналы", "channels")

    data class Screen(val search: Boolean, private val lines: List<String>) {
        fun match(categories: List<Category>): Verdict.Block? {
            val tab = TabSnapshot("org.telegram.messenger", "https://t.me/", lines.joinToString("\n"))
            LocalMatcher.match(tab, categories)?.let { return it }
            for (line in lines) {
                for (link in links.findAll(line)) {
                    val address = link.value.trimEnd('.', ',', ')', ']', '!', ';')
                    LocalMatcher.matchAddress(tab.copy(url = address, title = null), categories)?.let { return it }
                }
            }
            return null
        }

        override fun toString() = "Telegram screen (search=$search)"
    }

    /** Inspect chrome outside lists first. Never use a message as a header or a draft as a query. */
    fun extract(root: UiNode): Screen? {
        val queue = ArrayDeque(listOf(root))
        val lists = mutableListOf<UiNode>()
        var header: String? = null
        var input: UiNode? = null
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 400) {
            val node = queue.removeFirst()
            when (node.className) {
                LIST -> { lists += node; continue }
                "android.widget.EditText" -> { if (node.isFocused) input = node; continue }
                FRAME -> {
                    val labels = node.children.filter { it.className == LABEL }
                    if (labels.size >= 2 && subscribers.matches(labels[1].value())) {
                        header = labels.first().value()
                    }
                }
            }
            queue.addAll(node.children)
        }
        val query = input
        if (query != null) {
            val tabs = lists.any { list ->
                val names = list.children.filter { it.className == "android.view.View" }.map { it.value().lowercase() }
                names.any(searchTabs::contains) && names.any(channelTabs::contains)
            }
            if (!tabs) return null
            val term = query.text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val results = mutableListOf<String>()
            for (list in lists) {
                var global = false
                for (row in list.children.take(64)) {
                    if (row.className == FRAME) {
                        global = row.children.any { it.className == LABEL &&
                            it.value().lowercase() in setOf("глобальный поиск", "global search") }
                    } else if (global && row.className == ROW) {
                        val line = row.value().take(512)
                        if (channelResult.containsMatchIn(line)) results += line
                    } else {
                        global = false
                    }
                }
            }
            return Screen(true, listOf(term.take(512)) + results)
        }
        val name = header ?: return null
        val posts = lists.asSequence().flatMap { it.children.asSequence() }
            .filter { it.className == ROW }.take(32).map { it.value().take(4096) }
            .filter { it.isNotBlank() }.toList()
        val address = if (posts.isEmpty()) TelegramProfile.address(root) else null
        return Screen(false, listOfNotNull(name.take(256), address) + posts)
    }

    private fun UiNode.value() = (text?.takeIf { it.isNotBlank() } ?: contentDescription).orEmpty().trim()
}
