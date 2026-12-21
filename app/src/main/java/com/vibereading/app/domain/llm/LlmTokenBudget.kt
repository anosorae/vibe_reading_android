package com.vibereading.app.domain.llm

/**
 * 上下文窗口预算：把「上下文窗口（tokens）」与「最大输出 Token」变成实际请求上限。
 *
 * 输入 token 采用保守估算（CJK 字符按 1 token、其余字符按 4 字符 1 token），
 * 预留 [CONTEXT_SAFETY_TOKENS] 给协议开销；超出窗口时直接拒绝请求而不是把
 * 不完整/被截断的译文当成功保存。
 */
object LlmTokenBudget {

    const val CONTEXT_SAFETY_TOKENS = 256
    const val MIN_TRANSLATION_OUTPUT_TOKENS = 256

    data class Budget(
        val promptTokens: Int,
        val maxOutputTokens: Int,
        val exceedsContext: Boolean
    )

    fun estimateTokens(text: String): Int {
        if (text.isEmpty()) return 0
        var cjk = 0
        var other = 0
        for (ch in text) {
            if (isCjk(ch)) cjk++ else other++
        }
        return cjk + (other + 3) / 4
    }

    fun plan(
        contextWindow: Int,
        requestedMaxOutputTokens: Int,
        promptText: String,
        minOutputTokens: Int = MIN_TRANSLATION_OUTPUT_TOKENS
    ): Budget {
        val window = contextWindow.coerceAtLeast(1024)
        val promptTokens = estimateTokens(promptText)
        val available = window - promptTokens - CONTEXT_SAFETY_TOKENS
        val required = minOutputTokens.coerceAtLeast(1)
        if (available < required) return Budget(promptTokens, 0, exceedsContext = true)
        return Budget(
            promptTokens = promptTokens,
            maxOutputTokens = minOf(requestedMaxOutputTokens.coerceAtLeast(1), available),
            exceedsContext = false
        )
    }

    private fun isCjk(ch: Char): Boolean {
        val code = ch.code
        return code in 0x2E80..0x9FFF ||
            code in 0xAC00..0xD7AF ||
            code in 0xF900..0xFAFF ||
            code in 0xFF00..0xFFEF
    }
}
