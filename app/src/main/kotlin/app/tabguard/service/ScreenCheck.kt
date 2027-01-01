package app.tabguard.service

import app.tabguard.core.model.TabSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Keep just the current work. No query survives completion or a switch of screen. */
internal class ScreenCheck<T>(private val scope: CoroutineScope) {
    // A replaced global field may have the same window and text but must get a fresh deadline.
    private var pending: Triple<TabSnapshot, T, Any?>? = null
    private var job: Job? = null

    @Synchronized
    fun submit(tab: TabSnapshot, value: T, source: Any? = null, action: suspend CoroutineScope.() -> Unit) {
        val key = Triple(tab, value, source)
        if (pending == key && job?.isActive == true) return
        cancel()
        pending = key
        val next = scope.launch(block = action)
        job = next
        next.invokeOnCompletion {
            synchronized(this) {
                if (job === next) {
                    pending = null
                    job = null
                }
            }
        }
    }

    @Synchronized
    fun cancel() {
        pending = null
        job?.cancel()
        job = null
    }
}
