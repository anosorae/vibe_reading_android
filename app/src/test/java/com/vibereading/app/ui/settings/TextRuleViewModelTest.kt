package com.vibereading.app.ui.settings

import androidx.lifecycle.viewModelScope
import com.vibereading.app.data.repository.TextRulePrefsStore
import com.vibereading.app.inMemoryPreferenceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** 规则列表/编辑状态机：校验、保存、导入失败不覆盖现有规则。 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TextRuleViewModelTest {
    private lateinit var store: TextRulePrefsStore
    private var vm: TextRuleViewModel? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        store = TextRulePrefsStore(inMemoryPreferenceStore())
    }

    @After
    fun tearDown() {
        vm?.viewModelScope?.cancel()
        Dispatchers.resetMain()
    }

    private fun newVm(): TextRuleViewModel =
        TextRuleViewModel(store).also { vm = it }

    private suspend fun savedRules(viewModel: TextRuleViewModel) = withTimeout(2_000) {
        viewModel.uiState.first { it.rules.isNotEmpty() }.rules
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

        val rules = savedRules(viewModel)
        assertEquals(1, rules.size)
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
        val before = savedRules(viewModel)

        val bad = viewModel.importJson("{坏 JSON")
        assertNotNull(bad)
        assertEquals(before, store.rules.first())

        val empty = viewModel.importJson("[]")
        assertTrue(empty!!.contains("未找到有效规则"))
        assertEquals(before, store.rules.first())
    }

    @Test
    fun `deleting the last rule falls back to the empty state`() = runTest {
        val viewModel = newVm()
        viewModel.startNew()
        viewModel.updateDraft { it.copy(pattern = "广告", replacement = "") }
        viewModel.saveDraft()
        val rule = savedRules(viewModel).single()

        viewModel.delete(rule.id)
        val state = withTimeout(2_000) {
            viewModel.uiState.first { it.rules.isEmpty() }
        }
        assertTrue(state.rules.isEmpty())
        assertTrue(store.rules.first().isEmpty())
    }
}
