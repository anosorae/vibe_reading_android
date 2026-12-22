package com.vibereading.app.domain.model

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * LLM 配置表单草稿（设置页与阅读器共用）：编辑态整份草稿保存，
 * 服务商 / 模型切换时自动补齐端点、上下文窗口、最大输出与推理档位。
 */
data class LlmProfileDraft(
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
    /** 未知模型手动填写的推理强度原值（空 = 默认；已知模型由枚举档位决定）。 */
    val reasoningEffortCustom: String = "",
    val explainReasoningEffortCustom: String = "",
    val autoTranslateNext: Boolean = LlmDefaults.AUTO_TRANSLATE_NEXT,
    val temperature: Float = LlmDefaults.TEMPERATURE,
    val topP: Float = LlmDefaults.TOP_P
) {

    fun toProfile(id: Long = 0, fallbackName: String = "未命名"): LlmProfile {
        val provider = LlmProviderCatalog.provider(providerId)
        val modelId = model.trim()
        val info = LlmProviderCatalog.findModel(provider.id, modelId)
        val normalizedMaxOutput = maxOutputTokens.coerceAtLeast(256).let { value ->
            val limit = info?.maxOutputTokens
            if (limit != null) minOf(value, limit) else value
        }
        val profileName = if (LlmProviderCatalog.isCustomProvider(provider.id)) {
            name.trim().ifEmpty { fallbackName }
        } else {
            provider.name
        }
        return LlmProfile(
            id = id,
            name = profileName,
            providerId = provider.id,
            apiKey = apiKey.trim(),
            apiBase = apiBase.trim().trimEnd('/').ifEmpty { provider.defaultApiBase },
            model = modelId,
            contextWindow = contextWindow.coerceAtLeast(1024),
            chapterMaxChars = chapterMaxChars,
            maxOutputTokens = normalizedMaxOutput,
            reasoningEffort = if (LlmProviderCatalog.isReasoningUnknown(info)) {
                ReasoningEffort.DEFAULT
            } else {
                LlmProviderCatalog.normalizeEffort(info, reasoningEffort)
            },
            explainReasoningEffort = if (LlmProviderCatalog.isReasoningUnknown(info)) {
                ReasoningEffort.DEFAULT
            } else {
                LlmProviderCatalog.normalizeEffort(info, explainReasoningEffort)
            },
            reasoningEffortCustom = if (LlmProviderCatalog.isReasoningUnknown(info)) {
                ReasoningEffort.normalizeInput(reasoningEffortCustom)
            } else {
                ""
            },
            explainReasoningEffortCustom = if (LlmProviderCatalog.isReasoningUnknown(info)) {
                ReasoningEffort.normalizeInput(explainReasoningEffortCustom)
            } else {
                ""
            },
            autoTranslateNext = autoTranslateNext,
            temperature = temperature.coerceIn(0f, 2f),
            topP = topP.coerceIn(0f, 1f)
        )
    }

    /** 保存前校验：API Base 为 http(s) 地址且模型名非空。 */
    fun validate(): String? {
        apiBaseError(apiBase)?.let { return it }
        if (model.trim().isEmpty()) return "请填写模型名称"
        return null
    }

    /**
     * 切换服务商：旧服务商的 Key 不会沿用（避免发往新主机）；
     * 传 [rememberedApiKey] 可自动回填此前为该服务商 + API Base 记住的 Key。
     * 回填默认端点与默认模型。
     */
    fun selectProvider(preset: LlmProviderPreset, rememberedApiKey: String = ""): LlmProfileDraft {
        if (preset.id == providerId) return this
        val base = copy(
            providerId = preset.id,
            // 内置服务商直接用服务商名；切到自定义服务商时清空旧名称供用户填写
            name = if (preset.category == LlmProviderCategory.CUSTOM) "" else preset.name,
            apiBase = preset.defaultApiBase,
            apiKey = rememberedApiKey.trim(),
            reasoningEffortCustom = "",
            explainReasoningEffortCustom = ""
        )
        if (preset.defaultModel.isBlank()) {
            return base
        }
        val info = LlmProviderCatalog.findModel(preset.id, preset.defaultModel)
        return base.selectModel(
            info ?: LlmModelInfo(id = preset.defaultModel, name = preset.defaultModel)
        )
    }

    /** 选中模型：按模型元数据回填上下文窗口、夹取最大输出并校准推理强度档位。 */
    fun selectModel(info: LlmModelInfo): LlmProfileDraft {
        val maxOutput = info.maxOutputTokens
            ?.let { minOf(maxOutputTokens, it) }
            ?: maxOutputTokens
        val unknownReasoning = LlmProviderCatalog.isReasoningUnknown(info)
        val modelChanged = info.id != model
        val keepCustom = unknownReasoning && !modelChanged
        return copy(
            model = info.id,
            contextWindow = info.contextWindow ?: contextWindow,
            maxOutputTokens = maxOutput.coerceAtLeast(256),
            reasoningEffort = if (unknownReasoning) ReasoningEffort.DEFAULT
            else LlmProviderCatalog.normalizeEffort(info, reasoningEffort),
            explainReasoningEffort = if (unknownReasoning) ReasoningEffort.DEFAULT
            else LlmProviderCatalog.normalizeEffort(info, explainReasoningEffort),
            reasoningEffortCustom = if (keepCustom) reasoningEffortCustom else "",
            explainReasoningEffortCustom = if (keepCustom) explainReasoningEffortCustom else ""
        )
    }

    fun withModelText(modelText: String): LlmProfileDraft = copy(model = modelText)

    /** 修改服务商名称：内置服务商固定为服务商名，仅自定义服务商接受用户输入。 */
    fun withName(value: String): LlmProfileDraft = if (LlmProviderCatalog.isCustomProvider(providerId)) {
        copy(name = value)
    } else {
        copy(name = LlmProviderCatalog.provider(providerId).name)
    }

    fun toLlmSettings(): LlmSettings = toProfile(id = 0).toLlmSettings()

    companion object {
        fun fromProfile(profile: LlmProfile): LlmProfileDraft {
            val provider = LlmProviderCatalog.provider(profile.providerId)
            val unknownReasoning = LlmProviderCatalog.isReasoningUnknown(
                LlmProviderCatalog.findModel(provider.id, profile.model)
            )
            val legacyReasoning = profile.reasoningEffort.takeIf {
                unknownReasoning && it != ReasoningEffort.DEFAULT
            }?.value.orEmpty()
            val legacyExplain = profile.explainReasoningEffort.takeIf {
                unknownReasoning && it != ReasoningEffort.DEFAULT
            }?.value.orEmpty()
            return LlmProfileDraft(
                name = if (provider.category == LlmProviderCategory.CUSTOM) profile.name else provider.name,
                providerId = provider.id,
                apiKey = profile.apiKey,
                apiBase = profile.apiBase,
                model = profile.model,
                contextWindow = profile.contextWindow.coerceAtLeast(1024),
                chapterMaxChars = profile.chapterMaxChars,
                maxOutputTokens = profile.maxOutputTokens,
                reasoningEffort = if (unknownReasoning) ReasoningEffort.DEFAULT else profile.reasoningEffort,
                explainReasoningEffort = if (unknownReasoning) ReasoningEffort.DEFAULT
                else profile.explainReasoningEffort,
                reasoningEffortCustom = if (unknownReasoning) {
                    profile.reasoningEffortCustom.trim().ifEmpty { legacyReasoning }
                } else "",
                explainReasoningEffortCustom = if (unknownReasoning) {
                    profile.explainReasoningEffortCustom.trim().ifEmpty { legacyExplain }
                } else "",
                autoTranslateNext = profile.autoTranslateNext,
                temperature = profile.temperature,
                topP = profile.topP
            )
        }

        fun fromSettings(settings: LlmSettings, name: String = ""): LlmProfileDraft {
            val provider = LlmProviderCatalog.provider(settings.providerId)
            val unknownReasoning = LlmProviderCatalog.isReasoningUnknown(
                LlmProviderCatalog.findModel(provider.id, settings.model)
            )
            val legacyReasoning = settings.reasoningEffort.takeIf {
                unknownReasoning && it != ReasoningEffort.DEFAULT
            }?.value.orEmpty()
            val legacyExplain = settings.explainReasoningEffort.takeIf {
                unknownReasoning && it != ReasoningEffort.DEFAULT
            }?.value.orEmpty()
            return LlmProfileDraft(
                name = if (provider.category == LlmProviderCategory.CUSTOM) name else provider.name,
                providerId = provider.id,
                apiKey = settings.apiKey,
                apiBase = settings.apiBase,
                model = settings.model,
                contextWindow = settings.contextWindow.coerceAtLeast(1024),
                chapterMaxChars = settings.chapterMaxChars,
                maxOutputTokens = settings.maxOutputTokens,
                reasoningEffort = if (unknownReasoning) ReasoningEffort.DEFAULT else settings.reasoningEffort,
                explainReasoningEffort = if (unknownReasoning) ReasoningEffort.DEFAULT
                else settings.explainReasoningEffort,
                reasoningEffortCustom = if (unknownReasoning) {
                    settings.reasoningEffortCustom.trim().ifEmpty { legacyReasoning }
                } else "",
                explainReasoningEffortCustom = if (unknownReasoning) {
                    settings.explainReasoningEffortCustom.trim().ifEmpty { legacyExplain }
                } else "",
                autoTranslateNext = settings.autoTranslateNext,
                temperature = settings.temperature,
                topP = settings.topP
            )
        }

        /** 新建配置默认草稿：默认服务商（DeepSeek）预设 + 默认模型元数据。 */
        fun forNewProfile(): LlmProfileDraft {
            val preset = LlmProviderCatalog.provider(LlmDefaults.PROVIDER_ID)
            val info = LlmProviderCatalog.defaultModelInfo(preset)
            return LlmProfileDraft(
                name = preset.name,
                providerId = preset.id,
                apiKey = "",
                apiBase = preset.defaultApiBase,
                model = preset.defaultModel.ifEmpty { LlmDefaults.MODEL },
                contextWindow = info?.contextWindow ?: LlmDefaults.CONTEXT_WINDOW,
                maxOutputTokens = info?.maxOutputTokens
                    ?.let { minOf(LlmDefaults.MAX_OUTPUT_TOKENS, it) }
                    ?: LlmDefaults.MAX_OUTPUT_TOKENS,
                reasoningEffort = LlmProviderCatalog.normalizeEffort(info, LlmDefaults.DEFAULT_REASONING_EFFORT),
                explainReasoningEffort = LlmProviderCatalog.normalizeEffort(info, LlmDefaults.DEFAULT_REASONING_EFFORT)
            )
        }
    }
}

/** API Base 需为合法 http(s) URL；合法返回 null，非法返回错误文案。 */
fun apiBaseError(apiBase: String): String? {
    val url = apiBase.trim().toHttpUrlOrNull()
    return if (url == null || (url.scheme != "http" && url.scheme != "https")) {
        "API Base 需为 http(s) 地址"
    } else {
        null
    }
}
