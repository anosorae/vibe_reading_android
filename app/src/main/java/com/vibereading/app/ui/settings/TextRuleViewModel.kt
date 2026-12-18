package com.vibereading.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vibereading.app.data.remote.RuleImportUrl
import com.vibereading.app.data.remote.RuleTextSource
import com.vibereading.app.data.repository.TextRulePrefsStore
import com.vibereading.app.domain.model.ReplaceRule
import com.vibereading.app.domain.parser.TextPurifier
import com.vibereading.app.domain.parser.TextPurifierPreview
import com.vibereading.app.log.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 页面内一次性提示；[isError] 决定提示条配色，由用户点关闭或下一次操作清除。 */
data class TextRuleNotice(
    val text: String,
    val isError: Boolean = false
)

/** 一条待导入规则；[duplicate] 在同一目标分组下已有功能等价的规则。 */
data class ImportCandidate(
    val rule: ReplaceRule,
    val duplicate: Boolean,
    val selected: Boolean
)

/** 三种导入来源共用的预览：文件、粘贴、网络下载都先进入这里。 */
data class ImportPreview(
    val sourceLabel: String,
    val candidates: List<ImportCandidate>,
    val groupTarget: ImportGroupTarget = ImportGroupTarget.Keep
) {
    val selectedCount: Int get() = candidates.count { it.selected }
    val duplicateCount: Int get() = candidates.count { it.duplicate }
}

/** 网络导入弹窗的输入/下载状态；预览成功后清空，由 [ImportPreview] 接管。 */
data class RemoteImportState(
    val visible: Boolean = false,
    val url: String = "",
    val isDownloading: Boolean = false,
    val error: String? = null
)

data class TextRuleUiState(
    /** 全量规则，按全局执行顺序排列。 */
    val rules: List<ReplaceRule> = emptyList(),
    /** 由规则派生出的分组名。 */
    val groups: List<String> = emptyList(),
    val groupFilter: RuleGroupFilter = RuleGroupFilter.All,
    /** 当前分组筛选下实际展示的规则。 */
    val visibleRules: List<ReplaceRule> = emptyList(),
    val enabled: Boolean = true,
    val loaded: Boolean = false,
    val draft: ReplaceRule? = null,   // null = 列表视图
    val isNew: Boolean = false,
    val draftError: String? = null,
    val isSaving: Boolean = false,
    val importPreview: ImportPreview? = null,
    val remote: RemoteImportState = RemoteImportState(),
    val notice: TextRuleNotice? = null
)

/** 替换净化规则列表/编辑的单一状态源；UI 不直接访问 DataStore。 */
class TextRuleViewModel(
    private val store: TextRulePrefsStore,
    private val remoteSource: RuleTextSource
) : ViewModel() {

    private val _uiState = MutableStateFlow(TextRuleUiState())
    val uiState: StateFlow<TextRuleUiState> = _uiState.asStateFlow()

    private var downloadJob: Job? = null

    init {
        viewModelScope.launch {
            combine(store.enabled, store.rules) { enabled, rules -> enabled to rules }
                .collect { (enabled, rules) ->
                    _uiState.update {
                        // 保存/导入进行中时不要用上一条旧列表覆盖乐观更新，写入完成后
                        // DataStore 会再发一次新列表。
                        if (it.isSaving) it else it.withRules(rules).copy(enabled = enabled, loaded = true)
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
        // 在某个分组下点「添加规则」时，新规则默认落在当前分组。
        val group = (state.groupFilter as? RuleGroupFilter.Named)?.name
        _uiState.update {
            it.copy(
                draft = ReplaceRule(
                    order = nextOrder,
                    group = group,
                    scopeContent = true,
                    isRegex = true,
                    isEnabled = true
                ),
                isNew = true,
                draftError = null,
                notice = null
            )
        }
    }

    fun edit(id: Long) {
        val rule = _uiState.value.rules.find { it.id == id } ?: return
        _uiState.update { it.copy(draft = rule, isNew = false, draftError = null, notice = null) }
    }

    fun cancelEdit() {
        _uiState.update { state ->
            // 保存中不允许取消编辑，避免写入完成后又保留/清空错位。
            if (state.isSaving) state else state.copy(
                draft = null,
                isNew = false,
                draftError = null,
                isSaving = false
            )
        }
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
        // 分组是单分组语义：先按与存储层一致的口径归一化，避免列表短暂显示 "A,B"。
        val normalized = draft.copy(group = draft.groupName)
        val saved = if (state.isNew) normalized.copy(id = nextId(state.rules)) else normalized
        if (index >= 0) current[index] = saved else current += saved
        val sorted = current.sortedBy { it.order }
        val wasNew = state.isNew
        _uiState.update { it.copy(isSaving = true, draftError = null, notice = null) }
        viewModelScope.launch {
            try {
                store.saveRules(sorted)
                _uiState.update {
                    it.withRules(sorted).copy(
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

    /**
     * 在「当前可见列表」里上移/下移，与相邻可见规则交换 [ReplaceRule.order]。
     *
     * 分组筛选下两条可见规则之间可能夹着其他分组的规则；交换 order 只改变这两条规则的
     * 全局相对位置，隐藏规则彼此的顺序保持不变。
     */
    fun move(id: Long, delta: Int) {
        val state = _uiState.value
        val visible = state.visibleRules
        val from = visible.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in visible.indices) return
        val current = state.rules.find { it.id == id } ?: return
        val neighbor = state.rules.find { it.id == visible[to].id } ?: return
        val updated = state.rules.map {
            when (it.id) {
                current.id -> it.copy(order = neighbor.order)
                neighbor.id -> it.copy(order = current.order)
                else -> it
            }
        }
        persist(updated)
    }

    // ── 分组浏览与管理 ──

    fun setGroupFilter(filter: RuleGroupFilter) {
        _uiState.update { state ->
            val valid = when (filter) {
                is RuleGroupFilter.Named -> filter.takeIf { it.name in state.groups } ?: RuleGroupFilter.All
                else -> filter
            }
            state.copy(groupFilter = valid, visibleRules = state.rules.filterByGroup(valid))
        }
    }

    /** 重命名分组；目标名已存在时等价于合并两组。 */
    fun renameGroup(old: String, new: String) {
        val target = ReplaceRule.normalizeGroup(new) ?: return
        if (target == old) return
        val updated = _uiState.value.rules.map {
            if (it.groupName == old) it.copy(group = target) else it
        }
        _uiState.update { state ->
            if (state.groupFilter == RuleGroupFilter.Named(old)) {
                state.copy(groupFilter = RuleGroupFilter.Named(target))
            } else {
                state
            }
        }
        persist(updated, successText = "已重命名分组")
    }

    /** 删除分组只清空组名，组内规则保留并移到「未分组」。 */
    fun deleteGroup(name: String) {
        val updated = _uiState.value.rules.map {
            if (it.groupName == name) it.copy(group = null) else it
        }
        _uiState.update { state ->
            if (state.groupFilter == RuleGroupFilter.Named(name)) {
                state.copy(groupFilter = RuleGroupFilter.All)
            } else {
                state
            }
        }
        persist(updated, successText = "已删除分组，规则已移到未分组")
    }

    // ── 导入：三种来源共用预览 + 追加 ──

    /**
     * 解析本地文本并进入导入预览；JSON 解析放在 IO 线程，避免大文件阻塞主线程。
     * 失败时把错误交给 [onError]（粘贴弹窗就地展示），同时照常更新页面提示条。
     */
    fun previewImportText(
        json: String,
        sourceLabel: String,
        onError: (String) -> Unit = {}
    ) {
        if (json.isBlank()) {
            onError(failImport("请先粘贴规则 JSON"))
            return
        }
        viewModelScope.launch {
            val imported = try {
                withContext(Dispatchers.IO) { store.fromJson(json) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("解析导入的替换净化规则失败", e)
                onError(failImport("导入失败：${e.message ?: "JSON 格式错误"}"))
                return@launch
            }
            if (imported.isEmpty()) {
                onError(failImport("未找到有效规则，未做修改"))
                return@launch
            }
            _uiState.update { state ->
                state.copy(
                    notice = null,
                    importPreview = buildPreview(
                        existing = state.rules,
                        imported = imported,
                        sourceLabel = sourceLabel,
                        target = ImportGroupTarget.Keep
                    )
                )
            }
        }
    }

    fun openRemoteImport() {
        _uiState.update { it.copy(remote = it.remote.copy(visible = true, error = null)) }
    }

    fun updateRemoteUrl(url: String) {
        _uiState.update { it.copy(remote = it.remote.copy(url = url, error = null)) }
    }

    fun closeRemoteImport() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update { it.copy(remote = RemoteImportState()) }
    }

    /** 下载并解析网络规则，成功后关闭输入层、进入共享预览。 */
    fun downloadRemoteRules() {
        val state = _uiState.value
        if (state.remote.isDownloading) return
        val resolved = RuleImportUrl.resolve(state.remote.url)
        if (resolved == null) {
            _uiState.update {
                it.copy(remote = it.remote.copy(error = "只支持 HTTP(S) 链接或 Legado 分享链接"))
            }
            return
        }
        downloadJob?.cancel()
        _uiState.update { it.copy(remote = it.remote.copy(isDownloading = true, error = null)) }
        downloadJob = viewModelScope.launch {
            val text = try {
                remoteSource.fetch(resolved).getOrThrow()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // log-check: ignore 下载失败已由 RuleTextSource 实现落日志，这里只把消息交给弹窗
                _uiState.update {
                    it.copy(remote = it.remote.copy(isDownloading = false, error = e.message ?: "下载失败"))
                }
                return@launch
            }
            // 弹窗可能在下载返回的同一瞬间被关闭：取消后不再把预览塞回页面。
            ensureActive()
            val imported = try {
                withContext(Dispatchers.IO) { store.fromJson(text) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("解析下载的替换净化规则失败：$resolved", e)
                _uiState.update {
                    it.copy(
                        remote = it.remote.copy(
                            isDownloading = false,
                            error = "规则 JSON 解析失败：${e.message ?: "格式错误"}"
                        )
                    )
                }
                return@launch
            }
            if (imported.isEmpty()) {
                _uiState.update {
                    it.copy(remote = it.remote.copy(isDownloading = false, error = "未找到有效规则"))
                }
                return@launch
            }
            _uiState.update { current ->
                current.copy(
                    remote = RemoteImportState(),
                    importPreview = buildPreview(
                        existing = current.rules,
                        imported = imported,
                        sourceLabel = resolved,
                        target = ImportGroupTarget.Keep
                    )
                )
            }
        }
    }

    /** 切换目标分组后重算「已存在」标记与默认勾选。 */
    fun setImportGroupTarget(target: ImportGroupTarget) {
        _uiState.update { state ->
            val preview = state.importPreview ?: return@update state
            state.copy(
                importPreview = buildPreview(
                    existing = state.rules,
                    imported = preview.candidates.map { it.rule },
                    sourceLabel = preview.sourceLabel,
                    target = target
                )
            )
        }
    }

    fun toggleImportRule(index: Int) {
        _uiState.update { state ->
            val preview = state.importPreview ?: return@update state
            if (index !in preview.candidates.indices) return@update state
            val candidates = preview.candidates.toMutableList()
            candidates[index] = candidates[index].copy(selected = !candidates[index].selected)
            state.copy(importPreview = preview.copy(candidates = candidates))
        }
    }

    fun setAllImportSelected(selected: Boolean) {
        _uiState.update { state ->
            val preview = state.importPreview ?: return@update state
            state.copy(
                importPreview = preview.copy(
                    candidates = preview.candidates.map { it.copy(selected = selected) }
                )
            )
        }
    }

    fun cancelImport() = _uiState.update { it.copy(importPreview = null) }

    /** 把勾选的规则追加到现有规则末尾；已存在项只有用户手动勾选才会导入。 */
    fun confirmImport() {
        val state = _uiState.value
        val preview = state.importPreview ?: return
        if (state.isSaving) return
        val selected = preview.candidates.filter { it.selected }
        if (selected.isEmpty()) {
            _uiState.update { it.copy(notice = TextRuleNotice("请至少选择一条规则", true)) }
            return
        }
        val existing = state.rules
        var nextId = maxOf(1L, (existing.maxOfOrNull { it.id } ?: 0L) + 1L)
        var nextOrder = (existing.maxOfOrNull { it.order } ?: 0) + 1
        val appended = selected.map { candidate ->
            candidate.rule.copy(
                id = nextId++,
                order = nextOrder++,
                group = preview.groupTarget.groupFor(candidate.rule)
            )
        }
        val skipped = preview.candidates.count { it.duplicate && !it.selected }
        val message = if (skipped > 0) {
            "已导入 ${appended.size} 条规则，跳过 $skipped 条已存在"
        } else {
            "已导入 ${appended.size} 条规则"
        }
        _uiState.update { it.copy(importPreview = null) }
        persist(existing + appended, successText = message)
    }

    fun exportJson(): String = store.toJson(_uiState.value.rules)

    /** 编辑器即时预览：只跑当前草稿规则，忽略作用范围（预览规则本身的效果）。 */
    fun preview(rule: ReplaceRule, content: String, title: String): TextPurifierPreview =
        TextPurifier.preview(rule, content, title)

    private fun persist(rules: List<ReplaceRule>, successText: String? = null) {
        // 先改本地列表，连续快速操作（如连点两个开关）不会用旧列表互相覆盖。
        _uiState.update { it.withRules(rules).copy(notice = null) }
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
                _uiState.update { it.withRules(rules) }
            } catch (e: Exception) {
                AppLog.put("重新读取替换净化规则失败", e)
            }
        }
    }

    private fun buildPreview(
        existing: List<ReplaceRule>,
        imported: List<ReplaceRule>,
        sourceLabel: String,
        target: ImportGroupTarget
    ): ImportPreview {
        // 同一批导入内容内部也可能重复，已经出现过的规则同样标记为「已存在」。
        val seen = mutableListOf<Pair<ReplaceRule, String?>>()
        val candidates = imported.map { rule ->
            val group = target.groupFor(rule)
            val duplicate = existing.any { it.sameContent(rule) && it.groupName == group } ||
                seen.any { (seenRule, seenGroup) -> seenRule.sameContent(rule) && seenGroup == group }
            seen += rule to group
            ImportCandidate(rule = rule, duplicate = duplicate, selected = !duplicate)
        }
        return ImportPreview(sourceLabel = sourceLabel, candidates = candidates, groupTarget = target)
    }

    private fun TextRuleUiState.withRules(rules: List<ReplaceRule>): TextRuleUiState {
        // 状态里的规则始终按全局执行顺序排列；移动/导入只改 order，排序集中在这里。
        val ordered = rules.sortedBy { it.order }
        val groups = groupNamesOf(ordered)
        val filter = when (val current = groupFilter) {
            is RuleGroupFilter.Named -> current.takeIf { it.name in groups } ?: RuleGroupFilter.All
            else -> current
        }
        return copy(
            rules = ordered,
            groups = groups,
            groupFilter = filter,
            visibleRules = ordered.filterByGroup(filter)
        )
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

    class Factory(
        private val store: TextRulePrefsStore,
        private val remoteSource: RuleTextSource
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TextRuleViewModel(store, remoteSource) as T
    }
}
