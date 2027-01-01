package app.tabguard.core.match

import app.tabguard.core.text.extractHost
import app.tabguard.core.text.tokenize
import java.net.URLDecoder
import java.text.Normalizer

/** Stateless cues for the built-in adult category. Never combine different posts or result rows. */
internal object AdultIntent {
    private val invisible = Regex("""[\p{Cf}\p{Mn}\u00ad]""")
    private val escapes = Regex("""(?:%[0-9a-fA-F]{2})+""")
    private val age = Regex("""(?<!\d)18\s*(?:\+(?!\s*\d)|плюс|plus)""")
    private val chapterSum = Regex("""\b(глава|главы|том|chapter|volume)\s+18\s+\+""")
    private val searchRoute = Regex("""(?:^|/)(?:search|results|find|websearch|images|videos|html|lite)(?:/|$)""")
    private val searchHome = Regex("""(?:(?:m|search|www|html|lite)\.)?(?:(?:google|yandex|yahoo)\.[a-z.]+|ya\.ru|duckduckgo\.com|bing\.com|brave\.com|ecosia\.org)""")
    private val names = setOf("q", "query", "text", "search", "search_query", "term", "words", "keyword")
    private val explicit = setOf("hentai", "hentay", "xentai", "xentay", "xentaj", "xentaya",
        "porno", "porn", "popno", "nsfw", fold("rule34"), "nhentai", "henta1")
    private val short = setOf("hent", "xent", "xeht", "xnt", "ero", "erot", "ecchi", "etchi", "nsfv")
    private val subjects = setOf("manga", "mangi", "mangu", "mange", "mangoi", "mangy", "mang", "manga18",
        "manhva", "manhvy", "manxva", "manxvy", "manhwa", "manhua", "manxua", "anime", "komiks",
        "komiksy", "komiksov", "comic", "comics", "doujin", "doujinshi", "dodzinsi", "dodzhinsi")
    private val destination = setOf("tg", "tgk", "telega", "telegram", "telegramm", "kanal")
    private val service = setOf("storyengine", "storiendzhin", "storiengin", "storiendjin")
    private val compounds = listOf("hentmanga", "xentmanga", "mangahent", "mangaxent",
        "hentaimanga", "xentaimanga", "henttg", "xenttg", "eromanga", "pornmanga", "pornomanga")
    private val slang = setOf("tyan", "tian", "tyanki", "tyanochka")
    private val intimate = setOf("pisechka", "pisechki", "pisechku", "pusechka", "piska", "piski", "pisku")
    private val modifiers = setOf("vlazhnaya", "vlazhnaia", "mokraya", "mokraia", "vlazhnye", "mokrye")
    private val multi = explicit + short + service + slang + intimate + modifiers +
        setOf("dlyavzroslyh", "dlyavzroslyx", "foradults", "r18", "18plus", "epo")
    private const val LIMIT = 8192

    private val serviceHosts = setOf("storyengine.live", "betterwaifu.art", "betterwaifu.com")

    fun serviceHost(host: String?): Boolean {
        val name = host?.trimEnd('.') ?: return false
        return serviceHosts.any { name == it || name.endsWith(".$it") }
    }

    fun telegram(host: String?) = host != null && listOf("t.me", "telegram.me", "telegram.org", "telegram.dog")
        .any { host == it || host.endsWith(".$it") }

    // Stop at the start of a nested message payload, even after form decoding introduced spaces.
    private val draftStart = Regex("""(?i)(?:tg://|(?:t\.me|telegram\.(?:me|org|dog))(?::\d+)?/)[^\s?#]*[?#]""")

    fun stripDraft(text: String): String {
        val match = draftStart.find(text) ?: return text
        return text.substring(0, match.range.last)
    }

    fun withoutDraft(url: String, host: String?) =
        if (telegram(host) || url.startsWith("tg://", ignoreCase = true))
            url.substringBefore('?').substringBefore('#') else url

    fun searchTerms(url: String, host: String?): Sequence<String> = sequence {
        val bounded = stripDraft(withoutDraft(url.take(LIMIT), host))
        val path = bounded.substringBefore('?').substringBefore('#').substringAfter("://").substringAfter('/', "")
        if (telegram(host)) {
            if (path.isNotEmpty()) yield(decode(path))
            return@sequence
        }
        if ('?' !in bounded && '#' !in bounded) return@sequence
        if (!searchRoute.containsMatchIn(path.lowercase()) &&
            !(path.isEmpty() && host != null && (searchHome.matches(host) || google.matches(host)))) return@sequence
        for (part in bounded.splitToSequence('?', '&', '#')) {
            if (part.substringBefore('=').lowercase() !in names) continue
            val term = decode(part.substringAfter('=', "").replace('+', ' '))
            if (term.isNotBlank()) yield(stripDraft(term))
        }
    }

    /** Decode escapes independently, so a stray percent cannot mask the rest of a query. */
    private fun decode(value: String): String {
        var result = value
        repeat(2) {
            if ('%' !in result) return result
            result = escapes.replace(result) { URLDecoder.decode(it.value, "UTF-8") }
        }
        return result
    }

    private fun fold(word: String) = buildString(word.length) {
        for (c in word) append(when (c) {
            'х' -> "x"; 'н' -> "n"; 'т' -> "t"; 'а' -> "a"; 'е', 'э', '3' -> "e"
            'и', 'і', 'й' -> "i"; 'я' -> "ya"; 'м' -> "m"; 'г' -> "g"; 'в' -> "v"
            'л' -> "l"; 'с' -> "s"; 'к' -> "k"; 'у' -> "u"; 'д' -> "d"; 'ж' -> "zh"
            'з' -> "z"; 'б' -> "b"; 'о', '0' -> "o"; 'п' -> "p"; 'р' -> "r"; 'ы' -> "y"; 'ч' -> "ch"
            else -> c.toString()
        })
    }

    /** Edit distance 1 only near a subject, never fuzzy-match arbitrary channel names. */
    private fun nearHentai(word: String): Boolean {
        if (word.length !in 5..7 || word.first() !in "hx") return false
        val target = if (word.first() == 'x') "xentai" else "hentai"
        val i = word.commonPrefixWith(target).length
        return when {
            i == target.length -> true
            word.length == target.length -> word.substring(i + 1) == target.substring(i + 1)
            word.length < target.length -> word.substring(i) == target.substring(i + 1)
            else -> word.substring(i + 1) == target.substring(i)
        }
    }

    // A provider may serve thumbnails without navigating to the blocked domain.
    private val namedService = Regex(
        """(?<![\p{L}\p{N}])(?:b[eе3]tt[eе3]r|б[еэ]тт?[еэ]р)[^\p{L}\p{N}]*(?:wa[iіи]fu|вайфу)(?![\p{L}\p{N}])"""
    )

    fun namedSearchService(value: String, editing: Boolean = false): Boolean {
        if (value.length < 9) return false
        val clean = Normalizer.normalize(stripDraft(value.take(LIMIT)), Normalizer.Form.NFKC)
            .lowercase().replace(invisible, "")
        val hit = namedService.find(clean) ?: return false
        // Wait until a separator or the existing typing pause before treating a suffix as complete.
        return !editing || hit.range.last < clean.lastIndex
    }

    private val google = Regex("""(?:(?:images|m)\.)?google\.(?:com|ru|de|kz|by|co\.uk|com\.tr)""")
    private val providers = setOf("yandex.ru", "yandex.com", "yandex.by", "yandex.kz", "yandex.uz",
        "ya.ru", "bing.com", "duckduckgo.com", "search.brave.com", "search.yahoo.com", "ecosia.org")
    private val googleTitle = Regex("""\s+[-–—]\s+(?:Google Search|Google Images|Поиск в Google|Google Картинки)$""",
        RegexOption.IGNORE_CASE)
    private val imageRoute = Regex("""(?:[?&#](?:udm=2|tbm=isch)(?:[&#]|$)|/images(?:[/?#]|$))""")
    private val visual = setOf("art", "fanart", "pics", "images", "image", "pictures", "wallpaper",
        "фото", "арт", "картинки", "обои")
    private val language = setOf("meaning", "translate", "translation", "перевод", "значение", "словарь",
        "abbreviation", "определение", "аббревиатура", "acronym", "definition", "расшифровка", "traduzione", "quando", "come", "dove", "perché", "ancora")

    fun searchProvider(host: String) = google.matches(host) || host in providers

    fun imageSearch(host: String?, address: String) =
        host?.startsWith("images.") == true || imageRoute.containsMatchIn(address.take(LIMIT))

    // Some results show just the host. Don't let an old title override a newer query in the URL.
    fun googleTitleShortcut(host: String, address: String, title: String): Boolean {
        if (!google.matches(host) || '#' in address || address.length > LIMIT) return false
        if ('?' in address) {
            val params = address.substringAfter('?').split('&')
            if (params.none { it == "udm=2" || it == "tbm=isch" } ||
                params.any { it != "udm=2" && it != "tbm=isch" && it != "safe=active" }) return false
        }
        val path = address.substringBefore('?').substringAfter("://").substringAfter('/', "").trimEnd('/')
        if (path.isNotEmpty() && path != "search") return false
        val suffix = googleTitle.find(title) ?: return false
        return matchesSearchShortcut(title.take(suffix.range.first),
            imageSearch(host, address) || suffix.value.endsWith("Images", true) || suffix.value.endsWith("Картинки", true))
    }

    // NUD is also a networking acronym. Keep it out of the global prefix and Telegram rules.
    private val networkTerms = setOf("linux", "network", "kernel", "neighbor", "neighbour", "netlink",
        "protocol", "timer", "timeout", "протокол", "таймер", "сеть",
        "ndp", "state", "states", "status", "failed", "reachable", "stale", "probe", "состояние",
        "incomplete", "delay", "permanent", "noarp", "none")

    /** Only after the typing pause, and only for plain text in a native browser field. */
    fun matchesPausedSearch(value: String): Boolean =
        compactSearch(value, images = false, submitted = false)

    /** A compact submitted search, never a draft, generic title, channel name or URL path. */
    fun matchesSearchShortcut(value: String, images: Boolean = false): Boolean =
        namedSearchService(value) || compactSearch(value, images, submitted = true)

    private fun compactSearch(value: String, images: Boolean, submitted: Boolean): Boolean {
        if (value.length !in 6..128 || value.any { it in "/?#@:=&" }) return false
        val clean = Normalizer.normalize(value, Normalizer.Form.NFKC).replace(invisible, "")
        val words = tokenize(clean)
        if (words.size !in 2..7) return false
        // Keep name boundaries. Join only a separated cue, not arbitrary pieces of a longer word.
        val parts = words.filterNot { it in visual }
        val hasVisual = words.size != parts.size
        fun isCue(text: String, name: String? = null): Boolean {
            val cue = fold(text)
            if (cue == "nud") return name !in networkTerms && extractHost(clean) == null
            return submitted && cue in short
        }
        if (parts.size == 1 && hasVisual) return isCue(parts.single())
        if (parts.size !in 2..6) return false
        fun pair(name: String, cue: List<String>): Boolean {
            if (name.length !in 3..40 || !name.all(Char::isLetter) || name in language) return false
            if (cue.size > 1 && cue.any { it.length != 1 }) return false
            return isCue(cue.joinToString(""), name)
        }
        if (pair(parts.first(), parts.drop(1))) return true
        // "ero" also starts ordinary Italian phrases. Require visual context in this order.
        if (!images && !hasVisual && parts.first() == "ero") return false
        return pair(parts.last(), parts.dropLast(1))
    }

    fun matches(value: String): Boolean {
        val normalized = Normalizer.normalize(value.take(LIMIT), Normalizer.Form.NFKC)
            .lowercase().replace(invisible, "").replace(chapterSum, "$1 18 ").replace(age, " r18 ")
        val words = tokenize(normalized).map(::fold)
        var lastSubject = -100
        var lastCue = -100
        var lastShort = -100
        var lastDestination = -100
        var lastSlang = -100
        var lastIntimate = -100
        var lastModifier = -100
        var lastErotic = -100
        for ((index, word) in words.withIndex()) {
            if (word in subjects) lastSubject = index
            if (word in destination) lastDestination = index
            if (word.length > 64) continue
            if (compounds.any { word.startsWith(it) }) return true
            if (nearHentai(word)) lastCue = index
            // Reassemble separated letters and two-word names, with a fixed work bound per token.
            var part = word
            for (start in index downTo maxOf(0, index - 8)) {
                if (start != index) part = words[start] + part
                if (part.length > 16) break
                if (part !in multi) continue
                if (part in explicit || part in service) return true
                if (part in slang) lastSlang = index
                if (part in intimate) lastIntimate = index
                if (part in modifiers) lastModifier = index
                if (part == "ero" || part == "erot" || part == "epo") lastErotic = index
                if (part in slang || part in intimate || part in modifiers || part == "epo") continue
                if (part in short) lastShort = index
                lastCue = index
            }
            if (index - lastSubject <= 6 && index - lastCue <= 6) return true
            if (index - lastShort <= 4 && index - lastDestination <= 4) return true
            if (index - lastSlang <= 4 && index - lastErotic <= 4) return true
            if (index - lastIntimate <= 4 && index - maxOf(lastSlang, lastModifier, lastDestination) <= 4) return true
        }
        return false
    }
}
