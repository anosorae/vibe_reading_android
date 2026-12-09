package com.vibereading.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** 书架分组；orderIndex 决定排序行下拉与分组管理面板中的展示顺序。 */
@Entity(tableName = "book_groups")
data class BookGroupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val orderIndex: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
