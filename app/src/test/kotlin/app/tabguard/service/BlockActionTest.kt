package app.tabguard.service

import android.app.Application
import android.content.ClipboardManager
import android.content.ClipData
import androidx.test.core.app.ApplicationProvider
import app.tabguard.core.model.TabSnapshot
import app.tabguard.core.model.Verdict
import app.tabguard.core.model.VerdictSource
import app.tabguard.data.AppDatabase
import app.tabguard.data.BundledLists
import app.tabguard.data.CategoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class BlockActionTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var repo: CategoryRepository
    private lateinit var action: BlockAction
    private val events = mutableListOf<String>()

    @Before
    fun setUp() {
        db = AppDatabase.build(app, inMemory = true)
        repo = CategoryRepository(db, BundledLists { "".byteInputStream() })
        action = BlockAction(app, repo, clock = { 42L }, mainDispatcher = Dispatchers.Unconfined, leaveScreen = { events += "back"; true })
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `perform records event locally and leaves clipboard untouched`() = runBlocking {
        val id = repo.observeWithCounts().first().first { it.bundledList == "adult" }.category.id
        val clipboard = app.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("prior", "keep"))
        action.perform(TabSnapshot("b", "x.com", "Горячее видео"), Verdict.Block(id, VerdictSource.KEYWORD))

        assertEquals("keep", clipboard.primaryClip!!.getItemAt(0).text.toString())
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals("Контент заблокирован", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertEquals(1, repo.observeWithCounts().first().first { it.bundledList == "adult" }.blockCount)
    }

    @Test
    fun `search keyboard and screen close together count once without suppressing either exit`() = runBlocking {
        val id = repo.observeWithCounts().first().first { it.bundledList == "adult" }.category.id
        val tab = TabSnapshot("org.telegram.messenger", null, null, 7)
        val block = Verdict.Block(id, VerdictSource.KEYWORD)
        var now = 100L
        val local = BlockAction(app, repo, clock = { now }, mainDispatcher = Dispatchers.Unconfined,
            leaveScreen = { events += "back"; true })
        local.perform(tab, block, search = true)
        now += 400
        local.perform(tab, block, search = true)
        assertEquals(listOf("back", "back"), events)
        assertEquals(1, db.events().count())
        now += 2500
        local.perform(tab, block, search = true)
        assertEquals(2, db.events().count())
    }

    @Test
    fun `perform for deleted category does nothing`() = runBlocking {
        action.perform(TabSnapshot("b", "x.com", "t"), Verdict.Block(999, VerdictSource.CLAUDE))
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(0, db.events().count())
    }

    @Test
    fun `perform presses back without an external intent`() = runBlocking {
        val id = repo.observeWithCounts().first().first { it.bundledList == "adult" }.category.id
        action.perform(TabSnapshot("b", "x.com", "t"), Verdict.Block(id, VerdictSource.DOMAIN))
        assertEquals(listOf("back"), events)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `disabled category cannot trigger a delayed exit`() = runBlocking {
        val id = repo.observeWithCounts().first().first { it.bundledList == "adult" }.category.id
        repo.setEnabled(id, false)
        action.perform(TabSnapshot("b", "x.com", "t"), Verdict.Block(id, VerdictSource.KEYWORD))
        assertTrue(events.isEmpty())
        assertEquals(0, db.events().count())
    }

    @Test
    fun `stale screen does not open support or count a block`() = runBlocking {
        val id = repo.observeWithCounts().first().first { it.bundledList == "adult" }.category.id
        val guarded = BlockAction(app, repo, mainDispatcher = Dispatchers.Unconfined, leaveScreen = { false })
        guarded.perform(TabSnapshot("b", "x.com", "t"), Verdict.Block(id, VerdictSource.DOMAIN))
        assertNull(shadowOf(app).nextStartedActivity)
        assertEquals(0, db.events().count())
    }

    @Test
    fun `deleted category does not press back`() = runBlocking {
        action.perform(TabSnapshot("b", "x.com", "t"), Verdict.Block(999, VerdictSource.DOMAIN))
        assertEquals(emptyList<String>(), events)
    }
}
