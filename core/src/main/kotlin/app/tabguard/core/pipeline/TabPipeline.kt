package app.tabguard.core.pipeline

import app.tabguard.core.classify.Classifier
import app.tabguard.core.match.LocalMatcher
import app.tabguard.core.model.Category
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * Checks address rules as soon as a new address is observed. Title and remote checks wait
 * for tab events to settle, then run separately from navigation events.
 * A blocked page is blocked again when the user returns to it (e.g. with Back), except
 * immediately repeated within [BLOCK_COOLDOWN_MS] of the previous block, so one visit redirects only once.
 */
class TabPipeline(
    private val scope: CoroutineScope,
    private val classifier: Classifier,
    private val categories: suspend () -> List<Category>,
    private val onBlock: suspend (TabSnapshot, Verdict.Block) -> Unit,
    private val onUnknown: (String) -> Unit = {},
    private val debounceMs: Long = 500,
    private val now: () -> Long = System::currentTimeMillis,
    private val extraAddressCheck: suspend (TabSnapshot, List<Category>) -> Verdict.Block? = { _, _ -> null },
) {
    private val lock = Any()
    private var pending: Job? = null
    private var addressCheck: Job? = null
    private var observedAddress: AddressKey? = null
    private var lastHandled: TabSnapshot? = null
    private var lastBlockAddress: AddressKey? = null
    private var lastBlockAt = 0L

    fun clearObservedAddress() {
        synchronized(lock) {
            observedAddress = null
            lastHandled = null
            pending?.cancel()
        }
    }

    fun submit(tab: TabSnapshot, addressOnly: Boolean = false) {
        synchronized(lock) {
            val address = tab.addressKey
            val addressChanged = observedAddress != address
            if (addressChanged) {
                observedAddress = address
                lastHandled = null
                if (lastBlockAddress != address) lastBlockAddress = null
            }
            val retry = lastBlockAddress == address && addressCheck?.isActive != true
            if ((addressChanged || retry) && !inCooldown(tab)) {
                addressCheck = scope.launch { checkAddress(tab) }
            }

            pending?.cancel()
            if (addressOnly) return
            val firstCheck = addressCheck
            pending = scope.launch {
                delay(debounceMs)
                firstCheck?.join()
                synchronized(lock) {
                    if (tab == lastHandled || inCooldown(tab)) return@launch
                    lastHandled = tab
                }
                scope.launch { handle(tab) }
            }
        }
    }

    private suspend fun checkAddress(tab: TabSnapshot) {
        try {
            if (LocalMatcher.isAllowlisted(tab)) return
            val rules = categories()
            val decision = LocalMatcher.matchAddress(tab, rules) ?: extraAddressCheck(tab, rules)
            if (decision != null) block(tab, decision)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportError(e)
        }
    }

    private suspend fun handle(tab: TabSnapshot) {
        try {
            when (val verdict = classifier.classify(tab, categories())) {
                is Verdict.Block -> block(tab, verdict)
                is Verdict.Unknown -> onUnknown(verdict.reason)
                Verdict.Allow -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            reportError(e)
        }
    }

    private suspend fun block(tab: TabSnapshot, verdict: Verdict.Block) {
        synchronized(lock) {
            if (observedAddress != tab.addressKey || inCooldown(tab)) return
            lastBlockAddress = tab.addressKey
            lastBlockAt = now()
            if (lastHandled == tab) lastHandled = null
        }
        onBlock(tab, verdict)
    }

    private fun inCooldown(tab: TabSnapshot) =
        tab.addressKey == lastBlockAddress && now() - lastBlockAt < BLOCK_COOLDOWN_MS

    private data class AddressKey(val pkg: String, val window: Int?, val url: String?, val trusted: Boolean)
    private val TabSnapshot.addressKey get() = AddressKey(packageName, windowId, url, trustedAddress)

    private fun reportError(e: Exception) = onUnknown("error: ${e.message ?: e.javaClass.simpleName}")

    companion object {
        const val BLOCK_COOLDOWN_MS = 2_000L
    }
}
