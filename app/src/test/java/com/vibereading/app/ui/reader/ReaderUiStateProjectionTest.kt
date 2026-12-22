package com.vibereading.app.ui.reader

import com.vibereading.app.domain.model.ReadingPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 流式状态投影回归：高频流式正文/思考/字数变化不得改变主界面状态视图的相等性，
 * 只影响翻译状态面板单独订阅的 [ReaderStreamingTextState]。
 */
class ReaderUiStateProjectionTest {

    @Test
    fun `withoutStreamingText ignores chunk text and char count updates`() {
        val base = ReaderUiState(
            bookTitle = "测试",
            position = ReadingPosition(1L, 10),
            streamingText = "第一段",
            thinkingText = "思考",
            streamingCharCount = 3,
            isStreaming = true,
            translationPhase = TranslationPhase.STREAMING
        )
        val nextChunk = base.copy(
            streamingText = "第一段第二段",
            thinkingText = "思考中",
            streamingCharCount = 7
        )

        assertEquals(
            "仅流式正文/思考/字数变化不应触发主界面状态变化",
            base.withoutStreamingText(),
            nextChunk.withoutStreamingText()
        )
        val stable = base.withoutStreamingText()
        assertTrue(stable.streamingText.isEmpty())
        assertTrue(stable.thinkingText.isEmpty())
        assertEquals(0, stable.streamingCharCount)
        // 流式生命周期字段仍需保留给底栏/状态面板显隐等低频 UI 使用
        assertTrue(stable.isStreaming)
        assertEquals(TranslationPhase.STREAMING, stable.translationPhase)
        assertEquals(ReadingPosition(1L, 10), stable.position)
    }

    @Test
    fun `withoutStreamingText keeps non-streaming state changes`() {
        val base = ReaderUiState(isStreaming = true, streamingText = "a")
        val ended = base.copy(isStreaming = false, translationPhase = TranslationPhase.IDLE)
        assertNotEquals(base.withoutStreamingText(), ended.withoutStreamingText())
        assertFalse(ended.withoutStreamingText().isStreaming)
    }

    @Test
    fun `streaming projection extracts only high frequency fields`() {
        val state = ReaderUiState(
            streamingText = "hello",
            thinkingText = "think",
            streamingCharCount = 5,
            isStreaming = true,
            translationPhase = TranslationPhase.STREAMING
        )
        assertEquals(
            ReaderStreamingTextState("hello", "think", 5),
            ReaderStreamingTextState.from(state)
        )
    }
}
