package com.vibereading.app.domain.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 上下文窗口预算与 token 估算纯函数单测。 */
class LlmTokenBudgetTest {

    @Test
    fun `estimateTokens counts CJK per char and others per four chars`() {
        assertEquals(0, LlmTokenBudget.estimateTokens(""))
        assertEquals(1, LlmTokenBudget.estimateTokens("a"))
        assertEquals(1, LlmTokenBudget.estimateTokens("abcd"))
        assertEquals(2, LlmTokenBudget.estimateTokens("abcde"))
        assertEquals(4, LlmTokenBudget.estimateTokens("你好世界"))
        // 中英混合：2 个汉字 + 4 个英文 = 2 + 1
        assertEquals(3, LlmTokenBudget.estimateTokens("中文abcd"))
        // 全角标点按 CJK 计
        assertEquals(2, LlmTokenBudget.estimateTokens("。，"))
    }

    @Test
    fun `plan keeps requested output when context allows`() {
        val budget = LlmTokenBudget.plan(
            contextWindow = 128_000,
            requestedMaxOutputTokens = 32_768,
            promptText = "你好".repeat(100)
        )
        assertFalse(budget.exceedsContext)
        assertEquals(200, budget.promptTokens)
        assertEquals(32_768, budget.maxOutputTokens)
    }

    @Test
    fun `plan clamps output tokens to remaining context budget`() {
        val budget = LlmTokenBudget.plan(
            contextWindow = 4000,
            requestedMaxOutputTokens = 32_768,
            promptText = "你好".repeat(100)
        )
        assertFalse(budget.exceedsContext)
        assertEquals(200, budget.promptTokens)
        // 4000 - 200 - 256（协议安全余量）= 3544
        assertEquals(3544, budget.maxOutputTokens)
    }

    @Test
    fun `plan rejects prompts that leave insufficient output budget`() {
        val budget = LlmTokenBudget.plan(
            contextWindow = 4096,
            requestedMaxOutputTokens = 1024,
            promptText = "字".repeat(3600)
        )
        assertTrue(budget.exceedsContext)
        assertEquals(0, budget.maxOutputTokens)
        assertEquals(3600, budget.promptTokens)
    }

    @Test
    fun `plan resumes when available output fits custom minimum`() {
        // 4096 - 3600 - 256 = 240；默认要求 256 时拒绝
        assertTrue(
            LlmTokenBudget.plan(4096, 1024, "字".repeat(3600)).exceedsContext
        )
        // 探测类请求只要求 1 token 输出
        val probe = LlmTokenBudget.plan(
            contextWindow = 4096,
            requestedMaxOutputTokens = 10,
            promptText = "字".repeat(3600),
            minOutputTokens = 1
        )
        assertFalse(probe.exceedsContext)
        assertEquals(10, probe.maxOutputTokens)
    }

    @Test
    fun `plan floors context window to 1024 and requested output to at least 1`() {
        val budget = LlmTokenBudget.plan(
            contextWindow = 1,
            requestedMaxOutputTokens = 0,
            promptText = "hi"
        )
        assertFalse(budget.exceedsContext)
        assertEquals(1, budget.maxOutputTokens)
        assertEquals(1, LlmTokenBudget.estimateTokens("hi"))
    }
}
