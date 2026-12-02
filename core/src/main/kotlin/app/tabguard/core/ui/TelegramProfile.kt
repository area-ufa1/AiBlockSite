package app.tabguard.core.ui

/** Recognizes public Telegram chat links and the corresponding link row in the Android app. */
object TelegramProfile {
    private val packages = setOf("org.telegram.messenger", "org.telegram.messenger.web")
    private val channelLink = Regex(
        """(?:https?://)?(?:www\.)?t\.me/(?:s/)?([a-z0-9_]{4,32})(?:/\d+)?/?(?:[?#][^\s]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val bareChannelLink = Regex(
        """(?:https?://)?(?:www\.)?t\.me/([a-z0-9_]{4,32})/?""",
        RegexOption.IGNORE_CASE,
    )
    private val linkLabels = setOf("invite link", "ссылка", "ссылка-приглашение", "пригласительная ссылка")
    private val detailCellClasses = setOf("android.widget.FrameLayout", "org.telegram.ui.Cells.TextDetailCell")

    fun isTelegram(packageName: String) = packageName in packages

    fun channelAddress(link: String, bareLink: Boolean = false): String? {
        val pattern = if (bareLink) bareChannelLink else channelLink
        val username = pattern.matchEntire(link.trim())?.groupValues?.get(1) ?: return null
        return "t.me/${username.lowercase()}"
    }

    fun address(root: UiNode): String? {
        val pending = ArrayDeque(listOf(root))
        var visited = 0
        while (pending.isNotEmpty() && visited++ < 500) {
            val node = pending.removeFirst()
            // Telegram exposes TextDetailCell as a single "<link>: <label>" accessibility node.
            if (node.className in detailCellClasses) {
                val text = node.text.orEmpty()
                val label = text.substringAfterLast(": ", "").trim().lowercase()
                if (label in linkLabels) {
                    channelAddress(text.substringBeforeLast(": "), bareLink = true)?.let { return it }
                }
            }
            pending.addAll(node.children)
        }
        return null
    }
}
