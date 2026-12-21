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
    MINIMAL("minimal", "最低"),
    LOW("low", "低"),
    MEDIUM("medium", "中"),
    HIGH("high", "高"),
    XHIGH("xhigh", "超高"),
    MAX("max", "最大");

    companion object {
        fun fromValue(value: String?): ReasoningEffort =
            entries.firstOrNull { it.value == value?.trim()?.lowercase() } ?: DEFAULT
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
     * 当前模型可选推理强度档位（按固定顺序）：
     * - 模型明确不支持推理：仅「默认」；
     * - 有具体档位：默认 + 关闭 + 各档位；
     * - 仅支持开关：默认 + 关闭 + 开启；
     * - 未知模型：提供通用档位，交给服务端按默认语义处理。
     * 有可调档位的模型一律提供「关闭」；强制思考模型在请求层不下发关闭字段。
     */
    fun reasoningChoices(info: LlmModelInfo?): List<ReasoningEffort> {
        if (info == null) return GENERIC_CHOICES
        if (info.reasoningSupported == false) return listOf(ReasoningEffort.DEFAULT)
        if (info.reasoningSupported == null) return GENERIC_CHOICES
        val explicit = info.efforts
            .filter { it != ReasoningEffort.DEFAULT && it != ReasoningEffort.OFF && it != ReasoningEffort.ON }
            .distinct()
            .sortedBy { it.ordinal }
        val hasOff = info.reasoningToggle ||
            info.efforts.any { it == ReasoningEffort.OFF } ||
            explicit.isNotEmpty()
        val choices = mutableListOf(ReasoningEffort.DEFAULT)
        if (hasOff) choices.add(ReasoningEffort.OFF)
        when {
            explicit.isNotEmpty() -> choices.addAll(explicit)
            info.reasoningToggle -> choices.add(ReasoningEffort.ON)
            info.efforts.any { it == ReasoningEffort.OFF } -> Unit
            // 明确支持推理但目录没有可调档位（如恒定思考模型）：只保留「默认」
            else -> return listOf(ReasoningEffort.DEFAULT)
        }
        return choices
    }

    fun normalizeEffort(info: LlmModelInfo?, effort: ReasoningEffort): ReasoningEffort =
        if (effort in reasoningChoices(info)) effort else ReasoningEffort.DEFAULT

    /** 模型元数据是否存在（用于判断字段是否支持 temperature / top_p）。 */
    fun supportsTemperature(info: LlmModelInfo?): Boolean = info?.supportsTemperature != false

    fun supportsTopP(info: LlmModelInfo?): Boolean = info?.supportsTopP != false

    private val GENERIC_LEVELS = listOf(
        ReasoningEffort.LOW,
        ReasoningEffort.MEDIUM,
        ReasoningEffort.HIGH,
        ReasoningEffort.XHIGH,
        ReasoningEffort.MAX
    )
    private val GENERIC_CHOICES =
        listOf(ReasoningEffort.DEFAULT, ReasoningEffort.OFF, ReasoningEffort.ON) + GENERIC_LEVELS

    private fun modelKey(raw: String): String = raw.trim().lowercase()

    private fun suffixKey(raw: String): String = raw.trim().lowercase().substringAfterLast('/')
}
