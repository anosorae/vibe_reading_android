package com.vibereading.app.data.repository

import com.vibereading.app.data.local.dao.LlmCredentialDao
import com.vibereading.app.data.local.dao.LlmProfileDao
import com.vibereading.app.data.local.entity.LlmCredentialEntity
import com.vibereading.app.data.local.entity.LlmProfileEntity
import com.vibereading.app.domain.model.LlmDefaults
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmProfileDraft
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.domain.model.toLlmSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class LlmProfileRepository(
    private val dao: LlmProfileDao,
    private val credentialDao: LlmCredentialDao
) {

    /** 全部配置档案列表 */
    val profiles: Flow<List<LlmProfile>> = dao.getAll().map { list ->
        list.map { it.toDomain() }
    }

    /** 当前活跃配置 */
    val activeProfile: Flow<LlmProfile?> = dao.getActive().map { it?.toDomain() }

    /**
     * 当前活跃配置映射为翻译管线传输对象（替代原 SettingsRepository.llmSettings）。
     * 活跃档案自身 Key 为空时回退到按 `providerId + apiBase` 记住的凭据，
     * 避免「同服务商 Key 已填过但活跃档案 key 为空」时仍被预检拦截。
     */
    val activeLlmSettings: Flow<LlmSettings> = combine(
        dao.getActive(),
        credentialDao.observeAll()
    ) { entity, credentials ->
        if (entity == null) return@combine LlmSettings()
        val settings = entity.toDomain().toLlmSettings()
        if (settings.apiKey.isNotBlank()) return@combine settings
        val base = normalizedCredentialBase(settings.apiBase)
        val remembered = credentials.firstOrNull {
            normalizedProviderId(it.providerId) == normalizedProviderId(settings.providerId) &&
                it.apiBase == base
        }?.apiKey.orEmpty()
        if (remembered.isBlank()) settings else settings.copy(apiKey = remembered)
    }

    /** 按 id 读取单个配置档案（含当前持久化字段） */
    suspend fun getProfile(id: Long): LlmProfile? = dao.getById(id)?.toDomain()

    /** 该档案当前是否活跃（以库中状态为准，避免异步 Flow 未刷新时的误判）。 */
    suspend fun isActive(id: Long): Boolean = dao.getById(id)?.isActive == true

    /** 当前档案总数（用于判断新建的是否为第一个配置）。 */
    suspend fun profileCount(): Int = dao.count()

    suspend fun addProfile(profile: LlmProfile): Long {
        return dao.insert(profile.toEntity(isActive = false))
    }

    suspend fun updateProfile(profile: LlmProfile) {
        // 保持 isActive 状态不变：以库中现有记录为准（激活/取消激活走 setActive）
        val isActive = dao.getById(profile.id)?.isActive ?: false
        dao.update(profile.toEntity(isActive = isActive))
    }

    /** 更新配置档案，保留其当前 isActive 状态 */
    suspend fun updateProfileWithActiveState(profile: LlmProfile, isActive: Boolean) {
        dao.update(profile.toEntity(isActive = isActive))
    }

    /** 删除配置；若删除的是活跃配置，自动切换剩余第一个（按 id 升序）为活跃。 */
    suspend fun deleteProfile(id: Long) {
        dao.deleteProfileAndEnsureActive(id)
    }

    /** 切换活跃配置（事务） */
    suspend fun setActive(id: Long) {
        dao.setActive(id)
    }

    /** 首次启动初始化：表为空时创建一份默认配置（若该服务商已记住 Key 则直接带上）。 */
    suspend fun ensureDefaultProfile() {
        if (dao.count() > 0) return
        val baseDraft = LlmProfileDraft.forNewProfile()
        val rememberedKey = savedApiKey(baseDraft.providerId, baseDraft.apiBase)
        val draft = baseDraft.copy(name = "默认配置", apiKey = rememberedKey)
        dao.insert(draft.toProfile().toEntity(isActive = true))
    }

    /**
     * 读取已记住的 API Key（按 `providerId + 归一化 apiBase`，不跨主机复用）。
     * 未记住返回空串。
     */
    suspend fun savedApiKey(providerId: String, apiBase: String): String {
        val provider = normalizedProviderId(providerId)
        val base = normalizedCredentialBase(apiBase)
        if (provider.isEmpty() || base.isEmpty()) return ""
        return credentialDao.getApiKey(provider, base).orEmpty()
    }

    /**
     * 记住某服务商 + API Base 的 API Key：非空则覆盖保存，清空则删除旧记录。
     * 同一服务商切换模型/新建配置时自动复用，避免重复填写。
     */
    suspend fun rememberApiKey(providerId: String, apiBase: String, apiKey: String) {
        val provider = normalizedProviderId(providerId)
        val base = normalizedCredentialBase(apiBase)
        if (provider.isEmpty() || base.isEmpty()) return
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            credentialDao.delete(provider, base)
        } else {
            credentialDao.upsert(LlmCredentialEntity(provider, base, trimmed))
        }
    }

}

/** 凭据记录与查询共用的 API Base 归一化口径：去首尾空白与末尾 `/`。 */
internal fun normalizedCredentialBase(apiBase: String): String =
    apiBase.trim().trimEnd('/')

/** providerId 归一化：去空白并对已知预设取规范 id（未知自定义保留原值）。 */
internal fun normalizedProviderId(providerId: String): String {
    val trimmed = providerId.trim()
    if (trimmed.isEmpty()) return ""
    return LlmProviderCatalog.providerOrNull(trimmed)?.id ?: trimmed
}

// ── 实体 ↔ 领域模型映射 ──
// 放在文件顶层且为 internal：单测直接复用同一份映射，不再手抄 13 个字段
// （此前加字段时测试会静默漏测）。

internal fun LlmProfileEntity.toDomain(): LlmProfile = LlmProfile(
    id = id,
    name = name,
    providerId = providerId.ifBlank { LlmDefaults.PROVIDER_ID },
    apiKey = apiKey,
    apiBase = apiBase,
    model = model,
    contextWindow = contextWindow,
    chapterMaxChars = chapterMaxChars,
    maxOutputTokens = maxOutputTokens,
    reasoningEffort = ReasoningEffort.fromValue(reasoningEffort),
    explainReasoningEffort = ReasoningEffort.fromValue(explainReasoningEffort),
    autoTranslateNext = autoTranslateNext,
    temperature = temperature,
    topP = topP
)

internal fun LlmProfile.toEntity(isActive: Boolean): LlmProfileEntity = LlmProfileEntity(
    id = id,
    name = name,
    providerId = providerId.ifBlank { LlmDefaults.PROVIDER_ID },
    apiKey = apiKey,
    apiBase = apiBase,
    model = model,
    contextWindow = contextWindow.coerceAtLeast(1024),
    chapterMaxChars = chapterMaxChars,
    maxOutputTokens = maxOutputTokens,
    reasoningEffort = reasoningEffort.value,
    explainReasoningEffort = explainReasoningEffort.value,
    autoTranslateNext = autoTranslateNext,
    temperature = temperature.coerceIn(0f, 2f),
    topP = topP.coerceIn(0f, 1f),
    isActive = isActive
)
