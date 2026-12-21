package com.vibereading.app.ui.reader

import com.vibereading.app.data.remote.TranslationService
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmProfileDraft
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.domain.model.apiBaseError
import com.vibereading.app.domain.model.toLlmSettings
import com.vibereading.app.log.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * LLM 配置编辑会话状态：设置页与阅读器共用同一套草稿/拉模型/测试状态。
 * [sessionId] 用于异步保存/测试/拉模型完成后校验会话未切换（取消、切换档案、关闭面板）。
 */
data class LlmEditState(
    val sessionId: Long = 0,
    val editingProfileId: Long? = null,
    val isNewProfile: Boolean = false,
    val draft: LlmProfileDraft = LlmProfileDraft(),
    val remoteModels: List<LlmModelInfo> = emptyList(),
    val isFetchingModels: Boolean = false,
    val modelsError: String? = null,
    val testResult: String? = null,
    val testSuccess: Boolean? = null,
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    /** 保存/校验失败信息；与连接测试结果（testResult/testSuccess）分开呈现。 */
    val saveError: String? = null
) {
    /** 是否处于某个档案（新建或编辑）的编辑态。 */
    val isEditing: Boolean get() = editingProfileId != null || isNewProfile

    /** 当前模型对应的有效元数据（优先远程拉取的元数据，其次内置目录）。 */
    fun modelInfoFor(modelId: String = draft.model): LlmModelInfo? =
        remoteModels.firstOrNull { it.id == modelId }
            ?: LlmProviderCatalog.findModel(draft.providerId, modelId)
}

/** 编辑控制器的宿主钩子：读取宿主（ViewModel）UiState 的 LLM 上下文并接收运行时配置更新。 */
interface LlmEditHost {
    val currentProfiles: List<LlmProfile>
    val currentActiveProfileId: Long?
    val currentLlmSettings: LlmSettings
    fun onActiveLlmSettingsUpdated(newSettings: LlmSettings)
}

/**
 * LLM 配置编辑、模型拉取与连通测试控制器（设置页与阅读器共用的唯一实现）。
 *
 * 持有完整 [LlmProfileDraft] 草稿、远程模型列表、拉取/保存/测试状态；
 * 服务商/模型切换自动回填端点与元数据；填写 API Key 后防抖自动拉取模型；
 * 保存/测试经 [LlmProfileRepository] 落库，仅编辑活跃档案或新建首个档案才更新运行时。
 */
class LlmEditController(
    private val scope: CoroutineScope,
    private val llmProfileRepo: LlmProfileRepository,
    private val translationService: TranslationService,
    private val host: LlmEditHost,
    private val autoFetchDebounceMs: Long = 700L
) {

    private val _state = MutableStateFlow(LlmEditState())
    val state: StateFlow<LlmEditState> = _state.asStateFlow()

    private var dirty = false
    private val operationLock = Any()
    private var sessionCounter = 0L
    private var fetchGeneration = 0
    private var fetchJob: Job? = null
    private var autoFetchJob: Job? = null
    private var lastAutoFetchSignature: String? = null

    private fun nextSessionId(): Long = synchronized(operationLock) {
        sessionCounter += 1
        sessionCounter
    }

    private fun isCurrentFetch(generation: Int): Boolean = synchronized(operationLock) {
        generation == fetchGeneration
    }

    private fun activeProfileName(): String =
        host.currentProfiles.firstOrNull { it.id == host.currentActiveProfileId }?.name.orEmpty()

    private fun cancelFetch() {
        autoFetchJob?.cancel()
        autoFetchJob = null
        fetchJob?.cancel()
        fetchJob = null
        synchronized(operationLock) { fetchGeneration += 1 }
    }

    /** 活跃配置流回填草稿；编辑期间不覆盖。 */
    fun onActiveSettingsChanged(ls: LlmSettings) {
        if (dirty || _state.value.isEditing) return
        val draft = LlmProfileDraft.fromSettings(ls, activeProfileName())
        _state.update { it.copy(draft = draft) }
    }

    /** 切换活跃配置（即时生效，下次翻译用新配置）。 */
    fun switchProfile(id: Long) {
        scope.launch { llmProfileRepo.setActive(id) }
    }

    /** 进入新建配置（设置页用；默认 DeepSeek 预设 + 默认模型元数据）。 */
    fun startNewProfile() {
        dirty = true
        cancelFetch()
        lastAutoFetchSignature = null
        val session = nextSessionId()
        _state.value = LlmEditState(
            sessionId = session,
            editingProfileId = null,
            isNewProfile = true,
            draft = LlmProfileDraft.forNewProfile()
        )
    }

    /** 进入编辑某个配置的完整表单（设置页与阅读器共用）。 */
    fun editProfile(id: Long) {
        val profile = host.currentProfiles.find { it.id == id } ?: return
        dirty = true
        cancelFetch()
        lastAutoFetchSignature = null
        val session = nextSessionId()
        _state.value = LlmEditState(
            sessionId = session,
            editingProfileId = id,
            isNewProfile = false,
            draft = LlmProfileDraft.fromProfile(profile)
        )
    }

    /** 退出编辑回到配置列表：草稿丢弃并回填活跃配置。 */
    fun cancelEdit() {
        dirty = false
        cancelFetch()
        lastAutoFetchSignature = null
        val session = nextSessionId()
        val draft = LlmProfileDraft.fromSettings(host.currentLlmSettings, activeProfileName())
        _state.value = LlmEditState(sessionId = session, draft = draft)
    }

    /** 打开面板时从最新持久化值填充；已有草稿则保持不变。 */
    fun initEditFields() {
        if (dirty || _state.value.isEditing) return
        val draft = LlmProfileDraft.fromSettings(host.currentLlmSettings, activeProfileName())
        _state.update { it.copy(draft = draft) }
    }

    /** 关闭面板：清理编辑会话（草稿丢弃）。 */
    fun onSheetDismissed() {
        dirty = false
        cancelFetch()
        lastAutoFetchSignature = null
        val session = nextSessionId()
        val draft = LlmProfileDraft.fromSettings(host.currentLlmSettings, activeProfileName())
        _state.value = LlmEditState(sessionId = session, draft = draft)
    }

    // ── 草稿字段更新 ──

    private fun updateDraft(
        clearRemoteModels: Boolean = false,
        transform: (LlmProfileDraft) -> LlmProfileDraft
    ) {
        dirty = true
        _state.update { s ->
            s.copy(
                draft = transform(s.draft),
                remoteModels = if (clearRemoteModels) emptyList() else s.remoteModels,
                modelsError = if (clearRemoteModels) null else s.modelsError,
                testResult = null,
                testSuccess = null,
                saveError = null
            )
        }
    }

    fun updateName(value: String) = updateDraft { it.copy(name = value) }

    fun updateApiKey(value: String) {
        cancelFetch()
        updateDraft { it.copy(apiKey = value) }
        _state.update { it.copy(isFetchingModels = false, modelsError = null) }
        scheduleAutoFetchIfReady()
    }

    fun updateApiBase(value: String) {
        cancelFetch()
        updateDraft(clearRemoteModels = true) { it.copy(apiBase = value) }
        _state.update { it.copy(isFetchingModels = false) }
        scheduleAutoFetchIfReady()
    }

    /** 手动输入模型 ID（按内置目录校准推理档位；选择列表项还会回填上下文/输出元数据）。 */
    fun updateModel(value: String) = updateDraft { draft ->
        val next = draft.withModelText(value)
        val info = LlmProviderCatalog.findModel(next.providerId, value)
        if (info == null) next
        else next.copy(
            reasoningEffort = LlmProviderCatalog.normalizeEffort(info, next.reasoningEffort),
            explainReasoningEffort = LlmProviderCatalog.normalizeEffort(info, next.explainReasoningEffort)
        )
    }

    fun selectProvider(providerId: String) {
        val preset = LlmProviderCatalog.providerOrNull(providerId) ?: return
        if (preset.id == _state.value.draft.providerId) return
        cancelFetch()
        lastAutoFetchSignature = null
        updateDraft(clearRemoteModels = true) { it.selectProvider(preset) }
        _state.update { it.copy(isFetchingModels = false) }
        if (_state.value.draft.apiKey.isNotBlank()) scheduleAutoFetchIfReady()
    }

    fun selectModel(modelId: String) {
        val info = _state.value.remoteModels.firstOrNull { it.id == modelId }
            ?: LlmProviderCatalog.findModel(_state.value.draft.providerId, modelId)
            ?: LlmModelInfo(id = modelId, name = modelId)
        selectModel(info)
    }

    fun selectModel(info: LlmModelInfo) {
        updateDraft { it.selectModel(info) }
    }

    fun updateContextWindow(value: Int) = updateDraft { it.copy(contextWindow = value) }

    fun updateChapterMaxChars(value: Int) = updateDraft { it.copy(chapterMaxChars = value) }

    fun updateMaxOutputTokens(value: Int) = updateDraft { it.copy(maxOutputTokens = value) }

    fun updateReasoningEffort(effort: ReasoningEffort) = updateDraft { it.copy(reasoningEffort = effort) }

    fun updateExplainReasoningEffort(effort: ReasoningEffort) =
        updateDraft { it.copy(explainReasoningEffort = effort) }

    fun updateAutoTranslateNext(enabled: Boolean) = updateDraft { it.copy(autoTranslateNext = enabled) }

    fun updateTemperature(value: Float) = updateDraft { it.copy(temperature = value.coerceIn(0f, 2f)) }

    fun updateTopP(value: Float) = updateDraft { it.copy(topP = value.coerceIn(0f, 1f)) }

    // ── 模型列表拉取 ──

    private fun fetchSignature(draft: LlmProfileDraft): String =
        "${draft.providerId}|${draft.apiBase.trim()}|${draft.apiKey.trim()}"

    private fun scheduleAutoFetchIfReady() {
        val draft = _state.value.draft
        if (!_state.value.isEditing) return
        if (draft.apiKey.trim().length < 8) return
        if (apiBaseError(draft.apiBase) != null) return
        val signature = fetchSignature(draft)
        if (signature == lastAutoFetchSignature) return
        autoFetchJob?.cancel()
        autoFetchJob = scope.launch {
            delay(autoFetchDebounceMs)
            if (!_state.value.isEditing) return@launch
            val current = _state.value.draft
            if (fetchSignature(current) != signature) return@launch
            startFetch(current, signature)
        }
    }

    /** 手动获取模型列表（立即请求，不受防抖影响）。 */
    fun fetchModels() {
        autoFetchJob?.cancel()
        autoFetchJob = null
        val draft = _state.value.draft
        if (draft.apiKey.trim().isEmpty()) {
            _state.update { it.copy(modelsError = "请先填写 API Key") }
            return
        }
        apiBaseError(draft.apiBase)?.let { error ->
            _state.update { it.copy(modelsError = error) }
            return
        }
        startFetch(draft, fetchSignature(draft))
    }

    private fun startFetch(draft: LlmProfileDraft, signature: String) {
        autoFetchJob?.cancel()
        autoFetchJob = null
        fetchJob?.cancel()
        val generation = synchronized(operationLock) {
            fetchGeneration += 1
            fetchGeneration
        }
        _state.update { it.copy(isFetchingModels = true, modelsError = null) }
        val settings = draft.toLlmSettings()
        fetchJob = scope.launch {
            try {
                val result = translationService.fetchModels(settings)
                result.exceptionOrNull()?.let { AppLog.put("获取模型失败", it) }
                if (!isCurrentFetch(generation)) return@launch
                lastAutoFetchSignature = signature
                if (result.isSuccess) {
                    val models = result.getOrThrow()
                    _state.update { s ->
                        if (!isCurrentFetch(generation)) {
                            s
                        } else {
                            val updatedDraft = if (s.draft.model.isBlank() && models.isNotEmpty()) {
                                s.draft.selectModel(models.first())
                            } else {
                                s.draft
                            }
                            s.copy(
                                remoteModels = models,
                                draft = updatedDraft,
                                isFetchingModels = false,
                                modelsError = null
                            )
                        }
                    }
                } else {
                    val message = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                        ?: "获取模型列表失败"
                    if (isCurrentFetch(generation)) {
                        _state.update { it.copy(isFetchingModels = false, modelsError = message) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("获取模型列表失败", e)
                if (isCurrentFetch(generation)) {
                    _state.update {
                        it.copy(
                            isFetchingModels = false,
                            modelsError = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "获取模型列表失败"
                        )
                    }
                }
            } finally {
                if (isCurrentFetch(generation)) {
                    _state.update { if (it.isFetchingModels) it.copy(isFetchingModels = false) else it }
                }
            }
        }
    }

    // ── 保存 / 测试 ──

    /** 保存/测试互斥的入口守卫；同一时刻只允许一个落库/测试操作在飞行中。 */
    private fun tryBeginOperation(saving: Boolean): Boolean {
        synchronized(operationLock) {
            val current = _state.value
            if (current.isSaving || current.isTesting) return false
            _state.value = if (saving) {
                current.copy(isSaving = true, saveError = null)
            } else {
                current.copy(
                    isTesting = true,
                    saveError = null,
                    testResult = null,
                    testSuccess = null
                )
            }
            return true
        }
    }

    private fun failSave(message: String) {
        _state.update { it.copy(isSaving = false, saveError = message) }
    }

    private fun failTestValidation(message: String) {
        _state.update { it.copy(isTesting = false, saveError = message) }
    }

    /** 保存成功且会话未切换：清理编辑态并回填 [settings]（活跃配置或刚保存的档案）。 */
    private fun finishSaveSuccess(
        sessionId: Long,
        isNew: Boolean,
        editId: Long?,
        settings: LlmSettings,
        profileName: String
    ) {
        val current = _state.value
        val sameSession = current.sessionId == sessionId &&
            if (isNew) current.isNewProfile else current.editingProfileId == editId && !current.isNewProfile
        if (!sameSession) {
            _state.update { it.copy(isSaving = false) }
            return
        }
        dirty = false
        cancelFetch()
        lastAutoFetchSignature = null
        val nextSession = nextSessionId()
        _state.value = LlmEditState(
            sessionId = nextSession,
            editingProfileId = null,
            isNewProfile = false,
            draft = LlmProfileDraft.fromSettings(settings, profileName)
        )
    }

    /** 保存当前草稿：新建则插入；编辑已有则保留其全部参数整行写回。 */
    fun save() {
        if (!tryBeginOperation(saving = true)) return
        val snapshot = _state.value
        val sessionId = snapshot.sessionId
        val isNew = snapshot.isNewProfile
        val editId = snapshot.editingProfileId
        scope.launch {
            try {
                val draft = snapshot.draft
                draft.validate()?.let { error ->
                    failSave(error)
                    return@launch
                }
                if (isNew) {
                    val isFirst = llmProfileRepo.profileCount() == 0
                    val profile = draft.toProfile(id = 0)
                    val id = llmProfileRepo.addProfile(profile)
                    val saved = profile.copy(id = id)
                    if (isFirst) {
                        llmProfileRepo.setActive(id)
                        val settings = saved.toLlmSettings()
                        host.onActiveLlmSettingsUpdated(settings)
                        finishSaveSuccess(sessionId, isNew = true, editId = null, settings = settings, profileName = saved.name)
                    } else {
                        finishSaveSuccess(
                            sessionId,
                            isNew = true,
                            editId = null,
                            settings = host.currentLlmSettings,
                            profileName = activeProfileName()
                        )
                    }
                    return@launch
                }
                if (editId != null) {
                    val profile = host.currentProfiles.find { it.id == editId }
                        ?: llmProfileRepo.getProfile(editId)
                    if (profile == null) {
                        failSave("该配置已不存在，请返回配置列表")
                        return@launch
                    }
                    val updated = draft.toProfile(id = editId)
                    val isActive = llmProfileRepo.isActive(editId)
                    llmProfileRepo.updateProfileWithActiveState(updated, isActive = isActive)
                    if (isActive) {
                        val settings = updated.toLlmSettings()
                        host.onActiveLlmSettingsUpdated(settings)
                        finishSaveSuccess(sessionId, isNew = false, editId = editId, settings = settings, profileName = updated.name)
                    } else {
                        finishSaveSuccess(
                            sessionId,
                            isNew = false,
                            editId = editId,
                            settings = host.currentLlmSettings,
                            profileName = activeProfileName()
                        )
                    }
                    return@launch
                }
                // 无编辑会话（兼容旧语义）：仅更新宿主运行时，不落库
                val settings = draft.toLlmSettings()
                host.onActiveLlmSettingsUpdated(settings)
                finishSaveSuccess(sessionId, isNew = false, editId = null, settings = settings, profileName = activeProfileName())
            } catch (e: CancellationException) {
                _state.update { it.copy(isSaving = false) }
                throw e
            } catch (e: Exception) {
                AppLog.put("保存翻译设置失败", e)
                _state.update {
                    it.copy(
                        isSaving = false,
                        saveError = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "保存翻译设置失败"
                    )
                }
            }
        }
    }

    /** 连接测试；编辑会话中先保存再测试（新建配置会落库并转为编辑该档案）。 */
    fun testConnection() {
        if (!tryBeginOperation(saving = false)) return
        val snapshot = _state.value
        val sessionId = snapshot.sessionId
        val isNew = snapshot.isNewProfile
        val editId = snapshot.editingProfileId
        scope.launch {
            try {
                val draft = snapshot.draft
                draft.validate()?.let { error ->
                    failTestValidation(error)
                    return@launch
                }
                val settings: LlmSettings = when {
                    isNew -> {
                        val isFirst = llmProfileRepo.profileCount() == 0
                        val profile = draft.toProfile(id = 0)
                        val id = llmProfileRepo.addProfile(profile)
                        val saved = profile.copy(id = id)
                        if (isFirst) {
                            llmProfileRepo.setActive(id)
                            host.onActiveLlmSettingsUpdated(saved.toLlmSettings())
                        }
                        if (_state.value.sessionId == sessionId) {
                            dirty = false
                            _state.update {
                                it.copy(
                                    isNewProfile = false,
                                    editingProfileId = id,
                                    draft = it.draft,
                                    saveError = null
                                )
                            }
                        }
                        saved.toLlmSettings()
                    }
                    editId != null -> {
                        val profile = host.currentProfiles.find { it.id == editId }
                            ?: llmProfileRepo.getProfile(editId)
                        if (profile == null) {
                            failTestValidation("该配置已不存在，请返回配置列表")
                            return@launch
                        }
                        val updated = draft.toProfile(id = editId)
                        val isActive = llmProfileRepo.isActive(editId)
                        llmProfileRepo.updateProfileWithActiveState(updated, isActive = isActive)
                        if (isActive) host.onActiveLlmSettingsUpdated(updated.toLlmSettings())
                        if (_state.value.sessionId == sessionId) dirty = false
                        updated.toLlmSettings()
                    }
                    else -> draft.toLlmSettings()
                }
                runConnectionTest(settings, sessionId)
            } catch (e: CancellationException) {
                _state.update { it.copy(isTesting = false) }
                throw e
            } catch (e: Exception) {
                AppLog.put("连接测试失败", e)
                _state.update {
                    if (it.sessionId != sessionId) it.copy(isTesting = false)
                    else it.copy(
                        isTesting = false,
                        testResult = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "连接测试失败",
                        testSuccess = false
                    )
                }
            }
        }
    }

    private suspend fun runConnectionTest(settings: LlmSettings, sessionId: Long) {
        val result = translationService.testConnection(settings)
        result.exceptionOrNull()?.let { AppLog.put("连接测试失败", it) }
        val message = if (result.isSuccess) {
            result.getOrNull()?.takeIf { it.isNotBlank() } ?: "连接成功"
        } else {
            result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: "连接测试失败"
        }
        _state.update { s ->
            if (s.sessionId != sessionId) s.copy(isTesting = false)
            else s.copy(isTesting = false, testResult = message, testSuccess = result.isSuccess)
        }
    }
}
