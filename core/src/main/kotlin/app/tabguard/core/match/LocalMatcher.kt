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
            enabled.firstOrNull { c -> suffixes.any(c.domains::contains) ||
                (c.adultFilter && AdultIntent.serviceHost(host)) }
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
        val adult = enabled.firstOrNull { it.adultFilter && it.appliesTo(host) }
        if (adult != null) {
            val trusted = tab.trustedAddress && !TelegramProfile.isTelegram(tab.packageName)
            val provider = trusted && host != null && AdultIntent.searchProvider(host)
            val images = provider && AdultIntent.imageSearch(host, url)
            val displayedQuery = trusted && host == null && tab.packageName == "com.android.chrome" &&
                AdultIntent.matchesSearchShortcut(url)
            if (displayedQuery || AdultIntent.searchTerms(url, host).any { term ->
                    AdultIntent.matches(term) || (provider && AdultIntent.matchesSearchShortcut(term, images)) ||
                        adult.hasKeyword(listOf(tokenize(term)))
                }) return Verdict.Block(adult.id, VerdictSource.KEYWORD)
        }
        return null
    }

    fun match(tab: TabSnapshot, categories: List<Category>): Verdict.Block? {
        matchAddress(tab, categories)?.let { return it }
        val enabled = categories.filter { it.enabled }
        val host = tab.url?.let(::extractHost)
        val title = tab.title?.let(AdultIntent::stripDraft)
        val address = tab.url?.let { AdultIntent.withoutDraft(it, host) }?.let(AdultIntent::stripDraft)
        val texts = listOfNotNull(title, address).map(::tokenize)
        enabled.filter { it.appliesTo(host) }.firstOrNull { c ->
            (c.adultFilter && title != null && (AdultIntent.matches(title) || searchTitle(tab, title))) ||
                c.hasKeyword(texts)
        }?.let { return Verdict.Block(it.id, VerdictSource.KEYWORD) }
        return null
    }

    private fun searchTitle(tab: TabSnapshot, title: String): Boolean {
        if (!tab.trustedAddress || TelegramProfile.isTelegram(tab.packageName)) return false
        val address = tab.url ?: return false
        val host = extractHost(address) ?: return false
        return AdultIntent.googleTitleShortcut(host, address, title)
    }

    /** Recheck before navigating back. A collapsed address can represent different searches. */
    fun sameBrowserPage(checked: TabSnapshot, live: TabSnapshot): Boolean {
        if (live.trustedAddress != checked.trustedAddress) return false
        val current = live.url ?: return false
        val matched = checked.url ?: return false
        if (normalizeForPrefix(current) != normalizeForPrefix(matched)) return false
        return checked.title == live.title || checked.title == null ||
            !searchTitle(checked, AdultIntent.stripDraft(checked.title))
    }

    internal fun Category.appliesTo(host: String?) =
        onlyHosts.isEmpty() || (host != null && onlyHosts.any { host.isWithin(it) })

    /** Only adult protection applies while typing. A draft never enters the tab pipeline. */
    internal fun inputTab(pkg: String, value: String): TabSnapshot {
        val input = value.trim().take(8192)
        val host = extractHost(input)
        val url = input.takeIf { host != null || it.startsWith("tg://", ignoreCase = true) }
        // A dotted query can look like a bare host. Never pass URL parameters as a title.
        val query = input.takeIf { url == null || it.none { c -> c in "/?#@:" } }
        return TabSnapshot(pkg, url, query)
    }

    @JvmOverloads
    fun browserInput(
        pkg: String, value: String, categories: List<Category>, afterPause: Boolean = false,
    ): Verdict.Block? {
        val tab = inputTab(pkg, value)
        if (isAllowlisted(tab)) return null
        // Only check explicit text here. Pasted URL parameters wait for a committed address.
        val adult = categories.filter { it.adultFilter }
        val text = tab.title
        if (tab.url == null && text != null && (AdultIntent.namedSearchService(text, editing = !afterPause) ||
                (afterPause && AdultIntent.matchesPausedSearch(text)))) {
            adult.firstOrNull { it.enabled && it.appliesTo(null) }
                ?.let { return Verdict.Block(it.id, VerdictSource.KEYWORD) }
        }
        return match(tab.copy(trustedAddress = false), adult)
    }

    private fun Category.hasKeyword(texts: List<List<String>>) =
        keywords.any { raw ->
            val kw = tokenize(raw)
            kw.isNotEmpty() && texts.any { it.containsPrefixSequence(kw) }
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
