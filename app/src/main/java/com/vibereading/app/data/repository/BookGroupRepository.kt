package com.vibereading.app.data.repository

import com.vibereading.app.data.local.dao.BookGroupDao
import com.vibereading.app.data.local.entity.BookGroupEntity
import com.vibereading.app.domain.model.BookGroup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 书架分组仓库：分组 CRUD 与顺序维护。
 *
 * 书名/译文/进度都不在这里——分组归属是 `books.groupId` 单列，由 [BookRepository] 写入；
 * 删除分组后书回到未分组由数据库外键 `ON DELETE SET NULL` 保证。
 */
class BookGroupRepository(private val dao: BookGroupDao) {

    val groups: Flow<List<BookGroup>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    suspend fun create(name: String): Long =
        dao.insert(BookGroupEntity(name = name.trim(), orderIndex = dao.maxOrder() + 1))

    suspend fun rename(id: Long, name: String) {
        dao.rename(id, name.trim())
    }

    suspend fun delete(id: Long) {
        dao.delete(id)
    }

    /**
     * 与相邻分组交换位置。一次读全量再整表重排，不依赖 UI 侧可能过期的列表快照；
     * 到边界时无操作。
     */
    suspend fun move(id: Long, up: Boolean) {
        val ids = dao.getAllOnce().map { it.id }.toMutableList()
        val index = ids.indexOf(id)
        if (index < 0) return
        val target = if (up) index - 1 else index + 1
        if (target !in ids.indices) return
        ids.add(target, ids.removeAt(index))
        dao.reorder(ids)
    }

    private fun BookGroupEntity.toDomain() = BookGroup(
        id = id,
        name = name,
        orderIndex = orderIndex,
        createdAt = createdAt
    )
}
