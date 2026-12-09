package com.vibereading.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.vibereading.app.data.remote.TranslationService
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.data.repository.SettingsRepository
import com.vibereading.app.domain.model.AppAccent
import com.vibereading.app.domain.model.LlmDefaults
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.log.AppLog
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReadingSettings
import com.vibereading.app.domain.model.ThemeMode
import com.vibereading.app.domain.model.ThemeSettings
import com.vibereading.app.domain.model.toLlmSettings
import com.vibereading.app.web.WebCompanionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class SettingsUiState(
    val profiles: List<LlmProfile> = emptyList(),
    val activeProfileId: Long? = null,
    val editingProfile: LlmProfile? = null,     // null = 没有在编辑
    val isNewProfile: Boolean = false,           // true = 新建模式
    val llmSettings: LlmSettings = LlmSettings(), // 当前活跃配置映射
    val readingSettings: ReadingSettings = ReadingSettings(),
    val theme: ThemeSettings = ThemeSettings(),
    val bookshelfLayout: String = "list",
    val bookshelfSort: String = "recent",
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    val testResult: String? = null,
    val testSuccess: Boolean? = null,
    val showApiKey: Boolean = false,
    val saved: Boolean = false,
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
            settingsRepo.reading.settings.collect { rs ->
                _uiState.update { it.copy(readingSettings = rs) }
            }
        }
        viewModelScope.launch {
            settingsRepo.theme.settings.collect { t ->
                _uiState.update { it.copy(theme = t) }
            }
        }
        viewModelScope.launch {
            settingsRepo.bookshelf.layout.collect { l ->
                _uiState.update { it.copy(bookshelfLayout = l) }
            }
        }
        viewModelScope.launch {
            settingsRepo.bookshelf.sort.collect { s ->
                _uiState.update { it.copy(bookshelfSort = s) }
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
        _uiState.update { it.copy(editingProfile = newProfile, isNewProfile = true) }
        _editName.value = ""
        _editApiKey.value = ""
        _editApiBase.value = LlmDefaults.API_BASE
        _editModel.value = LlmDefaults.MODEL
    }

    /** 开始编辑某个配置 */
    fun editProfile(id: Long) {
        val profile = _uiState.value.profiles.find { it.id == id } ?: return
        editDirty = true
        _uiState.update { it.copy(editingProfile = profile, isNewProfile = false) }
        _editName.value = profile.name
        _editApiKey.value = profile.apiKey
        _editApiBase.value = profile.apiBase
        _editModel.value = profile.model
    }

    /** 取消编辑 */
    fun cancelEdit() {
        editDirty = false
        _uiState.update { it.copy(editingProfile = null, isNewProfile = false, testResult = null, testSuccess = null) }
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

    /** 保存配置（新建或更新） */
    fun saveProfile() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            try {
                val profile = currentEditedProfile()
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
                        saved = true,
                        editingProfile = null,
                        isNewProfile = false,
                        testResult = null,
                        testSuccess = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("保存 LLM 配置失败", e)
                _uiState.update {
                    it.copy(isSaving = false, saved = false, testResult = e.message ?: "保存配置失败", testSuccess = false)
                }
            }
        }
    }

    /** 测试连接 */
    fun testConnection() {
        viewModelScope.launch {
            _uiState.update { it.copy(isTesting = true, testResult = null, testSuccess = null) }
            try {
                val profile = currentEditedProfile()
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
                _uiState.update {
                    it.copy(
                        isTesting = false,
                        testResult = result.getOrNull() ?: result.exceptionOrNull()?.message,
                        testSuccess = result.isSuccess
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("测试 LLM 连接失败", e)
                _uiState.update {
                    it.copy(isTesting = false, testResult = e.message ?: "测试连接失败", testSuccess = false)
                }
            }
        }
    }

    // ── 编辑字段更新 ──

    fun updateEditApiKey(key: String) { editDirty = true; _editApiKey.value = key }
    fun updateEditApiBase(base: String) { editDirty = true; _editApiBase.value = base }
    fun updateEditModel(model: String) { editDirty = true; _editModel.value = model }
    fun updateEditName(name: String) { editDirty = true; _editName.value = name }

    // ── 翻译参数（解绑自 LLM 配置，即时持久化到活跃 profile） ──

    fun updateChapterMaxChars(value: Int) {
        _uiState.update { it.copy(llmSettings = it.llmSettings.copy(chapterMaxChars = value)) }
        viewModelScope.launch {
            val id = _uiState.value.activeProfileId ?: return@launch
            val profile = _uiState.value.profiles.find { it.id == id } ?: return@launch
            llmProfileRepo.updateProfileWithActiveState(profile.copy(chapterMaxChars = value), isActive = true)
        }
    }
    fun updateMaxOutputTokens(value: Int) {
        _uiState.update { it.copy(llmSettings = it.llmSettings.copy(maxOutputTokens = value)) }
        viewModelScope.launch {
            val id = _uiState.value.activeProfileId ?: return@launch
            val profile = _uiState.value.profiles.find { it.id == id } ?: return@launch
            llmProfileRepo.updateProfileWithActiveState(profile.copy(maxOutputTokens = value), isActive = true)
        }
    }
    fun updateThinking(enabled: Boolean) {
        _uiState.update { it.copy(llmSettings = it.llmSettings.copy(enableThinking = enabled)) }
        viewModelScope.launch {
            val id = _uiState.value.activeProfileId ?: return@launch
            val profile = _uiState.value.profiles.find { it.id == id } ?: return@launch
            llmProfileRepo.updateProfileWithActiveState(profile.copy(enableThinking = enabled), isActive = true)
        }
    }
    fun updateExplainThinking(enabled: Boolean) {
        _uiState.update { it.copy(llmSettings = it.llmSettings.copy(enableExplainThinking = enabled)) }
        viewModelScope.launch {
            val id = _uiState.value.activeProfileId ?: return@launch
            val profile = _uiState.value.profiles.find { it.id == id } ?: return@launch
            llmProfileRepo.updateProfileWithActiveState(profile.copy(enableExplainThinking = enabled), isActive = true)
        }
    }
    fun updateTemperature(value: Float) {
        val clamped = value.coerceIn(0f, 2f)
        _uiState.update { it.copy(llmSettings = it.llmSettings.copy(temperature = clamped)) }
        viewModelScope.launch {
            val id = _uiState.value.activeProfileId ?: return@launch
            val profile = _uiState.value.profiles.find { it.id == id } ?: return@launch
            llmProfileRepo.updateProfileWithActiveState(profile.copy(temperature = clamped), isActive = true)
        }
    }
    fun updateTopP(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        _uiState.update { it.copy(llmSettings = it.llmSettings.copy(topP = clamped)) }
        viewModelScope.launch {
            val id = _uiState.value.activeProfileId ?: return@launch
            val profile = _uiState.value.profiles.find { it.id == id } ?: return@launch
            llmProfileRepo.updateProfileWithActiveState(profile.copy(topP = clamped), isActive = true)
        }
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

    // ── 阅读设置 ──

    fun saveReadingSettings() {
        viewModelScope.launch {
            settingsRepo.reading.saveSettings(_uiState.value.readingSettings)
            _uiState.update { it.copy(saved = true) }
        }
    }

    fun resetReadingSettings() {
        _uiState.update { it.copy(readingSettings = ReadingSettings()) }
        saveReadingSettings()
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
