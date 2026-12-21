package com.vibereading.app.data.remote

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.LlmProviderPreset
import com.vibereading.app.domain.model.ReasoningEffort

/**
 * `/models` 响应解析器（纯函数，便于单测）。
 *
 * 兼容四类响应结构：
 * - OpenAI 兼容 `{ data: [{ id, ... }] }`（含 OpenCode 富元数据 `limit` / `capabilities`）；
 * - Anthropic `{ data: [{ id, display_name }] }`；
 * - Google 原生 `{ models: [{ name: "models/...", displayName, inputTokenLimit }] }`；
 * - 顶层数组 `[{ id }]` 与 `{ models: [{ id }] }`。
 *
 * 解析到的元数据优先；缺失字段由内置服务商目录补齐；非文本模型（图像/视频/嵌入）会被过滤。
 */
object LlmModelsParser {

    fun parse(preset: LlmProviderPreset, body: String): List<LlmModelInfo> {
        val root = JsonParser.parseString(body)
        val items: List<JsonObject> = when {
            root.isJsonArray -> root.asJsonArray.objects()
            root.isJsonObject -> {
                val obj = root.asJsonObject
                (obj.arrayOrNull("data") ?: obj.arrayOrNull("models"))?.objects() ?: emptyList()
            }
            else -> throw IllegalArgumentException("模型列表响应格式无效")
        }
        val result = LinkedHashMap<String, LlmModelInfo>()
        for (item in items) {
            val info = parseItem(item) ?: continue
            val merged = LlmProviderCatalog.enrichRemote(preset.id, info)
            result.putIfAbsent(merged.id, merged)
        }
        return result.values.toList()
    }

    private fun parseItem(item: JsonObject): LlmModelInfo? {
        val rawId = item.string("id") ?: item.string("model") ?: item.string("name") ?: return null
        val id = rawId.removePrefix("models/").trim()
        if (id.isEmpty()) return null

        val type = item.string("type")?.lowercase()
        if (type != null && type !in ALLOWED_TYPES) return null

        val outputModalities = item.objectOrNull("modalities")?.stringList("output")
            ?: item.objectOrNull("architecture")?.stringList("output_modalities")
        if (!outputModalities.isNullOrEmpty() && "text" !in outputModalities.map { it.lowercase() }) {
            return null
        }

        val methods = item.stringList("supportedGenerationMethods")
        if (!methods.isNullOrEmpty() && methods.none { it.equals("generateContent", true) || it.equals("streamGenerateContent", true) }) {
            return null
        }

        val displayName = item.string("display_name")
            ?: item.string("displayName")
            ?: item.string("name")?.takeIf { it != rawId && it != id && it != "models/$id" }
            ?: id

        val contextWindow = item.objectOrNull("limit")?.int("context")
            ?: item.int("context_length")
            ?: item.int("context_window")
            ?: item.int("max_context_length")
            ?: item.int("inputTokenLimit")
            ?: item.objectOrNull("top_provider")?.int("context_length")

        val maxOutputTokens = item.objectOrNull("limit")?.int("output")
            ?: item.int("max_output_tokens")
            ?: item.int("max_completion_tokens")
            ?: item.int("outputTokenLimit")
            ?: item.objectOrNull("top_provider")?.int("max_completion_tokens")

        val capabilities = item.objectOrNull("capabilities")
        val reasoning = capabilities?.objectOrNull("reasoning")
        var reasoningSupported: Boolean? = null
        var reasoningToggle = false
        var efforts: List<ReasoningEffort> = emptyList()
        if (reasoning != null) {
            reasoningSupported = reasoning.bool("supported") ?: false
            reasoningToggle = reasoning.bool("toggle") ?: false
            efforts = reasoning.stringList("effort")
                ?.mapNotNull { effortOf(it) }
                ?.distinct()
                ?: emptyList()
        } else {
            val supportedParams = item.stringList("supported_parameters")
                ?.map { it.lowercase() }
            if (supportedParams != null &&
                ("reasoning" in supportedParams || "include_reasoning" in supportedParams || "reasoning_effort" in supportedParams)
            ) {
                reasoningSupported = true
                reasoningToggle = true
            }
        }

        val supportsTemperature = capabilities?.bool("temperature")
        val supportsTopP = capabilities?.bool("top_p")

        return LlmModelInfo(
            id = id,
            name = displayName,
            contextWindow = contextWindow?.takeIf { it > 0 },
            maxOutputTokens = maxOutputTokens?.takeIf { it > 0 },
            reasoningSupported = reasoningSupported,
            reasoningToggle = reasoningToggle,
            efforts = efforts,
            supportsTemperature = supportsTemperature,
            supportsTopP = supportsTopP
        )
    }

    private fun effortOf(raw: String): ReasoningEffort? = when (raw.trim().lowercase()) {
        "none" -> ReasoningEffort.OFF
        "minimal" -> ReasoningEffort.MINIMAL
        "low" -> ReasoningEffort.LOW
        "medium" -> ReasoningEffort.MEDIUM
        "high" -> ReasoningEffort.HIGH
        "xhigh" -> ReasoningEffort.XHIGH
        "max" -> ReasoningEffort.MAX
        else -> null
    }

    private val ALLOWED_TYPES = setOf("chat", "language", "model", "llm")

    private fun JsonElement.asObjectOrNull(): JsonObject? =
        if (isJsonObject) asJsonObject else null

    private fun JsonObject.objectOrNull(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arrayOrNull(key: String): JsonArray? =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.string(key: String): String? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        val p = el.asJsonPrimitive
        return if (p.isString) p.asString else if (p.isNumber) p.asString else if (p.isBoolean) p.asBoolean.toString() else null
    }

    private fun JsonObject.bool(key: String): Boolean? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        val p = el.asJsonPrimitive
        return when {
            p.isBoolean -> p.asBoolean
            p.isString -> p.asString.toBooleanStrictOrNull()
            else -> null
        }
    }

    private fun JsonObject.int(key: String): Int? {
        val el = get(key) ?: return null
        if (!el.isJsonPrimitive) return null
        val p = el.asJsonPrimitive
        return when {
            p.isNumber -> runCatching { p.asInt }.getOrNull()
            p.isString -> p.asString.trim().toIntOrNull()
            else -> null
        }
    }

    private fun JsonObject.stringList(key: String): List<String>? {
        val arr = arrayOrNull(key) ?: return null
        return arr.mapNotNull { el ->
            if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asJsonPrimitive.asString else null
        }
    }

    private fun JsonArray.objects(): List<JsonObject> =
        filter { it.isJsonObject }.map { it.asJsonObject }

    private fun JsonArray.strings(): List<String>? =
        mapNotNull { el ->
            if (el.isJsonPrimitive && el.asJsonPrimitive.isString) el.asJsonPrimitive.asString else null
        }
}
