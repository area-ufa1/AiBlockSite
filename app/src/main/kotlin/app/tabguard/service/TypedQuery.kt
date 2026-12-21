package app.tabguard.service

import app.tabguard.core.match.LocalMatcher
import app.tabguard.core.match.NeuralFilter
import app.tabguard.core.model.Category
import app.tabguard.core.model.Verdict
import app.tabguard.core.ui.TelegramContent
import app.tabguard.core.ui.TelegramProfile
import kotlinx.coroutines.delay

private const val TYPING_PAUSE_MS = 700L

/** Called only for focused search inputs. ScreenCheck cancels the delay on edits or navigation. */
internal suspend fun checkTypedQuery(
    pkg: String, query: String, rules: List<Category>, model: NeuralFilter,
): Verdict.Block? {
    val telegram = if (TelegramProfile.isTelegram(pkg)) TelegramContent.Screen(true, listOf(query)) else null
    val immediate = if (telegram != null) telegram.match(rules) else LocalMatcher.browserInput(pkg, query, rules)
    if (immediate != null || rules.none { it.enabled && it.adultFilter }) return immediate

    delay(TYPING_PAUSE_MS)
    return if (telegram != null) telegram.match(rules, model) else model.input(pkg, query, rules)
}
