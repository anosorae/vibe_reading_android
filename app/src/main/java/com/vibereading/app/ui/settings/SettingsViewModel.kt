package com.vibereading.app.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vibereading.app.data.remote.TranslationService
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.AppAccent
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.domain.model.ThemeMode
import com.vibereading.app.domain.model.ThemeSettings
import com.vibereading.app.log.AppLog
import com.vibereading.app.ui.reader.LlmEditController
import com.vibereading.app.ui.reader.LlmEditHost
import com.vibereading.app.ui.reader.LlmEditState
import com.vibereading.app.ui.reader.LlmProviderModelsState
import com.vibereading.app.web.WebCompanionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class SettingsUiState(
    val profiles: List<LlmProfile> = emptyList(),
    val activeProfileId: Long? = null,
    /** 当前活跃配置映射的运行时设置。 */
    val llmSettings: LlmSettings = LlmSettings(),
    /** 与阅读器共用的 LLM 编辑会话（新建/编辑草稿、远程模型、保存/测试状态）。 */
    val llmEdit: LlmEditState = LlmEditState(),
    /** 当前活跃服务商可用模型（本地缓存 + 目录兜底），用于不新建配置直接切换模型。 */
    val llmModels: LlmProviderModelsState = LlmProviderModelsState(),
    val theme: ThemeSettings = ThemeSettings(),
    val webCompanionRunning: Boolean = false,
    val webCompanionUrl: String? = null
)

class SettingsViewModel(
    private val settingsRepo: SettingsRepository,
    private val llmProfileRepo: LlmProfileRepository,
    translationService: TranslationService,
    private val appContext: Context,
    autoFetchDebounceMs: Long = 700L
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    // 翻译参数落库串行化：同一时间只有一个基于最新档案的整行更新在飞行中，避免旧快照覆盖新值
    private val paramUpdateMutex = Mutex()

    private val llmEditHost = object : LlmEditHost {
        override val currentProfiles: List<LlmProfile> get() = _uiState.value.profiles
        override val currentActiveProfileId: Long? get() = _uiState.value.activeProfileId
        override val currentLlmSettings: LlmSettings get() = _uiState.value.llmSettings
        override fun onActiveLlmSettingsUpdated(newSettings: LlmSettings) {
            _uiState.update { it.copy(llmSettings = newSettings) }
        }
    }

    // 与阅读器共用同一套编辑/拉模型/测试控制器，避免两处保存与校验逻辑分叉。
    private val llmEdit = LlmEditController(
        scope = viewModelScope,
        llmProfileRepo = llmProfileRepo,
        translationService = translationService,
        host = llmEditHost,
        autoFetchDebounceMs = autoFetchDebounceMs
    )

    init {
        viewModelScope.launch {
            llmProfileRepo.profiles.collect { list ->
                _uiState.update { it.copy(profiles = list) }
            }
        }
        viewModelScope.launch {
            llmEdit.state.collect { edit ->
                _uiState.update { it.copy(llmEdit = edit) }
            }
        }
        viewModelScope.launch {
            llmEdit.activeModels.collect { models ->
                _uiState.update { it.copy(llmModels = models) }
            }
        }
        viewModelScope.launch {
            llmProfileRepo.activeLlmSettings.collect { ls ->
                _uiState.update { it.copy(llmSettings = ls) }
                llmEdit.onActiveSettingsChanged(ls)
            }
        }
        viewModelScope.launch {
            llmProfileRepo.activeProfile.collect { profile ->
                _uiState.update { it.copy(activeProfileId = profile?.id) }
            }
        }
        viewModelScope.launch {
            settingsRepo.theme.settings.collect { t ->
                _uiState.update { it.copy(theme = t) }
            }
        }
        // 伴读服务状态：开关持久化在 DataStore，地址由服务在网络切换时经 urlFlow 事件式
        // 刷新（legado 式 NetworkCallback，无轮询）；combine 使订阅开始时立即取到当前值。
        viewModelScope.launch {
            combine(
                settingsRepo.companion.enabled,
                WebCompanionService.urlFlow
            ) { enabled, url -> enabled to url }
                .collect { (enabled, url) ->
                    _uiState.update {
                        it.copy(
                            webCompanionRunning = enabled && WebCompanionService.isRunning,
                            webCompanionUrl = if (enabled) (url ?: WebCompanionService.currentUrl()) else null
                        )
                    }
                }
        }
    }

    private fun refreshCompanionState(enabled: Boolean) {
        _uiState.update {
            it.copy(
                webCompanionRunning = enabled && WebCompanionService.isRunning,
                webCompanionUrl = if (enabled) (WebCompanionService.urlFlow.value ?: WebCompanionService.currentUrl()) else null
            )
        }
    }

    /** 切换 Web 伴读服务：启停前台服务并持久化期望状态。 */
    fun toggleWebCompanion(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.companion.saveEnabled(enabled)
            if (enabled) {
                // 锁屏后会被 Doze 冻结导致网页无法切换章节，先在设置前台请求电池优化豁免
                WebCompanionService.requestBatteryOptimizationExemption(appContext)
                WebCompanionService.start(appContext)
            } else {
                WebCompanionService.stop(appContext)
            }
            refreshCompanionState(enabled)
        }
    }

    /**
     * 重新生成伴读 Token：新值落 DataStore 后，运行中的服务经 Token Flow 热更新
     * （不重启服务器），旧地址与已打开网页/书签立即失效；服务未运行则下次开启生效。
     */
    fun regenerateWebCompanionToken() {
        viewModelScope.launch {
            settingsRepo.companion.regenerateToken()
        }
    }

    // ── Profile 管理（委托共享 LlmEditController） ──

    /** 切换活跃配置 */
    fun selectProfile(id: Long) {
        llmEdit.switchProfile(id)
    }

    /** 开始新建配置 */
    fun addProfile() = llmEdit.startNewProfile()

    /** 开始编辑某个配置 */
    fun editProfile(id: Long) = llmEdit.editProfile(id)

    /** 取消编辑 */
    fun cancelEdit() = llmEdit.cancelEdit()

    /** 删除配置（至少保留一个） */
    fun deleteProfile(id: Long) {
        if (_uiState.value.profiles.size <= 1) return
        viewModelScope.launch {
            llmProfileRepo.deleteProfile(id)
        }
    }

    /** 保存配置（新建或更新） */
    fun saveProfile() = llmEdit.save()

    /** 测试连接（编辑态先保存再测试） */
    fun testConnection() = llmEdit.testConnection()

    fun fetchEditModels() = llmEdit.fetchModels()

    // ── 当前服务商模型快捷切换（不新建/编辑配置） ──

    fun reloadActiveModels() = llmEdit.reloadActiveModels()

    fun fetchActiveModels() = llmEdit.fetchActiveModels()

    fun selectActiveModel(info: LlmModelInfo) = llmEdit.selectActiveModel(info)

    // ── 编辑草稿字段更新 ──

    fun updateEditName(name: String) = llmEdit.updateName(name)

    fun updateEditApiKey(key: String) = llmEdit.updateApiKey(key)

    fun updateEditApiBase(base: String) = llmEdit.updateApiBase(base)

    fun updateEditModel(model: String) = llmEdit.updateModel(model)

    fun selectEditProvider(providerId: String) = llmEdit.selectProvider(providerId)

    fun selectEditModel(modelId: String) = llmEdit.selectModel(modelId)

    fun selectEditModel(info: LlmModelInfo) = llmEdit.selectModel(info)

    fun updateEditContextWindow(value: Int) = llmEdit.updateContextWindow(value)

    fun updateEditChapterMaxChars(value: Int) = llmEdit.updateChapterMaxChars(value)

    fun updateEditMaxOutputTokens(value: Int) = llmEdit.updateMaxOutputTokens(value)

    fun updateEditReasoningEffort(effort: ReasoningEffort) = llmEdit.updateReasoningEffort(effort)

    fun updateEditExplainReasoningEffort(effort: ReasoningEffort) =
        llmEdit.updateExplainReasoningEffort(effort)

    fun updateEditReasoningEffortCustom(value: String) =
        llmEdit.updateReasoningEffortCustom(value)

    fun updateEditExplainReasoningEffortCustom(value: String) =
        llmEdit.updateExplainReasoningEffortCustom(value)

    fun updateEditAutoTranslateNext(enabled: Boolean) = llmEdit.updateAutoTranslateNext(enabled)

    fun updateEditTemperature(value: Float) = llmEdit.updateTemperature(value)

    fun updateEditTopP(value: Float) = llmEdit.updateTopP(value)

    // ── 翻译参数（解绑自 LLM 配置，即时持久化到活跃 profile） ──

    /**
     * 统一翻译参数更新：先乐观更新 UI；落库在互斥通道里按「读最新档案 → 改字段 → 整行写回」
     * 串行执行，避免多个快速调整各持旧快照互相覆盖。
     */
    private fun updateActiveProfile(
        optimistic: (LlmSettings) -> LlmSettings,
        transform: (LlmProfile) -> LlmProfile
    ) {
        _uiState.update { it.copy(llmSettings = optimistic(it.llmSettings)) }
        val id = _uiState.value.activeProfileId ?: return
        viewModelScope.launch {
            try {
                paramUpdateMutex.withLock {
                    val fresh = llmProfileRepo.getProfile(id) ?: return@withLock
                    llmProfileRepo.updateProfileWithActiveState(transform(fresh), isActive = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("保存翻译参数失败", e)
            }
        }
    }

    fun updateContextWindow(value: Int) {
        val clamped = value.coerceAtLeast(1024)
        updateActiveProfile(
            optimistic = { it.copy(contextWindow = clamped) },
            transform = { it.copy(contextWindow = clamped) }
        )
    }

    fun updateChapterMaxChars(value: Int) {
        updateActiveProfile(
            optimistic = { it.copy(chapterMaxChars = value) },
            transform = { it.copy(chapterMaxChars = value) }
        )
    }

    fun updateMaxOutputTokens(value: Int) {
        updateActiveProfile(
            optimistic = { it.copy(maxOutputTokens = value) },
            transform = { it.copy(maxOutputTokens = value) }
        )
    }

    fun updateReasoningEffort(effort: ReasoningEffort) {
        updateActiveProfile(
            optimistic = { it.copy(reasoningEffort = effort) },
            transform = { it.copy(reasoningEffort = effort) }
        )
    }

    fun updateExplainReasoningEffort(effort: ReasoningEffort) {
        updateActiveProfile(
            optimistic = { it.copy(explainReasoningEffort = effort) },
            transform = { it.copy(explainReasoningEffort = effort) }
        )
    }

    fun updateReasoningEffortCustom(value: String) {
        updateActiveProfile(
            optimistic = { it.copy(reasoningEffortCustom = value) },
            transform = { it.copy(reasoningEffortCustom = value) }
        )
    }

    fun updateExplainReasoningEffortCustom(value: String) {
        updateActiveProfile(
            optimistic = { it.copy(explainReasoningEffortCustom = value) },
            transform = { it.copy(explainReasoningEffortCustom = value) }
        )
    }

    fun updateAutoTranslateNext(enabled: Boolean) {
        updateActiveProfile(
            optimistic = { it.copy(autoTranslateNext = enabled) },
            transform = { it.copy(autoTranslateNext = enabled) }
        )
    }

    fun updateTemperature(value: Float) {
        val clamped = value.coerceIn(0f, 2f)
        updateActiveProfile(
            optimistic = { it.copy(temperature = clamped) },
            transform = { it.copy(temperature = clamped) }
        )
    }

    fun updateTopP(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        updateActiveProfile(
            optimistic = { it.copy(topP = clamped) },
            transform = { it.copy(topP = clamped) }
        )
    }

    // ── 主题设置 ──

    fun updateThemeMode(mode: ThemeMode) {
        val next = _uiState.value.theme.copy(themeMode = mode)
        _uiState.update { it.copy(theme = next) }
        viewModelScope.launch { settingsRepo.theme.saveSettings(next) }
    }

    fun updateAccent(accent: AppAccent) {
        val next = _uiState.value.theme.copy(accent = accent)
        _uiState.update { it.copy(theme = next) }
        viewModelScope.launch { settingsRepo.theme.saveSettings(next) }
    }

    class Factory(
        private val settingsRepo: SettingsRepository,
        private val llmProfileRepo: LlmProfileRepository,
        private val translationService: TranslationService,
        private val appContext: Context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(settingsRepo, llmProfileRepo, translationService, appContext) as T
        }
    }
}
