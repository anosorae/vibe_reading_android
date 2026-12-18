package com.vibereading.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StepperValueInputTest {

    @get:Rule
    val compose = createComposeRule()

    // ── 纯函数：清洗 / 格式化 ──

    @Test
    fun `sanitizeIntInput filters non digits and caps length`() {
        assertEquals("", sanitizeIntInput("abc", 6))
        assertEquals("123", sanitizeIntInput("a1b2c3", 6))
        assertEquals("123456", sanitizeIntInput("12345678", 6))
        assertEquals("123", sanitizeIntInput("000123", 6))
        assertEquals("0", sanitizeIntInput("000", 6))
        assertEquals("12", sanitizeIntInput("-12", 6))
    }

    @Test
    fun `sanitizeDecimalInput allows leading minus only when range crosses zero`() {
        assertEquals("-0.5", sanitizeDecimalInput("-0.5", 2, allowNegative = true, maxLen = 5))
        assertEquals("0.5", sanitizeDecimalInput("-0.5", 2, allowNegative = false, maxLen = 4))
        assertEquals("-1.25", sanitizeDecimalInput("--1.25", 2, allowNegative = true, maxLen = 6))
        assertEquals("0.5", sanitizeDecimalInput("0-.5", 2, allowNegative = true, maxLen = 5))
        assertEquals("-", sanitizeDecimalInput("-", 2, allowNegative = true, maxLen = 5))
        assertEquals("", sanitizeDecimalInput("-", 2, allowNegative = false, maxLen = 4))
    }

    @Test
    fun `sanitizeDecimalInput keeps one dot truncates decimals and enforces max length`() {
        assertEquals("1.23", sanitizeDecimalInput("1.2.3", 2, allowNegative = false, maxLen = 6))
        assertEquals("0.99", sanitizeDecimalInput("0.999", 2, allowNegative = false, maxLen = 5))
        assertEquals("12.3", sanitizeDecimalInput("12.345", 2, allowNegative = false, maxLen = 4))
        // 负号占用 1 位长度预算：总长仍需落在 maxLen 内
        assertEquals("-12.3", sanitizeDecimalInput("-12.345", 2, allowNegative = true, maxLen = 5))
        // decimals = 0 时不允许小数点
        assertEquals("15", sanitizeDecimalInput("1.5", 0, allowNegative = false, maxLen = 4))
    }

    @Test
    fun `formatDecimalParam formats with fixed decimals and normalizes negative zero`() {
        assertEquals("0.5", formatDecimalParam(0.5f, 1))
        assertEquals("1.0", formatDecimalParam(1f, 1))
        assertEquals("-0.50", formatDecimalParam(-0.5f, 2))
        assertEquals("0.70", formatDecimalParam(0.7f, 2))
        assertEquals("0.00", formatDecimalParam(-0.0f, 2))
    }

    // ── Compose：输入状态与回调 ──

    @Test
    fun `decimal input keeps draft while focused and reports typed value`() {
        var value by mutableStateOf(0.5f)
        val changes = mutableListOf<Float>()
        compose.setContent {
            MaterialTheme {
                StepperValueInput(
                    value = value,
                    range = 0f..2f,
                    step = 0.1f,
                    onValueChange = {
                        changes += it
                        value = it
                    },
                    decimals = 1,
                    label = "温度"
                )
            }
        }

        val field = compose.onNodeWithContentDescription("温度")
        field.assertIsDisplayed()
        compose.onNodeWithContentDescription("减少温度").assertIsDisplayed()
        compose.onNodeWithContentDescription("增加温度").assertIsDisplayed()

        val initial = field.fetchSemanticsNode()
        assertEquals(listOf("温度"), initial.config[SemanticsProperties.ContentDescription])
        assertEquals("0.5", initial.config[SemanticsProperties.StateDescription])

        field.performClick()
        field.performTextReplacement("1")
        compose.waitForIdle()

        assertEquals(1.0f, value, 0.0001f)
        // 父级 value 变为 1.0 后，聚焦中的草稿仍保持用户输入的 "1"，不被格式化串 "1.0" 覆盖
        assertEquals("1", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)

        field.performTextReplacement("1.5")
        compose.waitForIdle()

        assertEquals(1.5f, value, 0.0001f)
        assertEquals("1.5", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        assertEquals(listOf(1.0f, 1.5f), changes)
    }

    @Test
    fun `decimal input accepts negative values when range crosses zero`() {
        var value by mutableStateOf(0f)
        compose.setContent {
            MaterialTheme {
                StepperValueInput(
                    value = value,
                    range = -0.5f..0.5f,
                    step = 0.01f,
                    onValueChange = { value = it },
                    decimals = 2,
                    label = "字间距"
                )
            }
        }

        val field = compose.onNodeWithContentDescription("字间距")
        field.assertIsDisplayed()
        field.performClick()
        field.performTextReplacement("-0.25")
        compose.waitForIdle()

        assertEquals(-0.25f, value, 0.0001f)
        assertEquals("-0.25", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test
    fun `int stepper buttons update value and draft together`() {
        var value by mutableStateOf(15)
        compose.setContent {
            MaterialTheme {
                StepperValueInput(
                    value = value,
                    range = 14..24,
                    step = 1,
                    onValueChange = { value = it },
                    label = "字号"
                )
            }
        }

        compose.onNodeWithContentDescription("增加字号").performClick()
        compose.waitForIdle()
        assertEquals(16, value)
        assertEquals(
            "16",
            compose.onNodeWithContentDescription("字号")
                .fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        )

        compose.onNodeWithContentDescription("减少字号").performClick()
        compose.waitForIdle()
        assertEquals(15, value)
    }
}
