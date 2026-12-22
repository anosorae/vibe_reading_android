package com.vibereading.app.ui.bookshelf

import android.net.Uri
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import com.vibereading.app.FakeTranslationService
import com.vibereading.app.VibeReadingApp
import com.vibereading.app.data.repository.BookGroupRepository
import com.vibereading.app.data.repository.BookRepository
import com.vibereading.app.data.repository.ChapterRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.Book
import com.vibereading.app.domain.model.Chapter
import com.vibereading.app.domain.model.ShelfGroupFilter
import com.vibereading.app.inMemoryPreferenceStore
import com.vibereading.app.newInMemoryDb
import com.vibereading.app.seedBookAndChapters
import com.vibereading.app.teardownRoomAndMain
import com.vibereading.app.ui.reader.TranslationCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * BookshelfViewModel 单测：书架聚合流（排序/搜索/主题色）、删书编排
 * （协调器释放 + 数据删除）、原文语言修正（清译文重置显示模式）与 TXT 导入链路。
 * Room 用真实内存库、DataStore 用纯内存实现，翻译服务用 Fake。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BookshelfViewModelTest {

    private lateinit var db: com.vibereading.app.data.local.AppDatabase
    private lateinit var bookRepo: BookRepository
    private lateinit var chapterRepo: ChapterRepository
    private lateinit var groupRepo: BookGroupRepository
    private lateinit var settings: SettingsRepository
    private lateinit var coordinatorScope: CoroutineScope
    private var vm: BookshelfViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        db = newInMemoryDb()
        bookRepo = BookRepository(db.bookDao())
        chapterRepo = ChapterRepository(db.chapterDao())
        groupRepo = BookGroupRepository(db.bookGroupDao())
        settings = SettingsRepository(app, inMemoryPreferenceStore())
        coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        // 先 join 干净 VM/协调器在飞的协程再关库、resetMain，避免 Room 线程上
        // 飞行中的 Flow resume 与 resetMain 并发（见 teardownRoomAndMain 注释）
        teardownRoomAndMain(db, vm?.viewModelScope, coordinatorScope)
    }

    private fun newVm(): BookshelfViewModel {
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        val coordinator = TranslationCoordinator(
            chapterRepo, FakeTranslationService(), coordinatorScope, app
        )
        return BookshelfViewModel(
            bookRepo, chapterRepo, groupRepo, settings, coordinator,
            autoDismissMessages = false
        ).also { vm = it }
    }

    /** Room 用真实 IO 线程：等待走真实时钟，避免虚拟时间抢先超时；10s 兼容 CI 冷启动抖动。 */
    private suspend fun <T> awaitReal(block: suspend () -> T): T =
        withContext(Dispatchers.Default) { withTimeout(10_000) { block() } }

    @Test
    fun `shelf items follow sort preference and search query`() = runTest {
        bookRepo.insert(Book(title = "Beta书", lastReadAt = 200L, createdAt = 200L))
        bookRepo.insert(Book(title = "Alpha书", lastReadAt = 100L, createdAt = 300L))
        settings.bookshelf.saveSort(ShelfSort.TITLE)
        settings.bookshelf.saveSortOrder(SortOrder.ASC)
        val viewModel = newVm()

        val sorted = awaitReal { viewModel.uiState.first { it.items.isNotEmpty() } }
        assertEquals(listOf("Alpha书", "Beta书"), sorted.items.map { it.book.title })
        assertEquals(sorted.items, sorted.filteredItems)
        assertEquals(ShelfSort.TITLE, sorted.sort)
        assertEquals(SortOrder.ASC, sorted.sortOrder)

        viewModel.setSearchQuery("beta")
        val filtered = awaitReal {
            viewModel.uiState.first { it.filteredItems.size == 1 && it.searchQuery == "beta" }
        }
        assertEquals(listOf("Beta书"), filtered.filteredItems.map { it.book.title })
        assertEquals(2, filtered.items.size) // 全量列表不受搜索影响
    }

    @Test
    fun `search query lives in ui state and clearing it restores full list`() = runTest {
        seedBookAndChapters(db, bookId = 1L, chapterCount = 1, bookTitle = "Alpha")
        seedBookAndChapters(db, bookId = 2L, chapterCount = 1, bookTitle = "Beta")
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.items.size == 2 } }

        viewModel.setSearchQuery("alpha")
        val filtered = awaitReal {
            viewModel.uiState.first { it.filteredItems.size == 1 && it.searchQuery == "alpha" }
        }
        assertEquals("Alpha", filtered.filteredItems.single().book.title)

        viewModel.setSearchQuery("")
        val reset = awaitReal {
            viewModel.uiState.first { it.filteredItems.size == 2 && it.searchQuery.isEmpty() }
        }
        assertEquals(2, reset.filteredItems.size)
    }

    @Test
    fun `deleteBook removes book with its chapters but keeps reading time`() = runTest {
        seedBookAndChapters(db, bookId = 1L, chapterCount = 2)
        db.readingTimeDao().addSeconds(1L, 100L, 60L)
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.items.isNotEmpty() } }

        viewModel.deleteBook(1L)
        awaitReal { viewModel.uiState.first { it.items.isEmpty() } }

        assertTrue(bookRepo.getShelfItems().first().isEmpty())
        assertTrue(db.chapterDao().getChaptersByBookList(1L).isEmpty())
        assertEquals(
            listOf(60L),
            db.readingTimeDao().observeDailyTotals().first().map { it.seconds }
        )
    }

    @Test
    fun `correctSourceLanguage resets translations and display mode`() = runTest {
        val ids = seedBookAndChapters(db, bookId = 1L, chapterCount = 2)
        chapterRepo.startTranslation(1L, ids[0], 7L)
        chapterRepo.completeTranslation(1L, ids[0], 7L, "旧方向译文")
        chapterRepo.startTranslation(1L, ids[1], 8L)
        chapterRepo.completeTranslation(1L, ids[1], 8L, "旧方向译文二")
        val viewModel = newVm()

        viewModel.correctSourceLanguage(1L, "en")
        // sourceLanguage 与 languageMode 是两次独立写库，两个字段都就绪后再断言
        val book = awaitReal {
            bookRepo.getBookById(1L).first { it?.sourceLanguage == "en" && it.languageMode == "en" }!!
        }
        assertEquals("en", book.languageMode) // 显示模式重置为新原文语言
        val chapters = awaitReal { chapterRepo.getChaptersByBookList(1L) }
        assertTrue(
            chapters.all {
                it.status == Chapter.STATUS_PENDING && it.translatedContent == null
            }
        )
    }

    @Test
    fun `uploadBook imports txt chapters and reports success`() = runTest {
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        val txt = "第一章 起\n\n这是第一章的中文正文内容。\n\n第二章 承\n\n这是第二章的中文正文内容。".toByteArray()
        val uri = Uri.parse("content://test/我的书.txt")
        shadowOf(app.contentResolver).registerInputStream(uri, txt.inputStream())
        val viewModel = newVm()

        viewModel.uploadBook(app, uri)
        val state = awaitReal { viewModel.uiState.first { it.shelfMessage != null } }

        assertFalse(state.isLoading)
        val message = state.shelfMessage!!
        assertTrue(message.text.contains("上传成功"))
        assertTrue(message.text.contains("2 章"))
        assertFalse(message.isError)
        val book = awaitReal { bookRepo.getShelfItems().first { it.isNotEmpty() } }.single().book
        assertEquals("我的书", book.title)
        assertEquals("zh", book.sourceLanguage)
        assertEquals("zh", book.languageMode)
        assertEquals(2, book.totalChapters)
    }

    @Test
    fun `uploadBook detects zh when txt starts with download site preamble`() = runTest {
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        // 《唐醉》真实结构：下载站头部（含 www 网址）被 TxtParser 存成独立「序章」，
        // 旧实现据该章把整本中文书判成英文
        val txt = """
            下载自搜书吧：www.soushu2024.com
            备用地址：www.soushu2025.com
            《唐醉》唐远
            
            --------------------------------------------------
            
            第一章 大唐麟德二年
            
            陈易的睡眠质量一向很好，平常是不太做梦的，不过今天他感觉自己一直在不断地做梦，就似电影胶片在放映一样，许多镜头片断不停地在他脑海里闪现。
            
            第二章 奇遇之后会是什么
            
            正是初春时刻，窗外风景很美，因为空气格外的清新，天地间非常纯静透亮，甚至比在藏区见到的天空还要纯洁明亮。
        """.trimIndent().toByteArray()
        val uri = Uri.parse("content://test/唐醉.txt")
        shadowOf(app.contentResolver).registerInputStream(uri, txt.inputStream())
        val viewModel = newVm()

        viewModel.uploadBook(app, uri)
        val state = awaitReal { viewModel.uiState.first { it.shelfMessage != null } }

        assertTrue(state.shelfMessage!!.text.contains("上传成功"))
        assertFalse(state.shelfMessage!!.isError)
        val book = awaitReal { bookRepo.getShelfItems().first { it.isNotEmpty() } }.single().book
        assertEquals("唐醉", book.title)
        assertEquals("zh", book.sourceLanguage)
        assertEquals("zh", book.languageMode)
    }

    @Test
    fun `uploadBook reports failure for unreadable uri`() = runTest {
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        val viewModel = newVm()

        viewModel.uploadBook(app, Uri.parse("content://test/不存在.txt"))
        val state = awaitReal { viewModel.uiState.first { it.shelfMessage != null } }

        assertFalse(state.isLoading)
        assertTrue(state.shelfMessage!!.text.startsWith("上传失败"))
        assertTrue(state.shelfMessage!!.isError)
        assertTrue(bookRepo.getShelfItems().first().isEmpty())
    }

    @Test
    fun `uploadBook with autoOpen marks imported book to open`() = runTest {
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        val txt = "第一章 起\n\n这是第一章的中文正文内容。".toByteArray()
        val uri = Uri.parse("content://test/微信书.txt")
        shadowOf(app.contentResolver).registerInputStream(uri, txt.inputStream())
        val viewModel = newVm()

        viewModel.uploadBook(app, uri, autoOpenAfterImport = true)
        // 书架条目流（insert 触发）不得清掉这次性标记
        val state = awaitReal { viewModel.uiState.first { it.pendingOpenBookId != null } }

        val book = awaitReal { bookRepo.getShelfItems().first { it.isNotEmpty() } }.single().book
        assertEquals(book.id, state.pendingOpenBookId)

        viewModel.consumePendingOpenBook()
        val consumed = awaitReal { viewModel.uiState.first { it.pendingOpenBookId == null } }
        assertNull(consumed.pendingOpenBookId)
    }

    @Test
    fun `uploadBook without autoOpen does not mark book to open`() = runTest {
        val app = ApplicationProvider.getApplicationContext<VibeReadingApp>()
        val txt = "第一章 起\n\n这是第一章的中文正文内容。".toByteArray()
        val uri = Uri.parse("content://test/书架上传.txt")
        shadowOf(app.contentResolver).registerInputStream(uri, txt.inputStream())
        val viewModel = newVm()

        viewModel.uploadBook(app, uri)
        val state = awaitReal { viewModel.uiState.first { it.shelfMessage != null } }

        assertFalse(state.isLoading)
        assertNull(state.pendingOpenBookId)
    }

    @Test
    fun `group filter narrows shelf to group and ungrouped`() = runTest {
        seedBookAndChapters(db, bookId = 1L, chapterCount = 1, bookTitle = "玄幻书")
        seedBookAndChapters(db, bookId = 2L, chapterCount = 1, bookTitle = "历史书")
        val groupId = groupRepo.create("玄幻")
        bookRepo.updateGroup(1L, groupId)
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.items.size == 2 && it.groups.size == 1 } }

        viewModel.selectGroupFilter(groupId)
        val grouped = awaitReal {
            viewModel.uiState.first { it.groupFilter == groupId && it.filteredItems.size == 1 }
        }
        assertEquals(listOf("玄幻书"), grouped.filteredItems.map { it.book.title })

        viewModel.selectGroupFilter(ShelfGroupFilter.UNGROUPED)
        val ungrouped = awaitReal {
            viewModel.uiState.first { it.groupFilter == ShelfGroupFilter.UNGROUPED && it.filteredItems.size == 1 }
        }
        assertEquals(listOf("历史书"), ungrouped.filteredItems.map { it.book.title })
        assertEquals(2, ungrouped.items.size) // 分组筛选不影响全量列表
    }

    @Test
    fun `search is applied inside selected group`() = runTest {
        seedBookAndChapters(db, bookId = 1L, chapterCount = 1, bookTitle = "玄幻甲")
        seedBookAndChapters(db, bookId = 2L, chapterCount = 1, bookTitle = "玄幻乙")
        seedBookAndChapters(db, bookId = 3L, chapterCount = 1, bookTitle = "历史丙")
        val groupId = groupRepo.create("玄幻")
        bookRepo.updateGroup(1L, groupId)
        bookRepo.updateGroup(2L, groupId)
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.items.size == 3 && it.groups.size == 1 } }

        viewModel.selectGroupFilter(groupId)
        awaitReal {
            viewModel.uiState.first { it.groupFilter == groupId && it.filteredItems.size == 2 }
        }
        viewModel.setSearchQuery("乙")
        val filtered = awaitReal { viewModel.uiState.first { it.filteredItems.size == 1 } }
        assertEquals(listOf("玄幻乙"), filtered.filteredItems.map { it.book.title })
    }

    @Test
    fun `deleting selected group falls back to all books`() = runTest {
        seedBookAndChapters(db, bookId = 1L, chapterCount = 1, bookTitle = "甲书")
        val groupId = groupRepo.create("甲组")
        bookRepo.updateGroup(1L, groupId)
        val viewModel = newVm()
        viewModel.selectGroupFilter(groupId)
        awaitReal { viewModel.uiState.first { it.groupFilter == groupId && it.groups.size == 1 } }

        viewModel.deleteGroup(groupId)
        val state = awaitReal {
            viewModel.uiState.first { it.groups.isEmpty() && it.groupFilter == ShelfGroupFilter.ALL }
        }

        assertEquals(1, state.filteredItems.size)
        // 删除分组只把书回落到未分组，不删书
        assertNull(bookRepo.getBookByIdOnce(1L)!!.groupId)
    }

    @Test
    fun `moveGroup swaps adjacent order`() = runTest {
        val first = groupRepo.create("甲")
        val second = groupRepo.create("乙")
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.groups.size == 2 } }

        viewModel.moveGroup(second, up = true)
        val moved = awaitReal { viewModel.uiState.first { it.groups.firstOrNull()?.id == second } }

        assertEquals(listOf(second, first), moved.groups.map { it.id })
    }

    @Test
    fun `assignGroup updates book group`() = runTest {
        seedBookAndChapters(db, bookId = 1L, chapterCount = 1)
        val groupId = groupRepo.create("甲组")
        val viewModel = newVm()
        awaitReal { viewModel.uiState.first { it.groups.size == 1 && it.items.size == 1 } }

        viewModel.assignGroup(1L, groupId)
        val state = awaitReal {
            viewModel.uiState.first { it.items.single().book.groupId == groupId }
        }

        assertEquals(groupId, state.items.single().book.groupId)
    }
}
