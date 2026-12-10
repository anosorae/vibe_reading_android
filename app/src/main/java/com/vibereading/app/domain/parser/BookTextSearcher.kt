package com.vibereading.app.domain.parser

/**
 * 书内搜索的纯文本匹配核心（对齐 Legado `SearchContentViewModel.searchPosition`）：
 * 只做字符串区间计算，不接触章节/段落结构，坐标均为 Kotlin [String] 的 UTF-16 下标，
 * 与 Compose span、分页器 offset 同一口径。
 *
 * - 普通搜索：`indexOf` 非重叠匹配，步进为命中长度（同 Legado，重叠命中不重复报）；
 * - 正则搜索：`Regex.findAll`，编译/执行失败由调用方经 [Result] 感知并落日志；
 * - 空匹配（正则零宽命中）跳过，避免零长度高亮与无意义结果。
 */
object BookTextSearcher {

    /** 在 [text] 中找出全部命中区间（inclusive 的 [IntRange]，与 `Regex.MatchResult.range` 同形态）。 */
    fun findRanges(text: String, query: String, isRegex: Boolean): Result<List<IntRange>> {
        if (query.isEmpty() || text.isEmpty()) return Result.success(emptyList())
        return if (isRegex) {
            runCatching {
                // log-check: ignore 失败以 Result 返回调用方，控制器预校验与单段失败路径均落 AppLog
                Regex(query).findAll(text).mapNotNull { match ->
                    match.range.takeIf { !it.isEmpty() }
                }.toList()
            }
        } else {
            val ranges = mutableListOf<IntRange>()
            var index = text.indexOf(query)
            while (index >= 0) {
                ranges += index until (index + query.length)
                index = text.indexOf(query, index + query.length)
            }
            Result.success(ranges)
        }
    }

    /** 第 [occurrence] 次（0 起）命中；不存在返回 null。供原文→展示文本的坐标重定位用。 */
    fun findNthRange(text: String, query: String, isRegex: Boolean, occurrence: Int): IntRange? =
        findRanges(text, query, isRegex).getOrNull()?.getOrNull(occurrence)

    /**
     * 命中周边的上下文片段（左右各 [context] 字，边界 clamp，同 Legado ±20 策略）。
     * 返回（片段文本，命中在片段中的起点）。
     */
    fun snippet(text: String, range: IntRange, context: Int = 20): Pair<String, Int> {
        val start = (range.first - context).coerceAtLeast(0)
        val endExclusive = (range.last + 1 + context).coerceAtMost(text.length)
        return text.substring(start, endExclusive) to (range.first - start)
    }

    /**
     * 把整段文本坐标中的命中区间 [range] 裁剪到某个渲染片段上（分页跨页切段时用）：
     * [fragmentDisplayStart] 是片段首字符在整段展示文本中的下标，返回片段内坐标；
     * 命中不在该片段返回 null。
     */
    fun intersectFragment(range: IntRange, fragmentDisplayStart: Int, fragmentLength: Int): IntRange? {
        val start = maxOf(range.first, fragmentDisplayStart)
        val endExclusive = minOf(range.last + 1, fragmentDisplayStart + fragmentLength)
        if (start >= endExclusive) return null
        return (start - fragmentDisplayStart) until (endExclusive - fragmentDisplayStart)
    }
}
