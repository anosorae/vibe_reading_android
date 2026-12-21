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
    /** 本次编辑会话是否由「新建配置」进入（测试连接落库后 isNewProfile 会变 false，但新建页仍不展示翻译行为/高级参数）。 */
    val startedAsNew: Boolean = false,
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

/**
 * 当前活跃服务商可直接使用的模型列表（本地缓存优先、内置目录兜底）与快捷拉取状态。
 * 阅读器翻译弹层与设置页用它在不新建/编辑配置的情况下直接切换任意模型。
 */
data class LlmProviderModelsState(
    val providerId: String = "",
    val apiBase: String = "",
    val models: List<LlmModelInfo> = emptyList(),
    /** 当前列表是否来自远程拉取/本地缓存（false 时仅内置目录兜底）。 */
    val hasRemoteModels: Boolean = false,
    val isFetching: Boolean = false,
    val error: String? = null
)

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

    private val _activeModels = MutableStateFlow(LlmProviderModelsState())
    val activeModels: StateFlow<LlmProviderModelsState> = _activeModels.asStateFlow()

    private var dirty = false
    private val operationLock = Any()
    private var sessionCounter = 0L
    private var fetchGeneration = 0
    private var fetchJob: Job? = null
    private var autoFetchJob: Job? = null
    private var lastAutoFetchSignature: String? = null
    private var editModelsLoadJob: Job? = null
    private var activeModelsGeneration = 0
    private var activeModelsLoadJob: Job? = null
    private var activeModelsFetchJob: Job? = null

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

    private fun isCurrentActiveModels(generation: Int): Boolean = synchronized(operationLock) {
        generation == activeModelsGeneration
    }

    private fun canonicalBase(apiBase: String): String = normalizedCredentialBase(apiBase)

    private fun canonicalProvider(providerId: String): String =
        LlmProviderCatalog.provider(providerId).id

    // ── 活跃服务商的可用模型（不新建配置直接切模型） ──

    /** 按活跃设置刷新可选模型：先用内置目录立即可用，再用本地缓存/拉取结果补充。 */
    private fun refreshActiveModels(providerId: String, apiBase: String, force: Boolean = false) {
        val provider = canonicalProvider(providerId)
        val base = canonicalBase(apiBase)
        if (base.isEmpty()) return
        val preset = LlmProviderCatalog.provider(provider)
        val current = _activeModels.value
        val sameTarget = current.providerId == preset.id && current.apiBase == base
        // 正在进行的拉取不要被刷新打断；同目标沿用当前列表避免闪烁/丢失刚拉到的模型
        if (sameTarget && current.isFetching) return
        if (!force && sameTarget && current.models.isNotEmpty()) return
        val generation = synchronized(operationLock) {
            activeModelsLoadJob?.cancel()
            activeModelsFetchJob?.cancel()
            activeModelsFetchJob = null
            activeModelsGeneration += 1
            activeModelsGeneration
        }
        _activeModels.value = LlmProviderModelsState(
            providerId = preset.id,
            apiBase = base,
            models = if (sameTarget) current.models else preset.models,
            hasRemoteModels = sameTarget && current.hasRemoteModels,
            isFetching = false,
            error = null
        )
        activeModelsLoadJob = scope.launch {
            val cached = try {
                llmProfileRepo.cachedModels(preset.id, base)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("读取缓存模型列表失败", e)
                return@launch
            }
            if (cached.isEmpty() || !isCurrentActiveModels(generation)) return@launch
            _activeModels.update { state ->
                if (state.providerId == preset.id && state.apiBase == base) {
                    state.copy(models = cached, hasRemoteModels = true)
                } else state
            }
        }
    }

    /** 强制重新读取当前服务商的本地模型缓存（打开模型选择页前调用，吸收另一页面的新拉取结果）。 */
    fun reloadActiveModels() {
        val settings = host.currentLlmSettings
        refreshActiveModels(settings.providerId, settings.apiBase, force = true)
    }

    /** 用当前活跃配置的 Key/Base 拉取模型列表并缓存，成功后全部模型可直接切换。 */
    fun fetchActiveModels() {
        val settings = host.currentLlmSettings
        val provider = canonicalProvider(settings.providerId)
        val base = canonicalBase(settings.apiBase)
        val error = when {
            settings.apiKey.trim().isEmpty() -> "请先填写 API Key"
            apiBaseError(settings.apiBase) != null -> "API Base 需为 http(s) 地址"
            base.isEmpty() -> "请先填写 API Base"
            else -> null
        }
        val generation = synchronized(operationLock) {
            activeModelsLoadJob?.cancel()
            activeModelsFetchJob?.cancel()
            activeModelsFetchJob = null
            activeModelsGeneration += 1
            activeModelsGeneration
        }
        if (error != null) {
            _activeModels.update { state ->
                val models = if (state.providerId == provider && state.apiBase == base) state.models
                else LlmProviderCatalog.provider(provider).models
                LlmProviderModelsState(
                    providerId = provider,
                    apiBase = base,
                    models = models,
                    isFetching = false,
                    error = error
                )
            }
            return
        }
        _activeModels.update { state ->
            val models = if (state.providerId == provider && state.apiBase == base) state.models
            else LlmProviderCatalog.provider(provider).models
            LlmProviderModelsState(
                providerId = provider,
                apiBase = base,
                models = models,
                isFetching = true,
                error = null
            )
        }
        activeModelsFetchJob = scope.launch {
            try {
                val result = translationService.fetchModels(settings)
                result.exceptionOrNull()?.let { AppLog.put("获取模型失败", it) }
                if (!isCurrentActiveModels(generation)) return@launch
                if (result.isSuccess) {
                    val models = result.getOrThrow()
                    try {
                        llmProfileRepo.saveCachedModels(provider, base, models)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.put("缓存模型列表失败", e)
                    }
                    if (!isCurrentActiveModels(generation)) return@launch
                    _activeModels.update { state ->
                        if (state.providerId == provider && state.apiBase == base) {
                            state.copy(
                                models = models,
                                hasRemoteModels = true,
                                isFetching = false,
                                error = null
                            )
                        } else {
                            state.copy(isFetching = false)
                        }
                    }
                    _state.update { state ->
                        if (state.isEditing &&
                            canonicalProvider(state.draft.providerId) == provider &&
                            canonicalBase(state.draft.apiBase) == base
                        ) {
                            state.copy(remoteModels = models)
                        } else state
                    }
                } else {
                    val message = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                        ?: "获取模型列表失败"
                    _activeModels.update { state ->
                        if (state.providerId == provider && state.apiBase == base) {
                            state.copy(isFetching = false, error = message)
                        } else state.copy(isFetching = false)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("获取模型列表失败", e)
                if (isCurrentActiveModels(generation)) {
                    _activeModels.update { state ->
                        state.copy(
                            isFetching = false,
                            error = e.message?.takeIf { it.isNotBlank() } ?: "获取模型列表失败"
                        )
                    }
                }
            } finally {
                if (isCurrentActiveModels(generation)) {
                    _activeModels.update {
                        if (it.isFetching) it.copy(isFetching = false) else it
                    }
                }
            }
        }
    }

    /** 直接切换当前活跃配置的模型（保留服务商/Key/其它参数），立即持久化并更新运行时。 */
    fun selectActiveModel(info: LlmModelInfo) {
        scope.launch {
            try {
                val updated = llmProfileRepo.switchActiveModel(info) ?: return@launch
                val settings = llmProfileRepo.effectiveSettings(updated)
                host.onActiveLlmSettingsUpdated(settings)
                onActiveSettingsChanged(settings)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("切换模型失败", e)
            }
        }
    }

    /** 编辑态按服务商 + Base 预载本地缓存的模型列表（远程优先、目录兜底在 UI 合并）。 */
    private fun loadEditModels(sessionId: Long, providerId: String, apiBase: String) {
        val provider = canonicalProvider(providerId)
        val base = canonicalBase(apiBase)
        editModelsLoadJob?.cancel()
        editModelsLoadJob = null
        if (base.isEmpty() || apiBaseError(apiBase) != null) return
        editModelsLoadJob = scope.launch {
            val cached = try {
                llmProfileRepo.cachedModels(provider, base)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("读取缓存模型列表失败", e)
                return@launch
            }
            if (cached.isEmpty()) return@launch
            val current = _state.value
            if (current.sessionId != sessionId || !current.isEditing) return@launch
            if (canonicalProvider(current.draft.providerId) != provider) return@launch
            if (canonicalBase(current.draft.apiBase) != base) return@launch
            if (current.remoteModels.isNotEmpty()) return@launch
            _state.update { state ->
                if (state.sessionId == sessionId &&
                    state.isEditing &&
                    canonicalProvider(state.draft.providerId) == provider &&
                    canonicalBase(state.draft.apiBase) == base &&
                    state.remoteModels.isEmpty()
                ) {
                    state.copy(remoteModels = cached)
                } else state
            }
        }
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
        refreshActiveModels(ls.providerId, ls.apiBase)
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
        editModelsLoadJob?.cancel()
        editModelsLoadJob = null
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
            startedAsNew = true,
            draft = draft
        )
        loadEditModels(session, draft.providerId, draft.apiBase)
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
        editModelsLoadJob?.cancel()
        editModelsLoadJob = null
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
        loadEditModels(session, draft.providerId, draft.apiBase)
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
        editModelsLoadJob?.cancel()
        editModelsLoadJob = null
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
        editModelsLoadJob?.cancel()
        editModelsLoadJob = null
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

    fun updateName(value: String) = updateDraft { it.withName(value) }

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
        editModelsLoadJob?.cancel()
        editModelsLoadJob = null
        lastAutoFetchSignature = null
        updateDraft(clearRemoteModels = true) { it.copy(apiBase = value) }
        _state.update { it.copy(isFetchingModels = false) }
        val draft = _state.value.draft
        if (apiBaseError(draft.apiBase) == null) {
            loadEditModels(_state.value.sessionId, draft.providerId, draft.apiBase)
        }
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
        if (info == null) {
            next
        } else {
            val unknown = LlmProviderCatalog.isReasoningUnknown(info)
            next.copy(
                reasoningEffort = if (unknown) ReasoningEffort.DEFAULT
                else LlmProviderCatalog.normalizeEffort(info, next.reasoningEffort),
                explainReasoningEffort = if (unknown) ReasoningEffort.DEFAULT
                else LlmProviderCatalog.normalizeEffort(info, next.explainReasoningEffort),
                reasoningEffortCustom = if (unknown) next.reasoningEffortCustom else "",
                explainReasoningEffortCustom = if (unknown) next.explainReasoningEffortCustom else ""
            )
        }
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
        loadEditModels(sessionId, preset.id, preset.defaultApiBase)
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

    fun updateReasoningEffortCustom(value: String) =
        updateDraft { it.copy(reasoningEffortCustom = value) }

    fun updateExplainReasoningEffortCustom(value: String) =
        updateDraft { it.copy(explainReasoningEffortCustom = value) }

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
                    val provider = canonicalProvider(settings.providerId)
                    val base = canonicalBase(settings.apiBase)
                    // 持久化服务商模型列表：后续/其它页面切换模型时全部直接可用
                    try {
                        llmProfileRepo.saveCachedModels(provider, base, models)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.put("缓存模型列表失败", e)
                    }
                    if (!isCurrentFetch(generation)) return@launch
                    _activeModels.update { active ->
                        if (active.providerId == provider && active.apiBase == base) {
                            active.copy(models = models, error = null)
                        } else active
                    }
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
                    _activeModels.update { active ->
                        if (active.providerId == provider && active.apiBase == base) {
                            active.copy(models = models, hasRemoteModels = true, error = null)
                        } else active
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
                        failSave("该服务商已不存在，请返回列表")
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
                            failTestValidation("该服务商已不存在，请返回列表")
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
