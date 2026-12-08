package com.vibereading.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vibereading.app.data.repository.TextRulePrefsStore
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.domain.parser.TextPurifier
import com.vibereading.app.domain.parser.TextPurifierPreview
import com.vibereading.app.log.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 页面内一次性提示；[isError] 决定提示条配色，由用户点关闭或下一次操作清除。 */
data class TextRuleNotice(
    val text: String,
    val isError: Boolean = false
)

data class TextRuleUiState(
    val rules: List<ReplaceRule> = emptyList(),
    val enabled: Boolean = true,
    val loaded: Boolean = false,
    val draft: ReplaceRule? = null,   // null = 列表视图
    val isNew: Boolean = false,
    val draftError: String? = null,
    val isSaving: Boolean = false,
    val notice: TextRuleNotice? = null
)

/** 替换净化规则列表/编辑的单一状态源；UI 不直接访问 DataStore。 */
class TextRuleViewModel(private val store: TextRulePrefsStore) : ViewModel() {

    private val _uiState = MutableStateFlow(TextRuleUiState())
    val uiState: StateFlow<TextRuleUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(store.enabled, store.rules) { enabled, rules -> enabled to rules }
                .collect { (enabled, rules) ->
                    _uiState.update {
                        // 保存/导入进行中时不要用上一条旧列表覆盖乐观更新，写入完成后
                        // DataStore 会再发一次新列表。
                        if (it.isSaving) it else it.copy(enabled = enabled, rules = rules, loaded = true)
                    }
                }
        }
    }

    fun setEnabled(enabled: Boolean) {
        val previous = _uiState.value.enabled
        _uiState.update { it.copy(enabled = enabled) }
        viewModelScope.launch {
            try {
                store.setEnabled(enabled)
            } catch (e: Exception) {
                AppLog.put("保存替换净化总开关失败", e)
                _uiState.update {
                    it.copy(
                        enabled = previous,
                        notice = TextRuleNotice("保存开关失败：${e.message ?: "未知错误"}", true)
                    )
                }
            }
        }
    }

    fun startNew() {
        val state = _uiState.value
        val nextOrder = (state.rules.maxOfOrNull { it.order } ?: 0) + 1
        _uiState.update {
            it.copy(
                draft = ReplaceRule(order = nextOrder, scopeContent = true, isRegex = true, isEnabled = true),
                isNew = true, draftError = null, notice = null
            )
        }
    }

    fun edit(id: Long) {
        val rule = _uiState.value.rules.find { it.id == id } ?: return
        _uiState.update { it.copy(draft = rule, isNew = false, draftError = null, notice = null) }
    }

    fun cancelEdit() = _uiState.update {
        it.copy(draft = null, isNew = false, draftError = null, isSaving = false)
    }

    fun updateDraft(transform: (ReplaceRule) -> ReplaceRule) {
        _uiState.update { state ->
            state.copy(draft = state.draft?.let(transform), draftError = null, notice = null)
        }
    }

    fun saveDraft() {
        val state = _uiState.value
        val draft = state.draft ?: return
        if (state.isSaving) return
        val error = draft.validationError()
        if (error != null) {
            _uiState.update { it.copy(draftError = error) }
            return
        }
        val current = state.rules.toMutableList()
        val index = current.indexOfFirst { it.id == draft.id }
        val saved = if (state.isNew) draft.copy(id = nextId(state.rules)) else draft
        if (index >= 0) current[index] = saved else current += saved
        val sorted = current.sortedBy { it.order }
        val wasNew = state.isNew
        _uiState.update { it.copy(isSaving = true, draftError = null, notice = null) }
        viewModelScope.launch {
            try {
                store.saveRules(sorted)
                _uiState.update {
                    it.copy(
                        rules = sorted,
                        draft = null,
                        isNew = false,
                        isSaving = false,
                        notice = TextRuleNotice(if (wasNew) "已添加规则" else "已保存规则")
                    )
                }
            } catch (e: Exception) {
                AppLog.put("保存替换净化规则失败", e)
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        notice = TextRuleNotice("保存失败：${e.message ?: "未知错误"}", true)
                    )
                }
            }
        }
    }

    fun setEnabledForRule(id: Long, enabled: Boolean) {
        val updated = _uiState.value.rules.map { if (it.id == id) it.copy(isEnabled = enabled) else it }
        persist(updated)
    }

    fun delete(id: Long) {
        val updated = _uiState.value.rules.filterNot { it.id == id }
        persist(updated, successText = "已删除规则")
    }

    fun move(id: Long, delta: Int) {
        val rules = _uiState.value.rules.sortedBy { it.order }.toMutableList()
        val from = rules.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in rules.indices) return
        val moved = rules.removeAt(from)
        rules.add(to, moved)
        persist(rules.mapIndexed { index, rule -> rule.copy(order = index + 1) })
    }

    /**
     * 导入整个规则集：格式错误或没有有效规则时只提示，不改动已有规则。
     * 返回 null 表示已开始保存；返回字符串是给「粘贴导入」对话框就地展示的错误。
     */
    fun importJson(json: String): String? {
        if (json.isBlank()) return failImport("请先粘贴规则 JSON")
        val imported = try {
            store.fromJson(json)
        } catch (e: Exception) {
            AppLog.put("导入替换净化规则失败", e)
            return failImport("导入失败：${e.message ?: "JSON 格式错误"}")
        }
        if (imported.isEmpty()) return failImport("未找到有效规则，未做修改")
        persist(imported, successText = "已导入 ${imported.size} 条规则")
        return null
    }

    fun exportJson(): String = store.toJson(_uiState.value.rules)

    /** 编辑器即时预览：只跑当前草稿规则，忽略作用范围（预览规则本身的效果）。 */
    fun preview(rule: ReplaceRule, content: String, title: String): TextPurifierPreview =
        TextPurifier.preview(rule, content, title)

    private fun persist(rules: List<ReplaceRule>, successText: String? = null) {
        // 先改本地列表，连续快速操作（如连点两个开关）不会用旧列表互相覆盖。
        _uiState.update { it.copy(rules = rules, notice = null) }
        viewModelScope.launch {
            try {
                store.saveRules(rules)
                if (successText != null) {
                    _uiState.update { it.copy(notice = TextRuleNotice(successText)) }
                }
            } catch (e: Exception) {
                AppLog.put("保存替换净化规则失败", e)
                _uiState.update {
                    it.copy(notice = TextRuleNotice("保存失败：${e.message ?: "未知错误"}", true))
                }
                refreshFromStore()
            }
        }
    }

    /** 写失败后把内存状态拉回 DataStore 的真实值，避免乐观更新留下幽灵规则。 */
    private fun refreshFromStore() {
        viewModelScope.launch {
            try {
                val rules = store.rules.first()
                _uiState.update { it.copy(rules = rules) }
            } catch (e: Exception) {
                AppLog.put("重新读取替换净化规则失败", e)
            }
        }
    }

    private fun failImport(message: String): String {
        _uiState.update { it.copy(notice = TextRuleNotice(message, true)) }
        return message
    }

    fun reportError(message: String) = _uiState.update {
        it.copy(notice = TextRuleNotice(message, true))
    }

    fun reportSuccess(message: String) = _uiState.update {
        it.copy(notice = TextRuleNotice(message))
    }

    fun consumeNotice() = _uiState.update { it.copy(notice = null) }

    private fun nextId(rules: List<ReplaceRule>): Long =
        maxOf(1L, (rules.maxOfOrNull { it.id } ?: 0L) + 1L)

    class Factory(private val store: TextRulePrefsStore) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = TextRuleViewModel(store) as T
    }
}
