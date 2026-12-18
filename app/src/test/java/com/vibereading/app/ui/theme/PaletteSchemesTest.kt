package com.vibereading.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.vibereading.app.domain.model.AppAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 五套主题色板的深/浅色方案基本不变量：
 * 各强调色方案必须彼此独立（深色曾直接别名到黛蓝暗色），且 primary 与正文文字满足对比度门槛。
 */
class PaletteSchemesTest {

    private val accents = AppAccent.entries

    private fun scheme(accent: AppAccent, dark: Boolean): ColorScheme =
        appColorScheme(accent, dark)

    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val v = value.toDouble()
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    @Test
    fun `五套浅色主题 primary 互不相同`() {
        val primaries = accents.map { scheme(it, dark = false).primary }
        assertEquals("浅色主题 primary 数量应与 accent 数一致", accents.size, primaries.toSet().size)
    }

    @Test
    fun `五套深色主题 primary 互不相同`() {
        val primaries = accents.map { scheme(it, dark = true).primary }
        assertEquals("深色主题应各自独立配色，不能复用同一套", accents.size, primaries.toSet().size)
    }

    @Test
    fun `五套主题背景色亮暗各自独立`() {
        val lightBackgrounds = accents.map { scheme(it, dark = false).background }
        val darkBackgrounds = accents.map { scheme(it, dark = true).background }
        assertEquals("浅色背景应各自独立", accents.size, lightBackgrounds.toSet().size)
        assertEquals("深色背景应各自独立", accents.size, darkBackgrounds.toSet().size)
    }

    @Test
    fun `每套主题的 primary 与 background 对比度达标`() {
        accents.forEach { accent ->
            listOf(false, true).forEach { dark ->
                val s = scheme(accent, dark)
                val ratio = contrast(s.primary, s.background)
                assertTrue(
                    "${accent.name} ${if (dark) "dark" else "light"} primary/background " +
                        "对比度 $ratio 应 ≥ 4.5",
                    ratio >= 4.5
                )
            }
        }
    }

    @Test
    fun `每套主题正文文字与背景对比度达标`() {
        accents.forEach { accent ->
            listOf(false, true).forEach { dark ->
                val s = scheme(accent, dark)
                val ratio = contrast(s.onBackground, s.background)
                assertTrue(
                    "${accent.name} ${if (dark) "dark" else "light"} onBackground/background " +
                        "对比度 $ratio 应 ≥ 4.5",
                    ratio >= 4.5
                )
            }
        }
    }
}
