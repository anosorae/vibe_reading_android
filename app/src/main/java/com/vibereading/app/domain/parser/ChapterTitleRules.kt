package com.vibereading.app.domain.parser

/** TXT 标题与阅读器章号展示共用的编号、单位和括号口径。 */
object ChapterTitleRules {
    internal const val NUM = "[0-9〇零一二两三四五六七八九十百千万壹贰叁肆伍陆柒捌玖拾佰仟]{1,8}"

    // 排除「第三节课」「第一回合」「第一场电影」等正文行。
    internal const val UNIT_CH = "(?:章|回(?![合来事去])|节(?!课)|话|场(?![和合比电是])|幕)"
    internal const val UNIT_SEC = "(?:卷|部(?![分赛游])|篇(?!张)|集(?![合和])|册)"

    private val numberedPrefix = Regex(
        """^(?:第\s{0,4}$NUM\s{0,4}(?:$UNIT_CH|$UNIT_SEC)|卷\s{0,4}$NUM|(?:Chapter|Section|Part|Episode|No\.?)\s{0,4}\d{1,4}|\d{1,5}\s{0,4}[：:、.,，\-—)](?!\d))""",
        RegexOption.IGNORE_CASE
    )
    private val titleDelimiter = Regex(
        """^(?:第\s{0,4}$NUM\s{0,4}$UNIT_CH|(?:Chapter|Section|Part|Episode|No\.?)\s{0,4}\d{1,4})[\s\p{Zs}：:]""",
        RegexOption.IGNORE_CASE
    )

    private val numberedChapterPattern = Regex("""^第\s{0,4}($NUM)\s{0,4}($UNIT_CH)(.*)$""")

    private val bracketClose = mapOf(
        '【' to '】', '［' to '］', '〔' to '〕', '〖' to '〗',
        '[' to ']', '（' to '）', '《' to '》'
    )

    /** 显式编号章节标题的身份信息；[number] 无法解析时为 null，回退到规范化标题比较。 */
    internal data class NumberedChapterTitle(
        val unit: String,
        val number: Int?,
        val titleRest: String
    )

    fun hasNumberedPrefix(title: String): Boolean =
        numberedPrefix.containsMatchIn(unwrapBrackets(title.trim()))

    internal fun hasTitleDelimiter(title: String): Boolean = titleDelimiter.containsMatchIn(title)

    /** 「【第一章】出发」与「【第一章 出发】」都按内部文本识别，保留引号对话。 */
    internal fun unwrapBrackets(line: String): String {
        if (line.length < 3) return line
        val close = bracketClose[line[0]] ?: return line
        val endIdx = line.indexOf(close)
        if (endIdx < 0) return line
        val inner = line.substring(1, endIdx).trim()
        val rest = line.substring(endIdx + 1).trim()
        return when {
            inner.isEmpty() -> rest
            rest.isEmpty() -> inner
            else -> "$inner $rest"
        }
    }

    /** 解析「第N章」中的编号：支持中文数字（含大写数字、两、〇）与阿拉伯数字。 */
    fun parseChapterNumber(raw: String): Int? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        var total = 0L
        var current = 0L
        var lastWasDigit = false
        for (ch in text) {
            val digit = digitValue(ch)
            if (digit != null) {
                current = if (lastWasDigit) current * 10 + digit else digit.toLong()
                lastWasDigit = true
                if (current > Int.MAX_VALUE) return null
                continue
            }
            val unit = unitValue(ch) ?: return null
            lastWasDigit = false
            if (unit == 10_000L) {
                total = (total + current) * unit
                current = 0L
            } else {
                if (current == 0L) current = 1L
                total += current * unit
                current = 0L
            }
            if (total > Int.MAX_VALUE) return null
        }
        val value = total + current
        return if (value in 0..Int.MAX_VALUE.toLong()) value.toInt() else null
    }

    /** 提取显式编号章节的标题身份；用于页间重复标题判定，不参与全局章号单调性判断。 */
    internal fun numberedChapterTitle(title: String): NumberedChapterTitle? {
        val match = numberedChapterPattern.matchEntire(unwrapBrackets(title.trim())) ?: return null
        val rest = match.groupValues[3].trim()
        return NumberedChapterTitle(
            unit = match.groupValues[2],
            number = parseChapterNumber(match.groupValues[1]),
            titleRest = rest
        )
    }

    internal fun normalizedTitle(title: String): String = normalizeTitleText(title)

    /** 标题主体规范化后相等或一方为另一方前缀（覆盖页眉截短 `死讯传播`→`死讯`）。 */
    internal fun isCompatibleTitleRest(a: String, b: String): Boolean {
        val left = normalizeTitleText(a)
        val right = normalizeTitleText(b)
        if (left == right) return true
        if (left.isEmpty() || right.isEmpty()) return false
        return left.startsWith(right) || right.startsWith(left)
    }

    private fun normalizeTitleText(text: String): String =
        text.filterNot { it.isWhitespace() || it == '\u3000' }
            .trim('：', ':', '，', ',', '。', '.', '、')
            .lowercase()

    private fun digitValue(ch: Char): Int? = when (ch) {
        '0', '〇', '零' -> 0
        '1', '一', '壹' -> 1
        '2', '二', '两', '贰' -> 2
        '3', '三', '叁' -> 3
        '4', '四', '肆' -> 4
        '5', '五', '伍' -> 5
        '6', '六', '陆' -> 6
        '7', '七', '柒' -> 7
        '8', '八', '捌' -> 8
        '9', '九', '玖' -> 9
        else -> null
    }

    private fun unitValue(ch: Char): Long? = when (ch) {
        '十', '拾' -> 10L
        '百', '佰' -> 100L
        '千', '仟' -> 1_000L
        '万' -> 10_000L
        else -> null
    }
}
