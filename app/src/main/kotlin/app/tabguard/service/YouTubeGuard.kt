package app.tabguard.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.widget.LinearLayout
import android.widget.TextView
import app.tabguard.core.ui.TabExtractor
import app.tabguard.core.ui.YouTubeSearch
import app.tabguard.core.ui.YouTubeSearch.Mode
import app.tabguard.core.ui.YouTubeShorts
import kotlinx.coroutines.*

/** Local, non-focusable panels bounded to the active YouTube surface. No screenshots or saved queries. */
internal class YouTubeGuard(private val service: AccessibilityService, private val browsers: Set<String>) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val density = service.resources.displayMetrics.density
    private val panels = mutableListOf<Pair<Panel, View>>()
    private var refresh: Job? = null
    private var lastExit = 0L
    private var owner: Pair<String, Int>? = null
    private var watchdog: Job? = null
    private var watchingNativeVideo = false
    private var pending = false

    private data class Panel(val area: Rect, val kind: String, val button: String? = null)
    private var searchButton: Node? = null
    private data class Screen(
        val mode: Mode, val panels: List<Panel>, val search: Node? = null, val dismiss: String? = null,
        val scroller: Node? = null, val replay: Node? = null,
    )
    private var scroller: Node? = null
    private var replay: Node? = null
    private val normalTimeout = runCatching { service.serviceInfo?.notificationTimeout }.getOrNull() ?: 300L
    private var accelerated = false

    private fun accelerate(on: Boolean) {
        if (accelerated == on) return
        runCatching {
            val config = service.serviceInfo ?: return
            config.notificationTimeout = if (on) 45L else normalTimeout
            service.serviceInfo = config
            accelerated = on
        }
    }

    private fun stillShorts(root: Node, pkg: String): Boolean {
        if (pkg != YouTubeShorts.PACKAGE) {
            return TabExtractor.extract(pkg, AccessibilityUiNode(root))?.url?.let(YouTubeSearch::web) == Mode.SHORTS
        }
        return YouTubeSearch.shortsMarkers.any { id ->
            root.findAccessibilityNodeInfosByViewId("$pkg:id/$id").any { it.isVisibleToUser }
        }
    }

    fun event(pkg: String) {
        if (pkg == service.packageName && owner != null &&
            service.rootInActiveWindow?.packageName?.toString() == owner?.first) return
        if (pkg != YouTubeShorts.PACKAGE && pkg !in browsers && owner == null && refresh == null) return
        if (refresh?.isActive == true) {
            pending = true
            return
        }
        refresh = scope.launch {
            do {
                pending = false
                val root = service.rootInActiveWindow
                val app = root?.packageName?.toString()
                if (root == null || app == null || (app != YouTubeShorts.PACKAGE && app !in browsers)) {
                    clear()
                    break
                }
                val current = app to root.windowId
                if (current != owner) clear()
                if (app == YouTubeShorts.PACKAGE) accelerate(true)
                val screen = withContext(Dispatchers.Default) {
                    runCatching { inspect(root, app) }.getOrNull()
                }
                val live = service.rootInActiveWindow
                if (live?.windowId != current.second || live.packageName?.toString() != app) {
                    clear()
                    continue
                }
                if (screen == null) {
                    clear()
                } else {
                    owner = current
                    watchingNativeVideo = app == YouTubeShorts.PACKAGE && screen.mode == Mode.WATCH
                    accelerate(true)
                    searchButton = screen.search
                    scroller = screen.scroller
                    replay = screen.replay
                    val imeTop = service.windows.firstOrNull {
                        it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
                    }?.let { Rect().apply { it.getBoundsInScreen(this) }.top } ?: Int.MAX_VALUE
                    val safe = usableDisplay()
                    render(screen.panels.mapNotNull { panel ->
                        val clip = Rect(panel.area)
                        clip.bottom = minOf(clip.bottom, imeTop)
                        if (clip.isEmpty || !clip.intersect(safe)) null else panel.copy(area = clip)
                    })
                    if ((watchingNativeVideo || panels.isNotEmpty()) && watchdog?.isActive != true) {
                        watchdog = scope.launch {
                            while (watchingNativeVideo || panels.isNotEmpty()) {
                                delay(if (watchingNativeVideo) 450 else 600)
                                val active = service.rootInActiveWindow
                                if (active?.windowId != current.second || active.packageName?.toString() != app) {
                                    clear()
                                    break
                                }
                                if (app in browsers && TabExtractor.extract(app, AccessibilityUiNode(active))
                                        ?.url?.let(YouTubeSearch::web) == null) {
                                    clear()
                                    break
                                }
                                // End screens can replace the controls without a content-change event.
                                if (watchingNativeVideo && refresh?.isActive != true &&
                                    (panels.any { it.first.kind == "SUGGESTIONS" } ||
                                        listOf("cancel_button", "engagement_close_button").any { key ->
                                            active.findAccessibilityNodeInfosByViewId("$app:id/$key").any { it.isVisibleToUser }
                                        })) event(app)
                            }
                        }
                    }
                    if (screen.mode == Mode.SHORTS || screen.dismiss != null) {
                        val fresh = service.rootInActiveWindow
                        if (fresh?.windowId == current.second && fresh.packageName?.toString() == app) {
                            if (screen.mode == Mode.SHORTS && SystemClock.uptimeMillis() - lastExit > 800 &&
                                stillShorts(fresh, app)) {
                                lastExit = SystemClock.uptimeMillis()
                                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                            } else if (app == YouTubeShorts.PACKAGE && screen.dismiss != null) {
                                dismissSuggestion(fresh, screen.dismiss)
                            }
                        }
                    }
                }
                if (pending) delay(45)
            } while (pending)
        }
    }

    private fun Node.rect() = Rect().also { getBoundsInScreen(it) }

    /** Only the two confirmed native video overlays, never an arbitrary dialog or web page. */
    private fun dismissSuggestion(root: Node, id: String) {
        fun find(key: String) = root.findAccessibilityNodeInfosByViewId("${YouTubeShorts.PACKAGE}:id/$key")
            .firstOrNull { it.isVisibleToUser && !it.rect().isEmpty }
        val player = (find("watch_while_time_bar_view_overlay") ?: find("watch_player"))?.rect() ?: return
        val target = find(id) ?: return
        if (!target.isClickable || !player.contains(target.rect().centerX(), target.rect().centerY())) return
        when (id) {
            "cancel_button" -> if (find("video_title") == null || find("play_button") == null ||
                find("touch_area") == null) return
            "engagement_close_button" -> if ((find("related_endscreen_results")?.rect()?.height() ?: 0)
                <= player.height() / 4) return
            else -> return
        }
        target.performAction(Node.ACTION_CLICK)
    }

    /** Edge-to-edge app roots include the system navigation buttons on XOS. */
    @Suppress("DEPRECATION")
    private fun usableDisplay(): Rect {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val safe = runCatching {
                val metrics = wm.currentWindowMetrics
                val bars = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                Rect(metrics.bounds).apply { inset(bars.left, bars.top, bars.right, bars.bottom) }
                    .takeIf { bars.bottom > 0 || bars.left > 0 || bars.right > 0 }
            }.getOrNull()
            if (safe != null) return safe
        }
        val size = android.graphics.Point().also { wm.defaultDisplay.getRealSize(it) }
        fun dimen(name: String, dp: Int): Int {
            val id = service.resources.getIdentifier(name, "dimen", "android")
            return if (id == 0) (dp * density).toInt() else service.resources.getDimensionPixelSize(id)
        }
        return Rect(0, dimen("status_bar_height", 36), size.x, size.y - dimen("navigation_bar_height", 48))
    }

    private fun inspect(root: Node, app: String): Screen? {
        val web = app != YouTubeShorts.PACKAGE
        val address = if (web) TabExtractor.extract(app, AccessibilityUiNode(root))?.url else null
        val route = address?.let(YouTubeSearch::web)
        if (web && route == null) return null
        val nodes = mutableMapOf<String, Rect>()
        val queue = ArrayDeque(listOf(root))
        var visited = 0
        var webView: Rect? = null
        var webInput: Rect? = null
        var nav: Rect? = null
        var search: Node? = null
        var results: Node? = null
        var restart: Node? = null
        val cards = mutableListOf<Rect>()
        val shelves = mutableListOf<Rect>()
        while (queue.isNotEmpty() && visited++ < 300) {
            val node = queue.removeFirst()
            val id = node.viewIdResourceName?.substringAfterLast('/')
            val type = node.className?.toString()?.substringAfterLast('.')
            val box = node.rect()
            if (node.isVisibleToUser && !box.isEmpty) {
                if (!web && id in YouTubeSearch.shortsMarkers) {
                    return Screen(Mode.SHORTS, listOf(Panel(root.rect(), "SHORTS", "Назад")))
                }
                if (id != null) nodes.putIfAbsent(id, box)
                if (web && type == "WebView") webView = box
                if (web && type == "WebView" && route == Mode.SHORTS) {
                    return Screen(Mode.SHORTS, listOf(Panel(box, "SHORTS", "Назад")))
                }
                if ((!web && id == "results") || (web && type == "WebView")) results = node
                if (web && type == "SearchView") webInput = box
                if (web && node.isFocused && node.isEditable && id != null &&
                    TabExtractor.URL_BAR_ID_SUFFIXES.any { node.viewIdResourceName?.endsWith(it) == true }) return null
                val label = (node.contentDescription ?: node.text)?.toString()?.trim()
                if (YouTubeSearch.recommendation(id, label) ||
                    (node.isClickable && label?.startsWith("Suggested: ", true) == true) ||
                    (node.isClickable && label?.startsWith("Рекомендуем: ", true) == true)) cards.add(box)
                if (web && type == "Button" && label in replayLabels &&
                    nodes["movie_player"]?.contains(box) == true) restart = node
                if (label in searchLabels && type != "EditText" && search == null) search = node
                if (label == "Shorts") {
                    val row = node.parent?.rect()
                    if (row != null && row.height() <= 72 * density && row.bottom >= root.rect().bottom - 72 * density) {
                        nav = row
                    } else if (type != "Button") {
                        shelves.add(box)
                    }
                }
                if (id == "reel_item_thumbnail" || id == "shorts-thumbnail" ||
                    (node.isClickable && (label?.startsWith("Shorts, ") == true ||
                        label?.startsWith("Shorts: ") == true))) shelves.add(box)
                val viewport = results?.rect()
                if (web && route == Mode.RESULTS && node.isClickable && viewport != null &&
                    box.width() in viewport.width() / 4..viewport.width() * 3 / 5 &&
                    box.height() > box.width() * 13 / 10) shelves.add(box)
                if (node.childCount == 2 && box.width() > root.rect().width() * 0.80 && viewport != null) {
                    val left = node.getChild(0)?.rect()
                    val right = node.getChild(1)?.rect()
                    // The accessibility tree clips a partial row at both ends of the scrolling list.
                    val clippedPair = !web && (box.bottom == viewport.bottom || box.top == viewport.top) &&
                        left != null && right != null && left.width() in box.width() * 47 / 100..box.width() / 2 &&
                        kotlin.math.abs(left.width() - right.width()) <= density && left.height() == right.height() &&
                        node.getChild(0)?.childCount == 0 && node.getChild(1)?.childCount == 0
                    if (left != null && right != null && left.right <= right.left &&
                        kotlin.math.abs(left.top - right.top) <= density * 3 &&
                        (clippedPair || YouTubeSearch.portraitPair(box.width(), left.width(), right.width(), left.height(), right.height())))
                        shelves.add(box)
                }
            }
            if (id == "watch_list" || id == "results_recycler_view" || id == "inline_player_container") continue
            for (index in 0 until minOf(node.childCount, 50)) node.getChild(index)?.let(queue::addLast)
        }
        val area = if (web) webView ?: return null else nodes["action_bar_root"] ?: root.rect()
        if (area.isEmpty) return null
        val mode = when {
            !web -> YouTubeSearch.native(nodes.keys)
            webInput != null -> Mode.INPUT
            else -> route ?: return null
        }
        val masks = mutableListOf<Panel>()
        var dismiss: String? = null
        fun mask(box: Rect, kind: String, button: String? = null) {
            val clipped = Rect(box)
            if (clipped.intersect(area)) masks.add(Panel(clipped, kind, button))
        }
        fun below(y: Int, button: String? = null) = mask(Rect(area.left, y, area.right, area.bottom), mode.name, button)
        when (mode) {
            Mode.INPUT -> below((webInput ?: nodes["toolbar"] ?: nodes["search_box"])?.bottom ?: return null)
            Mode.RESULTS -> {
                val bar = nodes["bottom_bar_container"] ?: nav
                if (bar != null) below(bar.top)
                val viewport = results?.rect() ?: Rect(area)
                if (bar != null) viewport.bottom = minOf(viewport.bottom, bar.top)
                val covered = shelves.mapNotNull {
                    val r = Rect(it)
                    if (r.intersect(viewport)) r else null
                }.sortedBy { it.top }
                val rows = mutableListOf<Rect>()
                for (r in covered) {
                    val prev = rows.lastOrNull()
                    if (prev != null && r.top <= prev.bottom + density * 3 && prev.left <= r.right && r.left <= prev.right)
                        prev.union(r)
                    else rows.add(r)
                }
                for (row in rows) {
                    fun clipped(gap: Int) = YouTubeSearch.extendGrid(viewport.width(), viewport.height(),
                        row.width(), row.height(), gap)
                    if (clipped(row.top - viewport.top)) row.top = viewport.top
                    if (clipped(viewport.bottom - row.bottom)) row.bottom = viewport.bottom
                    mask(row, "SHELF", if (row.height() > area.height() / 3 &&
                        results?.isScrollable == true) "Дальше" else null)
                }
            }
            Mode.WATCH -> {
                val player = if (web) nodes["movie_player"] ?: nodes["player-container-id"] ?: nodes["player"]
                    else nodes["watch_player"] ?: nodes["watch_while_time_bar_view_overlay"]
                if (player != null && player.width() >= area.width() * 0.75) {
                    below(player.bottom, "Назад")
                    if (!web) dismiss = YouTubeSearch.dismissId(nodes.keys,
                        nodes["related_endscreen_results"]?.height() ?: 0, player.height())
                    if (dismiss != null || restart != null) {
                        mask(player, "SUGGESTIONS", if (restart != null) "Повторить" else "Назад")
                    } else {
                        val controls = mutableListOf<Rect>()
                        for (card in cards.sortedByDescending { it.width() * it.height() }) {
                            val clipped = Rect(card)
                            if (clipped.intersect(player) && controls.none { it.contains(clipped) })
                                controls.add(clipped)
                        }
                        controls.take(10).forEach { mask(it, "CONTROL") }
                    }
                } else {
                    below(area.top, "Назад")
                }
            }
            Mode.BROWSE -> {
                val top = nodes[if (web) "header-bar" else "toolbar"]
                val showBar = top != null && search != null && top.contains(search.rect())
                below(if (showBar) top!!.bottom else area.top, if (showBar) "Открыть поиск" else "Назад")
            }
            Mode.SHORTS -> below(area.top, "Назад")
        }
        return Screen(mode, masks, search.takeIf { mode == Mode.BROWSE }, dismiss,
            results.takeIf { mode == Mode.RESULTS }, restart.takeIf { mode == Mode.WATCH })
    }

    private fun clicked(panel: Panel) {
        val root = service.rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (owner != (pkg to root.windowId)) return
        if (pkg in browsers && TabExtractor.extract(pkg, AccessibilityUiNode(root))?.url?.let(YouTubeSearch::web) == null)
            return
        if (panel.button == "Дальше") {
            val list = scroller ?: return
            if (list.refresh() && list.windowId == root.windowId && list.isVisibleToUser)
                list.performAction(Node.ACTION_SCROLL_FORWARD)
            return
        }
        if (panel.button == "Повторить") {
            val button = replay ?: return
            if (button.refresh() && button.windowId == root.windowId && button.isVisibleToUser &&
                panel.area.contains(button.rect()) &&
                (button.contentDescription ?: button.text)?.toString()?.trim() in replayLabels)
                button.performAction(Node.ACTION_CLICK)
            return
        }
        if (panel.button == "Открыть поиск") {
            val target = searchButton ?: return
            if (target.refresh() && target.windowId == root.windowId && target.isVisibleToUser &&
                target.rect().bottom <= panel.area.top &&
                (target.contentDescription ?: target.text)?.toString()?.trim() in searchLabels) {
                if (!target.performAction(Node.ACTION_CLICK)) target.parent?.performAction(Node.ACTION_CLICK)
            }
            return
        }
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    }

    private fun panelView(panel: Panel): View {
        val layout = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(if (panel.kind == "CONTROL") Color.BLACK else Color.rgb(15, 15, 15))
            isClickable = true
        }
        if (panel.button != null && panel.area.height() > 92 * density) {
            if (panel.kind == "BROWSE") {
                layout.addView(TextView(service).apply {
                    text = "YouTube  ·  Только поиск"
                    textSize = 18f
                    setTextColor(Color.WHITE)
                    setPadding(0, 0, 0, (20 * density).toInt())
                })
            }
            layout.addView(android.widget.Button(service).apply {
                text = panel.button
                isAllCaps = false
                textSize = 16f
                val inset = (22 * density).toInt()
                setPadding(inset, 0, inset, 0)
                setTextColor(Color.BLACK)
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 30 * density
                    setColor(Color.WHITE)
                }
                setOnClickListener { clicked(panel) }
            })
        }
        return layout
    }

    private fun render(next: List<Panel>) {
        if (panels.map { it.first } == next) return
        removePanels()
        for (panel in next) {
            val r = panel.area
            val params = LayoutParams(r.width(), r.height(), LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.OPAQUE).apply {
                gravity = Gravity.TOP or Gravity.LEFT
                x = r.left
                y = r.top
                title = "TabGuard-" + panel.kind
                if (android.os.Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
            }
            val view = panelView(panel)
            try {
                wm.addView(view, params)
                panels.add(panel to view)
            } catch (_: WindowManager.BadTokenException) {
                clear()
                return
            } catch (_: SecurityException) {
                clear()
                return
            }
        }
    }

    private fun removePanels() {
        panels.forEach { (_, view) -> runCatching { wm.removeViewImmediate(view) } }
        panels.clear()
    }

    private fun clear() {
        accelerate(false)
        owner = null
        watchingNativeVideo = false
        searchButton = null
        scroller = null
        replay = null
        watchdog?.cancel()
        watchdog = null
        removePanels()
    }

    fun close() {
        scope.cancel()
        clear()
    }

    private companion object {
        val replayLabels = setOf("Посмотреть ещё раз", "Watch again", "Replay")
        val searchLabels = setOf("Поиск", "Поиск на YouTube", "Search", "Search YouTube")
    }
}
