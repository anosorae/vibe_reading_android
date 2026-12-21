package com.vibereading.app.domain.llm

import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.LlmProviderPreset
import com.vibereading.app.domain.model.LlmProtocol
import com.vibereading.app.domain.model.LlmReasoningStyle
import com.vibereading.app.domain.model.ReasoningEffort

/**
 * 推理强度 → 请求体字段的单一映射（纯函数，单点可测）。
 *
 * 服务商 / 模型差异统一收口在这里：OpenAI 兼容网关、OpenRouter、DeepSeek/GLM/Kimi/火山
 * 的 thinking+reasoning_effort、Qwen 的 enable_thinking；Anthropic 原生协议由
 * [anthropicFields] 单独给出。未知模型或模型明确不支持推理时不发送字段。
 */
object LlmReasoningParams {

    fun fieldsFor(
        preset: LlmProviderPreset,
        model: String,
        modelInfo: LlmModelInfo?,
        effort: ReasoningEffort
    ): Map<String, Any> {
        if (preset.protocol == LlmProtocol.ANTHROPIC_MESSAGES) return emptyMap()
        val effective = LlmProviderCatalog.normalizeEffort(modelInfo, effort)
        if (effective == ReasoningEffort.DEFAULT) return emptyMap()
        // GLM-5.3 系列强制思考，关闭时省略 thinking 字段；发 thinking.type=disabled 会被服务端拒绝。
        if (effective == ReasoningEffort.OFF && isAlwaysThinkingGlm(modelInfo?.id ?: model)) {
            return emptyMap()
        }
        val style = resolveStyle(preset, model, modelInfo)
        return when (style) {
            LlmReasoningStyle.OPENAI_EFFORT -> mapOf(
                "reasoning_effort" to when (effective) {
                    ReasoningEffort.OFF -> "none"
                    ReasoningEffort.ON -> "high"
                    else -> effective.value
                }
            )
            LlmReasoningStyle.OPENROUTER -> when (effective) {
                ReasoningEffort.OFF -> mapOf("reasoning" to mapOf("enabled" to false))
                ReasoningEffort.ON -> mapOf("reasoning" to mapOf("enabled" to true))
                else -> mapOf("reasoning" to mapOf("effort" to effective.value))
            }
            LlmReasoningStyle.THINKING_EFFORT -> {
                val enabled = effective != ReasoningEffort.OFF
                val fields = mutableMapOf<String, Any>(
                    "thinking" to mapOf("type" to if (enabled) "enabled" else "disabled")
                )
                if (enabled && effective != ReasoningEffort.ON) {
                    fields["reasoning_effort"] = effective.value
                }
                fields
            }
            LlmReasoningStyle.QWEN -> {
                val enabled = effective != ReasoningEffort.OFF
                val fields = mutableMapOf<String, Any>(
                    "enable_thinking" to enabled,
                    "chat_template_kwargs" to mapOf("enable_thinking" to enabled)
                )
                if (enabled && effective != ReasoningEffort.ON) {
                    fields["reasoning_effort"] = effective.value
                }
                fields
            }
            LlmReasoningStyle.AUTO, LlmReasoningStyle.ANTHROPIC -> emptyMap()
        }
    }

    /** Anthropic Messages 原生协议的推理字段（thinking + output_config.effort）。 */
    fun anthropicFields(modelInfo: LlmModelInfo?, effort: ReasoningEffort): Map<String, Any> {
        val effective = LlmProviderCatalog.normalizeEffort(modelInfo, effort)
        return when (effective) {
            ReasoningEffort.DEFAULT -> emptyMap()
            ReasoningEffort.OFF -> mapOf("thinking" to mapOf("type" to "disabled"))
            ReasoningEffort.ON -> mapOf("thinking" to mapOf("type" to "adaptive"))
            else -> mapOf(
                "thinking" to mapOf("type" to "adaptive"),
                "output_config" to mapOf("effort" to effective.value)
            )
        }
    }

    private fun isAlwaysThinkingGlm(modelId: String): Boolean =
        modelId.trim().lowercase().startsWith("glm-5.3")

    private fun resolveStyle(
        preset: LlmProviderPreset,
        model: String,
        modelInfo: LlmModelInfo?
    ): LlmReasoningStyle =
        if (preset.reasoningStyle != LlmReasoningStyle.AUTO) preset.reasoningStyle
        else autoStyle(modelInfo?.id ?: model)

    /** 混合网关按模型名推断请求方言；未知模型走标准 reasoning_effort。 */
    fun autoStyle(model: String): LlmReasoningStyle {
        val id = model.trim().lowercase()
        return when {
            id.contains("qwen") || id.contains("qwq") -> LlmReasoningStyle.QWEN
            id.contains("deepseek") || id.contains("glm") || id.contains("kimi") ||
                id.contains("moonshot") || id.contains("hunyuan") ||
                id.contains("hy4") || id.contains("hy3") -> LlmReasoningStyle.THINKING_EFFORT
            else -> LlmReasoningStyle.OPENAI_EFFORT
        }
    }
}
