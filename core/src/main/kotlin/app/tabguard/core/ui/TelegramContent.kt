package app.tabguard.core.ui

import app.tabguard.core.match.LocalMatcher
import app.tabguard.core.match.LocalMatcher.appliesTo
import app.tabguard.core.match.NeuralFilter
import app.tabguard.core.match.TelegramIntent
import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict
import app.tabguard.core.model.VerdictSource
import java.text.Normalizer

/** Transient accessibility text from Telegram. Never stored in the database or logged. */
object TelegramContent {
    private const val LIST = "androidx.recyclerview.widget.RecyclerView"
    private const val FRAME = "android.widget.FrameLayout"
    private const val LABEL = "android.widget.TextView"
    private const val ROW = "android.view.ViewGroup"
    private const val COUNT = """\d[\d.,\s\u00a0\u202f]*[kmbкм]?\s*(?:подписчик(?:а|ов)?|subscribers?)"""
    private val subscribers = Regex(COUNT, RegexOption.IGNORE_CASE)
    private val channelResult = Regex(""",\s*(@[a-z0-9_]{4,32}),\s*$COUNT$""", RegexOption.IGNORE_CASE)
    private val formatting = Regex("""\p{Cf}""")
    private val blockedUsernames = setOf("prgxxx")

    private fun normalized(value: String) =
        Normalizer.normalize(value, Normalizer.Form.NFKC).replace(formatting, "").trim().lowercase()

    private fun username(value: String): String {
        val key = normalized(value)
        return TelegramProfile.channelAddress(key)?.removePrefix("t.me/") ?: key.removePrefix("@")
    }

    /** Compare complete identities only. Do not infer a channel from a suffix or a post mentioning it. */
    fun deniedIdentity(value: String) = value.length <= 512 && username(value) in blockedUsernames

    /** Only after a verdict and a fresh check of the exact global field. */
    fun clearableQuery(value: String) = deniedIdentity(value) || TelegramIntent.onlyAge(value)

    private fun adultRule(categories: List<Category>) =
        categories.firstOrNull { it.enabled && it.adultFilter && it.appliesTo("t.me") }

    private val links = Regex("""(?i)(?<![\p{L}\d@._-])(?:tg://\S+|(?:https?://)?(?:[\p{L}\d-]+\.)+[\p{L}]{2,}(?::\d{1,5})?(?:[/?#][^\s]*)?)""")
    private val searchTabs = setOf("чаты", "chats")
    private val channelTabs = setOf("каналы", "channels")

    data class Screen(
        val search: Boolean,
        private val lines: List<String>,
        private val profileAddress: String? = null,
    ) {
        val searchQuery: String? get() = if (search) lines.firstOrNull() else null

        fun match(categories: List<Category>, neural: NeuralFilter? = null): Verdict.Block? =
            matchFrom(0, categories, neural)

        /** A badge alone can still become an arithmetic expression while typing. */
        fun matchPausedQuery(categories: List<Category>, neural: NeuralFilter): Verdict.Block? {
            val query = searchQuery ?: return null
            if (TelegramIntent.onlyAge(query))
                return adultRule(categories)?.let { Verdict.Block(it.id, VerdictSource.KEYWORD) }
            return match(categories, neural)
        }

        /** The focused query has its own timer. Channel results and posts are checked immediately. */
        fun matchContent(categories: List<Category>, neural: NeuralFilter): Verdict.Block? =
            matchFrom(if (search) 1 else 0, categories, neural)

        private fun matchFrom(start: Int, categories: List<Category>, neural: NeuralFilter?): Verdict.Block? {
            val adult = adultRule(categories)
            val query = searchQuery
            val badgeQuery = query != null && TelegramIntent.onlyAge(query)
            val candidates = mutableListOf<String>()
            for (index in start until lines.size) {
                val line = lines[index]
                val result = if (search && index > 0) channelResult.find(line) else null
                val content = if (result != null) line.take(result.range.first).trim() else line
                val handle = result?.groupValues?.get(1)
                val selected = query != null && handle != null && !badgeQuery &&
                    (normalized(query) == normalized(content) || username(query) == username(handle))
                // Keep URL payloads out of both text filters. Check structured links separately below.
                val visible = TelegramIntent.withoutDraft(content)
                val prose = links.replace(visible) { it.value.substringBefore('?').substringBefore('#') }
                val titleBadge = (!search && index == 0 || result != null) && TelegramIntent.hasAge(prose)
                // Never close an unrelated search for a marked result or race the query's delay.
                val incidental = result != null && (badgeQuery || titleBadge && !selected)
                val rules = if (incidental) categories.filterNot { it.adultFilter } else categories
                val identity = when {
                    index == 0 -> profileAddress ?: line
                    selected -> handle
                    else -> null
                }
                val text = if (result == null) prose else prose + result.value
                if (adult != null && !incidental && (titleBadge ||
                        identity != null && deniedIdentity(identity) ||
                        (result == null || selected) && TelegramIntent.matches(prose))) {
                    return Verdict.Block(adult.id, VerdictSource.KEYWORD)
                }
                val tab = TabSnapshot("org.telegram.messenger", "https://t.me/", text)
                // In a lesson announcement the bundled audience phrase is an age rating.
                // Preserve custom keywords, linked addresses, other adult cues and neural scoring.
                val textRules = if (!search && index > 0 && adult != null && TelegramIntent.educationalRating(prose))
                    rules.map { if (it.adultFilter) it.copy(keywords = it.keywords - "для взрослых 18") else it }
                else rules
                LocalMatcher.match(tab, textRules)?.let { return it }
                // Reuse the sanitized form so search-route parameters cannot re-enter matchAddress.
                for (link in links.findAll(prose)) {
                    val address = link.value.trimEnd('.', ',', ')', ']', '!', ';')
                    LocalMatcher.matchAddress(tab.copy(url = address, title = null), rules)?.let { return it }
                }
                if (neural != null && adult != null && !incidental)
                    candidates += TelegramIntent.forModel(links.replace(visible, " "))
            }
            return neural?.telegram(candidates.asSequence(), categories)
        }

        override fun toString() = "Telegram screen (search=$search)"
    }

    /** Inspect chrome outside lists first. Never use a message as a header or a draft as a query. */
    fun extract(root: UiNode): Screen? = inspect(root, null)

    /** Revalidate the exact focused node before reading its value or acting on it. */
    fun sameSearch(root: UiNode, expected: String, focused: (UiNode) -> Boolean): Boolean =
        inspect(root, focused)?.searchQuery == expected

    private fun inspect(root: UiNode, focused: ((UiNode) -> Boolean)?): Screen? {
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
            if (focused != null && !focused(query)) return null
            val term = query.text?.takeIf { it.isNotBlank() } ?: return null
            if (focused != null) return Screen(true, listOf(term))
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
        if (focused != null) return null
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
        return Screen(false, listOfNotNull(name.take(256), address) + posts, address)
    }

    private fun UiNode.value() = (text?.takeIf { it.isNotBlank() } ?: contentDescription).orEmpty().trim()
}
