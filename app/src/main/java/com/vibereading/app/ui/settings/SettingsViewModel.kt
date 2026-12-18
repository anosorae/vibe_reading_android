package com.vibereading.app.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.vibereading.app.data.remote.TranslationService
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.AppAccent
import com.vibereading.app.domain.model.LlmDefaults
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ThemeMode
import com.vibereading.app.domain.model.ThemeSettings
import com.vibereading.app.domain.model.toLlmSettings
import com.vibereading.app.log.AppLog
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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class SettingsUiState(
    val profiles: List<LlmProfile> = emptyList(),
    val activeProfileId: Long? = null,
    val editingProfile: LlmProfile? = null,     // null = 没有在编辑
    val isNewProfile: Boolean = false,           // true = 新建模式
    val llmSettings: LlmSettings = LlmSettings(), // 当前活跃配置映射
    val theme: ThemeSettings = ThemeSettings(),
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    val testResult: String? = null,
    val testSuccess: Boolean? = null,
    /** 保存/校验失败信息；与连接测试结果（testResult/testSuccess）分开呈现。 */
    val saveError: String? = null,
    val showApiKey: Boolean = false,
    val webCompanionRunning: Boolean = false,
    val webCompanionUrl: String? = null
)

class SettingsViewModel(
    private val settingsRepo: SettingsRepository,
    private val llmProfileRepo: LlmProfileRepository,
    private val translationService: TranslationService,
    private val appContext: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    // 编辑字段（apiKey/apiBase/model 需要独立缓冲区，避免 DataStore Flow 覆盖输入）
    private val _editApiKey = MutableStateFlow("")
    private val _editApiBase = MutableStateFlow("")
    private val _editModel = MutableStateFlow("")
    private val _editName = MutableStateFlow("")
    private var editDirty = false

    // 翻译参数落库串行化：同一时间只有一个基于最新档案的整行更新在飞行中，避免旧快照覆盖新值
    private val paramUpdateMutex = Mutex()
    private val operationLock = Any()

    val editApiKey: StateFlow<String> = _editApiKey.asStateFlow()
    val editApiBase: StateFlow<String> = _editApiBase.asStateFlow()
    val editModel: StateFlow<String> = _editModel.asStateFlow()
    val editName: StateFlow<String> = _editName.asStateFlow()

    init {
        viewModelScope.launch {
            llmProfileRepo.profiles.collect { list ->
                _uiState.update { it.copy(profiles = list) }
            }
        }
        viewModelScope.launch {
            llmProfileRepo.activeLlmSettings.collect { ls ->
                _uiState.update { it.copy(llmSettings = ls) }
                if (!editDirty) {
                    _editApiKey.value = ls.apiKey
                    _editApiBase.value = ls.apiBase
                    _editModel.value = ls.model
                }
            }
        }
        viewModelScope.launch {
            // 跟踪活跃 profile id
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

    // ── Profile 管理 ──

    /** 切换活跃配置 */
    fun selectProfile(id: Long) {
        viewModelScope.launch {
            llmProfileRepo.setActive(id)
        }
    }

    /** 开始新建配置 */
    fun addProfile() {
        editDirty = true
        val newProfile = LlmProfile(name = "")
        _uiState.update {
            it.copy(
                editingProfile = newProfile,
                isNewProfile = true,
                showApiKey = false,
                testResult = null,
                testSuccess = null,
                saveError = null
            )
        }
        _editName.value = ""
        _editApiKey.value = ""
        _editApiBase.value = LlmDefaults.API_BASE
        _editModel.value = LlmDefaults.MODEL
    }

    /** 开始编辑某个配置 */
    fun editProfile(id: Long) {
        val profile = _uiState.value.profiles.find { it.id == id } ?: return
        editDirty = true
        _uiState.update {
            it.copy(
                editingProfile = profile,
                isNewProfile = false,
                showApiKey = false,
                testResult = null,
                testSuccess = null,
                saveError = null
            )
        }
        _editName.value = profile.name
        _editApiKey.value = profile.apiKey
        _editApiBase.value = profile.apiBase
        _editModel.value = profile.model
    }

    /** 取消编辑 */
    fun cancelEdit() {
        editDirty = false
        _uiState.update {
            it.copy(
                editingProfile = null,
                isNewProfile = false,
                showApiKey = false,
                testResult = null,
                testSuccess = null,
                saveError = null
            )
        }
        // 恢复编辑字段为当前活跃配置
        val ls = _uiState.value.llmSettings
        _editApiKey.value = ls.apiKey
        _editApiBase.value = ls.apiBase
        _editModel.value = ls.model
    }

    /** 删除配置（至少保留一个） */
    fun deleteProfile(id: Long) {
        if (_uiState.value.profiles.size <= 1) return
        viewModelScope.launch {
            llmProfileRepo.deleteProfile(id)
        }
    }

    /** 保存/测试互斥的入口守卫；同一时刻只允许一个落库/测试操作在飞行中。 */
    private fun tryBeginOperation(saving: Boolean): Boolean {
        synchronized(operationLock) {
            val current = _uiState.value
            if (current.isSaving || current.isTesting) return false
            _uiState.value = if (saving) {
                current.copy(isSaving = true, saveError = null, showApiKey = false)
            } else {
                current.copy(
                    isTesting = true,
                    testResult = null,
                    testSuccess = null,
                    saveError = null,
                    showApiKey = false
                )
            }
            return true
        }
    }

    /** 校验 API Base 为合法 http(s) URL；合法返回 null，非法返回错误文案。 */
    private fun validateProfile(profile: LlmProfile): String? {
        val url = profile.apiBase.toHttpUrlOrNull()
        return if (url == null || (url.scheme != "http" && url.scheme != "https")) {
            "API Base 需为 http(s) 地址"
        } else {
            null
        }
    }

    /** 保存配置（新建或更新） */
    fun saveProfile() {
        if (!tryBeginOperation(saving = true)) return
        viewModelScope.launch {
            try {
                val profile = currentEditedProfile()
                validateProfile(profile)?.let { error ->
                    _uiState.update { it.copy(isSaving = false, saveError = error) }
                    return@launch
                }
                if (_uiState.value.isNewProfile) {
                    val id = llmProfileRepo.addProfile(profile)
                    // 新建的第一个配置自动设为活跃
                    if (_uiState.value.profiles.isEmpty()) {
                        llmProfileRepo.setActive(id)
                    }
                } else {
                    val isActive = profile.id == _uiState.value.activeProfileId
                    llmProfileRepo.updateProfileWithActiveState(profile, isActive)
                    // 如果编辑的是活跃配置，更新 llmSettings 映射
                    if (isActive) {
                        _uiState.update { it.copy(llmSettings = profile.toLlmSettings()) }
                    }
                }
                editDirty = false
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        editingProfile = null,
                        isNewProfile = false,
                        testResult = null,
                        testSuccess = null,
                        saveError = null,
                        showApiKey = false
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isSaving = false) }
                throw e
            } catch (e: Exception) {
                AppLog.put("保存 LLM 配置失败", e)
                _uiState.update {
                    it.copy(
                        isSaving = false,
                        saveError = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "保存配置失败"
                    )
                }
            }
        }
    }

    /** 测试连接 */
    fun testConnection() {
        if (!tryBeginOperation(saving = false)) return
        viewModelScope.launch {
            try {
                val profile = currentEditedProfile()
                validateProfile(profile)?.let { error ->
                    _uiState.update { it.copy(isTesting = false, saveError = error) }
                    return@launch
                }
                val settings = profile.toLlmSettings()
                // 先保存再测试
                if (_uiState.value.isNewProfile) {
                    val id = llmProfileRepo.addProfile(profile)
                    if (_uiState.value.profiles.isEmpty()) llmProfileRepo.setActive(id)
                    _uiState.update { it.copy(isNewProfile = false, editingProfile = profile.copy(id = id)) }
                } else {
                    val isActive = profile.id == _uiState.value.activeProfileId
                    llmProfileRepo.updateProfileWithActiveState(profile, isActive)
                    if (isActive) _uiState.update { it.copy(llmSettings = settings) }
                }
                editDirty = false
                val result = translationService.testConnection(settings)
                result.exceptionOrNull()?.let { AppLog.put("连接测试失败", it) }
                val message = if (result.isSuccess) {
                    result.getOrNull()?.takeIf { it.isNotBlank() } ?: "连接成功"
                } else {
                    result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: "连接测试失败"
                }
                _uiState.update {
                    it.copy(
                        isTesting = false,
                        testResult = message,
                        testSuccess = result.isSuccess
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isTesting = false) }
                throw e
            } catch (e: Exception) {
                AppLog.put("连接测试失败", e)
                _uiState.update {
                    it.copy(
                        isTesting = false,
                        testResult = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "连接测试失败",
                        testSuccess = false
                    )
                }
            }
        }
    }

    // ── 编辑字段更新 ──

    private fun clearLlmResults() {
        _uiState.update { it.copy(testResult = null, testSuccess = null, saveError = null) }
    }

    fun updateEditApiKey(key: String) {
        editDirty = true
        _editApiKey.value = key
        clearLlmResults()
    }

    fun updateEditApiBase(base: String) {
        editDirty = true
        _editApiBase.value = base
        clearLlmResults()
    }

    fun updateEditModel(model: String) {
        editDirty = true
        _editModel.value = model
        clearLlmResults()
    }

    fun updateEditName(name: String) {
        editDirty = true
        _editName.value = name
        clearLlmResults()
    }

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

    fun updateThinking(enabled: Boolean) {
        updateActiveProfile(
            optimistic = { it.copy(enableThinking = enabled) },
            transform = { it.copy(enableThinking = enabled) }
        )
    }

    fun updateExplainThinking(enabled: Boolean) {
        updateActiveProfile(
            optimistic = { it.copy(enableExplainThinking = enabled) },
            transform = { it.copy(enableExplainThinking = enabled) }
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

    fun toggleShowApiKey() {
        _uiState.update { it.copy(showApiKey = !it.showApiKey) }
    }

    /** 合并编辑字段为完整的 LlmProfile */
    private fun currentEditedProfile(): LlmProfile {
        val ep = _uiState.value.editingProfile ?: LlmProfile()
        return ep.copy(
            name = _editName.value.trim().ifEmpty { "未命名" },
            apiKey = _editApiKey.value.trim(),
            apiBase = _editApiBase.value.trim().trimEnd('/').ifEmpty { LlmDefaults.API_BASE },
            model = _editModel.value.trim().ifEmpty { LlmDefaults.MODEL }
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
