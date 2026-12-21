package app.tabguard.core.ui

import app.tabguard.core.match.LocalMatcher
import app.tabguard.core.match.AdultIntent
import app.tabguard.core.match.NeuralFilter
import app.tabguard.core.text.extractHost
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
    private val links = Regex("""(?i)(?<![\p{L}\d@._-])(?:tg://\S+|(?:https?://)?(?:[\p{L}\d-]+\.)+[\p{L}]{2,}(?:[/?#][^\s]*)?)""")
    private val searchTabs = setOf("чаты", "chats")
    private val channelTabs = setOf("каналы", "channels")

    data class Screen(val search: Boolean, private val lines: List<String>) {
        val searchQuery: String? get() = if (search) lines.firstOrNull() else null

        fun match(categories: List<Category>, neural: NeuralFilter? = null): Verdict.Block? =
            matchFrom(0, categories, neural)

        /** The focused query has its own timer. Channel results and posts are checked immediately. */
        fun matchContent(categories: List<Category>, neural: NeuralFilter): Verdict.Block? =
            matchFrom(if (search) 1 else 0, categories, neural)

        private fun matchFrom(start: Int, categories: List<Category>, neural: NeuralFilter?): Verdict.Block? {
            for (index in start until lines.size) {
                val line = lines[index]
                val text = links.replace(line) { AdultIntent.withoutDraft(it.value, extractHost(it.value)) }
                val tab = TabSnapshot("org.telegram.messenger", "https://t.me/", text)
                LocalMatcher.match(tab, categories)?.let { return it }
                for (link in links.findAll(line)) {
                    val address = link.value.trimEnd('.', ',', ')', ']', '!', ';')
                    LocalMatcher.matchAddress(tab.copy(url = address, title = null), categories)?.let { return it }
                }
            }
            val candidates = lines.asSequence().withIndex().drop(start).map { (index, line) ->
                val content = if (search && index > 0) channelResult.replace(line, "") else line
                links.replace(content, " ").trim()
            }
            return neural?.telegram(candidates, categories)
        }

        override fun toString() = "Telegram screen (search=$search)"
    }

    /** Inspect chrome outside lists first. Never use a message as a header or a draft as a query. */
    fun extract(root: UiNode): Screen? {
        val queue = ArrayDeque(listOf(root))
        val parents = java.util.IdentityHashMap<UiNode, UiNode>()
        val ancestors = { node: UiNode -> generateSequence(node) { parents[it] }.drop(1) }
        val lists = mutableListOf<UiNode>()
        var header: UiNode? = null
        var possibleHeaders = 0
        var input: UiNode? = null
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 400) {
            val node = queue.removeFirst()
            when (node.className) {
                LIST -> { lists += node; continue }
                "android.widget.EditText" -> {
                    if (node.isFocused) {
                        if (input != null) return null
                        input = node
                    }
                    continue
                }
                FRAME -> {
                    val labels = node.children.filter { it.className == LABEL }
                    if (labels.size >= 2) {
                        possibleHeaders++
                        if (subscribers.matches(labels[1].value())) header = node
                    }
                }
            }
            for (child in node.children) {
                parents[child] = node
                queue.add(child)
            }
        }
        if (queue.isNotEmpty()) return null
        val query = input
        if (query != null) {
            if (possibleHeaders != 0 || lists.size > 2) return null
            val tabs = lists.singleOrNull { list ->
                val names = list.children.filter { it.className == "android.view.View" }.map { it.value().lowercase() }
                names.any(searchTabs::contains) && names.any(channelTabs::contains)
            } ?: return null
            // The global field and tab strip live in sibling containers. A draft shares
            // its pane with a chat list instead, including during screen transitions.
            val pane = ancestors(query).take(2).firstOrNull { parent ->
                ancestors(tabs).take(3).any { it === parent }
            } ?: return null
            if (lists.any { list -> list !== tabs && ancestors(list).takeWhile { it !== pane }.any {
                    it === parents[query]
                } }) return null
            val term = query.text?.takeIf { it.isNotBlank() } ?: return null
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
        val channel = header ?: return null
        val feed = lists.singleOrNull() ?: return null
        if (possibleHeaders != 1 || ancestors(channel).take(2).none { it === parents[feed] }) return null
        val name = channel.children.first { it.className == LABEL }.value()
        val posts = feed.children.asSequence()
            .filter { it.className == ROW || it.className == "org.telegram.ui.Cells.AboutLinkCell" ||
                it.className == "org.telegram.ui.Cells.ChatMessageCell" }
            .take(32).map { it.value().take(4096) }
            .filter { it.isNotBlank() }.toList()
        val address = TelegramProfile.address(feed)
        return Screen(false, listOfNotNull(name.take(256), address) + posts)
    }

    private fun UiNode.value() = (text?.takeIf { it.isNotBlank() } ?: contentDescription).orEmpty().trim()
}
