package app.tabguard.core.match

import java.text.Normalizer

/** Extra evidence for one confirmed Telegram fragment. No history across rows or posts. */
internal object TelegramIntent {
    private val invisible = Regex("""[\p{Cf}\p{Mn}]""")
    private val chapter = Regex("""\b(глава|главы|том|chapter|volume)\s+18\s+\+""", RegexOption.IGNORE_CASE)
    private val badge = Regex("""🔞|(?<!\d)18\s*\+(?!\s*(?:\(?\s*\d|\(?\s*\p{L}\s*[=+*/×−-]))""")
    private val words = Regex("""[\p{L}\p{N}]+""")

    // Only a message payload can run past a space after decoding. An ordinary link
    // (including ?single) must not swallow independent text after it.
    private val draftStart = Regex(
        """(?i)(?<![\p{L}\d@._-])(?:tg://|(?:https?://)?(?:[\p{L}\d-]+\.)*(?:t\.me|telegram\.(?:me|org|dog))(?::\d+)?/)[^\s?#]*[?#](?=(?:[^\s#]*&)?(?:text|message|draft)=)"""
    )

    fun withoutDraft(value: String): String {
        val text = Normalizer.normalize(value.take(4096), Normalizer.Form.NFKC).replace(invisible, "")
        val match = draftStart.find(text) ?: return text
        return text.take(match.range.last)
    }

    private fun clean(value: String) = withoutDraft(value).replace(chapter, "$1 18 ")

    fun hasAge(value: String) = badge.containsMatchIn(clean(value))
    fun onlyAge(value: String) = badge.matches(clean(value).trim())

    // The on-device model misclassifies a bare film label, including one left after removing a rating.
    private val filmLabel = Regex("""фильм(?:ы)?(?:\s+(?:дня|недели|месяца|года))?[.!?]?""", RegexOption.IGNORE_CASE)

    fun forModel(value: String): String {
        val text = clean(value).replace(badge, " ").trim()
        return if (filmLabel.matches(text)) "" else text
    }

    private val lesson = Regex(
        """\b(?:лекци[яийею]|семинар[а-я]*|урок[а-я]*|курс(?:ы|ов|ах|а)?|обучени[еяи]|просвещени[еяи]|медицин[а-я]*)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val audience = Regex("""\bдля\s+взрослых\s+18\s*\+(?!\s*\d)""", RegexOption.IGNORE_CASE)

    fun educationalRating(value: String) = audience.containsMatchIn(value) && lesson.containsMatchIn(value)

    // Fold lookalikes on both sides. Only known complete cues may be joined across separators.
    private fun fold(word: String) = buildString(word.length) {
        for (c in word) append(when (c) {
            '0', 'о' -> 'o'
            '3', 'е', 'э' -> 'e'
            '1', 'і' -> 'i'
            '4', 'а' -> 'a'
            '5' -> 's'
            'с' -> 'c'
            'р' -> 'p'
            'х' -> 'x'
            'т' -> 't'
            'к' -> 'k'
            'м' -> 'm'
            'н' -> 'n'
            'и' -> 'u'
            'у' -> 'y'
            else -> c
        })
    }

    private fun cues(vararg values: String) = values.mapTo(hashSetOf(), ::fold)

    private val strong = cues("порно", "порнуха", "порнушка", "эротика", "эротические", "эротический",
        "эротичное", "нюдсы", "нюдс", "нюдесы", "обнажёнка", "обнаженка", "хентай",
        "porn", "porno", "hentai", "nsfw", "nudes", "sextape", "onlyfans", "rule34")
    private val roots = cues("порно", "порнограф", "эротич", "pornhub", "pornvideo", "pornography")
    private val suggestive = cues("приват", "приватка", "приваты", "слив", "сливы", "сливчики",
        "интим", "интимные", "ню", "нюд", "эро", "хент", "leaks", "leaked", "uncensored")
    private val modifiers = cues("горячие", "горячий", "горячая", "откровенные", "откровенный", "hot")
    private val clauses = Regex("""[.!?;\n\r…]+""")
    private val marks = Regex("""[\p{L}\p{N}]+|🔞|🍑|🍆|💦""")
    private val drain = cues("слив", "сливы", "leaks", "leaked")
    private val ordinary = cues("вод", "данн", "баз", "информац", "топлив", "раковин", "сад", "урожа", "труб")
    private val uncensored = listOf(fold("без"), fold("цензуры"))

    // A weak cue needs local corroboration. A different sentence or an unrelated age rating is insufficient.
    private fun context(clause: String): Boolean {
        val tokens = marks.findAll(badge.replace(clause, "🔞")).map { fold(it.value) }.toList()
        if ("🔞" in tokens && tokens.filterNot { it == "🔞" } == uncensored) return true
        for ((i, cue) in tokens.withIndex()) {
            if (cue != "🔞" && cue !in suggestive) continue
            val near = tokens.subList(maxOf(0, i - 3), minOf(tokens.size, i + 4))
            if (cue in drain && near.any { token -> ordinary.any(token::startsWith) }) continue
            val pair = "💦" in near && ("🍑" in near || "🍆" in near)
            if (pair || cue != "🔞" && ("🔞" in near || near.any(modifiers::contains))) return true
        }
        return false
    }

    fun matches(value: String): Boolean {
        val text = clean(value).lowercase()

        val parts = words.findAll(text).map { fold(it.value) }.toList()
        for ((index, word) in parts.withIndex()) {
            if (word in strong || roots.any(word::startsWith)) return true

            if (word.length > 8) continue
            var compound = word
            for (start in index - 1 downTo maxOf(0, index - 8)) {
                if (parts[start].length + compound.length > 12) break
                compound = parts[start] + compound
                if (compound in strong) return true
            }
        }
        if (!badge.containsMatchIn(text) && parts.none(suggestive::contains)) return false
        return clauses.splitToSequence(text).any(::context)
    }
}
