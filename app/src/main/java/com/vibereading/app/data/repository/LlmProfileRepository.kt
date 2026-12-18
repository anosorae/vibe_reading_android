package com.vibereading.app.data.repository

import com.vibereading.app.data.local.dao.LlmProfileDao
import com.vibereading.app.data.local.entity.LlmProfileEntity
import com.vibereading.app.domain.model.LlmProfile
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.toLlmProfile
import com.vibereading.app.domain.model.toLlmSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class LlmProfileRepository(
    private val dao: LlmProfileDao
) {

    /** 全部配置档案列表 */
    val profiles: Flow<List<LlmProfile>> = dao.getAll().map { list ->
        list.map { it.toDomain() }
    }

    /** 当前活跃配置 */
    val activeProfile: Flow<LlmProfile?> = dao.getActive().map { it?.toDomain() }

    /** 当前活跃配置映射为翻译管线传输对象（替代原 SettingsRepository.llmSettings） */
    val activeLlmSettings: Flow<LlmSettings> = dao.getActive().map { entity ->
        entity?.toDomain()?.toLlmSettings() ?: LlmSettings()
    }

    /** 按 id 读取单个配置档案（含当前持久化字段） */
    suspend fun getProfile(id: Long): LlmProfile? = dao.getById(id)?.toDomain()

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

    /** 首次启动初始化：表为空时创建一份默认配置（空 Key 占位，在设置页填写后生效）。 */
    suspend fun ensureDefaultProfile() {
        if (dao.count() > 0) return
        dao.insert(LlmSettings().toLlmProfile(name = "默认配置").toEntity(isActive = true))
    }

}

// ── 实体 ↔ 领域模型映射 ──
// 放在文件顶层且为 internal：单测直接复用同一份映射，不再手抄 13 个字段
// （此前加字段时测试会静默漏测）。

internal fun LlmProfileEntity.toDomain(): LlmProfile = LlmProfile(
    id = id,
    name = name,
    apiKey = apiKey,
    apiBase = apiBase,
    model = model,
    chapterMaxChars = chapterMaxChars,
    maxOutputTokens = maxOutputTokens,
    enableThinking = enableThinking,
    enableExplainThinking = enableExplainThinking,
    autoTranslateNext = autoTranslateNext,
    temperature = temperature,
    topP = topP
)

internal fun LlmProfile.toEntity(isActive: Boolean): LlmProfileEntity = LlmProfileEntity(
    id = id,
    name = name,
    apiKey = apiKey,
    apiBase = apiBase,
    model = model,
    chapterMaxChars = chapterMaxChars,
    maxOutputTokens = maxOutputTokens,
    enableThinking = enableThinking,
    enableExplainThinking = enableExplainThinking,
    autoTranslateNext = autoTranslateNext,
    temperature = temperature.coerceIn(0f, 2f),
    topP = topP.coerceIn(0f, 1f),
    isActive = isActive
)
