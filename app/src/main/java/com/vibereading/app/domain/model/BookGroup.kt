package com.vibereading.app.domain.model

/**
 * 书架分组：书籍的浏览组织维度。
 *
 * 单分组归属——一本书最多属于一个分组（`Book.groupId`），删除分组只会把书移回「未分组」，
 * 不删除书、不影响译文与阅读进度。分组只作用于 App 书架筛选，统计、Web 伴读与阅读器
 * 按 id 打开仍面向全部书籍。
 */
data class BookGroup(
    val id: Long = 0,
    val name: String,
    val orderIndex: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * 书架分组筛选值。分组 id 由 Room 自增生成（从 1 开始），
 * [ALL] / [UNGROUPED] 使用非正数，不会与真实分组冲突。
 */
object ShelfGroupFilter {
    /** 全部分组（不筛选）。 */
    const val ALL = 0L

    /** 未分组：`Book.groupId == null`。 */
    const val UNGROUPED = -1L

    /** 一本书是否命中当前筛选。唯一判定入口，书架与测试共用。 */
    fun matches(bookGroupId: Long?, filter: Long): Boolean = when (filter) {
        ALL -> true
        UNGROUPED -> bookGroupId == null
        else -> bookGroupId == filter
    }
}
