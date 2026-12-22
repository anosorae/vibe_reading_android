package com.vibereading.app.domain.model

/** 服务商预设分类（设置页选择服务商时分组展示）。 */
enum class LlmProviderCategory(val label: String) {
    SUBSCRIPTION("订阅套餐"),
    CHINA("国内厂商"),
    GLOBAL("海外与聚合"),
    CUSTOM("自定义")
}

/** 请求协议：绝大多数服务商走 OpenAI 兼容 Chat Completions，Anthropic 走原生 Messages API。 */
enum class LlmProtocol {
    OPENAI_COMPATIBLE,
    ANTHROPIC_MESSAGES
}

/** 拉取模型列表时的鉴权头。 */
enum class LlmAuthStyle {
    BEARER,
    X_API_KEY,
    X_GOOG_API_KEY
}

/**
 * 推理强度的请求字段方言：
 * - OPENAI_EFFORT：标准 OpenAI `reasoning_effort`；
 * - OPENROUTER：`reasoning: { effort / enabled }`；
 * - THINKING_EFFORT：`thinking: { type }` + 具体档位 `reasoning_effort`（DeepSeek / GLM / Kimi / 火山等）；
 * - QWEN：`enable_thinking` + `chat_template_kwargs.enable_thinking`（Qwen / vLLM）；
 * - AUTO：按模型名自动选择 QWEN / THINKING_EFFORT / OPENAI_EFFORT（混合网关）；
 * - ANTHROPIC：Anthropic Messages 原生 `thinking` + `output_config.effort`。
 */
enum class LlmReasoningStyle {
    OPENAI_EFFORT,
    OPENROUTER,
    THINKING_EFFORT,
    QWEN,
    AUTO,
    ANTHROPIC
}

/** 推理强度档位；持久化为小写字符串（与主流服务商取值对齐）。 */
enum class ReasoningEffort(val value: String, val label: String) {
    DEFAULT("default", "默认"),
    OFF("none", "关闭"),
    ON("on", "开启"),
    // 档位名保留模型/接口原词，不翻译
    MINIMAL("minimal", "Minimal"),
    LOW("low", "Low"),
    MEDIUM("medium", "Medium"),
    HIGH("high", "High"),
    XHIGH("xhigh", "XHigh"),
    MAX("max", "Max");

    companion object {
        fun fromValue(value: String?): ReasoningEffort =
            entries.firstOrNull { it.value == value?.trim()?.lowercase() } ?: DEFAULT

        /**
         * 解析手动输入的推理强度：支持枚举原值、名称、中文标签与常见布尔别名；
         * 空串或无法识别返回 null。
         */
        fun fromInput(raw: String?): ReasoningEffort? {
            val normalized = raw?.trim()?.lowercase().orEmpty()
            if (normalized.isEmpty()) return null
            return entries.firstOrNull {
                it.value == normalized ||
                    it.name.lowercase() == normalized ||
                    it.label.lowercase() == normalized
            } ?: when (normalized) {
                "disabled", "false" -> OFF
                "enabled", "true" -> ON
                else -> null
            }
        }

        /**
         * 规范化手动填写的推理强度原值：可识别档位转为标准 value（默认转为空串），
         * 未知词保留小写原值。
         */
        fun normalizeInput(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            val known = fromInput(trimmed) ?: return trimmed.lowercase()
            return if (known == DEFAULT) "" else known.value
        }

        /** 手动原值在界面上的展示标签：空串为「默认」，可识别档位用标签，其它原样展示。 */
        fun displayLabel(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return DEFAULT.label
            return fromInput(trimmed)?.label ?: trimmed
        }
    }
}

/**
 * 模型元数据：既用于内置预设，也用于 `/models` 远程解析结果。
 * 远程解析未知的字段为 null，合并时回退内置目录或通用默认值。
 */
data class LlmModelInfo(
    val id: String,
    val name: String = id,
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val reasoningSupported: Boolean? = null,
    val reasoningToggle: Boolean = false,
    val efforts: List<ReasoningEffort> = emptyList(),
    val supportsTemperature: Boolean? = null,
    val supportsTopP: Boolean? = null
)

/** 内置服务商预设：默认端点、协议、推理字段方言与离线模型目录。 */
data class LlmProviderPreset(
    val id: String,
    val name: String,
    val category: LlmProviderCategory,
    val description: String = "",
    val protocol: LlmProtocol = LlmProtocol.OPENAI_COMPATIBLE,
    val defaultApiBase: String,
    val defaultModel: String,
    val reasoningStyle: LlmReasoningStyle = LlmReasoningStyle.OPENAI_EFFORT,
    val maxTokensField: String = "max_tokens",
    val modelsUrl: String? = null,
    val modelsAuth: LlmAuthStyle = LlmAuthStyle.BEARER,
    val models: List<LlmModelInfo> = emptyList()
)

/** 服务商预设与模型元数据的唯一查询入口（UI、请求层、仓库共用）。 */
object LlmProviderCatalog {

    const val DEFAULT_PROVIDER_ID = "deepseek"
    const val CUSTOM_PROVIDER_ID = "custom-openai"

    val providers: List<LlmProviderPreset> = LlmProviderData.providers

    private val byId: Map<String, LlmProviderPreset> = providers.associateBy { it.id }
    private val custom: LlmProviderPreset = byId.getValue(CUSTOM_PROVIDER_ID)

    /** 全局模型索引：支持精确 id、大小写无关与去掉 vendor 前缀（`vendor/model`）后的匹配。 */
    private val globalModels: Map<String, LlmModelInfo> = buildMap {
        for (preset in providers) {
            for (model in preset.models) {
                putIfAbsent(modelKey(model.id), model)
                putIfAbsent(suffixKey(model.id), model)
            }
        }
    }

    fun provider(id: String?): LlmProviderPreset = byId[id] ?: custom

    /** 是否自定义服务商（只有自定义服务商可修改服务商名称，内置服务商直接用服务商名）。 */
    fun isCustomProvider(id: String?): Boolean =
        provider(id).category == LlmProviderCategory.CUSTOM

    /**
     * 配置在界面上的展示名：内置服务商固定用服务商名（忽略历史自定义名称），
     * 自定义服务商保留用户填写的名称，空时回退服务商预设名。
     */
    fun profileDisplayName(providerId: String?, storedName: String): String {
        val preset = provider(providerId)
        return if (preset.category == LlmProviderCategory.CUSTOM) {
            storedName.trim().ifEmpty { preset.name }
        } else {
            preset.name
        }
    }

    fun providerOrNull(id: String?): LlmProviderPreset? = byId[id]

    fun providersIn(category: LlmProviderCategory): List<LlmProviderPreset> =
        providers.filter { it.category == category }

    fun findModel(providerId: String?, modelId: String): LlmModelInfo? {
        val raw = modelId.trim()
        if (raw.isEmpty()) return null
        val provider = byId[providerId]
        provider?.models?.firstOrNull { it.id == raw }?.let { return it }
        provider?.models?.firstOrNull { it.id.equals(raw, ignoreCase = true) }?.let { return it }
        provider?.models?.firstOrNull { suffixKey(it.id) == suffixKey(raw) }?.let { return it }
        globalModels[modelKey(raw)]?.let { return it }
        globalModels[suffixKey(raw)]?.let { return it }
        return null
    }

    fun defaultModelInfo(preset: LlmProviderPreset): LlmModelInfo? =
        if (preset.defaultModel.isBlank()) null else findModel(preset.id, preset.defaultModel)

    /**
     * 合并远程 `/models` 返回的元数据与内置目录：远程已有字段优先，缺失字段回退内置目录。
     */
    fun enrichRemote(providerId: String?, remote: LlmModelInfo): LlmModelInfo {
        val base = findModel(providerId, remote.id) ?: return remote
        return remote.copy(
            name = remote.name.takeIf { it.isNotBlank() && it != remote.id } ?: base.name,
            contextWindow = remote.contextWindow ?: base.contextWindow,
            maxOutputTokens = remote.maxOutputTokens ?: base.maxOutputTokens,
            reasoningSupported = remote.reasoningSupported ?: base.reasoningSupported,
            reasoningToggle = remote.reasoningToggle || base.reasoningToggle,
            efforts = remote.efforts.ifEmpty { base.efforts },
            supportsTemperature = remote.supportsTemperature ?: base.supportsTemperature,
            supportsTopP = remote.supportsTopP ?: base.supportsTopP
        )
    }

    /**
     * 模型推理元数据是否无法确定（未知模型或远程未声明是否支持推理）：
     * 此时不猜测档位，由用户手动填写推理强度字符串（空 = 默认）。
     */
    fun isReasoningUnknown(info: LlmModelInfo?): Boolean =
        info == null || info.reasoningSupported == null

    /**
     * 当前模型可选推理强度档位（按固定顺序）：
     * - 模型明确不支持推理：仅「默认」；
     * - 有具体档位：默认 + 各档位（元数据未声明开关/档位时按模型名族推断补全）；
     * - 仅支持开关：默认 + 关闭 + 开启；
     * - 推理元数据无法确定：返回空，由 UI 提供手动输入。
     * 强制思考模型（如 GLM-5.3 系列）不提供「关闭」，避免出现等价于默认的重复选项。
     */
    fun reasoningChoices(info: LlmModelInfo?): List<ReasoningEffort> {
        if (info == null) return emptyList()
        if (info.reasoningSupported == false) return listOf(ReasoningEffort.DEFAULT)
        if (info.reasoningSupported == null) return emptyList()
        val inferred = inferReasoning(info.id)
        val explicit = info.efforts
            .filter { it != ReasoningEffort.DEFAULT && it != ReasoningEffort.OFF && it != ReasoningEffort.ON }
            .distinct()
            .sortedBy { it.ordinal }
        val inferredExplicit = inferred?.efforts.orEmpty()
            .filter { it != ReasoningEffort.DEFAULT && it != ReasoningEffort.OFF && it != ReasoningEffort.ON }
        val resolvedExplicit = explicit.ifEmpty { inferredExplicit }
        val toggle = info.reasoningToggle || inferred?.toggle == true
        val hasOff = toggle || info.efforts.any { it == ReasoningEffort.OFF }
        val choices = mutableListOf(ReasoningEffort.DEFAULT)
        if (hasOff) choices.add(ReasoningEffort.OFF)
        when {
            resolvedExplicit.isNotEmpty() -> choices.addAll(resolvedExplicit)
            toggle -> choices.add(ReasoningEffort.ON)
            // 明确支持推理但没有可调档位（如恒定思考模型）：只保留「默认」
            else -> return listOf(ReasoningEffort.DEFAULT)
        }
        return choices
    }

    /**
     * 未知模型（推理元数据无法确定）的通用可选档位（按固定顺序）：含关闭/开启与全部标准档位。
     * 不声明模型真实支持全部档位，用户可按服务商实际支持情况选择，或改用自定义原值输入。
     */
    val manualReasoningChoices: List<ReasoningEffort> = listOf(
        ReasoningEffort.DEFAULT,
        ReasoningEffort.OFF,
        ReasoningEffort.ON,
        ReasoningEffort.MINIMAL,
        ReasoningEffort.LOW,
        ReasoningEffort.MEDIUM,
        ReasoningEffort.HIGH,
        ReasoningEffort.XHIGH,
        ReasoningEffort.MAX
    )

    /**
     * 未知模型手动推理行可展示的档位：能按模型名族推断时使用推断档位（如 qwen3.6 →
     * 关闭/开启，qwen4 → 关闭/Low/High/XHigh），否则回退通用档位；仍保留自定义原值输入。
     */
    fun manualReasoningChoicesFor(modelId: String): List<ReasoningEffort> {
        val inferred = inferReasoning(modelId) ?: return manualReasoningChoices
        val synthetic = LlmModelInfo(
            id = modelId.trim(),
            reasoningSupported = true,
            reasoningToggle = inferred.toggle,
            efforts = inferred.efforts
        )
        val choices = reasoningChoices(synthetic)
        return if (choices.size > 1) choices else manualReasoningChoices
    }

    fun normalizeEffort(info: LlmModelInfo?, effort: ReasoningEffort): ReasoningEffort =
        if (effort in reasoningChoices(info)) effort else ReasoningEffort.DEFAULT

    /** 模型元数据是否存在（用于判断字段是否支持 temperature / top_p）。 */
    fun supportsTemperature(info: LlmModelInfo?): Boolean = info?.supportsTemperature != false

    fun supportsTopP(info: LlmModelInfo?): Boolean = info?.supportsTopP != false

    private data class InferredReasoning(
        val toggle: Boolean,
        val efforts: List<ReasoningEffort> = emptyList()
    )

    /**
     * 参考 Cherry Studio 的模型族推理规则：仅按模型名推断推理能力/开关/档位，
     * 不推断上下文窗口、输出上限或采样参数支持。无法识别返回 null。
     */
    private fun inferReasoning(modelId: String): InferredReasoning? {
        val id = modelId.trim().substringAfterLast('/').lowercase()
        if (id.isEmpty() || NON_REASONING_MODEL_ID.containsMatchIn(id)) return null
        if (QWEN_ID.containsMatchIn(id)) {
            if (id.contains("coder") || id.contains("instruct")) return null
            return when {
                QWQ_ID.containsMatchIn(id) -> InferredReasoning(toggle = false)
                QWEN4_ID.containsMatchIn(id) ->
                    InferredReasoning(true, listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.XHIGH))
                QWEN38_FLASH_ID.containsMatchIn(id) || QWEN38_MAX_ID.containsMatchIn(id) ->
                    InferredReasoning(true, listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.XHIGH))
                // Qwen3.5/3.6 原生只有混合思考开关（enable_thinking），不虚构原生多档强度；
                // 网关额外支持档位时由远程元数据或手动原值输入提供。
                else -> InferredReasoning(true)
            }
        }
        if (DEEPSEEK_V4_ID.containsMatchIn(id)) {
            return InferredReasoning(true, listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX))
        }
        if (GLM53_ID.containsMatchIn(id)) {
            return InferredReasoning(false, listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX))
        }
        if (GLM_GENERIC_ID.containsMatchIn(id)) return InferredReasoning(true)
        if (KIMI_K31_PRO_ID.containsMatchIn(id)) {
            return InferredReasoning(false, listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX))
        }
        if (KIMI_K3_ID.containsMatchIn(id)) {
            return InferredReasoning(true, listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX))
        }
        if (KIMI_K2_ID.containsMatchIn(id) || KIMI_ID.containsMatchIn(id)) return InferredReasoning(true)
        return null
    }

    private val NON_REASONING_MODEL_ID = Regex("(embedding|rerank|asr|tts|whisper|moderation)")
    private val QWEN_ID = Regex("^(qwen|qwq|qvq|tongyi)")
    private val QWQ_ID = Regex("^(qwq|qvq)")
    private val QWEN4_ID = Regex("^qwen-?4(?:[.-]|$)")
    private val QWEN38_FLASH_ID = Regex("^qwen-?3[.-]8.*flash")
    private val QWEN38_MAX_ID = Regex("^qwen-?3[.-]8.*max")
    private val DEEPSEEK_V4_ID = Regex("^deepseek-(?:v[4-9]\\d*|flash)")
    private val GLM53_ID = Regex("^glm-?5[.-]3(?:[.-]|$)")
    private val GLM_GENERIC_ID = Regex("^glm-?5(?:[.-]|$)|^glm-?4[.-][5-7]")
    private val KIMI_K31_PRO_ID = Regex("^kimi-?k3[.-]1-pro")
    private val KIMI_K3_ID = Regex("^kimi-?k3(?:[.-]|$)")
    private val KIMI_K2_ID = Regex("^kimi-?k2[.-][5-9]\\d*")
    private val KIMI_ID = Regex("^(kimi|moonshot)")

    private fun modelKey(raw: String): String = raw.trim().lowercase()

    private fun suffixKey(raw: String): String = raw.trim().lowercase().substringAfterLast('/')
}
