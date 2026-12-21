package com.vibereading.app.data.remote

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.vibereading.app.domain.llm.LlmReasoningParams
import com.vibereading.app.domain.llm.LlmTokenBudget
import com.vibereading.app.domain.model.LlmAuthStyle
import com.vibereading.app.domain.model.LlmModelInfo
import com.vibereading.app.domain.model.LlmProviderCatalog
import com.vibereading.app.domain.model.LlmProviderPreset
import com.vibereading.app.domain.model.LlmProtocol
import com.vibereading.app.domain.model.LlmSettings
import com.vibereading.app.domain.model.ReasoningEffort
import com.vibereading.app.domain.model.WordExplanation
import com.vibereading.app.domain.parser.IllustrationLink
import com.vibereading.app.domain.parser.ReadingContentParser
import com.vibereading.app.domain.parser.SourceLanguageDetector
import com.vibereading.app.log.AppLog
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

sealed class TranslationEvent {
    data object Started : TranslationEvent()
    data class Thinking(val text: String) : TranslationEvent()
    data class Chunk(val text: String) : TranslationEvent()
    data class Progress(val chars: Int) : TranslationEvent()
    data class Done(val text: String) : TranslationEvent()
    data class Error(val reason: String) : TranslationEvent()
}

/** 一次对话请求的 system/user 文本（OpenAI 兼容与 Anthropic 协议共用）。 */
private data class ChatPrompt(val system: String?, val user: String)

class LlmApiService(
    /** 共享单例：此前每个实例各建一套连接池（App/翻译协调器/设置页共 3 个）。 */
    private val client: OkHttpClient = defaultClient,
    private val gson: Gson = Gson()
) : TranslationService, WordExplainService {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    companion object {
        private const val CONNECTION_TEST_MAX_TOKENS = 10
        private const val EXPLAIN_MAX_TOKENS = 4096
        private const val EXPLAIN_TEMPERATURE = 0.3f
        private const val EXPLAIN_TOP_P = 0.9f
        private const val ANTHROPIC_VERSION = "2023-06-01"
        private const val OPENCODE_GO_PROVIDER_ID = "opencode-go"
        private const val USER_AGENT = "VibeReading-Android/0.8"
        private val VERSION_SEGMENT = Regex("v\\d+.*", RegexOption.IGNORE_CASE)

        /** 进程级共享的 OkHttpClient（超时配置一处生效）。 */
        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

        const val SYSTEM_PROMPT = """你是一位资深中英文学翻译。
将用户给定的整章中文翻译为英文, 保留原文语气、风格、文学性。

源文中的每个段落以 [1], [2], [3] 等标记开头。你必须在英文译文中保留完全相同的段落标记, 使得每个标记段落与原文一一对应。

输出格式:
[1] 第一段的英文译文
[2] 第二段的英文译文
......

严禁输出任何解释、标题、注释或额外内容。"""

        /** 英文原版书方向（英文→中文，ADR-003）：契约与 [SYSTEM_PROMPT] 完全一致。 */
        const val SYSTEM_PROMPT_EN_TO_ZH = """你是一位资深中英文学翻译。
将用户给定的整章英文翻译为中文, 保留原文语气、风格、文学性。

源文中的每个段落以 [1], [2], [3] 等标记开头。你必须在中文译文中保留完全相同的段落标记, 使得每个标记段落与原文一一对应。

输出格式:
[1] 第一段的中文译文
[2] 第二段的中文译文
......

严禁输出任何解释、标题、注释或额外内容。"""

        /** 按书籍原文语言选择翻译方向 prompt（ADR-003）。 */
        fun translationSystemPrompt(sourceLanguage: String): String =
            if (sourceLanguage == SourceLanguageDetector.EN) SYSTEM_PROMPT_EN_TO_ZH else SYSTEM_PROMPT

        const val EXPLAIN_SYSTEM_PROMPT = """你是一个面向语言学习者的词典助手。

## 目标
根据给定的词语/词组及其周围段落，生成简洁的词典条目，以 JSON 格式输出。

## 规则
1. 聚焦于最匹配所提供段落内容的含义。
2. 先判断所选词语是否属于上下文中的固定/半固定多词表达（短语动词、习语、固定介词短语等）。若属于，且不解释完整词组就无法给出正确含义，则 lemma 输出完整词组并保留原文语言（如上下文中 look after 里的 after → lemma 为 "look after"）；若用户选中了多个词，直接以整个选区为词条。其余情况 lemma 输出该词的基本/标准形式（如 run）。lemma 一律保留原文语言。
3. 保持释义精确且适合学习者。
4. phonetic 字段必须使用该语言的标准标注（英语用 IPA，中文用拼音，日语用罗马字）；词组过长或不确定时留空。
5. pos 字段使用英文（noun, verb, adjective, adverb, phrasal verb, idiom, prepositional phrase 等）。
6. inflections 字段列出词形变化，保留原文语言（如 run: runs, running, ran；look after: looks after, looking after, looked after；big: bigger, biggest），名词列出复数，动词列出时态，形容词列出比较级/最高级。
7. synonyms 字段列出 2–5 个近义词，逗号分隔；保留原文语言。
8. antonyms 字段列出 1–3 个反义词，逗号分隔；若无则留空；保留原文语言。
9. collocations 字段列出 2–4 个常见搭配或短语，分号分隔；搭配本身保留原文语言，并在每个搭配后紧跟括号给出简短中文译义（如 "take part in（参加）, run a business（经营生意）, look forward to（期待）"）。当 lemma 本身已是词组时，collocations 留空以免与词条重复。
10. difficulty 字段必须是 CEFR 等级（A1, A2, B1, B2, C1, 或 C2）。
11. 如果某个字段未知，返回空字符串而非猜测。
12. 语言分工：definition 一律用中文解释；lemma、inflections、synonyms、antonyms、collocations 等词语类字段一律保留所选词语的原文语言，不得翻译成中文（collocations 的中文译义只放在括号内）。

## 输出格式
严格输出以下 JSON，不要输出任何其他内容：
{"lemma":"","phonetic":"","pos":"","definition":"","inflections":"","synonyms":"","antonyms":"","collocations":"","difficulty":""}"""

        private fun validatedHttpUrl(apiBase: String): okhttp3.HttpUrl {
            val base = apiBase.trim().trimEnd('/')
            if (base.isEmpty()) throw IllegalArgumentException("API Base URL 不能为空")
            val parsed = base.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("API Base URL 无效，请使用 http:// 或 https:// 地址")
            require(parsed.scheme == "http" || parsed.scheme == "https") {
                "API Base URL 仅支持 http:// 或 https:// 地址"
            }
            require(parsed.host.isNotBlank()) { "API Base URL 缺少主机名" }
            return parsed
        }

        /** OpenAI 兼容 Chat Completions 地址：含版本段（`/v1`、`/api/v3` 等）直接拼，否则补 `/v1`。 */
        fun chatCompletionsUrl(apiBase: String): String {
            val base = apiBase.trim().trimEnd('/')
            if (base.endsWith("/chat/completions")) {
                validatedHttpUrl(base)
                return base
            }
            val parsed = validatedHttpUrl(base)
            val hasVersion = parsed.pathSegments.any { VERSION_SEGMENT.matches(it) }
            return if (hasVersion) "$base/chat/completions" else "$base/v1/chat/completions"
        }

        /** Anthropic Messages 地址。 */
        fun anthropicMessagesUrl(apiBase: String): String {
            val base = apiBase.trim().trimEnd('/')
            if (base.endsWith("/messages")) {
                validatedHttpUrl(base)
                return base
            }
            val parsed = validatedHttpUrl(base)
            val hasVersion = parsed.pathSegments.any { VERSION_SEGMENT.matches(it) }
            return if (hasVersion) "$base/messages" else "$base/v1/messages"
        }

        /** OpenAI 兼容模型列表地址（`GET {base}/models`）。 */
        fun modelsUrl(apiBase: String): String {
            val base = apiBase.trim().trimEnd('/')
                .removeSuffix("/chat/completions")
                .removeSuffix("/messages")
            val parsed = validatedHttpUrl(base)
            val hasVersion = parsed.pathSegments.any { VERSION_SEGMENT.matches(it) }
            return if (hasVersion) "$base/models" else "$base/v1/models"
        }

        fun buildExplainUserPrompt(word: String, paragraphContext: String): String {
            val escaped = paragraphContext.replace("\"", "\\\"").replace("\n", " ")
            return """Selection="$word", Paragraphs="$escaped", 释义语言=中文"""
        }

        private fun contextWindowError(contextWindow: Int, promptTokens: Int): String =
            "输入内容超出模型上下文窗口（约 $promptTokens tokens，窗口 ${contextWindow.coerceAtLeast(1024)} tokens）"

        /** OpenCode Go 请求要求稳定会话标识，避免每次请求都被识别成新会话。 */
        private fun openCodeSessionId(settings: LlmSettings): String =
            UUID.nameUUIDFromBytes(
                "vibereading:${settings.providerId}:${settings.apiKey}".toByteArray(Charsets.UTF_8)
            ).toString()
    }

    fun buildUserPrompt(
        chapterTitle: String,
        chapterContent: String,
        sourceLanguage: String = SourceLanguageDetector.ZH
    ): String {
        // 插图段（ADR-002 D4）保留编号但剔除内容：prompt 出现编号空洞，模型输出自然缺失
        // 该标记，由 parseBilingualParagraphs 的「缺失标记→保留原文」兜底接住，解析器零改动。
        val isEnSource = sourceLanguage == SourceLanguageDetector.EN
        val paragraphs = ReadingContentParser.parseParagraphs(chapterContent).map { it.text }
            .mapIndexed { i, p -> (i + 1) to p }
            .filterNot { (_, p) -> IllustrationLink.parse(p.trim()) != null }
            .joinToString("\n") { (n, p) -> "[$n] ${p.trim()}" }

        val sb = StringBuilder()
        sb.appendLine("Chapter: $chapterTitle")
        sb.appendLine(
            if (isEnSource) "请将以下整章英文翻译为中文, 保留每个段落的 [N] 标记:"
            else "请将以下整章中文翻译为英文, 保留每个段落的 [N] 标记:"
        )
        sb.append(paragraphs)
        return sb.toString()
    }

    private fun resolvePreset(settings: LlmSettings): LlmProviderPreset =
        LlmProviderCatalog.provider(settings.providerId)

    private fun resolveModelInfo(settings: LlmSettings): LlmModelInfo? =
        LlmProviderCatalog.findModel(settings.providerId, settings.model)

    private fun applyChatHeaders(
        builder: Request.Builder,
        settings: LlmSettings,
        preset: LlmProviderPreset,
        stream: Boolean
    ) {
        when (preset.protocol) {
            LlmProtocol.OPENAI_COMPATIBLE -> {
                builder.addHeader("Authorization", "Bearer ${settings.apiKey}")
                addOpenCodeHeadersIfNeeded(builder, settings, preset)
                builder.addHeader("Content-Type", "application/json")
            }
            LlmProtocol.ANTHROPIC_MESSAGES -> {
                builder.addHeader("x-api-key", settings.apiKey)
                builder.addHeader("anthropic-version", ANTHROPIC_VERSION)
                builder.addHeader("Content-Type", "application/json")
            }
        }
        if (stream) builder.addHeader("Accept", "text/event-stream")
    }

    private fun addOpenCodeHeadersIfNeeded(
        builder: Request.Builder,
        settings: LlmSettings,
        preset: LlmProviderPreset
    ) {
        if (preset.id != OPENCODE_GO_PROVIDER_ID) return
        builder.addHeader("User-Agent", USER_AGENT)
        builder.addHeader("x-opencode-session", openCodeSessionId(settings))
    }

    private fun buildChatRequest(
        settings: LlmSettings,
        preset: LlmProviderPreset,
        modelInfo: LlmModelInfo?,
        prompt: ChatPrompt,
        temperature: Float,
        topP: Float,
        maxTokens: Int,
        stream: Boolean,
        effort: ReasoningEffort,
        customEffort: String
    ): Request {
        return when (preset.protocol) {
            LlmProtocol.OPENAI_COMPATIBLE -> {
                val messages = buildList<Map<String, String>> {
                    if (!prompt.system.isNullOrBlank()) {
                        add(mapOf("role" to "system", "content" to prompt.system))
                    }
                    add(mapOf("role" to "user", "content" to prompt.user))
                }
                val body = mutableMapOf<String, Any>(
                    "model" to settings.model,
                    "messages" to messages,
                    preset.maxTokensField to maxTokens,
                    "stream" to stream
                )
                if (LlmProviderCatalog.supportsTemperature(modelInfo)) {
                    body["temperature"] = temperature.coerceIn(0f, 2f)
                }
                if (LlmProviderCatalog.supportsTopP(modelInfo)) {
                    body["top_p"] = topP.coerceIn(0f, 1f)
                }
                body.putAll(
                    LlmReasoningParams.fieldsFor(preset, settings.model, modelInfo, effort, customEffort)
                )
                Request.Builder()
                    .url(chatCompletionsUrl(settings.apiBase))
                    .apply { applyChatHeaders(this, settings, preset, stream) }
                    .post(gson.toJson(body).toRequestBody(jsonMediaType))
                    .build()
            }
            LlmProtocol.ANTHROPIC_MESSAGES -> {
                val body = mutableMapOf<String, Any>(
                    "model" to settings.model,
                    "max_tokens" to maxTokens,
                    "messages" to listOf(mapOf("role" to "user", "content" to prompt.user)),
                    "stream" to stream
                )
                if (!prompt.system.isNullOrBlank()) body["system"] = prompt.system
                if (LlmProviderCatalog.supportsTemperature(modelInfo)) {
                    body["temperature"] = temperature.coerceIn(0f, 2f)
                }
                if (LlmProviderCatalog.supportsTopP(modelInfo)) {
                    body["top_p"] = topP.coerceIn(0f, 1f)
                }
                body.putAll(LlmReasoningParams.anthropicFields(modelInfo, effort, customEffort))
                Request.Builder()
                    .url(anthropicMessagesUrl(settings.apiBase))
                    .apply { applyChatHeaders(this, settings, preset, stream) }
                    .post(gson.toJson(body).toRequestBody(jsonMediaType))
                    .build()
            }
        }
    }

    /** 非流式调用的统一错误处理：网络/配置异常落日志并交给 [onFailure] 转成调用方的失败表示。 */
    private suspend fun <T> guarded(
        tag: String,
        fallbackMessage: String,
        onFailure: (Exception) -> T,
        block: suspend () -> T
    ): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        AppLog.put("${tag}网络错误", e)
        onFailure(Exception("网络错误: ${e.message}"))
    } catch (e: Exception) {
        AppLog.put("${tag}请求失败", e)
        onFailure(Exception(e.message ?: fallbackMessage))
    }

    /**
     * 非流式一次往返：解析提示词 → 构造对应协议请求 → 发请求 → 提取正文文本。
     * 连接测试与单词解释共用（此前两处各自重复 request 拼装与错误分支）。
     */
    private suspend fun completeText(
        settings: LlmSettings,
        prompt: ChatPrompt,
        temperature: Float,
        topP: Float,
        requestedMaxTokens: Int,
        effort: ReasoningEffort,
        customEffort: String,
        tag: String,
        fallbackMessage: String,
        allowReasoningFallback: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        guarded(tag, fallbackMessage, onFailure = { Result.failure(it) }) {
            val preset = resolvePreset(settings)
            val modelInfo = resolveModelInfo(settings)
            val promptText = listOfNotNull(prompt.system, prompt.user).joinToString("\n")
            val budget = LlmTokenBudget.plan(
                contextWindow = settings.contextWindow,
                requestedMaxOutputTokens = requestedMaxTokens,
                promptText = promptText,
                minOutputTokens = 1
            )
            if (budget.exceedsContext) {
                AppLog.put("${tag}请求超出上下文窗口：估算 ${budget.promptTokens} tokens")
                Result.failure(Exception(contextWindowError(settings.contextWindow, budget.promptTokens)))
            } else {
                val request = buildChatRequest(
                    settings = settings,
                    preset = preset,
                    modelInfo = modelInfo,
                    prompt = prompt,
                    temperature = temperature,
                    topP = topP,
                    maxTokens = budget.maxOutputTokens,
                    stream = false,
                    effort = effort,
                    customEffort = customEffort
                )
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val errorBody = response.body?.string()?.take(200) ?: "Unknown"
                        Result.failure(Exception("API 错误 ${response.code}: $errorBody"))
                    } else {
                        val body = response.body?.string()
                        if (body == null) {
                            Result.failure(Exception("空响应"))
                        } else {
                            parseAssistantResponse(body, preset.protocol, allowReasoningFallback)
                        }
                    }
                }
            }
        }
    }

    private fun parseAssistantResponse(
        body: String,
        protocol: LlmProtocol,
        allowReasoningFallback: Boolean
    ): Result<String> = try {
        val json = JsonParser.parseString(body).asJsonObject
        val text = when (protocol) {
            LlmProtocol.OPENAI_COMPATIBLE -> {
                val message = json.get("choices")?.asJsonArrayOrNull()
                    ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                    ?.get("message")?.takeIf { it.isJsonObject }?.asJsonObject
                val content = message?.stringOrNull("content")
                val reasoning = message?.reasoningText()
                if (!content.isNullOrEmpty()) content
                else if (allowReasoningFallback) reasoning.orEmpty()
                else content.orEmpty()
            }
            LlmProtocol.ANTHROPIC_MESSAGES -> {
                val textParts = mutableListOf<String>()
                val thinkingParts = mutableListOf<String>()
                json.get("content")?.asJsonArrayOrNull()?.forEach { el ->
                    val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                    when (obj.stringOrNull("type")) {
                        "text" -> obj.stringOrNull("text")?.let { textParts.add(it) }
                        "thinking" -> obj.stringOrNull("thinking")?.let { thinkingParts.add(it) }
                    }
                }
                when {
                    textParts.isNotEmpty() -> textParts.joinToString("")
                    allowReasoningFallback -> thinkingParts.joinToString("")
                    else -> ""
                }
            }
        }
        Result.success(text)
    } catch (e: Exception) {
        AppLog.put("解析模型响应失败", e)
        Result.failure(Exception("解析响应失败: ${e.message}"))
    }

    override fun translateStream(
        settings: LlmSettings,
        chapterTitle: String,
        chapterContent: String,
        sourceLanguage: String
    ): Flow<TranslationEvent> = flow {
        var call: okhttp3.Call? = null
        try {
            emit(TranslationEvent.Started)
            val preset = resolvePreset(settings)
            val modelInfo = resolveModelInfo(settings)
            val prompt = ChatPrompt(
                system = translationSystemPrompt(sourceLanguage),
                user = buildUserPrompt(chapterTitle, chapterContent, sourceLanguage)
            )
            val promptText = listOfNotNull(prompt.system, prompt.user).joinToString("\n")
            val budget = LlmTokenBudget.plan(
                contextWindow = settings.contextWindow,
                requestedMaxOutputTokens = settings.maxOutputTokens,
                promptText = promptText,
                minOutputTokens = LlmTokenBudget.MIN_TRANSLATION_OUTPUT_TOKENS
            )
            if (budget.exceedsContext) {
                AppLog.put("翻译请求超出上下文窗口：估算 ${budget.promptTokens} tokens / 窗口 ${settings.contextWindow}")
                emit(TranslationEvent.Error(contextWindowError(settings.contextWindow, budget.promptTokens)))
                return@flow
            }
            val request = buildChatRequest(
                settings = settings,
                preset = preset,
                modelInfo = modelInfo,
                prompt = prompt,
                temperature = settings.temperature,
                topP = settings.topP,
                maxTokens = budget.maxOutputTokens,
                stream = true,
                effort = settings.reasoningEffort,
                customEffort = settings.reasoningEffortCustom
            )

            call = client.newCall(request)
            currentCoroutineContext()[Job]?.invokeOnCompletion { call?.cancel() }
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string() ?: "Unknown error"
                    emit(TranslationEvent.Error("API 错误 ${response.code}: ${errorBody.take(200)}"))
                    return@flow
                }
                val body = response.body ?: run {
                    emit(TranslationEvent.Error("空响应"))
                    return@flow
                }
                BufferedReader(InputStreamReader(body.byteStream())).use { reader ->
                    when (preset.protocol) {
                        LlmProtocol.OPENAI_COMPATIBLE -> consumeOpenAiSse(reader)
                        LlmProtocol.ANTHROPIC_MESSAGES -> consumeAnthropicSse(reader)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            AppLog.put("翻译网络错误", e)
            emit(TranslationEvent.Error("网络错误: ${e.message}"))
        } catch (e: Exception) {
            AppLog.put("翻译请求失败", e)
            emit(TranslationEvent.Error(e.message ?: "翻译请求失败"))
        } finally {
            call?.cancel()
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun FlowCollector<TranslationEvent>.consumeOpenAiSse(reader: BufferedReader) {
        val fullText = StringBuilder()
        var finishReason: String? = null
        var sawDone = false
        while (true) {
            val currentLine = reader.readLine() ?: break
            if (currentLine.isBlank() || !currentLine.startsWith("data:")) continue
            val data = currentLine.removePrefix("data:").trim()
            if (data == "[DONE]") {
                sawDone = true
                when {
                    finishReason == "length" -> emit(TranslationEvent.Error("模型输出达到长度上限，译文未完整生成"))
                    fullText.isEmpty() -> emit(TranslationEvent.Error("翻译结果为空"))
                    else -> emit(TranslationEvent.Done(fullText.toString()))
                }
                break
            }
            try {
                val json = JsonParser.parseString(data).asJsonObject
                val choice = json.get("choices")?.asJsonArrayOrNull()
                    ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                choice?.stringOrNull("finish_reason")?.let { finishReason = it }
                val delta = choice?.get("delta")?.takeIf { it.isJsonObject }?.asJsonObject
                if (delta != null) {
                    val reasoning = delta.reasoningText()
                    if (!reasoning.isNullOrEmpty()) {
                        emit(TranslationEvent.Thinking(reasoning))
                    }
                    val content = delta.stringOrNull("content")
                    if (!content.isNullOrEmpty()) {
                        fullText.append(content)
                        emit(TranslationEvent.Chunk(content))
                        emit(TranslationEvent.Progress(fullText.length))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("解析流式响应失败", e)
                emit(TranslationEvent.Error("解析流式响应失败: ${e.message ?: "格式无效"}"))
                return
            }
        }
        if (!sawDone) {
            AppLog.put("流式响应提前结束（未收到 [DONE]）")
            emit(TranslationEvent.Error("流式响应提前结束"))
        }
    }

    private suspend fun FlowCollector<TranslationEvent>.consumeAnthropicSse(reader: BufferedReader) {
        val fullText = StringBuilder()
        var stopReason: String? = null
        var sawStop = false
        while (true) {
            val currentLine = reader.readLine() ?: break
            if (currentLine.isBlank() || !currentLine.startsWith("data:")) continue
            val data = currentLine.removePrefix("data:").trim()
            if (data.isEmpty() || data == "[DONE]") continue
            try {
                val json = JsonParser.parseString(data).asJsonObject
                when (json.stringOrNull("type")) {
                    "content_block_delta" -> {
                        val delta = json.get("delta")?.takeIf { it.isJsonObject }?.asJsonObject
                        when (delta?.stringOrNull("type")) {
                            "thinking_delta" -> {
                                val thinking = delta.stringOrNull("thinking")
                                if (!thinking.isNullOrEmpty()) emit(TranslationEvent.Thinking(thinking))
                            }
                            "text_delta" -> {
                                val text = delta.stringOrNull("text")
                                if (!text.isNullOrEmpty()) {
                                    fullText.append(text)
                                    emit(TranslationEvent.Chunk(text))
                                    emit(TranslationEvent.Progress(fullText.length))
                                }
                            }
                        }
                    }
                    "message_delta" -> {
                        json.get("delta")?.takeIf { it.isJsonObject }?.asJsonObject
                            ?.stringOrNull("stop_reason")?.let { stopReason = it }
                    }
                    "message_stop" -> {
                        sawStop = true
                        when {
                            stopReason == "max_tokens" ->
                                emit(TranslationEvent.Error("模型输出达到长度上限，译文未完整生成"))
                            fullText.isEmpty() -> emit(TranslationEvent.Error("翻译结果为空"))
                            else -> emit(TranslationEvent.Done(fullText.toString()))
                        }
                        break
                    }
                    "error" -> {
                        val message = json.get("error")?.takeIf { it.isJsonObject }?.asJsonObject
                            ?.stringOrNull("message") ?: "未知错误"
                        AppLog.put("流式响应返回错误: $message")
                        emit(TranslationEvent.Error("API 错误: $message"))
                        return
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.put("解析流式响应失败", e)
                emit(TranslationEvent.Error("解析流式响应失败: ${e.message ?: "格式无效"}"))
                return
            }
        }
        if (!sawStop) {
            AppLog.put("流式响应提前结束（未收到 message_stop）")
            emit(TranslationEvent.Error("流式响应提前结束"))
        }
    }

    override suspend fun testConnection(settings: LlmSettings): Result<String> =
        completeText(
            settings = settings,
            prompt = ChatPrompt(system = null, user = "Say hi in one word."),
            temperature = settings.temperature,
            topP = settings.topP,
            requestedMaxTokens = CONNECTION_TEST_MAX_TOKENS,
            effort = settings.reasoningEffort,
            customEffort = settings.reasoningEffortCustom,
            tag = "连接测试",
            fallbackMessage = "请求配置无效"
        ).map { it.ifBlank { "连接成功" } }

    /**
     * 调用 LLM 解释单词用法（非流式）。
     * 返回解析后的 [WordExplanation]，失败时返回带错误信息的 Result。
     */
    override suspend fun explainWord(
        settings: LlmSettings,
        word: String,
        paragraphContext: String
    ): Result<WordExplanation> {
        val result = completeText(
            settings = settings,
            prompt = ChatPrompt(
                system = EXPLAIN_SYSTEM_PROMPT,
                user = buildExplainUserPrompt(word, paragraphContext)
            ),
            temperature = EXPLAIN_TEMPERATURE,
            topP = EXPLAIN_TOP_P,
            requestedMaxTokens = EXPLAIN_MAX_TOKENS,
            effort = settings.explainReasoningEffort,
            customEffort = settings.explainReasoningEffortCustom,
            tag = "单词解释",
            fallbackMessage = "解释请求失败",
            allowReasoningFallback = true
        )
        val content = result.getOrElse { return Result.failure(it) }
        if (content.isBlank()) {
            AppLog.put("单词解释：模型返回内容为空")
            return Result.failure(Exception("模型返回内容为空"))
        }
        return try {
            val json = extractJson(content)
            val explanation = gson.fromJson(json, WordExplanation::class.java)
            if (explanation == null) {
                AppLog.put("单词解释：解析结果为 null，extractJson 前200字: ${json.take(200)}")
                Result.failure(Exception("解析解释结果失败"))
            } else {
                Result.success(explanation)
            }
        } catch (e: Exception) {
            AppLog.put("解析单词解释结果失败", e)
            Result.failure(Exception("解析解释结果失败: ${e.message}"))
        }
    }

    /**
     * 拉取服务商模型列表（`/models`）：兼容 OpenAI / Anthropic / Google 原生格式，
     * 解析后合并内置模型元数据；进行中异常（含取消）与 HTTP 错误均落日志。
     */
    override suspend fun fetchModels(settings: LlmSettings): Result<List<LlmModelInfo>> = withContext(Dispatchers.IO) {
        try {
            val preset = resolvePreset(settings)
            val url = resolveModelsUrl(settings, preset)
            val request = Request.Builder()
                .url(url)
                .get()
                .apply {
                    addHeader("Accept", "application/json")
                    applyModelsAuth(this, settings, preset)
                    addOpenCodeHeadersIfNeeded(this, settings, preset)
                }
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string()?.take(200) ?: "Unknown"
                    AppLog.put("获取模型失败：API 错误 ${response.code}: $errorBody")
                    Result.failure(Exception("获取模型失败（API 错误 ${response.code}）: $errorBody"))
                } else {
                    val body = response.body?.string()
                    if (body == null) {
                        AppLog.put("获取模型失败：空响应")
                        Result.failure(Exception("获取模型失败：空响应"))
                    } else {
                        val models = try {
                            LlmModelsParser.parse(preset, body)
                        } catch (e: Exception) {
                            AppLog.put("解析模型列表失败", e)
                            return@withContext Result.failure(Exception("解析模型列表失败: ${e.message ?: "响应格式无效"}"))
                        }
                        Result.success(models)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.put("获取模型列表失败", e)
            Result.failure(Exception(e.message?.takeIf { it.isNotBlank() } ?: "获取模型列表失败"))
        }
    }

    private fun resolveModelsUrl(settings: LlmSettings, preset: LlmProviderPreset): String {
        preset.modelsUrl?.let { explicit ->
            validatedHttpUrl(explicit)
            return explicit
        }
        val base = settings.apiBase
        return when (preset.protocol) {
            LlmProtocol.OPENAI_COMPATIBLE -> modelsUrl(base)
            LlmProtocol.ANTHROPIC_MESSAGES -> {
                val trimmed = base.trim().trimEnd('/').removeSuffix("/messages")
                val parsed = validatedHttpUrl(trimmed)
                val hasVersion = parsed.pathSegments.any { VERSION_SEGMENT.matches(it) }
                if (hasVersion) "$trimmed/models" else "$trimmed/v1/models"
            }
        }
    }

    private fun applyModelsAuth(
        builder: Request.Builder,
        settings: LlmSettings,
        preset: LlmProviderPreset
    ) {
        val authStyle = if (preset.protocol == LlmProtocol.ANTHROPIC_MESSAGES) {
            LlmAuthStyle.X_API_KEY
        } else {
            preset.modelsAuth
        }
        when (authStyle) {
            LlmAuthStyle.BEARER -> builder.addHeader("Authorization", "Bearer ${settings.apiKey}")
            LlmAuthStyle.X_API_KEY -> {
                builder.addHeader("x-api-key", settings.apiKey)
                builder.addHeader("anthropic-version", ANTHROPIC_VERSION)
            }
            LlmAuthStyle.X_GOOG_API_KEY -> builder.addHeader("x-goog-api-key", settings.apiKey)
        }
    }

    /** 从可能含 markdown 代码块的文本中提取 JSON 字符串。 */
    private fun extractJson(text: String): String {
        val trimmed = text.trim()
        // 尝试提取 ```json ... ``` 代码块
        val codeBlockMatch = Regex("```(?:json)?\\s*\\n?([\\s\\S]*?)\\n?```").find(trimmed)
        if (codeBlockMatch != null) return codeBlockMatch.groupValues[1].trim()
        // 如果直接以 { 开头，整体当作 JSON
        if (trimmed.startsWith("{")) return trimmed
        // 尝试找第一个 { 到最后一个 } 之间的内容
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) return trimmed.substring(start, end + 1)
        return trimmed
    }
}

private fun JsonObject.stringOrNull(key: String): String? {
    val el = get(key) ?: return null
    if (!el.isJsonPrimitive) return null
    val p = el.asJsonPrimitive
    return when {
        p.isString -> p.asString
        p.isNumber -> p.asNumber.toString()
        p.isBoolean -> p.asBoolean.toString()
        else -> null
    }
}

private fun JsonObject.reasoningText(): String? {
    for (key in listOf("reasoning_content", "reasoning", "thinking", "reasoning_text")) {
        val value = stringOrNull(key)
        if (!value.isNullOrEmpty()) return value
    }
    val details = get("reasoning_details")?.asJsonArrayOrNull() ?: return null
    val texts = details.mapNotNull { el ->
        val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        obj.stringOrNull("text") ?: obj.stringOrNull("summary")
    }.filter { it.isNotEmpty() }
    return texts.joinToString("").takeIf { it.isNotEmpty() }
}

private fun com.google.gson.JsonElement.asJsonArrayOrNull(): JsonArray? =
    if (isJsonArray) asJsonArray else null
