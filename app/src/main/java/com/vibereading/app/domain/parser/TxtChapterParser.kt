package com.vibereading.app.domain.parser

import com.vibereading.app.domain.parser.ChapterTitleRules.NUM
import com.vibereading.app.domain.parser.ChapterTitleRules.UNIT_CH
import com.vibereading.app.domain.parser.ChapterTitleRules.UNIT_SEC
import com.vibereading.app.domain.parser.ChapterTitleRules.unwrapBrackets

/**
 * TXT 章节切分：行分类（标题候选）与边界解决（章节/卷/页间重复标题）。
 *
 * 解码与对外契约由 [TxtParser] 保持；这里只负责把文本切成章节，并复用
 * [ReadingContentParser] 的段落规范化，不另建分段/渲染数据源。
 */
object TxtChapterParser {

    // ── 标题规则（对齐 Legado txtTocRule 默认规则，按优先级排列） ──

    // 低风险特殊章名：几乎不会出现在正文行首，可直接跟副标题
    private const val SPECIAL_LOOSE = "序章|序言|楔子|终章|后记|尾声|番外"

    // 高风险特殊章名：常出现在正文行首（如「正文内容…」曾把整章正文吞成假章节），
    // 只在后面是空白/冒号/序号/行尾时才算标题（对齐 Legado「正文 标题/序号」的严格口径）
    private const val SPECIAL_STRICT_BODY = "正文|前言|文案|(?:内容|文章)?简介"
    // 注意：BODY 本身是 | 交替式，必须先包一组再接前瞻，否则前瞻只约束最后一个分支
    private const val SPECIAL_STRICT = """(?:$SPECIAL_STRICT_BODY)(?=$|\s|[：:]|$NUM)"""

    // 特殊章名前缀：这类章节「路过」时不消费 pendingSection（见 parse）
    private val SPECIAL_PREFIX = Regex("""^(?:$SPECIAL_LOOSE|$SPECIAL_STRICT_BODY)""")
    private val SPECIAL_DELIMITER = Regex("""^(?:$SPECIAL_LOOSE|$SPECIAL_STRICT)[\s\p{Zs}：:]""")

    private enum class TitleKind { NUMBERED, SPECIAL, ENGLISH, NUMERIC }

    private data class TitleMatch(val title: String, val kind: TitleKind)

    private data class PatternRule(val regex: Regex, val kind: TitleKind)

    // 章节标题模式（组1 = 完整标题）；按优先级尝试
    private val CHAPTER_RULES = listOf(
        // 1. 第N章/回/节/话/场/幕 + 可选副标题
        PatternRule(Regex("""^\s{0,4}(第\s{0,4}$NUM\s{0,4}$UNIT_CH[^\n]{0,30})$"""), TitleKind.NUMBERED),
        // 2. 特殊章名 + 可选副标题
        PatternRule(Regex("""^\s{0,4}((?:$SPECIAL_LOOSE|$SPECIAL_STRICT)[^\n]{0,30})$"""), TitleKind.SPECIAL),
        // 3. Chapter/Section/Part/Episode/No. + 序号
        PatternRule(
            Regex("""^\s{0,4}((?:[Cc]hapter|[Ss]ection|[Pp]art|[Ee]pisode|[Nn][Oo]\.?)\s{0,4}\d{1,4}[^\n]{0,30})$"""),
            TitleKind.ENGLISH
        ),
        // 4. 数字 + 分隔符 + 标题（1、标题 / 1. 标题 / 1: 标题）；分隔符后紧跟数字多为日期/小数，
        //    且标题尾段必须至少含一个文字字符（排除「138.......」这类电话/省略号行）
        PatternRule(
            Regex("""^\s{0,4}(\d{1,5}\s{0,4}[：:、.,，\-—](?!\d)(?=[^\n]*\p{L})[^\n]{1,30})$"""),
            TitleKind.NUMERIC
        )
    )

    // 卷/部/篇/集/册（作为 section，不拆章）
    // 卷号后只能是行尾或明确分隔（空白/冒号/装饰点/书名号等），避免目录枚举行
    // 「第壹卷、第贰卷、…」被当成卷名，同时保留「第三卷《泱泱大唐》」等既有格式
    private const val SECTION_SEPARATOR = """[\s\p{Zs}：:·・《【［〔〖（(]"""
    private val SECTION_BODY = """第\s{0,4}$NUM\s{0,4}$UNIT_SEC(?:$SECTION_SEPARATOR[^\n]{1,30})?"""
    private val SECTION_PATTERNS = listOf(
        Regex("""^\s{0,4}($SECTION_BODY)$"""),
        Regex("""^\s{0,4}(卷\s{0,4}$NUM[^\n]{0,30})$""")
    )

    // 装饰卷头「·第壹卷·」规范化成「第壹卷」；书名前缀卷头
    // 「明朝那些事儿第壹卷·朱元璋篇」保留从「第X卷」开始的部分作为卷内分节名
    private val DECORATIVE_SECTION = Regex("""^[·•・]\s*($SECTION_BODY)\s*[·•・]$""")
    private val PREFIXED_SECTION = Regex("""^[^\s，。！？；：、,.!?;:]{1,12}($SECTION_BODY)$""")

    // 纯标记章节标题（如「第一章」无副标题）：需要 peek 下一行取副标题
    private val MARKER_ONLY = Regex(
        """^(?:第\s{0,4}$NUM\s{0,4}$UNIT_CH)$""" +
            """|^(?:[Cc]hapter\s{1,4}\d{1,4})$""" +
            """|^(?:$SPECIAL_LOOSE|$SPECIAL_STRICT_BODY)$""",
        RegexOption.IGNORE_CASE
    )

    // 光杆卷标题（如「第二卷」无卷名）：需要 peek 下一行取卷名（两行式卷头）
    private val BARE_SECTION = Regex("""^(?:第\s{0,4}$NUM\s{0,4}[卷部篇集册]|卷\s{0,4}$NUM)$""")

    // 以全角句末标点/引号收尾的行更像中文正文语句（真实书例：「第一部天庭律法完成。」），
    // 不作副标题/卷名合并。注意不含半角 !? 等：「039：你愿意战斗吗?」这类
    // 半角标点收尾的编号标题是刻意章节名（发条新娘），不能误伤
    private val SENTENCE_END = Regex("""[。，！？…；：)”』」】〕〗］]$""")

    // 无分隔符、句号/问号收尾的显式「第N章」标题，需通过下方保守叙述性排除才可识别；
    // 默认判正文，避免把「第二章的故事讲完了。」这类正文行吞成章节
    private val PERIOD_TITLE_BAD_START = setOf('的', '地', '得')
    private val PERIOD_TITLE_ENDINGS = setOf('。', '？')
    private val QUESTION_TITLE_BAD_END = setOf('了', '吗', '呢', '吧', '啊', '呀', '哦', '么')
    private val PERIOD_TITLE_INTERNAL_PUNCT = setOf(
        '，', '。', '！', '？', '…', '；', ',', '!', '?', ';', '：', ':'
    )

    // 仅在确认页间重复标题的合并点清理的纯防盗标记；其它位置逐字保留正文
    private val ANTI_THEFT_MARKERS = listOf(
        "(本章未完！)", "（本章未完！）",
        "(本章未完!)", "（本章未完!）",
        "(本章未完)", "（本章未完）",
        "(未完待续)", "（未完待续）"
    )

    /** 逐行解析：行分类 + 边界解决 + 段落装配。 */
    fun parse(text: String): List<TxtParser.ChapterDict> {
        val lines = text.lines()
        val chapters = mutableListOf<TxtParser.ChapterDict>()

        var currentTitle: String? = null
        var currentSection: String? = null
        var currentIdentity: ChapterTitleRules.NumberedChapterTitle? = null
        var currentLines = mutableListOf<String>()
        var preambleLines = mutableListOf<String>()
        var pendingSection: String? = null

        fun saveChapter(title: String, section: String?, lines: List<String>) {
            val content = joinParagraphs(lines)
            if (content.isNotBlank()) {
                chapters.add(TxtParser.ChapterDict(title = title, section = section, content = content))
            }
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()

            if (trimmed.isEmpty()) {
                if (currentTitle != null) currentLines.add(line) else preambleLines.add(line)
                i++
                continue
            }

            // 包裹式括号标题先剥壳再匹配（【第一章】出发）
            val probe = unwrapBrackets(trimmed)
            var titleMatch = matchChapter(probe)
            // 句末标点收尾且标记后无明确分隔的行是正文语句
            // （「第一场大雪纷纷扬扬落下…」「2.能量传输系统线路升级…」），回退为正文段落；
            // 仅显式「第N章」的无分隔符句号短标题走保守召回，其余维持原口径
            if (titleMatch != null && isProseLike(titleMatch.title) && !isPeriodEndingNumberedTitle(titleMatch)) {
                titleMatch = null
            }

            if (titleMatch != null) {
                // 页间重复标题（同卷、同章号、标题相容）不产生新章，仅清理合并点防盗标记；
                // 不改变 pendingSection/当前章标题，也不消耗下一行副标题
                if (isDuplicateHeading(titleMatch, currentTitle, currentIdentity, pendingSection)) {
                    stripAntiTheftMarkerFromPreviousLine(currentLines)
                    i++
                    continue
                }

                if (currentTitle != null) {
                    saveChapter(currentTitle, currentSection, currentLines)
                } else if (preambleLines.any { it.isNotBlank() }) {
                    saveChapter("序章", null, preambleLines)
                }
                preambleLines.clear()

                var title = titleMatch.title.trim()
                // 纯标记标题（如「第一章」）：peek 下一行作副标题；
                // 句末标点收尾的行更像正文首句，不吞并
                if (MARKER_ONLY.matches(title)) {
                    val merged = peekMergeableTitle(lines, i + 1, skipBlanks = false)
                    if (merged != null) {
                        title = "$title ${merged.first}"
                        i = merged.second
                    } else {
                        i++
                    }
                } else {
                    i++
                }

                currentTitle = title
                // 卷归属持续到下一个卷头：没有新卷头时继承上一章的 section；
                // 特殊章（序章/楔子/番外…）只是路过，不消费 pendingSection，
                // 让卷头后的特殊章与正式章节都归该卷所有
                val incomingSection = pendingSection
                if (incomingSection != null) {
                    currentSection = incomingSection
                    if (!SPECIAL_PREFIX.containsMatchIn(title)) {
                        pendingSection = null
                    }
                }
                currentIdentity = if (titleMatch.kind == TitleKind.NUMBERED) {
                    ChapterTitleRules.numberedChapterTitle(title)
                } else {
                    null
                }
                currentLines = mutableListOf()
                continue
            }

            val sectionTitle = matchSection(probe)

            // 卷头判定：句末标点收尾的是正文语句（真实书例：「第一部天庭律法完成。」），
            // 不消费该行、回退为正文段落；「第N卷 完」这类卷尾分隔标记直接丢弃，
            // 两者都不产生幽灵分组
            if (sectionTitle != null && !SENTENCE_END.containsMatchIn(sectionTitle)) {
                currentIdentity = null
                if (!sectionTitle.endsWith("完") && !sectionTitle.endsWith("终")) {
                    var section = sectionTitle
                    // 两行式卷头：「第二卷」（允许隔空行）后紧跟短行卷名时合并
                    if (BARE_SECTION.matches(section)) {
                        val merged = peekMergeableTitle(lines, i + 1, skipBlanks = true)
                        if (merged != null) {
                            section = "$section ${merged.first}"
                            i = merged.second
                        }
                    }
                    pendingSection = section
                }
                i++
                continue
            }

            if (currentTitle != null) currentLines.add(line) else preambleLines.add(line)
            i++
        }

        if (currentTitle != null) {
            saveChapter(currentTitle, currentSection, currentLines)
        } else if (preambleLines.any { it.isNotBlank() }) {
            saveChapter("全文", null, preambleLines)
        }

        return chapters
    }

    private fun matchChapter(line: String): TitleMatch? {
        for (rule in CHAPTER_RULES) {
            val match = rule.regex.find(line) ?: continue
            val title = match.groupValues.getOrNull(1)?.trim()
            if (!title.isNullOrEmpty()) return TitleMatch(title, rule.kind)
        }
        return null
    }

    private fun matchFirst(patterns: List<Regex>, line: String): String? {
        for (p in patterns) {
            val m = p.find(line) ?: continue
            val g = m.groupValues.getOrNull(1)?.trim()
            if (!g.isNullOrEmpty()) return g
        }
        return null
    }

    private fun matchSection(line: String): String? {
        matchFirst(listOf(DECORATIVE_SECTION), line)?.let { return it }
        matchFirst(listOf(PREFIXED_SECTION), line)?.let { return it }
        return matchFirst(SECTION_PATTERNS, line)
    }

    /** 句末标点收尾、且标题标记后没有明确分隔的候选标题，按正文语句处理。 */
    private fun isProseLike(title: String): Boolean =
        SENTENCE_END.containsMatchIn(title) &&
            !ChapterTitleRules.hasTitleDelimiter(title) &&
            !SPECIAL_DELIMITER.containsMatchIn(title)

    /** 显式「第N章」无分隔符句号/问号收尾标题：保守排除叙述性正文行。 */
    private fun isPeriodEndingNumberedTitle(candidate: TitleMatch): Boolean {
        if (candidate.kind != TitleKind.NUMBERED) return false
        val numbered = ChapterTitleRules.numberedChapterTitle(candidate.title) ?: return false
        if (numbered.unit != "章") return false
        val rest = numbered.titleRest
        if (rest.isEmpty() || rest.last() !in PERIOD_TITLE_ENDINGS) return false
        val body = rest.dropLast(1)
        if (body.isEmpty()) return false
        if (body.first() in PERIOD_TITLE_BAD_START) return false
        if (rest.last() == '？' && body.last() in QUESTION_TITLE_BAD_END) return false
        if (body.any { it in PERIOD_TITLE_INTERNAL_PUNCT }) return false
        return true
    }

    /** 候选是否为当前逻辑章的页间重复标题（同卷、同编号单位、同章号且标题相容）。 */
    private fun isDuplicateHeading(
        candidate: TitleMatch,
        currentTitle: String?,
        currentIdentity: ChapterTitleRules.NumberedChapterTitle?,
        pendingSection: String?
    ): Boolean {
        if (currentTitle == null || currentIdentity == null || pendingSection != null) return false
        if (candidate.kind != TitleKind.NUMBERED) return false
        val incoming = ChapterTitleRules.numberedChapterTitle(candidate.title) ?: return false
        if (incoming.unit != currentIdentity.unit) return false
        if (currentIdentity.number != null && incoming.number != null) {
            if (currentIdentity.number != incoming.number) return false
            return ChapterTitleRules.isCompatibleTitleRest(currentIdentity.titleRest, incoming.titleRest)
        }
        return ChapterTitleRules.normalizedTitle(currentTitle) == ChapterTitleRules.normalizedTitle(candidate.title)
    }

    /** 仅在重复标题合并点剥离紧邻前一行末尾的纯防盗标记；不改写其它正文。 */
    private fun stripAntiTheftMarkerFromPreviousLine(lines: MutableList<String>) {
        if (lines.isEmpty()) return
        val index = lines.lastIndex
        val line = lines[index]
        val trimmedEnd = line.trimEnd()
        for (marker in ANTI_THEFT_MARKERS) {
            if (!trimmedEnd.endsWith(marker)) continue
            val markerStart = trimmedEnd.length - marker.length
            val remaining = line.substring(0, markerStart) + line.substring(trimmedEnd.length)
            if (remaining.isBlank()) {
                lines.removeAt(index)
            } else {
                lines[index] = remaining
            }
            return
        }
    }

    /**
     * 从 fromIndex 起寻找可合并为副标题/卷名的行。
     * 行必须非空、不超过 20 字、不以句末标点收尾、且自身不是章节/卷标题。
     * [skipBlanks] 为 true 时允许跳过最多两行空行（两行式卷头），否则只看紧邻一行
     * （「第一章」后隔空行的短行通常是正文首句，不能吞）。
     */
    private fun peekMergeableTitle(
        lines: List<String>,
        fromIndex: Int,
        skipBlanks: Boolean
    ): Pair<String, Int>? {
        var idx = fromIndex
        var blanksSkipped = 0
        while (idx < lines.size) {
            val nextLine = lines[idx].trim()
            if (nextLine.isEmpty()) {
                if (!skipBlanks || ++blanksSkipped > 2) return null
                idx++
                continue
            }
            if (nextLine.length > 20) return null
            if (SENTENCE_END.containsMatchIn(nextLine)) return null
            val probe = unwrapBrackets(nextLine)
            if (matchChapter(probe) != null) return null
            if (matchSection(probe) != null) return null
            return nextLine to idx + 1
        }
        return null
    }

    /** 缩进只作导入分段信号，由 PageStyle 统一渲染。 */
    private fun joinParagraphs(lines: List<String>): String {
        val paragraphs = ReadingContentParser.parseTxtParagraphs(lines.joinToString("\n"))
        val content = paragraphs.joinToString("\n\n") { it.text }
        // 单段软换行也需保留空行信号，否则读取时会落入逐行兜底。
        return if (paragraphs.size == 1 && content.contains('\n')) "$content\n\n" else content
    }
}
