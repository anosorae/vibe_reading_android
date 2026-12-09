package com.vibereading.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import com.vibereading.app.data.local.entity.BookGroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookGroupDao {

    @Query("SELECT * FROM book_groups ORDER BY orderIndex ASC")
    fun observeAll(): Flow<List<BookGroupEntity>>

    @Query("SELECT * FROM book_groups ORDER BY orderIndex ASC")
    suspend fun getAllOnce(): List<BookGroupEntity>

    @Query("SELECT COALESCE(MAX(orderIndex), -1) FROM book_groups")
    suspend fun maxOrder(): Int

    @Insert
    suspend fun insert(group: BookGroupEntity): Long

    @Query("UPDATE book_groups SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String): Int

    /** 删除分组；组内书籍经 books.groupId 外键 SET NULL 自动回到未分组。 */
    @Query("DELETE FROM book_groups WHERE id = :id")
    suspend fun delete(id: Long): Int

    /** 按列表下标重写 orderIndex（0..n-1）：整表顺序只在这里落库。 */
    @Transaction
    suspend fun reorder(ids: List<Long>) {
        ids.forEachIndexed { index, id -> updateOrder(id, index) }
    }

    @Query("UPDATE book_groups SET orderIndex = :orderIndex WHERE id = :id")
    suspend fun updateOrder(id: Long, orderIndex: Int)
}
