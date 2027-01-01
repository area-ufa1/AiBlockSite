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

    // Single short words in an omnibox can still be prefixes, even after a pause.
    // URLs after submission and Telegram's live search have their own checks.
    val draft = query.trim()
    if (telegram == null && draft.length <= 5 && draft.all(Char::isLetter)) return null

    delay(TYPING_PAUSE_MS)
    return if (telegram != null) telegram.matchPausedQuery(rules, model) else model.input(pkg, query, rules)
}
