package app.tabguard.core.match

import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict
import app.tabguard.core.model.VerdictSource
import app.tabguard.core.text.extractHost
import app.tabguard.core.text.tokenize
import app.tabguard.core.ui.TelegramProfile

/**
 * On-device matching: domains, then address prefixes, then keywords (scoped by [Category.onlyHosts]).
 * [Category.domains] must hold normalized hosts.
 */
object LocalMatcher {
    val ALLOWED_HOSTS = setOf("claude.ai", "anthropic.com")
    const val OWN_PACKAGE = "app.tabguard"

    fun isAllowlisted(tab: TabSnapshot): Boolean {
        if (tab.packageName == OWN_PACKAGE) return true
        val host = tab.url?.let(::extractHost) ?: return false
        return ALLOWED_HOSTS.any { host.isWithin(it) }
    }

    fun matchAddress(tab: TabSnapshot, categories: List<Category>): Verdict.Block? {
        val url = tab.url ?: return null
        val enabled = categories.filter { it.enabled }
        val host = extractHost(url)
        if (host != null) {
            val suffixes = host.suffixes()
            enabled.firstOrNull { c -> suffixes.any(c.domains::contains) }
                ?.let { return Verdict.Block(it.id, VerdictSource.DOMAIN) }
        }
        val address = normalizeForPrefix(url)
        val channel = TelegramProfile.channelAddress(url)
        enabled.firstOrNull { category ->
            category.urlPrefixes.any { prefix ->
                val configuredChannel = TelegramProfile.channelAddress(prefix, bareLink = true)
                if (configuredChannel != null) channel == configuredChannel
                else prefix.isNotBlank() && address.startsWith(normalizeForPrefix(prefix))
            }
        }?.let { return Verdict.Block(it.id, VerdictSource.PREFIX) }
        return null
    }

    fun match(tab: TabSnapshot, categories: List<Category>): Verdict.Block? {
        matchAddress(tab, categories)?.let { return it }
        val enabled = categories.filter { it.enabled }
        val host = tab.url?.let(::extractHost)
        val texts = listOfNotNull(tab.title, tab.url).map(::tokenize)
        enabled.filter { c -> c.onlyHosts.isEmpty() || (host != null && c.onlyHosts.any { host.isWithin(it) }) }.firstOrNull { c ->
            c.keywords.map(::tokenize).filter { it.isNotEmpty() }.any { kw -> texts.any { it.containsPrefixSequence(kw) } }
        }?.let { return Verdict.Block(it.id, VerdictSource.KEYWORD) }
        return null
    }

    /** Address without scheme and leading `www.`/`m.`, lowercased: `youtube.com/shorts/x`. */
    fun normalizeForPrefix(url: String): String =
        url.trim().lowercase().replace(SCHEME, "").replace(MOBILE_OR_WWW, "")

    private val SCHEME = Regex("^[a-z][a-z0-9+.-]*://")
    private val MOBILE_OR_WWW = Regex("^(www\\.|m\\.)")

    /** "a.b.com" → ["a.b.com", "b.com", "com"]. */
    private fun String.suffixes(): List<String> =
        indices.filter { it == 0 || this[it - 1] == '.' }.map { substring(it) }

    private fun String.isWithin(domain: String) = this == domain || endsWith(".$domain")

    private fun List<String>.containsPrefixSequence(kw: List<String>): Boolean =
        (0..size - kw.size).any { i -> kw.indices.all { j -> this[i + j].startsWith(kw[j]) } }
}
