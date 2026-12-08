package com.vibereading.app.domain.parser

/**
 * 书籍原文语言判定（ADR-003）：按章抽样后**全书聚合**统计，
 * CJK 字符占「CJK + 拉丁字母」的比例 ≥ [CJK_RATIO_THRESHOLD] 判中文、否则英文。
 * 标点、数字、空白不进分母，避免中文全角标点或字间空格稀释占比；
 * URL 与纯分隔线是网文下载站头部常见噪音，不作为语言证据。
 *
 * 不再由「首个够长的章节」一锤定音：英文版权页/目录/下载站头部之后的长篇中文正文
 * 必须能参与判定。每章只取前 [SAMPLE_PARAGRAPHS] 段、全书最多看 [MAX_DETECTION_CHAPTERS] 章，
 * 样本不足 [MIN_LANG_CHARS] 语言字符的章节跳过（空章/纯插图章/短封面）。
 *
 * 日韩等非中英书不在支持范围，按 CJK 占比天然归入中文分支，接受方向误判（可在书架修正）。
 */
object SourceLanguageDetector {

    const val ZH = "zh"
    const val EN = "en"

    /** 每章抽样段落数：避免遍历整章。 */
    const val SAMPLE_PARAGRAPHS = 20

    /** CJK 占「CJK + 拉丁字母」比例阈值：≥50% 判中文，平局保守归中文。 */
    const val CJK_RATIO_THRESHOLD = 0.5

    /** 单章最少语言字符数（CJK + 拉丁字母）：不足则跳过，避免短章/空章带偏判定。 */
    const val MIN_LANG_CHARS = 30

    /** 参与判定的最大章节数：前置噪音再多也不能淹没后续正文。 */
    const val MAX_DETECTION_CHAPTERS = 12

    // 中文汉字 + 扩展区 + 兼容区 + 日文假名 + 韩文谚文
    private val CJK_REGEX = Regex("[\u3400-\u4DBF\u4E00-\u9FFF\uF900-\uFAFF\u3040-\u30FF\uAC00-\uD7AF]")
    // 拉丁字母（含 Latin-1 扩展，覆盖常见欧洲语言的书名/版权页）
    private val LATIN_REGEX = Regex("[A-Za-z\u00C0-\u024F]")
    private val URL_REGEX = Regex("""https?://\S+|www\.\S+""")
    private val SEPARATOR_REGEX = Regex("""^[-—=_]{3,}$""")

    private data class LangCounts(val cjk: Int, val latin: Int) {
        val total: Int get() = cjk + latin
    }

    /** 判定单段章节文本；样本无语言字符时保守返回中文。 */
    fun detect(text: String): String = classify(countsOf(sampleParagraphsOf(text)))

    /**
     * 判定整本书：按章节顺序最多取 [MAX_DETECTION_CHAPTERS] 章，
     * 每章语言字符达到 [MIN_LANG_CHARS] 才计入全书计数，最后按全书比例定案。
     * 没有任何合格章节时退化到首个非空章按同样口径判定；全书无文本保守返回中文。
     */
    fun detectBook(chapterTexts: List<String>): String {
        var cjkTotal = 0
        var latinTotal = 0
        var firstNonBlankSample: List<String>? = null

        for (text in chapterTexts.asSequence().take(MAX_DETECTION_CHAPTERS)) {
            val paragraphs = sampleParagraphsOf(text)
            if (paragraphs.isEmpty()) continue
            if (firstNonBlankSample == null) firstNonBlankSample = paragraphs
            val counts = countsOf(paragraphs)
            if (counts.total < MIN_LANG_CHARS) continue
            cjkTotal += counts.cjk
            latinTotal += counts.latin
        }

        return if (cjkTotal + latinTotal > 0) {
            classify(LangCounts(cjkTotal, latinTotal))
        } else {
            firstNonBlankSample?.let { classify(countsOf(it)) } ?: ZH
        }
    }

    /** 抽样文本：取前 [SAMPLE_PARAGRAPHS] 段正文并剔除 URL/分隔线噪音。
     *  段落边界统一走 [ReadingContentParser]（识别 LF/CRLF/CR 与纯空白分隔行），
     *  不自行 `split("\n\n")`——那样会对 CRLF 正文静默失效。 */
    private fun sampleParagraphsOf(text: String): List<String> =
        ReadingContentParser.parseParagraphs(text)
            .take(SAMPLE_PARAGRAPHS)
            .map { URL_REGEX.replace(it.text, "").trim() }
            .filterNot { it.isEmpty() || SEPARATOR_REGEX.matches(it) }

    private fun countsOf(paragraphs: List<String>): LangCounts {
        val sample = paragraphs.joinToString("")
        return LangCounts(
            cjk = CJK_REGEX.findAll(sample).count(),
            latin = LATIN_REGEX.findAll(sample).count()
        )
    }

    private fun classify(counts: LangCounts): String {
        if (counts.total == 0) return ZH
        val ratio = counts.cjk.toDouble() / counts.total
        return if (ratio >= CJK_RATIO_THRESHOLD) ZH else EN
    }
}
