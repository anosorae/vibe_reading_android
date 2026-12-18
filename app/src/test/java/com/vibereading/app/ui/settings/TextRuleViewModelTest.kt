package com.vibereading.app.ui.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.viewModelScope
import com.vibereading.app.data.remote.RuleTextSource
import com.vibereading.app.data.repository.TextRulePrefsStore
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.inMemoryPreferenceStore
import com.vibereading.app.log.AppLog
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private class FakeRuleTextSource(
    var result: Result<String> = Result.failure(IOException("未配置下载结果"))
) : RuleTextSource {
    val urls = mutableListOf<String>()

    override suspend fun fetch(url: String): Result<String> {
        urls += url
        return result
    }
}

private class HangingRuleTextSource : RuleTextSource {
    val started = CompletableDeferred<Unit>()

    override suspend fun fetch(url: String): Result<String> {
        started.complete(Unit)
        awaitCancellation()
    }
}

/** 规则列表/编辑/导入/分组状态机。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TextRuleViewModelTest {
    private lateinit var store: TextRulePrefsStore
    private var vm: TextRuleViewModel? = null

    @Before
    fun setUp() {
        AppLog.clear()
        Dispatchers.setMain(UnconfinedTestDispatcher())
        store = TextRulePrefsStore(inMemoryPreferenceStore())
    }

    @After
    fun tearDown() {
        vm?.viewModelScope?.cancel()
        Dispatchers.resetMain()
        AppLog.clear()
    }

    private fun newVm(source: RuleTextSource = FakeRuleTextSource()): TextRuleViewModel =
        TextRuleViewModel(store, source).also { vm = it }

    /** 真实 IO 线程的异步结果用真实时钟等待，避免 runTest 虚拟时间抢先超时。 */
    private suspend fun <T> awaitReal(block: suspend () -> T): T =
        withContext(Dispatchers.Default) { withTimeout(5_000) { block() } }

    private suspend fun seedRules(vararg rules: ReplaceRule) {
        store.saveRules(rules.toList())
    }

    private suspend fun awaitRules(viewModel: TextRuleViewModel, count: Int): List<ReplaceRule> =
        awaitReal {
            viewModel.uiState.first { it.loaded && it.rules.size == count }.rules
        }

    private suspend fun awaitPreview(viewModel: TextRuleViewModel): ImportPreview =
        awaitReal {
            viewModel.uiState.first { it.importPreview != null }.importPreview!!
        }

    private suspend fun startRemoteDownload(viewModel: TextRuleViewModel, url: String) {
        viewModel.openRemoteImport()
        viewModel.updateRemoteUrl(url)
        viewModel.downloadRemoteRules()
    }

    @Test
    fun `invalid regex keeps editor open and does not persist`() = runTest {
        val viewModel = newVm()
        viewModel.startNew()
        viewModel.updateDraft { it.copy(pattern = "[") }
        viewModel.saveDraft()

        val state = viewModel.uiState.value
        assertNotNull(state.draft)
        assertTrue(state.draftError!!.contains("正则表达式无效"))
        assertTrue(store.rules.first().isEmpty())
    }

    @Test
    fun `saving a new rule assigns an id and clears the editor`() = runTest {
        val viewModel = newVm()
        viewModel.startNew()
        viewModel.updateDraft { it.copy(name = "去广告", pattern = "广告", replacement = "") }
        viewModel.saveDraft()

        val rules = awaitRules(viewModel, 1)
        assertTrue(rules[0].id > 0)
        assertEquals(1, rules[0].order)
        assertEquals(null, viewModel.uiState.value.draft)
    }

    @Test
    fun `failed import and empty import keep existing rules`() = runTest {
        val viewModel = newVm()
        viewModel.startNew()
        viewModel.updateDraft { it.copy(pattern = "广告", replacement = "") }
        viewModel.saveDraft()
        val before = awaitRules(viewModel, 1)

        val badFailure = CompletableDeferred<String>()
        viewModel.previewImportText("{坏 JSON", "粘贴的 JSON") { badFailure.complete(it) }
        val bad = awaitReal { badFailure.await() }
        assertNotNull(bad)
        assertNull(viewModel.uiState.value.importPreview)
        assertEquals(before, store.rules.first())

        val emptyFailure = CompletableDeferred<String>()
        viewModel.previewImportText("[]", "粘贴的 JSON") { emptyFailure.complete(it) }
        val empty = awaitReal { emptyFailure.await() }
        assertTrue(empty.contains("未找到有效规则"))
        assertNull(viewModel.uiState.value.importPreview)
        assertEquals(before, store.rules.first())
    }

    @Test
    fun `paste import parse error reports callback and notice`() = runTest {
        val viewModel = newVm()
        val failure = CompletableDeferred<String>()
        viewModel.previewImportText("{坏 JSON", "粘贴的 JSON") { failure.complete(it) }
        val message = awaitReal { failure.await() }

        assertTrue(message.contains("导入失败"))
        val state = viewModel.uiState.value
        assertNull(state.importPreview)
        assertTrue(state.notice?.isError == true)
        assertTrue(AppLog.logs.any { "解析导入的替换净化规则失败" in it.message })
    }

    @Test
    fun `paste import parses and previews valid rules asynchronously`() = runTest {
        val viewModel = newVm()
        val failure = CompletableDeferred<String>()
        viewModel.previewImportText(
            """[{"name":"去广告","pattern":"广告","replacement":""}]""",
            "粘贴的 JSON"
        ) { failure.complete(it) }

        val preview = awaitPreview(viewModel)
        assertEquals("粘贴的 JSON", preview.sourceLabel)
        assertEquals("去广告", preview.candidates.single().rule.name)
        assertFalse(failure.isCompleted)
    }

    @Test
    fun `cancelEdit is ignored while a save is in flight`() = runTest {
        val writeGate = CompletableDeferred<Unit>()
        val values = MutableStateFlow(emptyPreferences())
        val gatedDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = values
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                writeGate.await()
                return transform(values.value).also { values.value = it }
            }
        }
        val viewModel = TextRuleViewModel(
            TextRulePrefsStore(gatedDataStore),
            FakeRuleTextSource()
        ).also { vm = it }
        awaitReal { viewModel.uiState.first { it.loaded } }

        viewModel.startNew()
        viewModel.updateDraft { it.copy(pattern = "广告", replacement = "") }
        viewModel.saveDraft()
        assertTrue(viewModel.uiState.value.isSaving)
        assertNotNull(viewModel.uiState.value.draft)

        viewModel.cancelEdit()
        assertTrue(viewModel.uiState.value.isSaving)
        assertNotNull(viewModel.uiState.value.draft)

        writeGate.complete(Unit)
        val saved = awaitRules(viewModel, 1)
        assertEquals("广告", saved.single().pattern)
        assertNull(viewModel.uiState.value.draft)
        assertFalse(viewModel.uiState.value.isSaving)
    }

    @Test
    fun `deleting the last rule falls back to the empty state`() = runTest {
        val viewModel = newVm()
        viewModel.startNew()
        viewModel.updateDraft { it.copy(pattern = "广告", replacement = "") }
        viewModel.saveDraft()
        val rule = awaitRules(viewModel, 1).single()

        viewModel.delete(rule.id)
        val state = awaitReal {
            viewModel.uiState.first { it.rules.isEmpty() }
        }
        assertTrue(state.rules.isEmpty())
        assertTrue(store.rules.first().isEmpty())
    }

    @Test
    fun `network preview marks duplicates by target group and appends selected rules`() = runTest {
        seedRules(
            ReplaceRule(id = 1L, name = "旧", group = "分组A", pattern = "广告", replacement = "", order = 1)
        )
        val source = FakeRuleTextSource(
            Result.success(
                """
                [
                  {"name":"重复","group":"分组A","pattern":"广告","replacement":""},
                  {"name":"新增","group":"分组A","pattern":"推广","replacement":""},
                  {"name":"跨组","group":"分组B","pattern":"广告","replacement":""}
                ]
                """.trimIndent()
            )
        )
        val viewModel = newVm(source)
        awaitRules(viewModel, 1)
        startRemoteDownload(viewModel, "https://example.com/rules.json")

        val preview = awaitPreview(viewModel)
        assertEquals(listOf(true, false, false), preview.candidates.map { it.duplicate })
        assertEquals(listOf(false, true, true), preview.candidates.map { it.selected })
        assertEquals(1, preview.duplicateCount)
        assertEquals(listOf("https://example.com/rules.json"), source.urls)
        assertFalse(viewModel.uiState.value.remote.visible)

        viewModel.confirmImport()
        val rules = awaitRules(viewModel, 3)
        assertEquals(listOf("旧", "新增", "跨组"), rules.map { it.name })
        assertEquals(listOf(1, 2, 3), rules.map { it.order })
        assertEquals(3, rules.map { it.id }.toSet().size)
        assertEquals(listOf("分组A", "分组A", "分组B"), rules.map { it.groupName })

        val notice = awaitReal {
            viewModel.uiState.first { it.notice?.text?.contains("已导入") == true }.notice!!
        }
        assertTrue(notice.text.contains("跳过 1 条已存在"))
    }

    @Test
    fun `changing import target group recomputes duplicates`() = runTest {
        seedRules(
            ReplaceRule(id = 1L, group = "分组A", pattern = "广告", replacement = "", order = 1)
        )
        val source = FakeRuleTextSource(
            Result.success("""[{"name":"跨组","group":"分组B","pattern":"广告","replacement":""}]""")
        )
        val viewModel = newVm(source)
        awaitRules(viewModel, 1)
        startRemoteDownload(viewModel, "https://example.com/r.json")

        var preview = awaitPreview(viewModel)
        assertFalse(preview.candidates.single().duplicate)
        assertTrue(preview.candidates.single().selected)

        viewModel.setImportGroupTarget(ImportGroupTarget.Named("分组A"))
        preview = viewModel.uiState.value.importPreview!!
        assertTrue(preview.candidates.single().duplicate)
        assertFalse(preview.candidates.single().selected)

        viewModel.setImportGroupTarget(ImportGroupTarget.None)
        preview = viewModel.uiState.value.importPreview!!
        assertFalse(preview.candidates.single().duplicate)
        assertTrue(preview.candidates.single().selected)
    }

    @Test
    fun `manually selected duplicate is imported when user confirms`() = runTest {
        seedRules(
            ReplaceRule(id = 1L, name = "旧", group = "分组A", pattern = "广告", replacement = "", order = 1)
        )
        val source = FakeRuleTextSource(
            Result.success("""[{"name":"新","group":"分组A","pattern":"广告","replacement":""}]""")
        )
        val viewModel = newVm(source)
        awaitRules(viewModel, 1)
        startRemoteDownload(viewModel, "https://example.com/r.json")

        val preview = awaitPreview(viewModel)
        assertTrue(preview.candidates.single().duplicate)
        assertFalse(preview.candidates.single().selected)

        viewModel.toggleImportRule(0)
        assertTrue(viewModel.uiState.value.importPreview!!.candidates.single().selected)
        viewModel.confirmImport()

        val rules = awaitRules(viewModel, 2)
        assertEquals(listOf("旧", "新"), rules.map { it.name })
        assertEquals(listOf("分组A", "分组A"), rules.map { it.groupName })
    }

    @Test
    fun `downloaded invalid json keeps rules and logs parse failure`() = runTest {
        seedRules(ReplaceRule(id = 1L, pattern = "广告", replacement = "", order = 1))
        val source = FakeRuleTextSource(Result.success("{坏 JSON"))
        val viewModel = newVm(source)
        awaitRules(viewModel, 1)
        startRemoteDownload(viewModel, "https://example.com/r.json")

        val remote = awaitReal {
            viewModel.uiState.first { it.remote.error != null }.remote
        }
        assertTrue(remote.error!!.contains("解析"))
        assertTrue(AppLog.logs.any { "解析下载的替换净化规则失败" in it.message })
        assertEquals(1, store.rules.first().size)
    }

    @Test
    fun `download failure keeps rules and exposes error without preview`() = runTest {
        seedRules(ReplaceRule(id = 1L, pattern = "广告", replacement = "", order = 1))
        val source = FakeRuleTextSource(Result.failure(IOException("下载失败：HTTP 404")))
        val viewModel = newVm(source)
        awaitRules(viewModel, 1)
        startRemoteDownload(viewModel, "https://example.com/r.json")

        val remote = awaitReal {
            viewModel.uiState.first { it.remote.error != null }.remote
        }
        assertTrue(remote.error!!.contains("404"))
        assertNull(viewModel.uiState.value.importPreview)
        assertEquals(1, store.rules.first().size)
    }

    @Test
    fun `unsupported url shows error without a network request`() = runTest {
        val source = FakeRuleTextSource()
        val viewModel = newVm(source)
        startRemoteDownload(viewModel, "ftp://example.com/rules.json")

        val remote = viewModel.uiState.value.remote
        assertTrue(remote.error!!.contains("只支持"))
        assertTrue(source.urls.isEmpty())
    }

    @Test
    fun `closing remote import cancels an in-flight download`() = runTest {
        val source = HangingRuleTextSource()
        val viewModel = newVm(source)
        startRemoteDownload(viewModel, "https://example.com/rules.json")
        source.started.await()

        viewModel.closeRemoteImport()

        val state = viewModel.uiState.value
        assertFalse(state.remote.visible)
        assertNull(state.remote.error)
        assertNull(state.importPreview)
    }

    @Test
    fun `group filter rename and delete drive visible rules`() = runTest {
        seedRules(
            ReplaceRule(id = 1L, name = "A1", group = "分组A", pattern = "a1", order = 1),
            ReplaceRule(id = 2L, name = "B1", group = "分组B", pattern = "b1", order = 2),
            ReplaceRule(id = 3L, name = "U1", group = null, pattern = "u1", order = 3)
        )
        val viewModel = newVm()
        awaitRules(viewModel, 3)
        assertEquals(listOf("分组A", "分组B"), viewModel.uiState.value.groups)

        viewModel.setGroupFilter(RuleGroupFilter.Named("分组A"))
        assertEquals(listOf(1L), viewModel.uiState.value.visibleRules.map { it.id })

        viewModel.startNew()
        assertEquals("分组A", viewModel.uiState.value.draft?.groupName)
        viewModel.cancelEdit()

        viewModel.renameGroup("分组A", "分组C")
        val renamed = awaitReal {
            viewModel.uiState.first { it.groupFilter == RuleGroupFilter.Named("分组C") }
        }
        assertEquals(listOf("分组B", "分组C"), renamed.groups)
        assertEquals(listOf(1L), renamed.visibleRules.map { it.id })

        viewModel.deleteGroup("分组B")
        val deleted = awaitReal {
            viewModel.uiState.first { state ->
                state.rules.first { it.id == 2L }.groupName == null
            }
        }
        assertEquals(listOf("分组C"), deleted.groups)

        viewModel.setGroupFilter(RuleGroupFilter.Ungrouped)
        assertEquals(listOf(2L, 3L), viewModel.uiState.value.visibleRules.map { it.id })
    }

    @Test
    fun `enabled and disabled filters split visible rules`() = runTest {
        seedRules(
            ReplaceRule(id = 1L, pattern = "a", isEnabled = true, order = 1),
            ReplaceRule(id = 2L, pattern = "b", isEnabled = false, order = 2),
            ReplaceRule(id = 3L, pattern = "c", isEnabled = true, order = 3)
        )
        val viewModel = newVm()
        awaitRules(viewModel, 3)

        viewModel.setGroupFilter(RuleGroupFilter.Enabled)
        assertEquals(listOf(1L, 3L), viewModel.uiState.value.visibleRules.map { it.id })

        viewModel.setGroupFilter(RuleGroupFilter.Disabled)
        assertEquals(listOf(2L), viewModel.uiState.value.visibleRules.map { it.id })
    }

    @Test
    fun `move in filtered group swaps visible neighbors only`() = runTest {
        seedRules(
            ReplaceRule(id = 1L, group = "分组A", pattern = "a", order = 1),
            ReplaceRule(id = 2L, group = "分组B", pattern = "b", order = 2),
            ReplaceRule(id = 3L, group = "分组A", pattern = "c", order = 3)
        )
        val viewModel = newVm()
        awaitRules(viewModel, 3)
        viewModel.setGroupFilter(RuleGroupFilter.Named("分组A"))

        viewModel.move(1L, 1)

        val state = viewModel.uiState.value
        assertEquals(listOf(3L, 2L, 1L), state.rules.map { it.id })
        assertEquals(listOf(3L, 1L), state.visibleRules.map { it.id })
        assertEquals(2, state.rules.first { it.id == 2L }.order)
    }
}
