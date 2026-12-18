package com.vibereading.app.ui.reader

import com.vibereading.app.data.remote.TranslationService
import com.vibereading.app.data.repository.LlmProfileRepository
import com.vibereading.app.domain.model.LlmDefaults
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.toLlmProfile
import com.vibereading.app.domain.model.toLlmSettings
import com.vibereading.app.log.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** LLM 配置编辑会话状态：editingProfileId 非空 = 翻译设置面板处于编辑某个配置的二级页面。 */
data class LlmEditState(
    val editingProfileId: Long? = null,
    val editApiKey: String = "",
    val editApiBase: String = "",
    val editModel: String = "",
    val testResult: String? = null,
    val testSuccess: Boolean? = null,
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    /** 保存/校验失败信息；与连接测试结果（testResult/testSuccess）分开呈现。 */
    val saveError: String? = null
)

/** 编辑控制器的宿主钩子：读取宿主（ReaderViewModel）UiState 的 LLM 上下文并接收运行时配置更新。 */
interface LlmEditHost {
    val currentProfiles: List<LlmProfile>
    val currentActiveProfileId: Long?
    val currentLlmSettings: LlmSettings
    fun onActiveLlmSettingsUpdated(newSettings: LlmSettings)
}

/**
 * LLM 配置编辑与连通测试控制器：从 ReaderViewModel 抽出的内聚职责单元。
 *
 * 持有「正在编辑的档案 + apiKey/base/model 草稿 + 连接测试结果 + 保存状态」的独立状态流；
 * 未编辑时草稿跟随活跃配置回填（[onActiveSettingsChanged]），编辑期间（dirty 或有编辑会话）不被回流覆盖。
 * 保存/测试经 [LlmProfileRepository] 落库；翻译参数调档与翻译重评估仍归 ReaderViewModel。
 */
class LlmEditController(
    private val scope: CoroutineScope,
    private val llmProfileRepo: LlmProfileRepository,
    private val translationService: TranslationService,
    private val host: LlmEditHost
) {

    private val _state = MutableStateFlow(LlmEditState())
    val state: StateFlow<LlmEditState> = _state.asStateFlow()

    private var dirty = false
    private val operationLock = Any()

    /** 活跃配置流回填草稿；编辑期间不覆盖。 */
    fun onActiveSettingsChanged(ls: LlmSettings) {
        if (dirty || _state.value.editingProfileId != null) return
        _state.update { it.copy(editApiKey = ls.apiKey, editApiBase = ls.apiBase, editModel = ls.model) }
    }

    /** 切换活跃配置（即时生效，下次翻译用新配置）。 */
    fun switchProfile(id: Long) {
        scope.launch { llmProfileRepo.setActive(id) }
    }

    /** 进入编辑某个配置的 API 设置。 */
    fun editProfile(id: Long) {
        val profile = host.currentProfiles.find { it.id == id } ?: return
        dirty = true
        _state.update {
            it.copy(
                editingProfileId = id,
                testResult = null,
                testSuccess = null,
                saveError = null,
                editApiKey = profile.apiKey,
                editApiBase = profile.apiBase,
                editModel = profile.model
            )
        }
    }

    /** 退出编辑回到配置列表：草稿丢弃并回填活跃配置。 */
    fun cancelEdit() {
        dirty = false
        fillFrom(host.currentLlmSettings)
    }

    /** 打开面板时从最新持久化值填充；已有草稿则保持不变。 */
    fun initEditFields() {
        if (dirty || _state.value.editingProfileId != null) return
        fillFrom(host.currentLlmSettings)
    }

    fun updateApiKey(key: String) {
        dirty = true
        _state.update { it.copy(editApiKey = key, testResult = null, testSuccess = null, saveError = null) }
    }

    fun updateApiBase(base: String) {
        dirty = true
        _state.update { it.copy(editApiBase = base, testResult = null, testSuccess = null, saveError = null) }
    }

    fun updateModel(model: String) {
        dirty = true
        _state.update { it.copy(editModel = model, testResult = null, testSuccess = null, saveError = null) }
    }

    /** 关闭面板：清理编辑会话（草稿丢弃，回填由下次活跃配置流或打开面板触发）。 */
    fun onSheetDismissed() {
        dirty = false
        _state.update {
            it.copy(
                editingProfileId = null,
                testResult = null,
                testSuccess = null,
                saveError = null
            )
        }
    }

    private fun fillFrom(ls: LlmSettings) {
        _state.update {
            it.copy(
                editingProfileId = null,
                testResult = null,
                testSuccess = null,
                saveError = null,
                editApiKey = ls.apiKey,
                editApiBase = ls.apiBase,
                editModel = ls.model
            )
        }
    }

    /**
     * 以 [base] 为基底构造当前表单值：编辑某个档案时基底是该档案（保留它自己的翻译参数），
     * 无编辑会话时基底是当前活跃运行时配置；只覆盖表单里的 API Key / API Base / Model。
     * 空 Model 回退默认值；空 API Key 是合法产品状态（默认配置占位），不做校验。
     */
    private fun editedSettings(base: LlmSettings): LlmSettings = base.copy(
        apiKey = _state.value.editApiKey.trim(),
        apiBase = _state.value.editApiBase.trim(),
        model = _state.value.editModel.trim().ifEmpty { LlmDefaults.MODEL }
    )

    /** 校验 API Base 为合法 http(s) URL；合法返回 null，非法返回错误文案。 */
    private fun apiBaseError(apiBase: String): String? {
        val url = apiBase.toHttpUrlOrNull()
        return if (url == null || (url.scheme != "http" && url.scheme != "https")) {
            "API Base 需为 http(s) 地址"
        } else {
            null
        }
    }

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

    /** 保存成功：若仍是同一次编辑会话，清理编辑态并回填 [settings]（活跃配置或刚保存的档案）。 */
    private fun finishSaveSuccess(editId: Long?, settings: LlmSettings) {
        val current = _state.value
        if (current.editingProfileId == editId) {
            dirty = false
            _state.update { s ->
                if (s.editingProfileId == editId) {
                    s.copy(
                        editingProfileId = null,
                        editApiKey = settings.apiKey,
                        editApiBase = settings.apiBase,
                        editModel = settings.model,
                        isSaving = false,
                        testResult = null,
                        testSuccess = null,
                        saveError = null
                    )
                } else {
                    s.copy(isSaving = false)
                }
            }
        } else {
            // 保存期间用户已取消/切换到别的编辑会话：只复位忙碌态，不覆盖新草稿
            _state.update { it.copy(isSaving = false) }
        }
    }

    /** 保存当前编辑的配置；无编辑会话时仅更新运行时配置。 */
    fun save() {
        if (!tryBeginOperation(saving = true)) return
        scope.launch {
            try {
                val editId = _state.value.editingProfileId
                if (editId == null) {
                    val newSettings = editedSettings(host.currentLlmSettings)
                    apiBaseError(newSettings.apiBase)?.let { error ->
                        failSave(error)
                        return@launch
                    }
                    host.onActiveLlmSettingsUpdated(newSettings)
                    finishSaveSuccess(editId = null, settings = newSettings)
                    return@launch
                }
                val profile = host.currentProfiles.find { it.id == editId }
                if (profile == null) {
                    failSave("该配置已不存在，请返回配置列表")
                    return@launch
                }
                val newSettings = editedSettings(profile.toLlmSettings())
                apiBaseError(newSettings.apiBase)?.let { error ->
                    failSave(error)
                    return@launch
                }
                val isActive = editId == host.currentActiveProfileId
                llmProfileRepo.updateProfileWithActiveState(
                    newSettings.toLlmProfile(name = profile.name, id = editId),
                    isActive = isActive
                )
                if (isActive) {
                    // 只有编辑活跃档案才更新运行时；非活跃档案保存只落库
                    host.onActiveLlmSettingsUpdated(newSettings)
                    finishSaveSuccess(editId = editId, settings = newSettings)
                } else {
                    finishSaveSuccess(editId = editId, settings = host.currentLlmSettings)
                }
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

    /** 连接测试；编辑会话中先保存再测试。 */
    fun testConnection() {
        if (!tryBeginOperation(saving = false)) return
        scope.launch {
            try {
                val editId = _state.value.editingProfileId
                if (editId == null) {
                    val newSettings = editedSettings(host.currentLlmSettings)
                    apiBaseError(newSettings.apiBase)?.let { error ->
                        failTestValidation(error)
                        return@launch
                    }
                    runConnectionTest(newSettings)
                    return@launch
                }
                val profile = host.currentProfiles.find { it.id == editId }
                if (profile == null) {
                    failTestValidation("该配置已不存在，请返回配置列表")
                    return@launch
                }
                val newSettings = editedSettings(profile.toLlmSettings())
                apiBaseError(newSettings.apiBase)?.let { error ->
                    failTestValidation(error)
                    return@launch
                }
                val isActive = editId == host.currentActiveProfileId
                llmProfileRepo.updateProfileWithActiveState(
                    newSettings.toLlmProfile(name = profile.name, id = editId),
                    isActive = isActive
                )
                if (isActive) host.onActiveLlmSettingsUpdated(newSettings)
                runConnectionTest(newSettings)
            } catch (e: CancellationException) {
                _state.update { it.copy(isTesting = false) }
                throw e
            } catch (e: Exception) {
                AppLog.put("连接测试失败", e)
                _state.update {
                    it.copy(
                        isTesting = false,
                        testResult = e.message?.takeIf { msg -> msg.isNotBlank() } ?: "连接测试失败",
                        testSuccess = false
                    )
                }
            }
        }
    }

    private suspend fun runConnectionTest(settings: LlmSettings) {
        val result = translationService.testConnection(settings)
        result.exceptionOrNull()?.let { AppLog.put("连接测试失败", it) }
        val message = if (result.isSuccess) {
            result.getOrNull()?.takeIf { it.isNotBlank() } ?: "连接成功"
        } else {
            result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: "连接测试失败"
        }
        _state.update {
            it.copy(
                isTesting = false,
                testResult = message,
                testSuccess = result.isSuccess
            )
        }
    }
}
