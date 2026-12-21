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
        effort: ReasoningEffort,
        customEffort: String = ""
    ): Map<String, Any> {
        if (preset.protocol == LlmProtocol.ANTHROPIC_MESSAGES) return emptyMap()
        val rawCustom = customEffort.trim()
        if (rawCustom.isNotEmpty()) {
            val known = reasoningOf(rawCustom)
            return if (known != null) {
                fieldsForEffective(preset, model, modelInfo, known)
            } else {
                fieldsForRawCustom(preset, model, modelInfo, rawCustom)
            }
        }
        val effective = LlmProviderCatalog.normalizeEffort(modelInfo, effort)
        if (effective == ReasoningEffort.DEFAULT) return emptyMap()
        return fieldsForEffective(preset, model, modelInfo, effective)
    }

    private fun fieldsForEffective(
        preset: LlmProviderPreset,
        model: String,
        modelInfo: LlmModelInfo?,
        effective: ReasoningEffort
    ): Map<String, Any> {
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
    fun anthropicFields(
        modelInfo: LlmModelInfo?,
        effort: ReasoningEffort,
        customEffort: String = ""
    ): Map<String, Any> {
        val rawCustom = customEffort.trim()
        if (rawCustom.isNotEmpty()) {
            val known = reasoningOf(rawCustom)
            if (known != null) return anthropicFieldsKnown(known)
            val lower = rawCustom.lowercase()
            if (lower == "default") return emptyMap()
            val enabled = !isDisabledValue(lower)
            return if (!enabled) {
                mapOf("thinking" to mapOf("type" to "disabled"))
            } else if (isEnabledOnlyValue(lower)) {
                mapOf("thinking" to mapOf("type" to "adaptive"))
            } else {
                mapOf(
                    "thinking" to mapOf("type" to "adaptive"),
                    "output_config" to mapOf("effort" to rawCustom)
                )
            }
        }
        val effective = LlmProviderCatalog.normalizeEffort(modelInfo, effort)
        return anthropicFieldsKnown(effective)
    }

    private fun anthropicFieldsKnown(effective: ReasoningEffort): Map<String, Any> =
        when (effective) {
            ReasoningEffort.DEFAULT -> emptyMap()
            ReasoningEffort.OFF -> mapOf("thinking" to mapOf("type" to "disabled"))
            ReasoningEffort.ON -> mapOf("thinking" to mapOf("type" to "adaptive"))
            else -> mapOf(
                "thinking" to mapOf("type" to "adaptive"),
                "output_config" to mapOf("effort" to effective.value)
            )
        }

    /** 手动填写的非标准档位字符串：按方言原样下发（none/off/disabled 视为关闭）。 */
    private fun fieldsForRawCustom(
        preset: LlmProviderPreset,
        model: String,
        modelInfo: LlmModelInfo?,
        rawValue: String
    ): Map<String, Any> {
        val lower = rawValue.lowercase()
        if (lower == "default") return emptyMap()
        val enabled = !isDisabledValue(lower)
        return when (resolveStyle(preset, model, modelInfo)) {
            LlmReasoningStyle.OPENAI_EFFORT ->
                mapOf("reasoning_effort" to if (!enabled) "none" else rawValue)
            LlmReasoningStyle.OPENROUTER -> if (!enabled) {
                mapOf("reasoning" to mapOf("enabled" to false))
            } else if (isEnabledOnlyValue(lower)) {
                mapOf("reasoning" to mapOf("enabled" to true))
            } else {
                mapOf("reasoning" to mapOf("effort" to rawValue))
            }
            LlmReasoningStyle.THINKING_EFFORT -> buildMap {
                put("thinking", mapOf("type" to if (enabled) "enabled" else "disabled"))
                if (enabled && !isEnabledOnlyValue(lower)) {
                    put("reasoning_effort", rawValue)
                }
            }
            LlmReasoningStyle.QWEN -> buildMap {
                put("enable_thinking", enabled)
                put("chat_template_kwargs", mapOf("enable_thinking" to enabled))
                if (enabled && !isEnabledOnlyValue(lower)) {
                    put("reasoning_effort", rawValue)
                }
            }
            LlmReasoningStyle.AUTO, LlmReasoningStyle.ANTHROPIC -> emptyMap()
        }
    }

    private fun reasoningOf(raw: String): ReasoningEffort? {
        val normalized = raw.trim().lowercase()
        return ReasoningEffort.entries.firstOrNull {
            it.value == normalized || it.name.lowercase() == normalized
        }
    }

    private fun isDisabledValue(lower: String): Boolean =
        lower == "none" || lower == "off" || lower == "disabled" || lower == "false"

    private fun isEnabledOnlyValue(lower: String): Boolean =
        lower == "on" || lower == "enabled" || lower == "true"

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
