package com.vibereading.app.ui.reader

import com.vibereading.app.data.remote.TranslationService
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.normalizedCredentialBase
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
 * API Key 按 `providerId + apiBase` 记忆（BYOK），切换模型/新建同服务商配置自动复用；
 * 保存/测试经 [LlmProfileRepository] 落库，仅编辑活跃档案或新建首个档案才更新运行时。
 */
class LlmEditController(
    private val scope: CoroutineScope,
    private val llmProfileRepo: LlmProfileRepository,
    private val translationService: TranslationService,
    private val host: LlmEditHost,
    private val autoFetchDebounceMs: Long = 700L,
    private val credentialDebounceMs: Long = 350L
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

    // ── 按服务商 + API Base 记忆的 API Key（与档案解耦，BYOK 只填一次） ──
    // 不缓存空结果/不做长期读缓存：设置页与阅读器各有一个控制器实例，
    // 凭据表是唯一事实源，每次回填直接查库（并等待本控制器已排队的写入），
    // 避免一个页面保存的新 Key 被另一个页面的旧/空缓存盖住。
    private var credentialDebounceJob: Job? = null
    private var credentialLoadJob: Job? = null
    /** 凭据写入按调用顺序串行排队，防止旧快照后到覆盖新 Key。 */
    private var credentialTail: Job? = null
    /** 本次编辑会话是否手动改动过 API Key（改 API Base 不算，避免把未保存的 Key 绑定到新主机）。 */
    private var keyEdited = false
    private var keyEditProviderId = ""
    private var keyEditApiBase = ""
    /** 进入会话时的原始 provider/base：切换服务商时用于判断旧 Key 是否属于原配置。 */
    private var sessionInitialProviderId = ""
    private var sessionInitialApiBase = ""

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

    // ── API Key 凭据记忆 ──

    private fun cancelCredentialDebounce() {
        credentialDebounceJob?.cancel()
        credentialDebounceJob = null
    }

    private fun cancelCredentialLoad() {
        credentialLoadJob?.cancel()
        credentialLoadJob = null
    }

    /** 将凭据写入排到队列尾部（等待先前写入完成），任一异常只记日志，不影响配置保存/测试。 */
    private fun enqueueCredentialWrite(providerId: String, apiBase: String, apiKey: String): Job? {
        if (providerId.isBlank() || apiBaseError(apiBase) != null) return null
        return synchronized(operationLock) {
            val previous = credentialTail
            val job = scope.launch {
                previous?.join()
                try {
                    llmProfileRepo.rememberApiKey(providerId, apiBase, apiKey)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.put("保存服务商 API Key 失败", e)
                }
            }
            credentialTail = job
            job
        }
    }

    /** 供保存/测试在 profile 落库成功后等待凭据写入完成。 */
    private suspend fun awaitCredentialWrite(providerId: String, apiBase: String, apiKey: String) {
        enqueueCredentialWrite(providerId, apiBase, apiKey)?.join()
    }

    /** 输入 Key 时防抖回写（只写当前 provider+base 快照），避免每个按键写库。 */
    private fun scheduleCredentialSave(providerId: String, apiBase: String, apiKey: String) {
        cancelCredentialDebounce()
        if (providerId.isBlank() || apiBaseError(apiBase) != null) return
        credentialDebounceJob = scope.launch {
            delay(credentialDebounceMs)
            enqueueCredentialWrite(providerId, apiBase, apiKey)
        }
    }

    /** 取消/关闭/切换会话前：仅当本次手动改过 Key 且仍在同一 provider+base 下时回写。 */
    private fun flushCredentialIfKeyEdited() {
        if (!keyEdited) {
            cancelCredentialDebounce()
            return
        }
        val draft = _state.value.draft
        val sameTarget = draft.providerId == keyEditProviderId &&
            normalizedCredentialBase(draft.apiBase) == normalizedCredentialBase(keyEditApiBase)
        keyEdited = false
        cancelCredentialDebounce()
        if (sameTarget) {
            enqueueCredentialWrite(draft.providerId, draft.apiBase, draft.apiKey)
        }
    }

    /**
     * 切换服务商前记住旧服务商 Key：
     * - 本次手动输入/清空过且仍在编辑时的同一 provider+base → 写入（空值即删除）；
     * - 原始配置的 Key 且未改过 Base → 写入保留；
     * - 改过 Base 但未保存的 Key 不自动绑到新主机。
     */
    private fun rememberOutgoingKeyBeforeProviderSwitch(draft: LlmProfileDraft) {
        val editedHere = keyEdited &&
            draft.providerId == keyEditProviderId &&
            normalizedCredentialBase(draft.apiBase) == normalizedCredentialBase(keyEditApiBase)
        val originalTarget = draft.providerId == sessionInitialProviderId &&
            normalizedCredentialBase(draft.apiBase) == normalizedCredentialBase(sessionInitialApiBase)
        cancelCredentialDebounce()
        keyEdited = false
        when {
            editedHere -> enqueueCredentialWrite(draft.providerId, draft.apiBase, draft.apiKey)
            draft.apiKey.isNotBlank() && originalTarget ->
                enqueueCredentialWrite(draft.providerId, draft.apiBase, draft.apiKey)
            else -> Unit
        }
    }

    /** 显式保存/测试（profile 已落库后）：持久化当前 Key 或删除用户清空的凭据。 */
    private suspend fun persistKeyOnExplicitSave(draft: LlmProfileDraft) {
        cancelCredentialDebounce()
        if (!keyEdited && draft.apiKey.isBlank()) return
        if (draft.providerId.isBlank() || apiBaseError(draft.apiBase) != null) return
        keyEdited = false
        awaitCredentialWrite(draft.providerId, draft.apiBase, draft.apiKey)
    }

    /** 读取已记住的 Key 并回填草稿；读取期间用户已修改 Key/切换服务商/session 则放弃回填。 */
    private fun loadSavedCredential(
        sessionId: Long,
        providerId: String,
        apiBase: String,
        initialKey: String,
        autoFetch: Boolean
    ) {
        val base = normalizedCredentialBase(apiBase)
        if (providerId.isBlank() || base.isEmpty()) return
        cancelCredentialLoad()
        // 等待本控制器已排队的凭据写入，保证 A→B→A 快速切换能读到刚记住的 Key
        val pending = synchronized(operationLock) { credentialTail }
        credentialLoadJob = scope.launch {
            pending?.join()
            val saved = try {
                llmProfileRepo.savedApiKey(providerId, base)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("读取已保存的 API Key 失败", e)
                return@launch
            }
            applyLoadedCredential(sessionId, providerId, base, initialKey, saved.trim(), autoFetch)
        }
    }

    private fun applyLoadedCredential(
        sessionId: Long,
        providerId: String,
        base: String,
        initialKey: String,
        savedKey: String,
        autoFetch: Boolean
    ) {
        val current = _state.value
        if (current.sessionId != sessionId) return
        val draft = current.draft
        if (draft.providerId != providerId) return
        if (normalizedCredentialBase(draft.apiBase) != base) return
        // 读取期间用户已手动输入了新 Key：以用户输入为准
        if (draft.apiKey != initialKey) return
        if (savedKey.isBlank() || savedKey == draft.apiKey) return
        _state.update {
            it.copy(
                draft = it.draft.copy(apiKey = savedKey),
                modelsError = null,
                testResult = null,
                testSuccess = null
            )
        }
        if (autoFetch) scheduleAutoFetchIfReady()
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
        flushCredentialIfKeyEdited()
        cancelCredentialLoad()
        dirty = true
        cancelFetch()
        lastAutoFetchSignature = null
        keyEdited = false
        val session = nextSessionId()
        val draft = LlmProfileDraft.forNewProfile()
        sessionInitialProviderId = draft.providerId
        sessionInitialApiBase = draft.apiBase
        _state.value = LlmEditState(
            sessionId = session,
            editingProfileId = null,
            isNewProfile = true,
            draft = draft
        )
        loadSavedCredential(
            sessionId = session,
            providerId = draft.providerId,
            apiBase = draft.apiBase,
            initialKey = draft.apiKey,
            autoFetch = true
        )
    }

    /** 进入编辑某个配置的完整表单（设置页与阅读器共用）。 */
    fun editProfile(id: Long) {
        val profile = host.currentProfiles.find { it.id == id } ?: return
        flushCredentialIfKeyEdited()
        cancelCredentialLoad()
        dirty = true
        cancelFetch()
        lastAutoFetchSignature = null
        keyEdited = false
        val session = nextSessionId()
        val draft = LlmProfileDraft.fromProfile(profile)
        sessionInitialProviderId = draft.providerId
        sessionInitialApiBase = draft.apiBase
        _state.value = LlmEditState(
            sessionId = session,
            editingProfileId = id,
            isNewProfile = false,
            draft = draft
        )
        loadSavedCredential(
            sessionId = session,
            providerId = draft.providerId,
            apiBase = draft.apiBase,
            initialKey = draft.apiKey,
            autoFetch = false
        )
    }

    /** 退出编辑回到配置列表：草稿丢弃并回填活跃配置。 */
    fun cancelEdit() {
        flushCredentialIfKeyEdited()
        cancelCredentialLoad()
        dirty = false
        cancelFetch()
        lastAutoFetchSignature = null
        keyEdited = false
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
        flushCredentialIfKeyEdited()
        cancelCredentialLoad()
        dirty = false
        cancelFetch()
        lastAutoFetchSignature = null
        keyEdited = false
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
        cancelCredentialLoad()
        cancelFetch()
        updateDraft { it.copy(apiKey = value) }
        _state.update { it.copy(isFetchingModels = false, modelsError = null) }
        val draft = _state.value.draft
        keyEdited = true
        keyEditProviderId = draft.providerId
        keyEditApiBase = draft.apiBase
        scheduleCredentialSave(draft.providerId, draft.apiBase, draft.apiKey)
        scheduleAutoFetchIfReady()
    }

    fun updateApiBase(value: String) {
        cancelCredentialLoad()
        cancelCredentialDebounce()
        cancelFetch()
        lastAutoFetchSignature = null
        updateDraft(clearRemoteModels = true) { it.copy(apiBase = value) }
        _state.update { it.copy(isFetchingModels = false) }
        val draft = _state.value.draft
        // 改 API Base 不自动把当前 Key 写往新主机；未保存的 Key 修改仅在后续显式保存时绑定新 Base
        if (keyEdited && normalizedCredentialBase(draft.apiBase) != normalizedCredentialBase(keyEditApiBase)) {
            keyEdited = false
        }
        if (draft.apiKey.isBlank() && apiBaseError(draft.apiBase) == null) {
            // 新 Base 可能已有记住的 Key（例如切到自定义网关地址）：按新 Base 回填
            loadSavedCredential(
                sessionId = _state.value.sessionId,
                providerId = draft.providerId,
                apiBase = draft.apiBase,
                initialKey = "",
                autoFetch = true
            )
        } else {
            scheduleAutoFetchIfReady()
        }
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
        val current = _state.value
        if (preset.id == current.draft.providerId) return
        cancelFetch()
        cancelCredentialLoad()
        lastAutoFetchSignature = null
        // 先记住旧服务商当前草稿里的 Key；再把草稿切到目标预设（不带旧 Key）
        rememberOutgoingKeyBeforeProviderSwitch(current.draft)
        val sessionId = current.sessionId
        updateDraft(clearRemoteModels = true) { it.selectProvider(preset) }
        _state.update { it.copy(isFetchingModels = false) }
        keyEdited = false
        loadSavedCredential(
            sessionId = sessionId,
            providerId = preset.id,
            apiBase = preset.defaultApiBase,
            initialKey = "",
            autoFetch = true
        )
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
        keyEdited = false
        cancelCredentialDebounce()
        cancelCredentialLoad()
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
                        persistKeyOnExplicitSave(draft)
                        val settings = saved.toLlmSettings()
                        host.onActiveLlmSettingsUpdated(settings)
                        finishSaveSuccess(sessionId, isNew = true, editId = null, settings = settings, profileName = saved.name)
                    } else {
                        persistKeyOnExplicitSave(draft)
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
                    persistKeyOnExplicitSave(draft)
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
                persistKeyOnExplicitSave(draft)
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
                persistKeyOnExplicitSave(draft)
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
