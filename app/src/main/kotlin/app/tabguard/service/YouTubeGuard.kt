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
    private var pending = false

    private data class Panel(val area: Rect, val kind: String, val button: String? = null)
    private var searchButton: Node? = null
    private data class Screen(val mode: Mode, val panels: List<Panel>, val search: Node?)

    private fun stillShorts(root: Node, pkg: String): Boolean {
        if (pkg != YouTubeShorts.PACKAGE) {
            return TabExtractor.extract(pkg, AccessibilityUiNode(root))?.url?.let(YouTubeSearch::web) == Mode.SHORTS
        }
        return listOf("reel_progress_bar", "reel_watch_player", "reel_player_page_container", "reel_time_bar").any { id ->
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
                    searchButton = screen.search
                    val imeTop = service.windows.firstOrNull {
                        it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD
                    }?.let { Rect().apply { it.getBoundsInScreen(this) }.top } ?: Int.MAX_VALUE
                    val safe = usableDisplay()
                    render(screen.panels.mapNotNull { panel ->
                        val clip = Rect(panel.area)
                        clip.bottom = minOf(clip.bottom, imeTop)
                        if (clip.isEmpty || !clip.intersect(safe)) null else panel.copy(area = clip)
                    })
                    if (panels.isNotEmpty() && watchdog?.isActive != true) {
                        watchdog = scope.launch {
                            while (panels.isNotEmpty()) {
                                delay(600)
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
                            }
                        }
                    }
                    if (screen.mode == Mode.SHORTS && !pending && SystemClock.uptimeMillis() - lastExit > 850 &&
                        stillShorts(live, app)) {
                        lastExit = SystemClock.uptimeMillis()
                        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                    }
                }
                if (pending) delay(45)
            } while (pending)
        }
    }

    private fun Node.rect() = Rect().also { getBoundsInScreen(it) }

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
        val shelves = mutableListOf<Rect>()
        while (queue.isNotEmpty() && visited++ < 300) {
            val node = queue.removeFirst()
            val id = node.viewIdResourceName?.substringAfterLast('/')
            val type = node.className?.toString()?.substringAfterLast('.')
            val box = node.rect()
            if (node.isVisibleToUser && !box.isEmpty) {
                if (id != null) nodes.putIfAbsent(id, box)
                if (web && type == "WebView") webView = box
                if (web && type == "SearchView") webInput = box
                if (web && node.isFocused && node.isEditable && id != null &&
                    TabExtractor.URL_BAR_ID_SUFFIXES.any { node.viewIdResourceName?.endsWith(it) == true }) return null
                val label = (node.contentDescription ?: node.text)?.toString()?.trim()
                if (label in searchLabels && type != "EditText" && search == null) search = node
                if (label == "Shorts") {
                    val row = node.parent?.rect()
                    if (row != null && row.height() <= 72 * density && row.bottom >= root.rect().bottom - 72 * density) {
                        nav = row
                    } else if (type != "Button") {
                        shelves.add(box)
                    }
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
                shelves.forEach { mask(it, "SHELF") }
            }
            Mode.WATCH -> {
                val player = if (web) nodes["movie_player"] ?: nodes["player-container-id"] ?: nodes["player"]
                    else nodes["watch_player"] ?: nodes["watch_while_time_bar_view_overlay"]
                if (player != null && player.width() >= area.width() * 0.75) {
                    below(player.bottom, "Назад")
                    for (key in listOf("player_control_next_button_touch_area", "autonav_toggle")) {
                        nodes[key]?.let { mask(it, "CONTROL") }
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
        return Screen(mode, masks, search.takeIf { mode == Mode.BROWSE })
    }

    private fun clicked(panel: Panel) {
        val root = service.rootInActiveWindow ?: return
        val pkg = root.packageName?.toString() ?: return
        if (owner != (pkg to root.windowId)) return
        if (pkg in browsers && TabExtractor.extract(pkg, AccessibilityUiNode(root))?.url?.let(YouTubeSearch::web) == null)
            return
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
        owner = null
        searchButton = null
        watchdog?.cancel()
        watchdog = null
        removePanels()
    }

    fun close() {
        scope.cancel()
        clear()
    }

    private companion object {
        val searchLabels = setOf("Поиск", "Поиск на YouTube", "Search", "Search YouTube")
    }
}
