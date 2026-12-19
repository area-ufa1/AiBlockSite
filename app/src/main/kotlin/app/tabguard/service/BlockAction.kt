package app.tabguard.service

import android.content.Context
import android.widget.Toast
import app.tabguard.R
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict
import app.tabguard.data.CategoryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Leaves the matched screen, records the block and shows a local notice. */
class BlockAction(
    private val context: Context,
    private val repository: CategoryRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val leaveScreen: (TabSnapshot) -> Boolean,
) {
    private var lastSearchWindow: Int? = null
    private var lastSearchAt: Long? = null

    suspend fun perform(
        tab: TabSnapshot,
        block: Verdict.Block,
        search: Boolean = false,
        exit: (TabSnapshot) -> Boolean = leaveScreen,
    ) {
        val category = repository.get(block.categoryId)?.takeIf { it.enabled } ?: return
        withContext(mainDispatcher) {
            if (!exit(tab)) return@withContext
            val now = clock()
            // Back may first dismiss the keyboard. Still leave search on the next event.
            if (search) {
                if (lastSearchWindow == tab.windowId && lastSearchAt?.let { now - it in 0L..1500L } == true) {
                    return@withContext
                }
                lastSearchWindow = tab.windowId
                lastSearchAt = now
            }
            Toast.makeText(context, R.string.toast_blocked, Toast.LENGTH_SHORT).show()
            repository.recordBlock(category.id, block.source, now)
        }
    }
}
