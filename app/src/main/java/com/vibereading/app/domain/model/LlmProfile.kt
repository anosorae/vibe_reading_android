package com.vibereading.app.domain.model

/**
 * LLM 配置档案：用户可保存多组配置（不同服务商/API/模型/参数），切换活跃配置即时生效。
 * 持久化于 Room llm_profiles 表；[toLlmSettings] 转换为翻译管线使用的传输对象。
 */
data class LlmProfile(
    val id: Long = 0,
    val name: String = "",
    val providerId: String = LlmDefaults.PROVIDER_ID,
    val apiKey: String = "",
    val apiBase: String = LlmDefaults.API_BASE,
    val model: String = LlmDefaults.MODEL,
    val contextWindow: Int = LlmDefaults.CONTEXT_WINDOW,
    val chapterMaxChars: Int = LlmDefaults.CHAPTER_MAX_CHARS,
    val maxOutputTokens: Int = LlmDefaults.MAX_OUTPUT_TOKENS,
    val reasoningEffort: ReasoningEffort = LlmDefaults.DEFAULT_REASONING_EFFORT,
    val explainReasoningEffort: ReasoningEffort = LlmDefaults.DEFAULT_REASONING_EFFORT,
    /** 未知模型手动填写的推理强度原值（空 = 默认；已知模型此字段为空）。 */
    val reasoningEffortCustom: String = "",
    val explainReasoningEffortCustom: String = "",
    val autoTranslateNext: Boolean = LlmDefaults.AUTO_TRANSLATE_NEXT, // 英文阅读时预译下一章
    val temperature: Float = LlmDefaults.TEMPERATURE,
    val topP: Float = LlmDefaults.TOP_P
)

/** 配置档案 → 翻译管线传输对象 */
fun LlmProfile.toLlmSettings(): LlmSettings = LlmSettings(
    apiKey = apiKey,
    providerId = providerId.ifBlank { LlmDefaults.PROVIDER_ID },
    apiBase = apiBase,
    model = model,
    contextWindow = contextWindow.coerceAtLeast(1024),
    chapterMaxChars = chapterMaxChars,
    maxOutputTokens = maxOutputTokens,
    reasoningEffort = reasoningEffort,
    explainReasoningEffort = explainReasoningEffort,
    reasoningEffortCustom = reasoningEffortCustom,
    explainReasoningEffortCustom = explainReasoningEffortCustom,
    autoTranslateNext = autoTranslateNext,
    temperature = temperature.coerceIn(0f, 2f),
    topP = topP.coerceIn(0f, 1f)
)

/** 翻译管线传输对象 → 配置档案（创建默认档案/编辑保存时用） */
fun LlmSettings.toLlmProfile(name: String, id: Long = 0): LlmProfile = LlmProfile(
    id = id,
    name = name,
    providerId = providerId.ifBlank { LlmDefaults.PROVIDER_ID },
    apiKey = apiKey,
    apiBase = apiBase,
    model = model,
    contextWindow = contextWindow,
    chapterMaxChars = chapterMaxChars,
    maxOutputTokens = maxOutputTokens,
    reasoningEffort = reasoningEffort,
    explainReasoningEffort = explainReasoningEffort,
    reasoningEffortCustom = reasoningEffortCustom,
    explainReasoningEffortCustom = explainReasoningEffortCustom,
    autoTranslateNext = autoTranslateNext,
    temperature = temperature,
    topP = topP
)
