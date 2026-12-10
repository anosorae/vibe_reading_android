package com.vibereading.app.domain.model

/**
 * 全局主题设置。
 *
 * - [themeMode]：跟随系统 / 浅色 / 深色（对齐 Legado `themeMode`）。
 * - [accent]：主题色系。阅读器的夜间快捷翻转独立于此（见 CONTEXT.md）。
 */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class AppAccent(val key: String) {
    /** 原木（暖纸赭色，同时是阅读器弹窗固定皮肤的取色）。 */
    VIBE("vibe"),
    /** 参考图使用的冰蓝主题（默认档）。 */
    INDIGO("indigo"),
    MOSS("moss"),
    LOTUS("lotus"),
    INK("ink");

    companion object {
        fun fromKey(key: String?): AppAccent = entries.firstOrNull { it.key == key } ?: INDIGO
    }
}

data class ThemeSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accent: AppAccent = AppAccent.INDIGO
)
