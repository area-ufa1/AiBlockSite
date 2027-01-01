package app.tabguard.core.match

import app.tabguard.core.match.LocalMatcher.appliesTo
import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict
import app.tabguard.core.model.VerdictSource
import app.tabguard.core.text.extractHost
import java.util.concurrent.CancellationException

/** Second opinion for explicit search fields and already identified channel text only. */
class NeuralFilter(private val score: (String) -> Double) {
    fun input(pkg: String, value: String, categories: List<Category>): Verdict.Block? {
        LocalMatcher.browserInput(pkg, value, categories, afterPause = true)?.let { return it }
        val tab = LocalMatcher.inputTab(pkg, value)
        if (LocalMatcher.isAllowlisted(tab)) return null
        return if (tab.url != null) address(tab, categories)
        else check(sequenceOf(tab.title.orEmpty()), null, categories)
    }

    fun address(tab: TabSnapshot, categories: List<Category>): Verdict.Block? {
        if (!tab.trustedAddress) return null
        val url = tab.url ?: return null
        val host = extractHost(url) ?: return null
        if (AdultIntent.telegram(host) || LocalMatcher.isAllowlisted(tab)) return null
        return check(AdultIntent.searchTerms(url, host).take(8), host, categories)
    }

    internal fun telegram(lines: Sequence<String>, categories: List<Category>) =
        check(lines, "t.me", categories)

    private fun check(lines: Sequence<String>, host: String?, categories: List<Category>): Verdict.Block? {
        val adult = categories.firstOrNull { it.enabled && it.adultFilter && it.appliesTo(host) } ?: return null
        for (line in lines.distinct()) {
            val text = AdultIntent.stripDraft(line).trim()
            if (text.length < 3 || text.none(Char::isLetter) || education.matches(text)) continue
            val risk = try {
                score(text)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                return null
            }
            if (risk >= 0.70) return Verdict.Block(adult.id, VerdictSource.NEURAL)
        }
        return null
    }

    companion object {
        // Whole benign phrases only. An extra search term must never disable a decision.
        private val education = Regex(
            """(?:половое (?:воспитание|просвещение)|женское здоровье|консультация гинеколога|""" +
                """женская анатомия|анатомия половых органов|гинекология учебник)(?: тгк| телеграм)?[.!?]?""",
            RegexOption.IGNORE_CASE,
        )
    }
}
