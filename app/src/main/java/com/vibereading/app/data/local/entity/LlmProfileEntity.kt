package com.vibereading.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.vibereading.app.domain.model.LlmDefaults

/**
 * LLM 配置档案实体：支持多组服务商/API/模型配置，用户可切换活跃配置。
 * 推理强度以 [ReasoningEffort.value] 字符串持久化（`"none"` 表示关闭）；
 * 未知模型无法确定档位时，手动原值存于 `reasoningEffortCustom` / `explainReasoningEffortCustom`（空 = 默认）。
 */
@Entity(tableName = "llm_profiles")
data class LlmProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val providerId: String = LlmDefaults.PROVIDER_ID,
    val apiKey: String = "",
    val apiBase: String = LlmDefaults.API_BASE,
    val model: String = LlmDefaults.MODEL,
    val contextWindow: Int = LlmDefaults.CONTEXT_WINDOW,
    val chapterMaxChars: Int = LlmDefaults.CHAPTER_MAX_CHARS,
    val maxOutputTokens: Int = LlmDefaults.MAX_OUTPUT_TOKENS,
    val reasoningEffort: String = LlmDefaults.REASONING_EFFORT,
    val explainReasoningEffort: String = LlmDefaults.REASONING_EFFORT,
    @ColumnInfo(defaultValue = "''") val reasoningEffortCustom: String = "",
    @ColumnInfo(defaultValue = "''") val explainReasoningEffortCustom: String = "",
    val autoTranslateNext: Boolean = LlmDefaults.AUTO_TRANSLATE_NEXT,
    val temperature: Float = LlmDefaults.TEMPERATURE,
    val topP: Float = LlmDefaults.TOP_P,
    val isActive: Boolean = false
)
