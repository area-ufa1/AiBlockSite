package app.tabguard.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.core.app.ServiceCompat
import app.tabguard.R
import app.tabguard.container
import app.tabguard.core.classify.ClassifierChain
import app.tabguard.core.lock.Lock
import app.tabguard.core.lock.LockState
import app.tabguard.core.lock.ProtectedScreens
import app.tabguard.core.match.LocalMatcher
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict
import app.tabguard.core.model.VerdictSource
import app.tabguard.core.ui.YouTubeShorts
import app.tabguard.core.ui.YouTubeSearch
import app.tabguard.core.pipeline.TabPipeline
import app.tabguard.core.ui.TabExtractor
import app.tabguard.core.ui.TelegramContent
import app.tabguard.core.ui.TelegramProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Filters supported screens on device. */
class TabGuardAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pipeline: TabPipeline? = null
    private var browsers: Set<String> = emptySet()
    private var lock: StateFlow<LockState>? = null
    private var lastToastAt = 0L
    private var lastProtectedAt = 0L
    private var blockAction: BlockAction? = null
    private var youtubeCategoryId: StateFlow<Long?>? = null
    private var lastShortsBlockAt = 0L
    private val telegramCheck = ScreenCheck<TelegramContent.Screen>(scope)
    private val inputCheck = ScreenCheck<String>(scope)
    private var youtubeGuard: YouTubeGuard? = null

    override fun onServiceConnected() {
        running = true
        startGuardForeground()
        val c = container
        scope.launch {
            if (c.repository.enabledCategories().any { it.adultFilter }) c.neural.warmUp()
        }
        browsers = queryBrowsers()
        scope.launch(Dispatchers.Main.immediate) {
            c.settings.searchOnly.collect { enabled ->
                if (enabled && youtubeGuard == null) {
                    youtubeGuard = YouTubeGuard(this@TabGuardAccessibilityService, browsers)
                    rootInActiveWindow?.packageName?.toString()?.let { youtubeGuard?.event(it) }
                } else if (!enabled) {
                    youtubeGuard?.close()
                    youtubeGuard = null
                }
            }
        }
        lock = c.settings.lock.stateIn(scope, SharingStarted.Eagerly, LockState())
        val action = BlockAction(this, c.repository, leaveScreen = ::leaveBlockedScreen)
        blockAction = action
        youtubeCategoryId = c.repository.observeWithCounts()
            .map { rows -> rows.firstOrNull { it.bundledList == "youtube-fun" && it.category.enabled }?.category?.id }
            .stateIn(scope, SharingStarted.Eagerly, null)
        pipeline = TabPipeline(
            scope = scope,
            classifier = ClassifierChain({ null }),
            categories = c.repository::enabledCategories,
            onBlock = { tab, block -> action.perform(tab, block) },
            extraAddressCheck = { tab, rules -> c.neural.filter(kotlin.coroutines.coroutineContext).address(tab, rules) },
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        youtubeGuard?.event(pkg)
        val typing = event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
        if (!TelegramProfile.isTelegram(pkg) && (typing && pkg !in browsers ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED)) return
        val p = pipeline ?: return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != pkg) return
        if (!TelegramProfile.isTelegram(pkg)) telegramCheck.cancel()
        if (pkg == YouTubeShorts.PACKAGE || (pkg !in browsers && !TelegramProfile.isTelegram(pkg))) {
            inputCheck.cancel()
            p.clearObservedAddress()
            if (pkg == YouTubeShorts.PACKAGE) {
                if (youtubeGuard == null) guardYouTubeShorts()
            } else {
                guardSystemScreen(pkg)
            }
            return
        }
        val node = AccessibilityUiNode(root)
        if (TelegramProfile.isTelegram(pkg)) {
            p.clearObservedAddress()
            val screen = TelegramContent.extract(node)
            val tab = TabSnapshot(pkg, null, null, root.windowId)
            val query = screen?.searchQuery
            val source = if (query == null) null else root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (query != null && (source == null || !TelegramContent.sameSearch(node, query) {
                    (it as? AccessibilityUiNode)?.represents(source) == true
                })) {
                inputCheck.cancel()
                telegramCheck.cancel()
                return
            }
            if (query == null) inputCheck.cancel() else checkInput(tab, query, source)
            if (screen == null) telegramCheck.cancel() else checkTelegram(tab, screen, source)
        } else {
            val query = browserQuery(root, pkg)
            if (query != null) {
                p.clearObservedAddress()
                checkInput(TabSnapshot(pkg, null, null, root.windowId), query.second)
                return
            }
            inputCheck.cancel()
            if (typing) return
            TabExtractor.extract(pkg, node)?.let {
                if (youtubeGuard != null && it.url?.let(YouTubeSearch::web) == YouTubeSearch.Mode.SHORTS) {
                    p.clearObservedAddress()
                } else p.submit(it.copy(windowId = root.windowId))
            }
        }
    }

    override fun onInterrupt() = Unit

    private fun browserQuery(root: AccessibilityNodeInfo, pkg: String): Pair<AccessibilityNodeInfo, String>? {
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
        if (field.packageName?.toString() != pkg || !field.isVisibleToUser || !field.isEditable ||
            field.isPassword || root.windowId != field.windowId) return null
        var parent = field.parent
        repeat(40) {
            val current = parent ?: return TabExtractor.searchInput(
                pkg, AccessibilityUiNode(field), field.textSelectionStart, field.textSelectionEnd,
            )?.let { field to it }
            if (current.className?.toString() == "android.webkit.WebView") return null
            parent = current.parent
        }
        return null
    }

    private fun checkInput(tab: TabSnapshot, query: String, source: AccessibilityNodeInfo? = null) {
        inputCheck.submit(tab, query, source) {
            val verdict = checkTypedQuery(
                tab.packageName, query, container.repository.enabledCategories(), container.neural.filter(coroutineContext),
            ) ?: return@submit
            blockAction?.perform(tab, verdict, search = true) { current ->
                val root = rootInActiveWindow ?: return@perform false
                if (root.packageName?.toString() != current.packageName || root.windowId != current.windowId)
                    return@perform false
                if (TelegramProfile.isTelegram(current.packageName)) {
                    val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return@perform false
                    if (field != source) return@perform false
                    val confirmed = TelegramContent.sameSearch(AccessibilityUiNode(root), query) {
                        (it as? AccessibilityUiNode)?.represents(field) == true
                    }
                    if (!confirmed || !field.refresh() || !field.isFocused || !field.isVisibleToUser ||
                        field.windowId != root.windowId || field.packageName?.toString() != current.packageName ||
                        field.className?.toString() != "android.widget.EditText" || field.isPassword ||
                        field.text?.toString() != query) return@perform false
                    // Back can dismiss only the keyboard. Clear exact blocked handles and standalone badges.
                    val cleared = TelegramContent.clearableQuery(query) && field.isEditable && clearSearch(field)
                    return@perform performGlobalAction(GLOBAL_ACTION_BACK) || cleared || performGlobalAction(GLOBAL_ACTION_HOME)
                }
                val (field, text) = browserQuery(root, current.packageName) ?: return@perform false
                if (text != query) return@perform false
                val cleared = clearSearch(field)
                performGlobalAction(GLOBAL_ACTION_BACK) || cleared || performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }
    }

    private fun clearSearch(field: AccessibilityNodeInfo): Boolean {
        val empty = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, empty)
    }

    private fun checkTelegram(tab: TabSnapshot, screen: TelegramContent.Screen, source: AccessibilityNodeInfo?) {
        val repo = container.repository
        telegramCheck.submit(tab, screen, source) {
            val verdict = screen.matchContent(repo.enabledCategories(), container.neural.filter(coroutineContext)) ?: return@submit
            blockAction?.perform(tab, verdict, search = screen.search) { current ->
                val root = rootInActiveWindow ?: return@perform false
                if (root.packageName?.toString() != current.packageName || root.windowId != current.windowId ||
                    (screen.search && (source == null || root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) != source)) ||
                    TelegramContent.extract(AccessibilityUiNode(root)) != screen) return@perform false
                performGlobalAction(GLOBAL_ACTION_BACK) || performGlobalAction(GLOBAL_ACTION_HOME)
            }
        }
    }

    private fun leaveBlockedScreen(tab: TabSnapshot): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != tab.packageName || root.windowId != tab.windowId) return false
        val node = AccessibilityUiNode(root)
        if (tab.packageName == YouTubeShorts.PACKAGE) {
            if (!YouTubeShorts.isShortsPlayer(tab.packageName, node)) return false
        } else {
            val live = TabExtractor.extract(tab.packageName, node) ?: return false
            if (!LocalMatcher.sameBrowserPage(tab, live)) return false
        }

        if (performGlobalAction(GLOBAL_ACTION_BACK)) return true
        val left = performGlobalAction(GLOBAL_ACTION_HOME)
        if (!left) Log.w(TAG, "Android rejected navigation away from the blocked screen")
        return left
    }

    /** Shorts in the YouTube app, while «YouTube: развлечения» is on: leave the player. */
    private fun guardYouTubeShorts() {
        val categoryId = youtubeCategoryId?.value ?: return
        val action = blockAction ?: return
        val root = rootInActiveWindow ?: return
        if (!YouTubeShorts.isShortsPlayer(YouTubeShorts.PACKAGE, AccessibilityUiNode(root))) return
        val now = System.currentTimeMillis()
        if (now - lastShortsBlockAt < SHORTS_REPEAT_MS) {
            // Still on Shorts right after a block (Back landed on the next Short): just leave again.
            performGlobalAction(GLOBAL_ACTION_BACK)
            return
        }
        lastShortsBlockAt = now
        scope.launch { action.perform(SHORTS_TAB.copy(windowId = root.windowId), Verdict.Block(categoryId, VerdictSource.PREFIX)) }
    }

    /** Leaves the settings/uninstall screens that would switch protection off while changes are closed. */
    private fun guardSystemScreen(pkg: String) {
        if (!pkg.endsWith("settings") && !pkg.endsWith("packageinstaller")) return
        val state = lock?.value ?: return
        val now = System.currentTimeMillis()
        if (state.mode == null || Lock.isUnlocked(Lock.settle(state, now), now)) return
        val root = rootInActiveWindow ?: return
        // The "Force stop?" dialog doesn't name the app: it counts right after a protected screen.
        val recent = now - lastProtectedAt < 5_000
        if (!ProtectedScreens.isProtected(pkg, AccessibilityUiNode(root), recent)) return
        lastProtectedAt = now
        performGlobalAction(GLOBAL_ACTION_BACK)
        if (now - lastToastAt > 3_000) {
            lastToastAt = now
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(this, R.string.protected_screen, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Foreground state keeps the firmware from killing us; if Android refuses, protection still runs. */
    private fun startGuardForeground() {
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            ServiceCompat.startForeground(this, GuardNotification.ID, GuardNotification.build(this), type)
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException or a missing notification permission.
        }
    }

    override fun onDestroy() {
        running = false
        youtubeGuard?.close()
        youtubeGuard = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TabGuardAccessibility"
        private const val SHORTS_REPEAT_MS = 5_000L
        private val SHORTS_TAB = TabSnapshot(YouTubeShorts.PACKAGE, "https://www.youtube.com/shorts/", "YouTube Shorts")

        /** True while Android actually has the service connected (same process as the UI). */
        @Volatile
        var running = false
            private set
    }

    private fun queryBrowsers(): Set<String> =
        packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")), PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }
            .toSet() + setOf("com.android.chrome", "com.yandex.browser") - packageName
}
