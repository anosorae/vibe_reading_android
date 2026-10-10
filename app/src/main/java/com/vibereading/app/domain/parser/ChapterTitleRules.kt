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

    private val bracketClose = mapOf(
        '【' to '】', '［' to '］', '〔' to '〕', '〖' to '〗',
        '[' to ']', '（' to '）', '《' to '》'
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
}
